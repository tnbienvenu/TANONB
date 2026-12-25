package ci.optimum.razrmessages.telephony

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony
import android.provider.Telephony.Sms
import ci.optimum.razrmessages.core.Attachment
import ci.optimum.razrmessages.core.Phone
import ci.optimum.razrmessages.data.AppDatabase
import ci.optimum.razrmessages.data.ProgressRow
import ci.optimum.razrmessages.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Point d'envoi unique (écran, réponse depuis la notification, réponse rapide). Jamais de renvoi automatique. */
class Sender(private val context: Context) {

    suspend fun send(threadId: Long, recipients: List<String>, body: String, attachments: List<Attachment>, subId: Int): String? =
        withContext(Dispatchers.IO) {
            val to = recipients.map(Phone::dialable)
            when {
                !Role.canAccess(context) -> "RAZR MESSAGES n'est plus l'application SMS par défaut."
                to.isEmpty() || !recipients.all(Phone::isReplyable) -> "Destinataire invalide : impossible de répondre à cet expéditeur."
                body.isBlank() && attachments.isEmpty() -> "Le message est vide."
                Sims.active(context).none { it.subId == subId } -> "La SIM choisie n'est pas disponible."
                else -> runCatching {
                    val thread = if (threadId > 0) threadId else Telephony.Threads.getOrCreateThreadId(context, to.toSet())
                    if (attachments.isEmpty() && to.size == 1) sendSms(thread, to.first(), body, subId)
                    else MmsTransport(context).send(thread, to, body, attachments, subId)
                }.getOrElse { "Envoi impossible : ${it.message ?: it.javaClass.simpleName}" }
            }
        }

    private suspend fun sendSms(threadId: Long, address: String, body: String, subId: Int): String? {
        val manager = Sims.manager(context, subId)
        val parts = manager.divideMessage(body)
        val now = System.currentTimeMillis()
        val uri = context.contentResolver.insert(Sms.CONTENT_URI, ContentValues().apply {
            put(Sms.THREAD_ID, threadId)
            put(Sms.ADDRESS, address)
            put(Sms.BODY, body)
            put(Sms.DATE, now)
            put(Sms.READ, 1)
            put(Sms.SEEN, 1)
            put(Sms.TYPE, Sms.MESSAGE_TYPE_OUTBOX)
            put(Sms.SUBSCRIPTION_ID, subId)
        }) ?: return "Impossible d'enregistrer le message."
        val key = "sms:${uri.lastPathSegment}"
        AppDatabase.get(context).dao().upsert(ProgressRow(key, parts.size, 0, 0, 0))

        val sent = ArrayList<PendingIntent>()
        val delivered = ArrayList<PendingIntent?>()
        val reports = Settings(context).deliveryReports
        parts.indices.forEach { i ->
            sent += status(SendStatusReceiver.ACTION_SENT, uri, i, PendingIntent.FLAG_IMMUTABLE)
            // Mutable : le système ajoute le PDU du rapport. L'intent reste explicite.
            delivered += if (reports) status(SendStatusReceiver.ACTION_DELIVERED, uri, i, mutableFlag) else null
        }
        return try {
            manager.sendMultipartTextMessage(address, null, parts, sent, delivered)
            null
        } catch (e: Exception) {
            context.contentResolver.update(uri, ContentValues().apply { put(Sms.TYPE, Sms.MESSAGE_TYPE_FAILED) }, null, null)
            AppDatabase.get(context).dao().upsert(ProgressRow(key, parts.size, 0, (1L shl parts.size.coerceAtMost(62)) - 1, 0))
            "Envoi refusé par le téléphone : ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private val mutableFlag = if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0

    private fun status(action: String, message: Uri, part: Int, flag: Int): PendingIntent {
        // L'URI de données rend chaque PendingIntent unique (message + segment).
        val intent = Intent(context, SendStatusReceiver::class.java)
            .setAction(action)
            .setData(message.buildUpon().appendQueryParameter("part", part.toString()).build())
        return PendingIntent.getBroadcast(context, 0, intent, flag or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
