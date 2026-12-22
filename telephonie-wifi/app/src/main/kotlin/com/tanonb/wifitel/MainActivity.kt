package com.tanonb.wifitel

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tanonb.wifitel.core.CallState

class MainActivity : ComponentActivity() {
    private val phone by lazy { Phone.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(
                colorScheme = if (dark) darkColorScheme(primary = Color(0xFF6FD6A8))
                else lightColorScheme(primary = Color(0xFF1B7F5A)),
            ) {
                val permissions = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) {}
                val call = phone.calls.state.collectAsStateWithLifecycle().value
                LaunchedEffect(Unit) {
                    PhoneService.start(this@MainActivity)
                    permissions.launch(requiredPermissions())
                }
                // Un appel doit rester visible même si le téléphone est verrouillé.
                LaunchedEffect(call) { showOverLockScreen(call !is CallState.Idle) }
                PhoneScreen(
                    phone = phone,
                    call = call,
                    onAnswer = ::answer,
                    onCall = { name, host, port -> if (hasMicrophone()) phone.calls.call(name, host, port) else permissions.launch(requiredPermissions()) },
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
        if (intent.action != PhoneService.ACTION_ANSWER) return
        intent.action = null
        answer()
    }

    private val microphoneRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) phone.calls.accept()
        }

    private fun answer() {
        if (hasMicrophone()) phone.calls.accept() else microphoneRequest.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun hasMicrophone() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requiredPermissions() = buildList {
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
