package ci.optimum.razrmessages.mms

import java.io.ByteArrayOutputStream

/**
 * Codec minimal des PDU MMS (OMA-TS-MMS-ENC / WAP-230-WSP), limité à ce que l'application utilise :
 * encodage de m-send.req et m-notifyresp.ind ; décodage de m-notification.ind,
 * m-send.conf et m-retrieve.conf. Android ne publie pas d'API pour ces formats.
 * Toute entrée vient du réseau : chaque lecture est bornée et lève [PduException].
 */
class PduException(message: String) : Exception(message)

class MmsPart(val contentType: String, val name: String, val data: ByteArray, val charset: String? = null)

data class Pdu(
    val type: Int,
    val transactionId: String = "",
    val messageId: String = "",
    val from: String = "",
    val to: List<String> = emptyList(),
    val subject: String = "",
    val date: Long = 0,
    val contentLocation: String = "",
    val size: Long = 0,
    val responseStatus: Int = 0,
    val parts: List<MmsPart> = emptyList(),
) {
    companion object {
        const val SEND_REQ = 0x80
        const val SEND_CONF = 0x81
        const val NOTIFICATION_IND = 0x82
        const val NOTIFYRESP_IND = 0x83
        const val RETRIEVE_CONF = 0x84
        const val RESPONSE_OK = 0x80
    }
}

object PduCodec {
    private const val BCC = 0x81
    private const val CC = 0x82
    private const val CONTENT_LOCATION = 0x83
    private const val CONTENT_TYPE = 0x84
    private const val DATE = 0x85
    private const val FROM = 0x89
    private const val MESSAGE_ID = 0x8B
    private const val MESSAGE_TYPE = 0x8C
    private const val VERSION = 0x8D
    private const val MESSAGE_SIZE = 0x8E
    private const val RESPONSE_STATUS = 0x92
    private const val STATUS = 0x95
    private const val SUBJECT = 0x96
    private const val TO = 0x97
    private const val TRANSACTION_ID = 0x98

    private val wellKnownTypes = mapOf(
        0x00 to "*/*", 0x01 to "text/*", 0x02 to "text/html", 0x03 to "text/plain",
        0x06 to "text/x-vcalendar", 0x07 to "text/x-vcard", 0x0C to "multipart/mixed",
        0x1C to "image/*", 0x1D to "image/gif", 0x1E to "image/jpeg", 0x1F to "image/tiff",
        0x20 to "image/png", 0x21 to "image/vnd.wap.wbmp",
        0x23 to "application/vnd.wap.multipart.mixed", 0x26 to "application/vnd.wap.multipart.alternative",
        0x33 to "application/vnd.wap.multipart.related",
    )
    private val charsets = mapOf(3 to "US-ASCII", 4 to "ISO-8859-1", 106 to "UTF-8", 1000 to "UTF-16", 1015 to "UTF-16")

    // ---- Encodage ----

    fun encodeSendReq(transactionId: String, recipients: List<String>, parts: List<MmsPart>): ByteArray {
        require(recipients.isNotEmpty() && parts.isNotEmpty())
        val out = ByteArrayOutputStream()
        out.header(MESSAGE_TYPE, Pdu.SEND_REQ)
        out.write(TRANSACTION_ID); out.text(transactionId)
        out.header(VERSION, 0x92) // 1.2
        out.write(FROM); out.write(1); out.write(0x81) // adresse insérée par le réseau
        for (r in recipients) { out.write(TO); out.text("$r/TYPE=PLMN") }
        out.write(CONTENT_TYPE); out.write(0xA3) // multipart/mixed
        out.uintvar(parts.size.toLong())
        for (p in parts) {
            val type = ByteArrayOutputStream()
            val inner = ByteArrayOutputStream()
            if (p.contentType == "text/plain") {
                inner.write(0x83); inner.write(0x81); inner.write(0xEA) // text/plain; charset=utf-8
                type.write(inner.size()); type.write(inner.toByteArray())
            } else {
                type.text(p.contentType)
            }
            val headers = ByteArrayOutputStream()
            headers.write(type.toByteArray())
            headers.write(0x8E); headers.text(p.name)       // Content-Location
            headers.write(0xC0); headers.quoted("<${p.name}>") // Content-ID
            out.uintvar(headers.size().toLong())
            out.uintvar(p.data.size.toLong())
            out.write(headers.toByteArray())
            out.write(p.data)
        }
        return out.toByteArray()
    }

    /** Accusé « message récupéré », pour que l'opérateur cesse de renotifier. */
    fun encodeNotifyResp(transactionId: String): ByteArray = ByteArrayOutputStream().apply {
        header(MESSAGE_TYPE, Pdu.NOTIFYRESP_IND)
        write(TRANSACTION_ID); text(transactionId)
        header(VERSION, 0x92)
        header(STATUS, 0x81)
    }.toByteArray()

    private fun ByteArrayOutputStream.header(name: Int, value: Int) { write(name); write(value) }

    private fun ByteArrayOutputStream.text(s: String) {
        val b = s.toByteArray(Charsets.UTF_8)
        if (b.isNotEmpty() && (b[0].toInt() and 0xFF) >= 128) write(127)
        write(b); write(0)
    }

    private fun ByteArrayOutputStream.quoted(s: String) { write(34); write(s.toByteArray()); write(0) }

    private fun ByteArrayOutputStream.uintvar(v: Long) {
        var shift = 28
        while (shift > 0 && (v ushr shift) == 0L) shift -= 7
        while (shift > 0) { write(((v ushr shift).toInt() and 0x7F) or 0x80); shift -= 7 }
        write(v.toInt() and 0x7F)
    }

    // ---- Décodage ----

    private class Reader(val b: ByteArray, var pos: Int = 0, val end: Int = b.size) {
        fun hasMore() = pos < end
        fun peek(): Int { if (pos >= end) throw PduException("PDU tronqué"); return b[pos].toInt() and 0xFF }
        fun byte(): Int = peek().also { pos++ }
        fun bytes(n: Int): ByteArray {
            if (n < 0 || n > end - pos) throw PduException("Longueur invalide")
            return b.copyOfRange(pos, pos + n).also { pos += n }
        }
        fun sub(n: Int): Reader {
            if (n < 0 || n > end - pos) throw PduException("Longueur invalide")
            return Reader(b, pos, pos + n).also { pos += n }
        }
        fun uintvar(): Int {
            var v = 0L
            repeat(5) {
                val x = byte()
                v = (v shl 7) or (x and 0x7F).toLong()
                if (x and 0x80 == 0) {
                    if (v > Int.MAX_VALUE) throw PduException("Entier trop grand")
                    return v.toInt()
                }
            }
            throw PduException("uintvar invalide")
        }
        /** Value-length : 0..30 direct, 31 suivi d'un uintvar. */
        fun valueLength(): Int {
            val x = byte()
            return if (x < 31) x else if (x == 31) uintvar() else throw PduException("value-length invalide")
        }
        fun longInteger(): Long {
            val n = byte()
            if (n > 8) throw PduException("Entier long invalide")
            return bytes(n).fold(0L) { a, x -> (a shl 8) or (x.toLong() and 0xFF) }
        }
        fun integer(): Long = if (peek() >= 128) (byte() and 0x7F).toLong() else longInteger()
        fun rawText(): ByteArray {
            val start = pos
            while (byte() != 0) Unit
            return b.copyOfRange(start, pos - 1)
        }
        fun text(): String {
            var t = rawText()
            if (t.isNotEmpty() && (t[0].toInt() == 127 || t[0].toInt() == 34)) t = t.copyOfRange(1, t.size)
            return String(t, Charsets.UTF_8)
        }
        fun encodedString(): String {
            if (peek() > 31) return text()
            val r = sub(valueLength())
            val cs = charsets[r.integer().toInt()] ?: "UTF-8"
            var t = r.rawText()
            if (t.isNotEmpty() && t[0].toInt() == 127) t = t.copyOfRange(1, t.size)
            return String(t, charset(cs))
        }
        fun skipValue() {
            val x = peek()
            when {
                x < 31 -> { byte(); bytes(x) }
                x == 31 -> { byte(); bytes(uintvar()) }
                x < 128 -> rawText()
                else -> byte()
            }
        }
    }

    private class Type(val type: String, val name: String?, val charset: String?)

    private fun Reader.contentType(): Type {
        val x = peek()
        if (x >= 128) return Type(wellKnownTypes[byte() and 0x7F] ?: "application/octet-stream", null, null)
        if (x >= 32) return Type(text(), null, null)
        val r = sub(valueLength())
        val type = if (r.peek() >= 128 || r.peek() < 32) wellKnownTypes[r.integer().toInt()] ?: "application/octet-stream" else r.text()
        var name: String? = null
        var charset: String? = null
        while (r.hasMore()) {
            val p = r.peek()
            if (p >= 128) {
                when (r.byte() and 0x7F) {
                    0x01 -> charset = charsets[r.integer().toInt()]
                    0x05, 0x06, 0x17, 0x18 -> name = r.text()
                    else -> r.skipValue()
                }
            } else {
                r.text(); r.skipValue() // paramètre nommé en toutes lettres
            }
        }
        return Type(type, name, charset)
    }

    private fun address(s: String) = s.substringBefore("/TYPE=")

    fun decode(data: ByteArray): Pdu {
        val r = Reader(data)
        var pdu = Pdu(type = 0)
        val to = mutableListOf<String>()
        while (r.hasMore()) {
            val h = r.peek()
            if (h < 128) { r.text(); r.skipValue(); continue } // en-tête applicatif
            r.byte()
            when (h) {
                MESSAGE_TYPE -> pdu = pdu.copy(type = r.byte())
                TRANSACTION_ID -> pdu = pdu.copy(transactionId = r.text())
                MESSAGE_ID -> pdu = pdu.copy(messageId = r.text())
                VERSION -> r.byte()
                CONTENT_LOCATION -> pdu = pdu.copy(contentLocation = r.text())
                DATE -> pdu = pdu.copy(date = r.longInteger())
                MESSAGE_SIZE -> pdu = pdu.copy(size = r.longInteger())
                SUBJECT -> pdu = pdu.copy(subject = r.encodedString())
                RESPONSE_STATUS -> pdu = pdu.copy(responseStatus = r.byte())
                TO -> to += address(r.encodedString())
                CC, BCC -> r.encodedString()
                FROM -> {
                    val v = r.sub(r.valueLength())
                    if (v.byte() == 0x80) pdu = pdu.copy(from = address(v.encodedString()))
                }
                CONTENT_TYPE -> {
                    // Toujours le dernier en-tête : le corps multipart suit.
                    r.contentType()
                    return pdu.copy(to = to, parts = parts(r))
                }
                else -> r.skipValue()
            }
        }
        if (pdu.type == 0) throw PduException("Type de message absent")
        return pdu.copy(to = to)
    }

    private fun parts(r: Reader): List<MmsPart> {
        val count = r.uintvar()
        if (count > 100) throw PduException("Trop de parties")
        return List(count) { index ->
            val headerLength = r.uintvar()
            val dataLength = r.uintvar()
            val h = r.sub(headerLength)
            val type = h.contentType()
            var name = type.name
            while (h.hasMore()) {
                val x = h.byte()
                when {
                    x == 0x8E -> name = h.text()                         // Content-Location
                    x == 0xC0 -> h.text().trim('<', '>').let { if (name == null) name = it }
                    x >= 128 -> h.skipValue()
                    else -> { h.pos--; h.text(); h.skipValue() }
                }
            }
            MmsPart(type.type, name?.takeIf { it.isNotBlank() } ?: "partie$index", r.bytes(dataLength), type.charset)
        }
    }
}
