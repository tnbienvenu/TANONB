package com.tanonb.wifitel.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

const val DISCOVERY_PORT = 45_455
const val CALL_PORT = 45_456

data class Peer(val id: String, val name: String, val host: String, val port: Int, val service: String = "")

/** Annonce ce téléphone en diffusion (broadcast) et liste les collègues entendus. */
class Discovery(
    private val selfId: String,
    private val selfName: () -> String,
    private val callPort: Int = CALL_PORT,
    private val port: Int = DISCOVERY_PORT,
    private val targets: () -> List<InetSocketAddress> = { broadcastAddresses(port) },
    private val periodMs: Long = 2_000,
    private val expiryMs: Long = 7_000,
    private val selfService: () -> String = { "" },
) {
    private val seen = ConcurrentHashMap<String, Pair<Peer, Long>>()
    private val _peers = MutableStateFlow<List<Peer>>(emptyList())
    val peers: StateFlow<List<Peer>> = _peers

    @Volatile private var socket: DatagramSocket? = null

    fun start() {
        if (socket != null) return
        val s = DatagramSocket(null).apply {
            reuseAddress = true
            bind(InetSocketAddress(this@Discovery.port))
            broadcast = true
        }
        socket = s
        thread(name = "discovery-receive", isDaemon = true) { receiveLoop(s) }
        thread(name = "discovery-announce", isDaemon = true) { announceLoop(s) }
    }

    fun stop() {
        socket?.close()
        socket = null
        seen.clear()
        publish()
    }

    private fun announceLoop(s: DatagramSocket) {
        while (!s.isClosed) {
            val service = selfService().take(MAX_NAME)
            val base = "$MAGIC|$selfId|$callPort|${encode(selfName().take(MAX_NAME))}"
            val data = (if (service.isEmpty()) base else "$base|${encode(service)}").toByteArray()
            for (target in runCatching(targets).getOrDefault(emptyList())) {
                runCatching { s.send(DatagramPacket(data, data.size, target)) }
            }
            val limit = System.nanoTime() / 1_000_000 - expiryMs
            seen.values.removeIf { it.second < limit }
            publish()
            Thread.sleep(periodMs)
        }
    }

    private fun receiveLoop(s: DatagramSocket) {
        val buffer = ByteArray(1024)
        while (!s.isClosed) {
            val packet = DatagramPacket(buffer, buffer.size)
            runCatching {
                s.receive(packet)
                val peer = parse(String(packet.data, 0, packet.length), packet.address)
                if (peer != null && peer.id != selfId && (seen.size < MAX_PEERS || seen.containsKey(peer.id))) {
                    seen[peer.id] = peer to System.nanoTime() / 1_000_000
                    publish()
                }
            }
        }
    }

    private fun parse(text: String, from: InetAddress): Peer? {
        val parts = text.split('|')
        if (parts.size !in 4..5 || parts[0] != MAGIC) return null
        val port = parts[2].toIntOrNull()?.takeIf { it in 1..65_535 } ?: return null
        val name = decode(parts[3]) ?: return null
        val service = parts.getOrNull(4)?.let(::decode).orEmpty()
        return Peer(parts[1], name, from.hostAddress ?: return null, port, service)
    }

    private fun encode(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())

    private fun decode(text: String) =
        runCatching { String(Base64.getDecoder().decode(text)).take(MAX_NAME) }.getOrNull()

    @Synchronized
    private fun publish() {
        _peers.value = seen.values.map { it.first }.sortedBy { it.name.lowercase() }
    }

    private companion object {
        const val MAGIC = "WFT1"
        const val MAX_NAME = 40
        const val MAX_PEERS = 500
    }
}

fun broadcastAddresses(port: Int): List<InetSocketAddress> {
    val perInterface = NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.interfaceAddresses }
        .mapNotNull { it.broadcast }
    return (perInterface + InetAddress.getByName("255.255.255.255"))
        .distinct()
        .map { InetSocketAddress(it, port) }
}
