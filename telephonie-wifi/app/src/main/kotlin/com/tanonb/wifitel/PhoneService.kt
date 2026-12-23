package com.tanonb.wifitel

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.tanonb.wifitel.Notifications.Companion.CHANNEL_CALLS
import com.tanonb.wifitel.Notifications.Companion.CHANNEL_STATUS
import com.tanonb.wifitel.core.CallState
import com.tanonb.wifitel.core.LegStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Garde le téléphone joignable en arrière-plan, et gère sonnerie et notifications. */
class PhoneService : LifecycleService() {
    private val phone by lazy { Phone.get(this) }
    private var ringtone: Ringtone? = null
    private var tone: ToneGenerator? = null
    private var proximity: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        goForeground(idleNotification(), microphone = false)
        phone.connect()
        lifecycleScope.launch { phone.calls.state.collectLatest(::render) }
        lifecycleScope.launch {
            combine(phone.calls.state, phone.speaker, phone.cameraOn, ::Triple)
                .collect { (state, speaker, camera) -> applyRoute(state, speaker, camera) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_HANG_UP -> phone.calls.hangUp()
            ACTION_DISCONNECT -> {
                phone.disconnect()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        silence()
        endAudioMode()
        phone.disconnect()
        super.onDestroy()
    }

    private suspend fun render(state: CallState) {
        silence()
        when (state) {
            CallState.Idle -> {
                endAudioMode()
                goForeground(idleNotification(), microphone = false)
            }
            is CallState.Incoming -> {
                goForeground(idleNotification(), microphone = false)
                notify(INCOMING_ID, incomingNotification(incomingTitle(state)))
                ring()
            }
            is CallState.InCall -> {
                startAudioMode()
                val names = state.participants.joinToString { it.name }
                val title = if (state.startedAtMs == 0L) "Appel : $names" else "En communication : $names"
                goForeground(callNotification(title), microphone = true)
                if (state.startedAtMs == 0L && state.participants.any { it.status == LegStatus.RINGING }) {
                    tone = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 60) }.getOrNull()
                    tone?.startTone(ToneGenerator.TONE_SUP_RINGTONE)
                }
            }
            is CallState.Ended -> {
                endAudioMode()
                goForeground(idleNotification(), microphone = false)
                delay(4_000)
                phone.calls.dismiss()
            }
        }
    }

    private fun incomingTitle(state: CallState.Incoming): String {
        val kind = when {
            state.conference && state.video -> "Conférence vidéo"
            state.conference -> "Conférence audio"
            state.video -> "Appel vidéo"
            else -> "Appel audio"
        }
        return "$kind : ${state.peerName}"
    }

    /** Haut-parleur, et extinction de l'écran contre l'oreille pendant un appel audio. */
    private fun applyRoute(state: CallState, speaker: Boolean, camera: Boolean) {
        if (state !is CallState.InCall) return
        phone.setSpeaker(speaker)
        val useProximity = !speaker && !camera && !state.video && state.participants.size == 1
        if (useProximity && proximity == null) {
            val power = getSystemService(PowerManager::class.java)
            if (power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
                proximity = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "wifitel:call")
                    .apply { acquire(MAX_CALL_MS) }
            }
        } else if (!useProximity) {
            releaseProximity()
        }
    }

    private fun releaseProximity() {
        proximity?.takeIf { it.isHeld }?.release()
        proximity = null
    }

    private fun startAudioMode() {
        getSystemService(AudioManager::class.java).mode = AudioManager.MODE_IN_COMMUNICATION
    }

    private fun endAudioMode() {
        phone.setSpeaker(false)
        getSystemService(AudioManager::class.java).mode = AudioManager.MODE_NORMAL
        releaseProximity()
    }

    private fun ring() {
        val audio = getSystemService(AudioManager::class.java)
        if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            ringtone = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
                ?.apply {
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
                    if (Build.VERSION.SDK_INT >= 28) isLooping = true
                    play()
                }
        }
        if (audio.ringerMode != AudioManager.RINGER_MODE_SILENT) {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
                .vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 800), 0))
        }
    }

    private fun silence() {
        ringtone?.stop()
        ringtone = null
        tone?.release()
        tone = null
        getSystemService(Vibrator::class.java).cancel()
        getSystemService(NotificationManager::class.java).cancel(INCOMING_ID)
    }

    private fun goForeground(notification: Notification, microphone: Boolean) {
        var type = 0
        if (Build.VERSION.SDK_INT >= 29) type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (microphone && granted && Build.VERSION.SDK_INT >= 30) {
            val withMicrophone = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            // Android refuse le type micro si l'application n'est plus visible.
            if (runCatching { ServiceCompat.startForeground(this, SERVICE_ID, notification, withMicrophone) }.isSuccess) return
        }
        ServiceCompat.startForeground(this, SERVICE_ID, notification, type)
    }

    private fun builder(channel: String, title: String) = NotificationCompat.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_phone)
        .setContentTitle(title)
        .setContentIntent(openApp(0, null))

    private fun idleNotification() = builder(CHANNEL_STATUS, "Disponible pour les appels")
        .setOngoing(true)
        .addAction(0, "Se déconnecter", service(1, ACTION_DISCONNECT))
        .build()

    private fun callNotification(title: String) = builder(CHANNEL_STATUS, title)
        .setOngoing(true)
        .addAction(0, "Raccrocher", service(2, ACTION_HANG_UP))
        .build()

    private fun incomingNotification(title: String) = builder(CHANNEL_CALLS, title)
        .setOngoing(true)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setFullScreenIntent(openApp(3, null), true)
        .addAction(0, "Refuser", service(4, ACTION_HANG_UP))
        // Décrocher passe par l'écran : Android n'autorise le micro qu'à une application visible.
        .addAction(0, "Décrocher", openApp(5, ACTION_ANSWER))
        .build()

    private fun notify(id: Int, notification: Notification) =
        getSystemService(NotificationManager::class.java).notify(id, notification)

    private fun openApp(request: Int, action: String?): PendingIntent = PendingIntent.getActivity(
        this, request,
        Intent(this, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun service(request: Int, action: String): PendingIntent = PendingIntent.getService(
        this, request,
        Intent(this, PhoneService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val ACTION_ANSWER = "com.tanonb.wifitel.ANSWER"
        private const val ACTION_HANG_UP = "com.tanonb.wifitel.HANG_UP"
        private const val ACTION_DISCONNECT = "com.tanonb.wifitel.DISCONNECT"
        private const val SERVICE_ID = 1
        private const val INCOMING_ID = 2
        private const val MAX_CALL_MS = 4 * 60 * 60 * 1000L

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, PhoneService::class.java))
    }
}
