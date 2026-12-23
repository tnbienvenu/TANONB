package com.tanonb.wifitel

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.Build
import com.tanonb.wifitel.core.CALL_PORT
import com.tanonb.wifitel.core.CallManager
import com.tanonb.wifitel.core.CallState
import com.tanonb.wifitel.core.Target
import com.tanonb.wifitel.core.Discovery
import kotlinx.coroutines.flow.MutableStateFlow
import java.net.Inet4Address
import java.util.UUID

/** Point d'accès unique au moteur de téléphonie, partagé entre l'écran et le service. */
class Phone private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("phone", Context.MODE_PRIVATE)
    private val id = prefs.getString("id", null)
        ?: UUID.randomUUID().toString().also { prefs.edit().putString("id", it).apply() }

    val name = MutableStateFlow(prefs.getString("name", "").orEmpty())
    val code = MutableStateFlow(prefs.getString("code", "").orEmpty())
    val service = MutableStateFlow(prefs.getString("service", "").orEmpty())
    val online = MutableStateFlow(false)
    val cameraOn = MutableStateFlow(false)
    val frontCamera = MutableStateFlow(true)
    val speaker = MutableStateFlow(false)

    val journal = Journal(java.io.File(context.filesDir, "journal.json"))
    private val notifications = Notifications(context)

    /** Conversation affichée à l'écran : ses messages sont lus d'office. */
    @Volatile var openConversation: String? = null

    val calls = CallManager(
        { name.value }, { code.value }, { AndroidAudio() }, selfId = id,
        onCallFinished = { record ->
            journal.addCall(record)
            if (record.reason == "Appel manqué") notifications.missedCall(record.peerName)
        },
        onMessage = { message ->
            val read = openConversation == message.peerId
            journal.addReceived(message, read)
            if (!read) notifications.message(message)
        },
    )
    val discovery = Discovery(id, { name.value }, selfService = { service.value })

    private var multicastLock: WifiManager.MulticastLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    fun saveSettings(newName: String, newService: String, newCode: String) {
        name.value = newName.trim()
        service.value = newService.trim()
        code.value = newCode.trim()
        prefs.edit().putString("name", name.value).putString("service", service.value)
            .putString("code", code.value).apply()
    }

    /** Adresse actuelle d'un collègue connecté, sinon la dernière connue. */
    fun target(peerId: String, peerName: String, host: String, port: Int = CALL_PORT): Target {
        val peer = discovery.peers.value.firstOrNull { it.id == peerId }
        return if (peer != null) Target(peer.name, peer.host, peer.port, peer.id)
        else Target(peerName, host, port, peerId)
    }

    fun startCall(targets: List<Target>, video: Boolean) {
        if (calls.state.value !is CallState.InCall) {
            cameraOn.value = video
            speaker.value = video
        }
        calls.call(targets, video)
    }

    fun answer(video: Boolean) {
        cameraOn.value = video
        speaker.value = video
        calls.accept()
    }

    fun sendMessage(to: Target, text: String) {
        val id = journal.addSending(to, text)
        calls.sendMessage(to.host, text, to.port) { error -> journal.setResult(id, error) }
    }

    /** Renvoie un message d'erreur, ou null si le téléphone est joignable. */
    fun connect(): String? {
        if (online.value) return null
        return try {
            val wifi = context.getSystemService(WifiManager::class.java)
            multicastLock = wifi.createMulticastLock("wifitel").apply { acquire() }
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wifiLock = wifi.createWifiLock(mode, "wifitel").apply { acquire() }
            calls.start()
            discovery.start()
            online.value = true
            null
        } catch (e: Exception) {
            disconnect()
            "Impossible d'ouvrir le réseau : ${e.message}"
        }
    }

    fun disconnect() {
        discovery.stop()
        calls.stop()
        multicastLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
        online.value = false
    }

    fun setSpeaker(on: Boolean) {
        val audio = context.getSystemService(AudioManager::class.java)
        if (Build.VERSION.SDK_INT >= 31) {
            if (on) {
                audio.availableCommunicationDevices
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    ?.let(audio::setCommunicationDevice)
            } else {
                audio.clearCommunicationDevice()
            }
        } else {
            @Suppress("DEPRECATION")
            audio.isSpeakerphoneOn = on
        }
    }

    fun localAddress(): String? {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        return connectivity.getLinkProperties(connectivity.activeNetwork)
            ?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { it is Inet4Address }
            ?.hostAddress
    }

    companion object {
        @Volatile private var instance: Phone? = null

        fun get(context: Context): Phone = instance ?: synchronized(this) {
            instance ?: Phone(context.applicationContext).also { instance = it }
        }
    }
}
