package com.tanonb.wifitel

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.tanonb.wifitel.core.IncomingMessage

/** Messages reçus et appels manqués. */
class Notifications(private val context: Context) {

    fun missedCall(caller: String) = post("missed:$caller", "Appel manqué : $caller", null, null)

    fun message(message: IncomingMessage) =
        post("message:${message.peerId}", message.peerName, message.text, message.peerId)

    private fun post(tag: String, title: String, text: String?, conversation: String?) {
        createChannels(context)
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_CONVERSATION, conversation)
        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_phone)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, tag.hashCode(), open,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()
        context.getSystemService(NotificationManager::class.java).notify(tag, 10, notification)
    }

    companion object {
        const val CHANNEL_STATUS = "status"
        const val CHANNEL_CALLS = "calls"
        const val CHANNEL_MESSAGES = "messages"
        const val EXTRA_CONVERSATION = "conversation"

        fun createChannels(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_STATUS, "Disponibilité", NotificationManager.IMPORTANCE_LOW),
            )
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_CALLS, "Appels entrants", NotificationManager.IMPORTANCE_HIGH)
                    .apply { setSound(null, null) },
            )
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_MESSAGES, "Messages et appels manqués", NotificationManager.IMPORTANCE_HIGH),
            )
        }
    }
}
