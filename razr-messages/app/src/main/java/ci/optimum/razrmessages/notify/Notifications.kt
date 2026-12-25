package ci.optimum.razrmessages.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import ci.optimum.razrmessages.MainActivity
import ci.optimum.razrmessages.R
import ci.optimum.razrmessages.core.Box
import ci.optimum.razrmessages.data.LockPreview
import ci.optimum.razrmessages.data.Settings
import ci.optimum.razrmessages.telephony.Role
import ci.optimum.razrmessages.telephony.Sender
import ci.optimum.razrmessages.telephony.Sims
import ci.optimum.razrmessages.telephony.TelephonyStore
import ci.optimum.razrmessages.telephony.async

private const val CHANNEL = "conversations"
private const val KEY_REPLY = "reply"
private const val ACTION_REPLY = "ci.optimum.razrmessages.REPLY"
private const val ACTION_READ = "ci.optimum.razrmessages.MARK_READ"

object Notifications {
    private fun allowed(context: Context) =
        Build.VERSION.SDK_INT < 33 || Role.granted(context, Manifest.permission.POST_NOTIFICATIONS)

    private fun channel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Conversations", NotificationManager.IMPORTANCE_HIGH),
        )
    }

    fun cancel(context: Context, threadId: Long) = NotificationManagerCompat.from(context).cancel(threadId.toInt())
    fun cancelAll(context: Context) = NotificationManagerCompat.from(context).cancelAll()

    private fun action(context: Context, action: String, threadId: Long, address: String, subId: Int, mutable: Boolean): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).setAction(action)
            .setData(Uri.parse("razr://thread/$threadId"))
            .putExtra("address", address).putExtra("sub", subId)
        val flag = if (mutable && Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE
        else if (mutable) 0 else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, 0, intent, flag or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    @Suppress("MissingPermission")
    suspend fun show(context: Context, threadId: Long) {
        if (!allowed(context)) return
        channel(context)
        val store = TelephonyStore(context)
        val unread = store.messages(threadId).filter { it.box == Box.INCOMING && !it.read && !it.pendingMms }
        val last = unread.lastOrNull() ?: return
        val name = store.contacts.name(last.address)
        val person = Person.Builder().setName(name).build()
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName("Moi").build())
        unread.takeLast(6).forEach { style.addMessage(it.body.ifBlank { "Pièce jointe" }, it.date, person) }

        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).setData(Uri.parse("razr://thread/$threadId"))
                .putExtra(MainActivity.EXTRA_THREAD, threadId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val lock = Settings(context).lockPreview
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setStyle(style)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(
                when (lock) {
                    LockPreview.HIDDEN -> NotificationCompat.VISIBILITY_SECRET
                    LockPreview.PRIVATE -> NotificationCompat.VISIBILITY_PRIVATE
                    LockPreview.FULL -> NotificationCompat.VISIBILITY_PUBLIC
                },
            )
            .setPublicVersion(
                NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("Nouveau message").build(),
            )
            .addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_notification, "Marquer lu",
                    action(context, ACTION_READ, threadId, last.address, last.subId, false),
                ).build(),
            )
        if (ci.optimum.razrmessages.core.Phone.isReplyable(last.address)) {
            val sim = Sims.active(context).firstOrNull { it.subId == last.subId }
            builder.addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_notification, "Répondre" + (sim?.let { " (SIM ${it.slot + 1})" } ?: ""),
                    action(context, ACTION_REPLY, threadId, last.address, last.subId, true),
                ).addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel("Votre réponse").build())
                    .setAuthenticationRequired(true).build(),
            )
        }
        NotificationManagerCompat.from(context).notify(threadId.toInt(), builder.build())
    }

    @Suppress("MissingPermission")
    fun sendFailure(context: Context, reason: String, id: Int = -1) {
        if (!allowed(context)) return
        channel(context)
        NotificationManagerCompat.from(context).notify(
            id,
            NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Message non envoyé").setContentText(reason)
                .setStyle(NotificationCompat.BigTextStyle().bigText(reason)).setAutoCancel(true).build(),
        )
    }
}

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val threadId = intent.data?.lastPathSegment?.toLongOrNull() ?: return
        val address = intent.getStringExtra("address") ?: return
        val subId = intent.getIntExtra("sub", -1)
        val reply = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)?.toString()
        async {
            val store = TelephonyStore(context)
            when (intent.action) {
                ACTION_READ -> store.setRead(threadId, true)
                ACTION_REPLY -> {
                    if (reply.isNullOrBlank()) return@async
                    // Même SIM que le message reçu ; si elle a disparu, on échoue sans basculer.
                    val error = Sender(context).send(threadId, listOf(address), reply, emptyList(), subId)
                    if (error != null) {
                        Notifications.sendFailure(context, error, threadId.toInt())
                        return@async
                    }
                    store.setRead(threadId, true)
                }
                else -> return@async
            }
            Notifications.cancel(context, threadId)
        }
    }
}
