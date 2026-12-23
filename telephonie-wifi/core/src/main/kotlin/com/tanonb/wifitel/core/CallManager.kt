package com.tanonb.wifitel.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Personne à appeler. */
data class Target(val name: String, val host: String, val port: Int = CALL_PORT, val id: String = "")

enum class LegStatus { CALLING, RINGING, CONNECTING, ACTIVE }

data class Participant(val key: Int, val id: String, val name: String, val status: LegStatus)

sealed interface CallState {
    data object Idle : CallState
    data class Incoming(val peerName: String, val video: Boolean, val conference: Boolean) : CallState
    /** [startedAtMs] vaut 0 tant que personne n'a décroché. */
    data class InCall(val participants: List<Participant>, val video: Boolean, val startedAtMs: Long) : CallState
    data class Ended(val peerName: String, val reason: String) : CallState
}

/** Trace d'un appel avec une personne, pour le journal. */
data class CallRecord(
    val peerId: String,
    val peerName: String,
    val host: String,
    val port: Int,
    val outgoing: Boolean,
    val video: Boolean,
    val startedAtMs: Long,
    val durationMs: Long,
    val reason: String,
)

data class IncomingMessage(val peerId: String, val peerName: String, val host: String, val text: String)

const val MAX_MESSAGE_CHARS = 1_000

/** Nombre de correspondants maximum dans une conférence (en plus de soi). */
const val MAX_PARTICIPANTS = 5

/**
 * Appels à deux ou en conférence : signalisation sur TCP, voix et images chiffrées sur UDP.
 *
 * Il n'y a pas de serveur : en conférence, chaque téléphone est relié à tous les autres.
 * Celui qui invite transmet au nouvel arrivant la liste des participants, et le nouvel
 * arrivant se connecte lui-même à chacun d'eux.
 */
class CallManager(
    private val selfName: () -> String,
    private val companyCode: () -> String,
    private val audioFactory: () -> AudioDevice,
    private val port: Int = CALL_PORT,
    private val ringTimeoutMs: Long = 45_000,
    private val selfId: String = UUID.randomUUID().toString(),
    private val onCallFinished: (CallRecord) -> Unit = {},
    private val onMessage: (IncomingMessage) -> Unit = {},
) {
    private val _state = MutableStateFlow<CallState>(CallState.Idle)
    val state: StateFlow<CallState> = _state

    private val _videoFrames = MutableStateFlow<Map<Int, ByteArray>>(emptyMap())
    /** Dernière image JPEG reçue de chaque participant (par [Participant.key]). */
    val videoFrames: StateFlow<Map<Int, ByteArray>> = _videoFrames

    @Volatile var muted = false

    // Tout ce bloc est protégé par le verrou de l'objet.
    private val legs = mutableListOf<Leg>()
    private var ringing: Leg? = null
    private var conferenceId = ""
    private var sessionVideo = false
    private var startedAtMs = 0L
    private var audio: AudioDevice? = null
    private var activations = 0

    /** Copie des correspondants connectés, lue par les fils audio et vidéo sans verrou. */
    @Volatile private var active: List<Leg> = emptyList()

    private var server: ServerSocket? = null
    private val handshakes = Semaphore(12)
    private val keys = AtomicInteger()
    private val videoFrameId = AtomicInteger()
    private val timer = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "call-timer").apply { isDaemon = true }
    }

    fun start() {
        if (server != null) return
        val s = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(port))
        }
        server = s
        thread(name = "call-server", isDaemon = true) {
            while (!s.isClosed) {
                val client = runCatching { s.accept() }.getOrNull() ?: continue
                if (!handshakes.tryAcquire()) {
                    client.close()
                    continue
                }
                thread(name = "call-incoming", isDaemon = true) { incoming(client) }
            }
        }
    }

    fun stop() {
        hangUp()
        server?.close()
        server = null
    }

    /** Appelle une ou plusieurs personnes ; en communication, les ajoute à la conférence. */
    @Synchronized
    fun call(targets: List<Target>, video: Boolean = false) {
        if (ringing != null) return
        if (legs.isEmpty()) {
            conferenceId = UUID.randomUUID().toString()
            sessionVideo = video
            startedAtMs = 0
            muted = false
        }
        for (target in targets) {
            if (legs.size >= MAX_PARTICIPANTS) break
            if (legs.any { it.matches(target) }) continue
            dial(target, join = false)
        }
        publish()
    }

    fun call(name: String, host: String, peerPort: Int = CALL_PORT, video: Boolean = false, peerId: String = "") =
        call(listOf(Target(name, host, peerPort, peerId)), video)

    @Synchronized
    fun accept() {
        val leg = ringing ?: return
        ringing = null
        legs += leg
        leg.status = LegStatus.CONNECTING
        publish()
        thread(name = "call-accept", isDaemon = true) {
            if (startAudio()) {
                leg.send("ACCEPT", leg.udp.localPort.toString())
                activate(leg)
            } else {
                finish(leg, "Micro indisponible", "BYE")
            }
        }
    }

    /** Raccroche : refuse l'appel entrant, ou quitte la conversation en cours. */
    @Synchronized
    fun hangUp() {
        ringing?.let { finish(it, "Appel refusé", "REJECT") }
        legs.toList().forEach { finish(it, "Appel terminé", "BYE") }
    }

    /** Efface le message de fin d'appel. */
    @Synchronized
    fun dismiss() {
        if (_state.value is CallState.Ended) _state.value = CallState.Idle
    }

    /** Envoie une image de la caméra à tous les participants. */
    fun sendVideo(jpeg: ByteArray) {
        val targets = active
        if (targets.isEmpty()) return
        val fragments = VideoFragments.split(videoFrameId.incrementAndGet(), jpeg)
        for (leg in targets) fragments.forEach { leg.sendMedia(VIDEO, it) }
    }

    /** La caméra est coupée : les autres retirent notre image. */
    fun videoStopped() {
        val targets = active
        if (targets.isNotEmpty()) thread(name = "video-stop") { targets.forEach { it.send("NOVIDEO") } }
    }

    /**
     * Envoie un message écrit. [result] reçoit null si le destinataire l'a bien reçu,
     * sinon la raison de l'échec (appelé hors du fil principal).
     */
    fun sendMessage(host: String, text: String, peerPort: Int = CALL_PORT, result: (String?) -> Unit) {
        thread(name = "message-send", isDaemon = true) {
            result(runCatching { deliver(host, peerPort, text) }.getOrDefault("Correspondant injoignable"))
        }
    }

    private fun deliver(host: String, peerPort: Int, text: String): String? = Socket().use { socket ->
        socket.connect(InetSocketAddress(host, peerPort), CONNECT_TIMEOUT_MS)
        socket.soTimeout = READ_TIMEOUT_MS
        val wire = Wire(socket)
        val exchange = KeyExchange()
        wire.send("MESSAGE", PROTOCOL, "", encode(exchange.publicKey))
        val challenge = wire.read()
        if (challenge[0] != "CHALLENGE") return "Message non remis"
        val session = exchange.derive(decode(challenge[1]), companyCode(), isCaller = true)
        if (!session.checkPeerProof(decode(challenge[2]))) return "Code entreprise différent"
        // L'identité et le texte sont chiffrés ensemble.
        val content = listOf(selfId, cleanName(selfName()), text.take(MAX_MESSAGE_CHARS))
        val sealed = session.seal(0, content.joinToString("\n").toByteArray())
        wire.send("CONFIRM", encode(session.myProof), encode(sealed))
        if (wire.read()[0] == "DELIVERED") null else "Message non remis"
    }

    private fun receiveMessage(wire: Wire, session: SessionKeys, confirm: List<String>, host: String) {
        val (_, payload) = session.open(decode(confirm[2])) ?: return
        val (id, name, text) = String(payload).split('\n', limit = 3)
        onMessage(IncomingMessage(id.take(64), name.take(40), host, text.take(MAX_MESSAGE_CHARS)))
        wire.send("DELIVERED")
    }

    private fun dial(target: Target, join: Boolean) {
        val leg = Leg(Socket(), target.name, target.host, target.port, target.id, outgoing = true)
        legs += leg
        thread(name = "call-outgoing", isDaemon = true) { outgoing(leg, join) }
    }

    private fun outgoing(leg: Leg, join: Boolean) {
        try {
            leg.socket.connect(InetSocketAddress(leg.host, leg.port), CONNECT_TIMEOUT_MS)
            leg.open()
            val exchange = KeyExchange()
            val kind = if (join) "JOIN" else "RING"
            val (video, group, conference) = synchronized(this) {
                Triple(sessionVideo, legs.size > 1, conferenceId)
            }
            leg.send(
                "INVITE", PROTOCOL, cleanName(selfName()), encode(exchange.publicKey), selfId,
                port.toString(), kind, if (video) "1" else "0", if (group) "1" else "0",
            )
            val challenge = leg.read()
            if (challenge[0] == "BUSY") return finish(leg, "Correspondant occupé")
            if (challenge[0] != "CHALLENGE") return finish(leg, "Appel impossible")
            val session = exchange.derive(decode(challenge[1]), companyCode(), isCaller = true)
            if (!session.checkPeerProof(decode(challenge[2]))) {
                return finish(leg, "Code entreprise différent", "BADCODE")
            }
            leg.keys = session
            // L'identifiant de conférence est chiffré : il sert de droit d'entrée aux suivants.
            val secret = leg.seal("$conference\n${leg.udp.localPort}")
            leg.send("CONFIRM", encode(session.myProof), secret)
            if (!join) {
                timer.schedule({
                    if (leg.status == LegStatus.CALLING || leg.status == LegStatus.RINGING) {
                        finish(leg, "Pas de réponse", "BYE")
                    }
                }, ringTimeoutMs, TimeUnit.MILLISECONDS)
            }
            leg.keepAlive()
            while (true) {
                val message = leg.read()
                when (message[0]) {
                    "RINGING" -> synchronized(this) {
                        leg.status = LegStatus.RINGING
                        publish()
                    }
                    "ACCEPT" -> {
                        leg.remote = InetSocketAddress(leg.socket.inetAddress, message[1].toInt())
                        if (!startAudio()) return finish(leg, "Micro indisponible", "BYE")
                        activate(leg)
                        if (!join) introduce(leg)
                    }
                    "REJECT" -> return finish(leg, "Appel refusé")
                    "BADCODE" -> return finish(leg, "Code entreprise différent")
                    "BUSY" -> return finish(leg, "Correspondant occupé")
                    "BYE" -> return finish(leg, "Appel terminé")
                    else -> common(leg, message)
                }
            }
        } catch (e: Exception) {
            finish(leg, if (leg.keys == null) "Correspondant injoignable" else "Connexion perdue")
        }
    }

    private fun incoming(socket: Socket) {
        var leg: Leg? = null
        var permitHeld = true
        try {
            socket.soTimeout = READ_TIMEOUT_MS
            val wire = Wire(socket)
            val invite = wire.read()
            val isMessage = invite[0] == "MESSAGE"
            if ((invite[0] != "INVITE" && !isMessage) || invite[1] != PROTOCOL) return socket.close()
            val from = socket.inetAddress.hostAddress.orEmpty()
            val exchange = KeyExchange()
            val session = exchange.derive(decode(invite[3]), companyCode(), isCaller = false)
            wire.send("CHALLENGE", encode(exchange.publicKey), encode(session.myProof))
            val confirm = wire.read()
            if (confirm[0] != "CONFIRM" || !session.checkPeerProof(decode(confirm[1]))) {
                if (confirm[0] == "CONFIRM") wire.send("BADCODE")
                return socket.close()
            }
            if (isMessage) {
                // Accepté même pendant une communication.
                receiveMessage(wire, session, confirm, from)
                return socket.close()
            }
            val (_, secret) = session.open(decode(confirm[2])) ?: return socket.close()
            val (conference, udpPort) = String(secret).split('\n')
            val join = invite[6] == "JOIN"
            val video = invite[7] == "1"

            val candidate = Leg(socket, invite[2].take(40), from, invite[5].toInt(), invite[4].take(64), outgoing = false)
            candidate.keys = session
            candidate.remote = InetSocketAddress(socket.inetAddress, udpPort.toInt())
            val accepted = synchronized(this) {
                val allowed = if (join) {
                    conference == conferenceId && legs.isNotEmpty() && legs.size < MAX_PARTICIPANTS
                } else {
                    legs.isEmpty() && ringing == null
                }
                if (allowed) {
                    candidate.open()
                    if (join) {
                        legs += candidate
                        candidate.status = LegStatus.CONNECTING
                    } else {
                        ringing = candidate
                        conferenceId = conference
                        sessionVideo = video
                        startedAtMs = 0
                        muted = false
                        _state.value = CallState.Incoming(candidate.name, video, conference = invite[8] == "1")
                    }
                }
                allowed
            }
            if (!accepted) {
                wire.send("BUSY")
                candidate.udp.close()
                return socket.close()
            }
            leg = candidate
            handshakes.release()
            permitHeld = false
            candidate.keepAlive()
            if (join) {
                if (!startAudio()) return finish(candidate, "Micro indisponible", "BYE")
                candidate.send("ACCEPT", candidate.udp.localPort.toString())
                activate(candidate)
                publish()
            } else {
                candidate.send("RINGING")
            }
            while (true) {
                val message = candidate.read()
                when (message[0]) {
                    "BYE", "BADCODE" -> {
                        val missed = synchronized(this) { ringing === candidate }
                        return finish(candidate, if (missed) "Appel manqué" else "Appel terminé")
                    }
                    else -> common(candidate, message)
                }
            }
        } catch (e: Exception) {
            leg?.let { finish(it, "Connexion perdue") } ?: socket.close()
        } finally {
            if (permitHeld) handshakes.release()
        }
    }

    /** Messages valables quel que soit le sens de l'appel. */
    private fun common(leg: Leg, message: List<String>) {
        when (message[0]) {
            "NOVIDEO" -> _videoFrames.update { it - leg.key }
            "PEERS" -> {
                val (_, payload) = leg.keys?.open(decode(message[1])) ?: return
                synchronized(this) {
                    // Seul un participant déjà connecté peut nous présenter les autres.
                    if (leg !in legs) return
                    for (line in String(payload).split('\n')) {
                        val fields = line.split('|', limit = 4)
                        if (fields.size != 4 || legs.size >= MAX_PARTICIPANTS) continue
                        val target = Target(fields[3].take(40), fields[1], fields[2].toInt(), fields[0])
                        if (target.id != selfId && legs.none { it.matches(target) }) dial(target, join = true)
                    }
                    publish()
                }
            }
        }
    }

    /**
     * Présente au nouvel arrivant les personnes arrivées avant lui. Seulement celles-là :
     * sinon deux personnes qui décrochent en même temps s'appelleraient chacune, en double.
     */
    private fun introduce(newcomer: Leg) {
        val others = synchronized(this) {
            legs.filter { it.status == LegStatus.ACTIVE && it.order < newcomer.order }
                .joinToString("\n") { "${it.peerId}|${it.host}|${it.port}|${it.name.replace('|', ' ')}" }
        }
        if (others.isNotEmpty()) newcomer.send("PEERS", newcomer.seal(others))
    }

    @Synchronized
    private fun startAudio(): Boolean {
        if (audio != null) return true
        if (legs.isEmpty()) return false
        val device = audioFactory()
        return try {
            var sequence = 0
            device.start(
                capture = { frame ->
                    val samples = if (muted) ShortArray(frame.size) else frame
                    val data = ByteBuffer.allocate(4 + frame.size).putInt(sequence++).put(G711.encode(samples)).array()
                    for (leg in active) leg.sendMedia(AUDIO, data)
                },
                playback = ::mix,
            )
            audio = device
            true
        } catch (e: Exception) {
            runCatching { device.stop() }
            false
        }
    }

    /** Additionne les voix de tous les participants. */
    private fun mix(): ShortArray {
        val sum = IntArray(FRAME_SAMPLES)
        for (leg in active) {
            val frame = leg.jitter.pop()
            for (i in 0 until minOf(frame.size, sum.size)) sum[i] += frame[i]
        }
        return ShortArray(FRAME_SAMPLES) { sum[it].coerceIn(-32_768, 32_767).toShort() }
    }

    @Synchronized
    private fun activate(leg: Leg) {
        if (leg !in legs) return
        val now = System.currentTimeMillis()
        leg.status = LegStatus.ACTIVE
        leg.order = ++activations
        leg.answeredAtMs = now
        if (startedAtMs == 0L) startedAtMs = now
        publish()
        thread(name = "call-media", isDaemon = true) { leg.receiveMedia() }
    }

    @Synchronized
    private fun publish() {
        active = legs.filter { it.status == LegStatus.ACTIVE }
        if (legs.isEmpty()) return
        _state.value = CallState.InCall(
            legs.map { Participant(it.key, it.peerId, it.name, it.status) },
            sessionVideo,
            startedAtMs,
        )
    }

    private fun finish(leg: Leg, reason: String, message: String? = null) {
        var finishedAudio: AudioDevice? = null
        synchronized(this) {
            val wasRinging = ringing === leg
            if (wasRinging) ringing = null else if (!legs.remove(leg)) return
            _videoFrames.update { it - leg.key }
            publish()
            if (legs.isEmpty() && ringing == null) {
                finishedAudio = audio
                audio = null
                _state.value = CallState.Ended(leg.name, reason)
            }
        }
        val duration = if (leg.answeredAtMs == 0L) 0 else System.currentTimeMillis() - leg.answeredAtMs
        onCallFinished(
            CallRecord(
                leg.peerId, leg.name, leg.host, leg.port,
                leg.outgoing, sessionVideo, leg.startedAtMs, duration, reason,
            ),
        )
        // Hors du fil appelant : l'interface Android interdit le réseau sur son fil principal.
        thread(name = "call-close") {
            leg.close(message)
            runCatching { finishedAudio?.stop() }
        }
    }

    /** Messages de signalisation sur une connexion TCP. */
    private class Wire(socket: Socket) {
        private val input = DataInputStream(socket.getInputStream().buffered())
        private val output = DataOutputStream(socket.getOutputStream())

        fun send(vararg fields: String) {
            runCatching {
                synchronized(output) {
                    // PEERS et les secrets sont en Base64 : aucun champ ne contient de retour à la ligne.
                    output.writeUTF(fields.joinToString("\n") { it.replace('\n', ' ') })
                    output.flush()
                }
            }
        }

        fun read(): List<String> = input.readUTF().split('\n')
    }

    /** Liaison avec un correspondant. */
    private inner class Leg(
        val socket: Socket,
        val name: String,
        val host: String,
        val port: Int,
        val peerId: String,
        val outgoing: Boolean,
    ) {
        val key = this@CallManager.keys.incrementAndGet()
        @Volatile var status = LegStatus.CALLING
        val startedAtMs = System.currentTimeMillis()
        @Volatile var answeredAtMs = 0L
        var order = 0
        val udp = DatagramSocket().apply { receiveBufferSize = 1 shl 20 }
        @Volatile var keys: SessionKeys? = null
        @Volatile var remote: InetSocketAddress? = null
        val jitter = JitterBuffer()
        private val assembler = VideoFragments.Assembler()
        private val packets = AtomicInteger()
        private var wire: Wire? = null
        private var ping: java.util.concurrent.ScheduledFuture<*>? = null

        fun matches(target: Target) =
            (target.id.isNotEmpty() && target.id == peerId) || (target.host == host && target.port == port)

        fun open() {
            socket.soTimeout = READ_TIMEOUT_MS
            socket.tcpNoDelay = true
            wire = Wire(socket)
        }

        fun send(vararg fields: String) {
            wire?.send(*fields)
        }

        fun read(): List<String> = wire!!.read()

        /** Chaque envoi chiffré a son propre numéro : un numéro n'est jamais réutilisé. */
        fun seal(text: String): String = encode(keys!!.seal(packets.getAndIncrement(), text.toByteArray()))

        fun sendMedia(type: Byte, data: ByteArray) {
            val session = keys ?: return
            val target = remote ?: return
            val packet = session.seal(packets.getAndIncrement(), byteArrayOf(type) + data)
            runCatching { udp.send(DatagramPacket(packet, packet.size, target)) }
        }

        fun receiveMedia() {
            val session = keys ?: return
            val buffer = ByteArray(2048)
            while (!udp.isClosed) {
                val packet = DatagramPacket(buffer, buffer.size)
                runCatching {
                    udp.receive(packet)
                    if (packet.address != socket.inetAddress) return@runCatching
                    val (_, data) = session.open(packet.data, packet.length) ?: return@runCatching
                    if (data[0] == AUDIO && data.size > 5) {
                        val sequence = ByteBuffer.wrap(data, 1, 4).int
                        jitter.push(sequence, G711.decode(data.copyOfRange(5, data.size)))
                    } else if (data[0] == VIDEO) {
                        val image = assembler.add(data, 1) ?: return@runCatching
                        _videoFrames.update { it + (key to image) }
                    }
                }
            }
        }

        fun keepAlive() {
            ping = timer.scheduleAtFixedRate({ send("PING") }, PING_MS, PING_MS, TimeUnit.MILLISECONDS)
        }

        fun close(message: String?) {
            if (message != null) send(message)
            ping?.cancel(false)
            udp.close()
            runCatching { socket.close() }
        }
    }

    private fun cleanName(name: String) = name.take(40).replace('\n', ' ')
    private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
    private fun decode(text: String) = Base64.getDecoder().decode(text)

    private companion object {
        const val PROTOCOL = "2"
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 8_000
        const val PING_MS = 2_000L
        const val AUDIO: Byte = 0
        const val VIDEO: Byte = 1
    }
}
