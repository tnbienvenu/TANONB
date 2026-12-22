package com.tanonb.wifitel.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.math.abs

/** Micro simulé : émet un niveau constant et retient ce qu'il entend. */
private class FakeAudio(private val level: Short) : AudioDevice {
    @Volatile var running = false
    @Volatile var heard = 0

    override fun start(capture: (ShortArray) -> Unit, playback: () -> ShortArray) {
        running = true
        thread(isDaemon = true) {
            while (running) {
                capture(ShortArray(FRAME_SAMPLES) { level })
                val frame = playback()
                if (abs(frame[0].toInt()) > 500) heard = frame[0].toInt()
                Thread.sleep(20)
            }
        }
    }

    override fun stop() {
        running = false
    }
}

class CallTest {
    private val managers = mutableListOf<CallManager>()

    @After fun cleanUp() = managers.forEach { it.stop() }

    private fun freePort() = ServerSocket(0).use { it.localPort }

    private fun phone(name: String, audio: FakeAudio, code: String = "secret", ring: Long = 45_000): Pair<CallManager, Int> {
        val port = freePort()
        val manager = CallManager({ name }, { code }, { audio }, port, ring)
        manager.start()
        managers += manager
        return manager to port
    }

    private fun await(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "Délai dépassé : $what" }
            Thread.sleep(10)
        }
    }

    private fun ended(manager: CallManager) = (manager.state.value as? CallState.Ended)?.reason

    @Test fun `appel complet avec voix dans les deux sens puis raccrochage`() {
        val aliceAudio = FakeAudio(8_000)
        val bobAudio = FakeAudio(-4_000)
        val (alice, _) = phone("Alice", aliceAudio)
        val (bob, bobPort) = phone("Bob", bobAudio)

        alice.call("Bob", "127.0.0.1", bobPort)
        await("sonnerie") {
            bob.state.value == CallState.Incoming("Alice") && alice.state.value == CallState.Calling("Bob", true)
        }
        bob.accept()
        await("voix") { aliceAudio.heard != 0 && bobAudio.heard != 0 }
        assertTrue(abs(aliceAudio.heard + 4_000) < 200)
        assertTrue(abs(bobAudio.heard - 8_000) < 300)

        alice.hangUp()
        await("fin") { ended(bob) != null && !aliceAudio.running && !bobAudio.running }
        assertEquals("Appel terminé", ended(alice))
        assertEquals("Appel terminé", ended(bob))
    }

    @Test fun `refus`() {
        val (alice, _) = phone("Alice", FakeAudio(1))
        val (bob, bobPort) = phone("Bob", FakeAudio(1))
        alice.call("Bob", "127.0.0.1", bobPort)
        await("sonnerie") { bob.state.value is CallState.Incoming }
        bob.hangUp()
        await("refus") { ended(alice) == "Appel refusé" }
    }

    @Test fun `un code entreprise different ne fait jamais sonner`() {
        val (alice, _) = phone("Intrus", FakeAudio(1), code = "autre")
        val (bob, bobPort) = phone("Bob", FakeAudio(1))
        alice.call("Bob", "127.0.0.1", bobPort)
        await("rejet") { ended(alice) == "Code entreprise différent" }
        assertEquals(CallState.Idle, bob.state.value)
    }

    @Test fun `un troisieme appelant obtient occupe`() {
        val (alice, _) = phone("Alice", FakeAudio(1))
        val (carol, _) = phone("Carol", FakeAudio(1))
        val (bob, bobPort) = phone("Bob", FakeAudio(1))
        alice.call("Bob", "127.0.0.1", bobPort)
        await("sonnerie") { bob.state.value is CallState.Incoming }
        carol.call("Bob", "127.0.0.1", bobPort)
        await("occupé") { ended(carol) == "Correspondant occupé" }
        assertEquals(CallState.Incoming("Alice"), bob.state.value)
    }

    @Test fun `sans reponse l'appel expire`() {
        val (alice, _) = phone("Alice", FakeAudio(1), ring = 300)
        val (bob, bobPort) = phone("Bob", FakeAudio(1))
        alice.call("Bob", "127.0.0.1", bobPort)
        await("expiration") { ended(alice) == "Pas de réponse" && ended(bob) == "Appel manqué" }
    }

    @Test fun `telephone injoignable`() {
        val (alice, _) = phone("Alice", FakeAudio(1))
        alice.call("Bob", "127.0.0.1", freePort())
        await("échec") { ended(alice) == "Correspondant injoignable" }
    }

    @Test fun `deux telephones se decouvrent`() {
        val portA = 46_001
        val portB = 46_002
        fun discovery(id: String, port: Int, other: Int) = Discovery(
            id, { "Poste $id" }, port = port, periodMs = 50, expiryMs = 500,
            targets = { listOf(InetSocketAddress("127.0.0.1", other)) },
        )
        val a = discovery("a", portA, portB)
        val b = discovery("b", portB, portA)
        try {
            a.start()
            b.start()
            await("découverte") { a.peers.value.size == 1 && b.peers.value.size == 1 }
            assertEquals("Poste b", a.peers.value.single().name)
            b.stop()
            await("expiration") { a.peers.value.isEmpty() }
        } finally {
            a.stop()
            b.stop()
        }
    }

    @Test fun `chiffrement - paquet falsifie rejete`() {
        val a = KeyExchange()
        val b = KeyExchange()
        val ka = a.derive(b.publicKey, "x", isCaller = true)
        val kb = b.derive(a.publicKey, "x", isCaller = false)
        val packet = ka.seal(1, byteArrayOf(1, 2, 3))
        assertNotNull(kb.open(packet))
        packet[packet.size - 1] = (packet.last() + 1).toByte()
        assertNull(kb.open(packet))
    }

    @Test fun `mu-law conserve le signal`() {
        for (v in -32_000..32_000 step 7) {
            val decoded = G711.decode(G711.encode(shortArrayOf(v.toShort())))[0]
            assertTrue("$v -> $decoded", abs(v - decoded) <= abs(v) / 16 + 8)
        }
    }
}
