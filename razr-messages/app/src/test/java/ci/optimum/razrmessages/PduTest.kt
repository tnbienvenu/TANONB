package ci.optimum.razrmessages

import ci.optimum.razrmessages.mms.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class PduTest {
    private val image = ByteArray(20_000) { (it % 251).toByte() }

    @Test fun allerRetourEnvoi() {
        val bytes = PduCodec.encodeSendReq(
            "T1", listOf("0700000001"),
            listOf(MmsPart("text/plain", "texte.txt", "Été 🌞".toByteArray()), MmsPart("image/jpeg", "photo.jpg", image)),
        )
        val pdu = PduCodec.decode(bytes)
        assertEquals(Pdu.SEND_REQ, pdu.type)
        assertEquals("T1", pdu.transactionId)
        assertEquals(listOf("0700000001"), pdu.to)
        assertEquals("text/plain", pdu.parts[0].contentType)
        assertEquals("UTF-8", pdu.parts[0].charset)
        assertEquals("Été 🌞", String(pdu.parts[0].data, Charsets.UTF_8))
        assertEquals("photo.jpg", pdu.parts[1].name)
        assertArrayEquals(image, pdu.parts[1].data)
    }

    private fun ByteArrayOutputStream.bytes(vararg v: Int) = v.forEach { write(it) }
    private fun ByteArrayOutputStream.str(s: String) { write(s.toByteArray()); write(0) }

    @Test fun notification() {
        val o = ByteArrayOutputStream()
        o.bytes(0x8C, 0x82, 0x98); o.str("abc")
        o.bytes(0x8D, 0x92)
        val from = "+2250700000001/TYPE=PLMN"
        o.bytes(0x89, from.length + 2, 0x80); o.str(from)
        o.bytes(0x8A, 0x80)                                  // classe
        o.bytes(0x8E, 2, 0x10, 0x00)                         // taille
        o.bytes(0x88, 6, 0x81, 4, 0, 0, 0x01, 0x00)          // expiration
        o.bytes(0x83); o.str("http://mmsc.invalid/m/1")
        val pdu = PduCodec.decode(o.toByteArray())
        assertEquals(Pdu.NOTIFICATION_IND, pdu.type)
        assertEquals("+2250700000001", pdu.from)
        assertEquals(4096L, pdu.size)
        assertEquals("http://mmsc.invalid/m/1", pdu.contentLocation)
    }

    @Test fun confirmationEnvoi() {
        val o = ByteArrayOutputStream()
        o.bytes(0x8C, 0x81, 0x98); o.str("T1")
        o.bytes(0x8D, 0x92, 0x92, 0x80)
        assertEquals(Pdu.RESPONSE_OK, PduCodec.decode(o.toByteArray()).responseStatus)
    }

    @Test fun accuseDeReception() {
        assertEquals(Pdu.NOTIFYRESP_IND, PduCodec.decode(PduCodec.encodeNotifyResp("x")).type)
    }

    @Test fun entreesCorrompuesRejetees() {
        val good = PduCodec.encodeSendReq("T", listOf("1"), listOf(MmsPart("image/png", "a.png", image)))
        for (cut in listOf(1, 5, 30, good.size - 1)) {
            try { PduCodec.decode(good.copyOf(cut)) } catch (_: PduException) { }
        }
        val random = java.util.Random(1)
        repeat(3000) {
            val junk = ByteArray(random.nextInt(80)).also(random::nextBytes)
            try { PduCodec.decode(junk) } catch (_: PduException) { }
        }
    }
}
