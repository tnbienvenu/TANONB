package com.tanonb.wifitel

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tanonb.wifitel.core.CallState
import com.tanonb.wifitel.core.Target

class MainActivity : ComponentActivity() {
    private val phone by lazy { Phone.get(this) }
    private var conversation by mutableStateOf<String?>(null)

    /** Action en attente d'une autorisation ; reçoit « la caméra est autorisée ». */
    private var pending: ((camera: Boolean) -> Unit)? = null

    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            val action = pending
            pending = null
            if (granted(Manifest.permission.RECORD_AUDIO)) action?.invoke(granted(Manifest.permission.CAMERA))
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(
                colorScheme = if (dark) darkColorScheme(primary = Color(0xFF6FD6A8))
                else lightColorScheme(primary = Color(0xFF1B7F5A)),
            ) {
                val call = phone.calls.state.collectAsStateWithLifecycle().value
                LaunchedEffect(Unit) {
                    PhoneService.start(this@MainActivity)
                    permissionRequest.launch(basePermissions())
                }
                // Un appel doit rester visible même si le téléphone est verrouillé.
                LaunchedEffect(call) { showOverLockScreen(call !is CallState.Idle) }
                PhoneScreen(
                    phone = phone,
                    call = call,
                    conversation = conversation,
                    onConversation = { conversation = it },
                    onCall = ::call,
                    onAnswer = ::answer,
                    onCamera = ::toggleCamera,
                    onConnect = { PhoneService.start(this) },
                )
            }
        }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        intent.getStringExtra(Notifications.EXTRA_CONVERSATION)?.let {
            conversation = it
            intent.removeExtra(Notifications.EXTRA_CONVERSATION)
        }
        if (intent.action != PhoneService.ACTION_ANSWER) return
        intent.action = null
        val incoming = phone.calls.state.value as? CallState.Incoming ?: return
        answer(incoming.video)
    }

    private fun call(targets: List<Target>, video: Boolean) = withPermissions(video) { camera ->
        phone.startCall(targets, video)
        if (!camera) phone.cameraOn.value = false
    }

    private fun answer(video: Boolean) = withPermissions(video) { camera -> phone.answer(video && camera) }

    private fun toggleCamera() {
        if (phone.cameraOn.value) phone.cameraOn.value = false
        else withPermissions(true) { camera -> phone.cameraOn.value = camera }
    }

    private fun withPermissions(video: Boolean, action: (camera: Boolean) -> Unit) {
        val needed = listOfNotNull(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA.takeIf { video },
        ).filterNot(::granted)
        if (needed.isEmpty()) {
            action(granted(Manifest.permission.CAMERA))
        } else {
            pending = action
            permissionRequest.launch(needed.toTypedArray())
        }
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun basePermissions() = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    private fun showOverLockScreen(show: Boolean) {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(show)
            setTurnScreenOn(show)
        }
        if (show) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}
