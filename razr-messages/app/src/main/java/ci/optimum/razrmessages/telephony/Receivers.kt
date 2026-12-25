package ci.optimum.razrmessages.telephony

import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.provider.Telephony
import android.provider.Telephony.Sms
import android.telephony.SmsMessage
import android.telephony.SubscriptionManager
import ci.optimum.razrmessages.core.Folder
import ci.optimum.razrmessages.core.Phone
import ci.optimum.razrmessages.core.SendState
import ci.optimum.razrmessages.data.AppDatabase
import ci.optimum.razrmessages.data.RoomMetaStore
import ci.optimum.razrmessages.mms.Pdu
import ci.optimum.razrmessages.mms.PduCodec
import ci.optimum.razrmessages.notify.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

internal fun BroadcastReceiver.async(block: suspend () -> Unit) {
    val pending = goAsync()
    receiverScope.launch {
        try {
            block()
        } catch (e: Exception) {
            // Jamais de contenu ni de numéro dans les journaux.
            android.util.Log.w("RazrMessages", "Traitement interrompu : ${e.javaClass.simpleName}")
        } finally {
            pending.finish()
        }
    }
}

private fun subIdOf(intent: Intent): Int =
    intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, intent.getIntExtra("subscription", -1))

/** Un nouveau message ramène le fil en boîte de réception, sauf expéditeur bloqué ou indésirable. */
internal suspend fun onIncoming(context: Context, threadId: Long, address: String) {
    val meta = RoomMetaStore(AppDatabase.get(context))
    val blocked = Phone.normalize(address) in meta.blocked()
    var spam = blocked
    meta.update(threadId) {
        spam = blocked || it.folder == Folder.SPAM
        it.copy(folder = if (spam) Folder.SPAM else Folder.INBOX)
    }
    if (!spam) Notifications.show(context, threadId)
}

class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Sms.Intents.SMS_DELIVER_ACTION) return
        val parts: Array<SmsMessage> = Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (parts.isEmpty()) return
        val subId = subIdOf(intent)
        async { store(context, parts, subId) }
    }

    private suspend fun store(context: Context, parts: Array<SmsMessage>, subId: Int) {
        val address = parts[0].displayOriginatingAddress ?: "Inconnu"
        val body = parts.joinToString("") { it.displayMessageBody.orEmpty() }
        val dateSent = parts[0].timestampMillis
        // Idempotence : une retransmission du même SMS n'est pas réinsérée.
        var duplicate = false
        context.forEachRow(Sms.CONTENT_URI, arrayOf(Sms.BODY), "${Sms.ADDRESS} = ? AND ${Sms.DATE_SENT} = ?",
            arrayOf(address, dateSent.toString())) { if (it.getString(0) == body) duplicate = true }
        if (duplicate) return
        val threadId = Telephony.Threads.getOrCreateThreadId(context, address)
        context.contentResolver.insert(Sms.Inbox.CONTENT_URI, ContentValues().apply {
            put(Sms.THREAD_ID, threadId)
            put(Sms.ADDRESS, address)
            put(Sms.BODY, body)
            put(Sms.DATE, System.currentTimeMillis())
            put(Sms.DATE_SENT, dateSent)
            put(Sms.READ, 0)
            put(Sms.SEEN, 0)
            put(Sms.SUBSCRIPTION_ID, subId)
        })
        onIncoming(context, threadId, address)
    }
}

class SendStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val data = intent.data ?: return
        val part = data.getQueryParameter("part")?.toIntOrNull() ?: return
        val id = data.lastPathSegment?.toLongOrNull() ?: return
        val result = resultCode
        val uri = ContentUris.withAppendedId(Sms.CONTENT_URI, id)
        when (intent.action) {
            ACTION_SENT -> async {
                val p = AppDatabase.get(context).dao()
                    .updateProgress("sms:$id") { it.onSent(part, result == Activity.RESULT_OK) } ?: return@async
                val type = when (p.state) {
                    SendState.SENT, SendState.DELIVERED -> Sms.MESSAGE_TYPE_SENT
                    SendState.FAILED, SendState.PARTIAL -> Sms.MESSAGE_TYPE_FAILED
                    else -> return@async
                }
                context.contentResolver.update(uri, ContentValues().apply {
                    put(Sms.TYPE, type)
                    if (result != Activity.RESULT_OK) put(Sms.ERROR_CODE, result)
                }, null, null)
            }
            ACTION_DELIVERED -> {
                // Un rapport reçu n'atteste la remise que si son statut est 0.
                val pdu = intent.getByteArrayExtra("pdu") ?: return
                val report = SmsMessage.createFromPdu(pdu, intent.getStringExtra("format")) ?: return
                if (report.status != 0) return
                async {
                    val p = AppDatabase.get(context).dao().updateProgress("sms:$id") { it.onDelivered(part) } ?: return@async
                    if (p.state == SendState.DELIVERED) {
                        context.contentResolver.update(uri, ContentValues().apply { put(Sms.STATUS, Sms.STATUS_COMPLETE) }, null, null)
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_SENT = "ci.optimum.razrmessages.SMS_SENT"
        const val ACTION_DELIVERED = "ci.optimum.razrmessages.SMS_DELIVERED"
    }
}

class MmsWapPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val data = intent.getByteArrayExtra("data") ?: return
        val subId = subIdOf(intent)
        async { MmsTransport(context).onNotification(data, subId) }
    }
}

class MmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val data = intent.data ?: return
        val name = intent.getStringExtra(EXTRA_FILE) ?: return
        val result = resultCode
        val file = File(File(context.cacheDir, "mms"), File(name).name)
        val id = data.lastPathSegment?.toLongOrNull() ?: return
        when (intent.action) {
            ACTION_SENT -> {
                val response = intent.getByteArrayExtra(android.telephony.SmsManager.EXTRA_MMS_DATA)
                val status = response?.let { runCatching { PduCodec.decode(it).responseStatus }.getOrNull() }
                val ok = result == Activity.RESULT_OK && (status == null || status == 0 || status == Pdu.RESPONSE_OK)
                async {
                    context.contentResolver.update(Uri.parse("content://mms/$id"),
                        ContentValues().apply { put("msg_box", if (ok) 2 else 5) }, null, null)
                    file.delete()
                }
            }
            ACTION_DOWNLOADED -> async {
                val dao = AppDatabase.get(context).dao()
                try {
                    if (result != Activity.RESULT_OK) {
                        dao.pendingError(id, "MMS non téléchargé (code $result). Vérifiez les données mobiles puis réessayez.")
                    } else {
                        MmsTransport(context).store(id, file.readBytes())?.let { (thread, address) ->
                            onIncoming(context, thread, address)
                        }
                    }
                } catch (e: Exception) {
                    dao.pendingError(id, "MMS illisible. Réessayez le téléchargement.")
                } finally {
                    file.delete()
                }
            }
        }
    }

    companion object {
        const val ACTION_SENT = "ci.optimum.razrmessages.MMS_SENT"
        const val ACTION_DOWNLOADED = "ci.optimum.razrmessages.MMS_DOWNLOADED"
        const val EXTRA_FILE = "file"
    }
}

/** « Répondre par SMS » depuis l'écran d'appel. Protégé par SEND_RESPOND_VIA_MESSAGE. */
class RespondService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val address = intent?.data?.schemeSpecificPart?.substringBefore('?')
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)
        val sub = SubscriptionManager.getDefaultSmsSubscriptionId()
        if (intent?.action != "android.intent.action.RESPOND_VIA_MESSAGE" || address.isNullOrBlank() || text.isNullOrBlank()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        receiverScope.launch {
            val error = Sender(applicationContext).send(0, listOf(address), text, emptyList(), sub)
            if (error != null) Notifications.sendFailure(applicationContext, error)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }
}
