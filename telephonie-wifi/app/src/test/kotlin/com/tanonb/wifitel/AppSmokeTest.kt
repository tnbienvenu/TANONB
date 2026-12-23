package com.tanonb.wifitel

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.tanonb.wifitel.core.AudioDevice
import com.tanonb.wifitel.core.CallManager
import com.tanonb.wifitel.core.CallState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppSmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `saisie du nom puis appel entrant refuse`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)

        rule.onNodeWithText("Votre nom").performTextInput("Bob")
        rule.onNodeWithText("Enregistrer").performClick()
        rule.onNodeWithText("Collègues").assertExists()
        rule.onNodeWithText("Appel en conférence").assertExists()

        val phone = Phone.get(app)
        val service = Robolectric.buildService(PhoneService::class.java).create().startCommand(0, 1)
        val alice = CallManager({ "Alice" }, { "" }, { NoAudio }, port = 46_100)
        alice.call("Bob", "127.0.0.1")
        await { phone.calls.state.value is CallState.Incoming }

        rule.onNodeWithText("Décrocher").assertExists()
        val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
        await { notifications.allNotifications.any { it.extras.getString("android.title") == "Appel audio : Alice" } }

        rule.onNodeWithText("Refuser").performClick()
        await { alice.state.value == CallState.Ended("Bob", "Appel refusé") }
        assertEquals("Bob", phone.name.value)
        await { phone.journal.calls.value.isNotEmpty() }
        rule.onNodeWithText("Fermer").performClick()
        rule.onNodeWithText("Appels").performClick()
        rule.onNodeWithText("Alice").assertExists()

        var result: String? = "en attente"
        alice.sendMessage("127.0.0.1", "Bonjour Bob") { result = it }
        await { result == null }
        rule.onNodeWithText("Messages (1)").performClick()
        rule.onNodeWithText("Bonjour Bob").performClick()
        rule.onNodeWithContentDescription("Envoyer").assertExists()
        await { phone.journal.messages.value.single().read }

        // Le journal survit au redémarrage.
        val reloaded = Journal(java.io.File(app.filesDir, "journal.json"))
        assertEquals("Bonjour Bob", reloaded.messages.value.single().text)
        assertEquals("Appel refusé", reloaded.calls.value.single().reason)
        service.destroy()
        alice.stop()
    }

    private fun await(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "Délai dépassé" }
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private object NoAudio : AudioDevice {
        override fun start(capture: (ShortArray) -> Unit, playback: () -> ShortArray) = Unit
        override fun stop() = Unit
    }
}
