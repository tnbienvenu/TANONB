package ci.optimum.razrmessages.telephony

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import ci.optimum.razrmessages.core.Attachment
import ci.optimum.razrmessages.core.Phone
import ci.optimum.razrmessages.data.AppDatabase
import ci.optimum.razrmessages.data.PendingMmsRow
import ci.optimum.razrmessages.mms.MmsPart
import ci.optimum.razrmessages.mms.Pdu
import ci.optimum.razrmessages.mms.PduCodec
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID

/** Envoi et téléchargement MMS par les API publiques de [SmsManager]. */
class MmsTransport(private val context: Context) {
    private val resolver = context.contentResolver

    private fun dir() = File(context.cacheDir, "mms").apply { mkdirs() }
    private fun shared(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    private fun maxSize(subId: Int): Int =
        runCatching { Sims.manager(context, subId).carrierConfigValues.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE) }
            .getOrDefault(0).takeIf { it > 10_000 } ?: (300 * 1024)

    suspend fun send(threadId: Long, to: List<String>, body: String, attachments: List<Attachment>, subId: Int): String? {
        val limit = maxSize(subId)
        var budget = limit - 4_000 - body.toByteArray().size
        val parts = mutableListOf<MmsPart>()
        if (body.isNotBlank()) parts += MmsPart("text/plain", "texte.txt", body.toByteArray(), "UTF-8")
        attachments.forEachIndexed { i, a ->
            val share = budget / (attachments.size - i)
            val part = readAttachment(a, share, i)
                ?: return "« ${a.name} » dépasse la taille MMS acceptée par l'opérateur (${limit / 1024} Ko) ou est illisible."
            budget -= part.data.size
            parts += part
        }

        val pdu = PduCodec.encodeSendReq(UUID.randomUUID().toString().take(16), to, parts)
        if (pdu.size > limit) return "Message trop volumineux pour l'opérateur (${limit / 1024} Ko au maximum)."

        val uri = persist(threadId, to, parts, subId, pdu.size)
        val file = File(dir(), "send-${uri.lastPathSegment}.pdu").apply { writeBytes(pdu) }
        val done = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, MmsStatusReceiver::class.java).setAction(MmsStatusReceiver.ACTION_SENT)
                .setData(uri).putExtra(MmsStatusReceiver.EXTRA_FILE, file.name),
            mutableFlag or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return try {
            Sims.manager(context, subId).sendMultimediaMessage(context, shared(file), null, null, done)
            null
        } catch (e: Exception) {
            resolver.update(uri, ContentValues().apply { put("msg_box", 5) }, null, null)
            "Envoi MMS refusé : ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private val mutableFlag = if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0

    /** Enregistre le MMS sortant (boîte d'envoi) avec ses parties. */
    private fun persist(threadId: Long, to: List<String>, parts: List<MmsPart>, subId: Int, size: Int): Uri {
        val uri = resolver.insert(Uri.parse("content://mms/outbox"), ContentValues().apply {
            put("thread_id", threadId)
            put("date", System.currentTimeMillis() / 1000)
            put("msg_box", 4)
            put("read", 1)
            put("seen", 1)
            put("m_type", Pdu.SEND_REQ)
            put("v", 18)
            put("ct_t", "application/vnd.wap.multipart.mixed")
            put("m_size", size)
            put("sub_id", subId)
        }) ?: error("Impossible d'enregistrer le MMS")
        val id = uri.lastPathSegment!!.toLong()
        writeParts(id, parts)
        to.forEach { writeAddress(id, it, PDU_TO) }
        return Uri.parse("content://mms/$id")
    }

    fun writeParts(messageId: Long, parts: List<MmsPart>) {
        val base = Uri.parse("content://mms/$messageId/part")
        for (p in parts) {
            val values = ContentValues().apply {
                put("mid", messageId)
                put("ct", p.contentType)
                put("cl", p.name)
                put("name", p.name)
                put("cid", "<${p.name}>")
                if (p.contentType == "text/plain") {
                    put("chset", 106)
                    put("text", String(p.data, charset(p.charset ?: "UTF-8")))
                }
            }
            val part = resolver.insert(base, values) ?: error("Impossible d'enregistrer une partie MMS")
            if (p.contentType != "text/plain" && p.contentType != "application/smil") {
                resolver.openOutputStream(part)?.use { it.write(p.data) } ?: error("Écriture de partie impossible")
            }
        }
    }

    fun writeAddress(messageId: Long, address: String, type: Int) {
        resolver.insert(Uri.parse("content://mms/$messageId/addr"), ContentValues().apply {
            put("address", address)
            put("type", type)
            put("charset", 106)
        })
    }

    private fun readBounded(input: InputStream, max: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > max) return null
            out.write(buffer, 0, n)
        }
    }

    private fun readAttachment(a: Attachment, max: Int, index: Int): MmsPart? = runCatching {
        val uri = Uri.parse(a.uri)
        require(uri.scheme == "content") // jamais de chemin de fichier fourni par un tiers
        val name = "p$index-" + a.name.replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(40)
        if (a.mime.startsWith("image/") && a.mime != "image/gif") {
            compressImage(uri, max)?.let { MmsPart("image/jpeg", "$name.jpg", it) }
        } else {
            resolver.openInputStream(uri)?.use { readBounded(it, max) }?.let { MmsPart(a.mime, name, it) }
        }
    }.getOrNull()

    private fun compressImage(uri: Uri, max: Int): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
        var bitmap = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val degrees = resolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        if (degrees != 0) {
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
        }
        var quality = 85
        repeat(12) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (out.size() <= max) return out.toByteArray()
            if (quality > 55) quality -= 15
            else bitmap = Bitmap.createScaledBitmap(bitmap, (bitmap.width * 0.75).toInt().coerceAtLeast(1), (bitmap.height * 0.75).toInt().coerceAtLeast(1), true)
        }
        return null
    }

    /** Lance (ou relance) le téléchargement d'un MMS annoncé. L'annonce est conservée jusqu'au succès. */
    suspend fun download(pendingId: Long): String? {
        if (!Role.canAccess(context)) return "Rôle SMS inactif."
        val dao = AppDatabase.get(context).dao()
        val row = dao.pending(pendingId) ?: return null
        val file = File(dir(), "download-$pendingId.pdu").apply { delete(); createNewFile() }
        val done = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, MmsStatusReceiver::class.java).setAction(MmsStatusReceiver.ACTION_DOWNLOADED)
                .setData(Uri.parse("razr://pending/$pendingId")).putExtra(MmsStatusReceiver.EXTRA_FILE, file.name),
            mutableFlag or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return try {
            dao.pendingError(pendingId, null)
            val manager =
                if (row.subId >= 0) Sims.manager(context, row.subId)
                else Sims.manager(context, SmsManager.getDefaultSmsSubscriptionId())
            manager.downloadMultimediaMessage(context, row.location, shared(file), null, done)
            null
        } catch (e: Exception) {
            val message = "MMS non téléchargé : ${e.message ?: e.javaClass.simpleName}"
            dao.pendingError(pendingId, message)
            message
        }
    }

    /** Annonce WAP push : mémorisée avant tout téléchargement. */
    suspend fun onNotification(data: ByteArray, subId: Int) {
        val pdu = runCatching { PduCodec.decode(data) }.getOrNull() ?: return
        val scheme = Uri.parse(pdu.contentLocation).scheme?.lowercase()
        if (pdu.type != Pdu.NOTIFICATION_IND || scheme !in listOf("http", "https")) return
        val dao = AppDatabase.get(context).dao()
        if (dao.countPending(pdu.contentLocation) > 0) return
        val from = Phone.dialable(pdu.from).ifBlank { "Inconnu" }
        val thread = Telephony.Threads.getOrCreateThreadId(context, from)
        val id = dao.insert(PendingMmsRow(location = pdu.contentLocation, transactionId = pdu.transactionId,
            address = from, threadId = thread, date = System.currentTimeMillis(), subId = subId))
        download(id)
    }

    /** Enregistre un MMS téléchargé puis accuse réception. @return fil et expéditeur. */
    suspend fun store(pendingId: Long, data: ByteArray): Pair<Long, String>? {
        val dao = AppDatabase.get(context).dao()
        val row = dao.pending(pendingId) ?: return null
        val pdu = PduCodec.decode(data)
        require(pdu.type == Pdu.RETRIEVE_CONF && pdu.parts.isNotEmpty()) { "Réponse opérateur sans contenu" }
        val uri = resolver.insert(Uri.parse("content://mms/inbox"), ContentValues().apply {
            put("thread_id", row.threadId)
            put("date", System.currentTimeMillis() / 1000)
            put("date_sent", pdu.date)
            put("msg_box", 1)
            put("read", 0)
            put("seen", 0)
            put("m_type", Pdu.RETRIEVE_CONF)
            put("v", 18)
            put("ct_t", "application/vnd.wap.multipart.related")
            put("m_id", pdu.messageId)
            put("tr_id", row.transactionId)
            put("m_size", data.size)
            put("sub_id", row.subId)
            if (pdu.subject.isNotBlank()) {
                put("sub", String(pdu.subject.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1))
                put("sub_cs", 106)
            }
        }) ?: error("Impossible d'enregistrer le MMS")
        val id = uri.lastPathSegment!!.toLong()
        writeParts(id, pdu.parts)
        writeAddress(id, row.address, PDU_FROM)
        dao.deletePending(pendingId)
        acknowledge(row)
        return row.threadId to row.address
    }

    private fun acknowledge(row: PendingMmsRow) = runCatching {
        val file = File(dir(), "ack-${row.id}.pdu").apply { writeBytes(PduCodec.encodeNotifyResp(row.transactionId)) }
        val manager = Sims.manager(context, if (row.subId >= 0) row.subId else SmsManager.getDefaultSmsSubscriptionId())
        manager.sendMultimediaMessage(context, shared(file), null, null, null)
    }

    fun displayName(uri: Uri): String =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "pièce jointe"
}
