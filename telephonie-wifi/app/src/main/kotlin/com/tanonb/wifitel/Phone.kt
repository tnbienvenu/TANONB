package com.tanonb.wifitel

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.Build
import com.tanonb.wifitel.core.CallManager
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
    val online = MutableStateFlow(false)

    val calls = CallManager({ name.value }, { code.value }, { AndroidAudio() })
    val discovery = Discovery(id, { name.value })

    private var multicastLock: WifiManager.MulticastLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    fun saveSettings(newName: String, newCode: String) {
        name.value = newName.trim()
        code.value = newCode.trim()
        prefs.edit().putString("name", name.value).putString("code", code.value).apply()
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
