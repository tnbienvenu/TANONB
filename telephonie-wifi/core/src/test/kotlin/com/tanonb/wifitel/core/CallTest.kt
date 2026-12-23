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

    private fun incomingFrom(manager: CallManager) = (manager.state.value as? CallState.Incoming)?.peerName
    private fun inCall(manager: CallManager) = manager.state.value as? CallState.InCall
    private fun activeNames(manager: CallManager) =
        inCall(manager)?.participants?.filter { it.status == LegStatus.ACTIVE }?.map { it.name }?.sorted().orEmpty()

    private fun ended(manager: CallManager) = (manager.state.value as? CallState.Ended)?.reason

    @Test fun `appel complet avec voix dans les deux sens puis raccrochage`() {
        val aliceAudio = FakeAudio(8_000)
        val bobAudio = FakeAudio(-4_000)
        val (alice, _) = phone("Alice", aliceAudio)
        val (bob, bobPort) = phone("Bob", bobAudio)

        alice.call("Bob", "127.0.0.1", bobPort)
        await("sonnerie") {
            incomingFrom(bob) == "Alice" && inCall(alice)?.participants?.single()?.status == LegStatus.RINGING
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
        assertEquals("Alice", incomingFrom(bob))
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

    @Test fun `message remis meme pendant une communication`() {
        val received = java.util.concurrent.CopyOnWriteArrayList<IncomingMessage>()
        val bobPort = freePort()
        val bob = CallManager({ "Bob" }, { "secret" }, { FakeAudio(1) }, bobPort, onMessage = { received += it })
        bob.start()
        managers += bob
        val (carol, _) = phone("Carol", FakeAudio(1))
        carol.call("Bob", "127.0.0.1", bobPort)
        await("sonnerie") { bob.state.value is CallState.Incoming }

        val alice = CallManager({ "Alice" }, { "secret" }, { FakeAudio(1) }, freePort(), selfId = "id-alice")
        var result: String? = "en attente"
        alice.sendMessage("127.0.0.1", "Réunion à 10 h\nSalle B", bobPort) { result = it }
        await("remise") { result == null }
        assertEquals(IncomingMessage("id-alice", "Alice", "127.0.0.1", "Réunion à 10 h\nSalle B"), received.single())
        assertEquals("Carol", incomingFrom(bob))
    }

    @Test fun `message refuse sans le bon code`() {
        val received = java.util.concurrent.CopyOnWriteArrayList<IncomingMessage>()
        val bobPort = freePort()
        val bob = CallManager({ "Bob" }, { "secret" }, { FakeAudio(1) }, bobPort, onMessage = { received += it })
        bob.start()
        managers += bob
        val (intrus, _) = phone("Intrus", FakeAudio(1), code = "autre")
        var result: String? = null
        intrus.sendMessage("127.0.0.1", "bonjour", bobPort) { result = it }
        await("rejet") { result == "Code entreprise différent" }
        assertTrue(received.isEmpty())
    }

    @Test fun `journal des deux cotes`() {
        val records = java.util.concurrent.ConcurrentHashMap<String, CallRecord>()
        fun tracked(who: String, port: Int) = CallManager(
            { who }, { "" }, { FakeAudio(1) }, port, selfId = "id-$who",
            onCallFinished = { records[who] = it },
        ).also { it.start(); managers += it }
        val bobPort = freePort()
        val alice = tracked("Alice", freePort())
        val bob = tracked("Bob", bobPort)
        alice.call("Bob", "127.0.0.1", bobPort, peerId = "id-Bob")
        await("sonnerie") { bob.state.value is CallState.Incoming }
        alice.hangUp()
        await("journal") { records.size == 2 }
        assertEquals("Appel manqué", records["Bob"]!!.reason)
        assertEquals("id-Alice", records["Bob"]!!.peerId)
        assertEquals("id-Bob", records["Alice"]!!.peerId)
        assertTrue(records["Alice"]!!.outgoing)
        assertEquals(0, records["Alice"]!!.durationMs)
    }

    @Test fun `le service est annonce`() {
        val a = Discovery("a", { "A" }, port = 46_003, periodMs = 50, targets = { emptyList() })
        val b = Discovery(
            "b", { "B" }, port = 46_004, periodMs = 50, selfService = { "Comptabilité" },
            targets = { listOf(InetSocketAddress("127.0.0.1", 46_003)) },
        )
        try {
            a.start()
            b.start()
            await("découverte") { a.peers.value.isNotEmpty() }
            assertEquals("Comptabilité", a.peers.value.single().service)
        } finally {
            a.stop()
            b.stop()
        }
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

    @Test fun `conference a trois avec voix melangees, puis un participant part`() {
        val audios = listOf(FakeAudio(8_000), FakeAudio(4_000), FakeAudio(2_000))
        val (alice, _) = phone("Alice", audios[0])
        val (bob, bobPort) = phone("Bob", audios[1])
        val (carol, carolPort) = phone("Carol", audios[2])

        alice.call(listOf(Target("Bob", "127.0.0.1", bobPort), Target("Carol", "127.0.0.1", carolPort)))
        await("deux sonneries") { incomingFrom(bob) == "Alice" && incomingFrom(carol) == "Alice" }
        assertTrue((bob.state.value as CallState.Incoming).conference)
        bob.accept()
        await("Bob décroche") { activeNames(alice) == listOf("Bob") }
        carol.accept()
        await("tous reliés") {
            activeNames(alice) == listOf("Bob", "Carol") &&
                activeNames(bob) == listOf("Alice", "Carol") &&
                activeNames(carol) == listOf("Alice", "Bob")
        }
        // Chacun entend la somme des deux autres.
        await("mélange") {
            abs(audios[0].heard - 6_000) < 400 && abs(audios[1].heard - 10_000) < 600 &&
                abs(audios[2].heard - 12_000) < 700
        }

        bob.hangUp()
        await("Bob parti") { activeNames(alice) == listOf("Carol") && activeNames(carol) == listOf("Alice") }
        assertEquals("Appel terminé", ended(bob))
        alice.hangUp()
        await("fin") { ended(carol) != null }
        await("micros coupés") { audios.none { it.running } }
    }

    @Test fun `decrochages simultanes sans liaison en double`() {
        repeat(5) {
            val (alice, _) = phone("Alice", FakeAudio(1))
            val guests = listOf("Bob", "Carol", "David").map { it to phone(it, FakeAudio(1)) }
            alice.call(guests.map { (name, p) -> Target(name, "127.0.0.1", p.second) })
            await("sonneries") { guests.all { (_, p) -> incomingFrom(p.first) == "Alice" } }
            guests.map { (_, p) -> thread { p.first.accept() } }.forEach { it.join() }
            val everyone = guests.map { it.second.first } + alice
            await("tous reliés") { everyone.all { activeNames(it).size == 3 } }
            Thread.sleep(200)
            everyone.forEach { assertEquals(3, inCall(it)!!.participants.size) }
            managers.forEach { it.stop() }
            managers.clear()
        }
    }

    @Test fun `ajout d'une personne pendant un appel`() {
        val (alice, _) = phone("Alice", FakeAudio(1))
        val (bob, bobPort) = phone("Bob", FakeAudio(1))
        val (carol, carolPort) = phone("Carol", FakeAudio(1))
        alice.call("Bob", "127.0.0.1", bobPort)
        await("sonnerie") { incomingFrom(bob) != null }
        bob.accept()
        await("à deux") { activeNames(alice) == listOf("Bob") && activeNames(bob) == listOf("Alice") }
        // C'est l'appelé qui invite.
        bob.call("Carol", "127.0.0.1", carolPort)
        await("sonnerie") { incomingFrom(carol) == "Bob" }
        carol.accept()
        await("à trois") { activeNames(alice).size == 2 && activeNames(carol).size == 2 }
    }

    @Test fun `video transmise puis coupee`() {
        val (alice, _) = phone("Alice", FakeAudio(1))
        val (bob, bobPort) = phone("Bob", FakeAudio(1))
        alice.call("Bob", "127.0.0.1", bobPort, video = true)
        await("sonnerie") { (bob.state.value as? CallState.Incoming)?.video == true }
        bob.accept()
        await("communication") { activeNames(alice).isNotEmpty() && activeNames(bob).isNotEmpty() }
        val image = ByteArray(20_000) { (it % 251).toByte() }
        await("image") {
            alice.sendVideo(image)
            Thread.sleep(30)
            bob.videoFrames.value.values.singleOrNull()?.contentEquals(image) == true
        }
        alice.videoStopped()
        await("image retirée") { bob.videoFrames.value.isEmpty() }
    }

    @Test fun `fragments video - image incomplete abandonnee`() {
        val assembler = VideoFragments.Assembler()
        val image = ByteArray(3_000) { it.toByte() }
        assertNull(assembler.add(VideoFragments.split(1, image)[0]))
        val parts = VideoFragments.split(2, image)
        assertNull(assembler.add(parts[2]))
        assertNull(assembler.add(parts[0]))
        assertTrue(assembler.add(parts[1])!!.contentEquals(image))
    }

    @Test fun `mu-law conserve le signal`() {
        for (v in -32_000..32_000 step 7) {
            val decoded = G711.decode(G711.encode(shortArrayOf(v.toShort())))[0]
            assertTrue("$v -> $decoded", abs(v - decoded) <= abs(v) / 16 + 8)
        }
    }
}
