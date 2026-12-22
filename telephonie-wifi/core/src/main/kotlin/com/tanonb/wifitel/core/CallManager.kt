package com.tanonb.wifitel.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

sealed interface CallState {
    data object Idle : CallState
    data class Calling(val peerName: String, val ringing: Boolean) : CallState
    data class Incoming(val peerName: String) : CallState
    data class Connecting(val peerName: String) : CallState
    data class Active(val peerName: String, val startedAtMs: Long) : CallState
    data class Ended(val peerName: String, val reason: String) : CallState
}

/**
 * Gère un appel à la fois : signalisation sur TCP, voix chiffrée sur UDP,
 * directement de téléphone à téléphone.
 */
class CallManager(
    private val selfName: () -> String,
    private val companyCode: () -> String,
    private val audioFactory: () -> AudioDevice,
    private val port: Int = CALL_PORT,
    private val ringTimeoutMs: Long = 45_000,
) {
    private val _state = MutableStateFlow<CallState>(CallState.Idle)
    val state: StateFlow<CallState> = _state

    @Volatile var muted = false

    private var server: ServerSocket? = null
    private var current: Call? = null
    private val handshakes = Semaphore(8)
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

    @Synchronized
    fun call(peerName: String, host: String, peerPort: Int = CALL_PORT) {
        if (current != null) return
        val call = Call(Socket(), peerName)
        current = call
        muted = false
        _state.value = CallState.Calling(peerName, ringing = false)
        thread(name = "call-outgoing", isDaemon = true) { outgoing(call, host, peerPort) }
    }

    @Synchronized
    fun accept() {
        val call = current ?: return
        if (_state.value !is CallState.Incoming) return
        _state.value = CallState.Connecting(call.peerName)
        thread(name = "call-accept", isDaemon = true) {
            if (call.startMedia()) {
                call.send("ACCEPT", call.udp.localPort.toString())
                activate(call)
            } else {
                finish(call, "Micro indisponible", "BYE")
            }
        }
    }

    fun hangUp() {
        val call = synchronized(this) { current } ?: return
        val reason = if (_state.value is CallState.Incoming) "Appel refusé" else "Appel terminé"
        val message = if (_state.value is CallState.Incoming) "REJECT" else "BYE"
        finish(call, reason, message)
    }

    /** Efface le message de fin d'appel. */
    @Synchronized
    fun dismiss() {
        if (_state.value is CallState.Ended) _state.value = CallState.Idle
    }

    private fun outgoing(call: Call, host: String, peerPort: Int) {
        try {
            call.socket.connect(InetSocketAddress(host, peerPort), CONNECT_TIMEOUT_MS)
            call.open()
            val exchange = KeyExchange()
            call.send("INVITE", PROTOCOL, selfName().take(40), encode(exchange.publicKey))
            val challenge = call.read()
            if (challenge[0] == "BUSY") return finish(call, "Correspondant occupé")
            if (challenge[0] != "CHALLENGE") return finish(call, "Appel impossible")
            val keys = exchange.derive(decode(challenge[1]), companyCode(), isCaller = true)
            if (!keys.checkPeerProof(decode(challenge[2]))) {
                return finish(call, "Code entreprise différent", "BADCODE")
            }
            call.keys = keys
            call.send("CONFIRM", encode(keys.myProof))
            timer.schedule({
                if (_state.value is CallState.Calling) finish(call, "Pas de réponse", "BYE")
            }, ringTimeoutMs, TimeUnit.MILLISECONDS)
            call.keepAlive()
            while (true) {
                val message = call.read()
                when (message[0]) {
                    "RINGING" -> synchronized(this) {
                        if (current === call) _state.value = CallState.Calling(call.peerName, ringing = true)
                    }
                    "ACCEPT" -> {
                        call.remote = InetSocketAddress(call.socket.inetAddress, message[1].toInt())
                        if (!call.startMedia()) return finish(call, "Micro indisponible", "BYE")
                        activate(call)
                    }
                    "REJECT" -> return finish(call, "Appel refusé")
                    "BADCODE" -> return finish(call, "Code entreprise différent")
                    "BYE" -> return finish(call, "Appel terminé")
                }
            }
        } catch (e: Exception) {
            val reason = if (call.keys == null) "Correspondant injoignable" else "Connexion perdue"
            finish(call, reason)
        }
    }

    private fun incoming(socket: Socket) {
        var call: Call? = null
        var permitHeld = true
        try {
            val candidate = Call(socket, "")
            candidate.open()
            val invite = candidate.read()
            if (invite[0] != "INVITE" || invite[1] != PROTOCOL) return socket.close()
            if (synchronized(this) { current != null }) {
                candidate.send("BUSY")
                return socket.close()
            }
            candidate.peerName = invite[2].take(40)
            val exchange = KeyExchange()
            val keys = exchange.derive(decode(invite[3]), companyCode(), isCaller = false)
            candidate.send("CHALLENGE", encode(exchange.publicKey), encode(keys.myProof))
            val confirm = candidate.read()
            if (confirm[0] != "CONFIRM" || !keys.checkPeerProof(decode(confirm[1]))) {
                if (confirm[0] == "CONFIRM") candidate.send("BADCODE")
                return socket.close()
            }
            candidate.keys = keys
            synchronized(this) {
                if (current != null) {
                    candidate.send("BUSY")
                    return socket.close()
                }
                current = candidate
                call = candidate
                muted = false
                _state.value = CallState.Incoming(candidate.peerName)
            }
            handshakes.release()
            permitHeld = false
            candidate.send("RINGING")
            candidate.keepAlive()
            while (true) {
                when (candidate.read()[0]) {
                    "BYE", "BADCODE" -> {
                        val missed = _state.value is CallState.Incoming
                        return finish(candidate, if (missed) "Appel manqué" else "Appel terminé")
                    }
                }
            }
        } catch (e: Exception) {
            call?.let { finish(it, "Connexion perdue") } ?: socket.close()
        } finally {
            if (permitHeld) handshakes.release()
        }
    }

    @Synchronized
    private fun activate(call: Call) {
        if (current === call) _state.value = CallState.Active(call.peerName, System.currentTimeMillis())
    }

    private fun finish(call: Call, reason: String, message: String? = null) {
        synchronized(this) {
            if (current !== call) return
            current = null
            _state.value = CallState.Ended(call.peerName, reason)
        }
        // Hors du fil appelant : l'interface Android interdit le réseau sur son fil principal.
        thread(name = "call-close") { call.close(message) }
    }

    private inner class Call(val socket: Socket, var peerName: String) {
        val udp = DatagramSocket()
        @Volatile var keys: SessionKeys? = null
        @Volatile var remote: InetSocketAddress? = null
        @Volatile private var closed = false
        private var audio: AudioDevice? = null
        private var input: DataInputStream? = null
        private var output: DataOutputStream? = null
        private var ping: java.util.concurrent.ScheduledFuture<*>? = null
        private val jitter = JitterBuffer()
        private var sequence = 0
        private var lastReceived = -1

        fun open() {
            socket.soTimeout = READ_TIMEOUT_MS
            socket.tcpNoDelay = true
            input = DataInputStream(socket.getInputStream().buffered())
            output = DataOutputStream(socket.getOutputStream())
        }

        fun send(vararg fields: String) {
            val out = output ?: return
            runCatching {
                synchronized(out) {
                    out.writeUTF(fields.joinToString("\n") { it.replace('\n', ' ') })
                    out.flush()
                }
            }
        }

        fun read(): List<String> = input!!.readUTF().split('\n')

        fun keepAlive() {
            ping = timer.scheduleAtFixedRate({ send("PING") }, PING_MS, PING_MS, TimeUnit.MILLISECONDS)
        }

        /** Ouvre le micro et le flux UDP. L'appelé apprend l'adresse de l'appelant au premier paquet. */
        @Synchronized
        fun startMedia(): Boolean {
            val keys = keys ?: return false
            if (closed) return false
            val device = audioFactory()
            return try {
                device.start(
                    capture = { frame ->
                        val target = remote ?: return@start
                        val samples = if (muted) ShortArray(frame.size) else frame
                        val packet = keys.seal(sequence++, G711.encode(samples))
                        runCatching { udp.send(DatagramPacket(packet, packet.size, target)) }
                    },
                    playback = { jitter.pop() },
                )
                audio = device
                thread(name = "call-media", isDaemon = true) { receiveMedia(keys) }
                true
            } catch (e: Exception) {
                runCatching { device.stop() }
                false
            }
        }

        private fun receiveMedia(keys: SessionKeys) {
            val buffer = ByteArray(2048)
            while (!udp.isClosed) {
                val packet = DatagramPacket(buffer, buffer.size)
                runCatching {
                    udp.receive(packet)
                    if (packet.address != socket.inetAddress) return@runCatching
                    val (seq, payload) = keys.open(packet.data, packet.length) ?: return@runCatching
                    if (seq > lastReceived) {
                        lastReceived = seq
                        remote = InetSocketAddress(packet.address, packet.port)
                    }
                    jitter.push(seq, G711.decode(payload))
                }
            }
        }

        @Synchronized
        fun close(message: String?) {
            if (message != null) send(message)
            closed = true
            ping?.cancel(false)
            runCatching { audio?.stop() }
            audio = null
            udp.close()
            runCatching { socket.close() }
        }
    }

    private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
    private fun decode(text: String) = Base64.getDecoder().decode(text)

    private companion object {
        const val PROTOCOL = "1"
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 8_000
        const val PING_MS = 2_000L
    }
}
