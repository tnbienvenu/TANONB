package ci.optimum.razrmessages

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import ci.optimum.razrmessages.ui.AppRoot
import ci.optimum.razrmessages.ui.AppViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent { AppRoot(viewModel) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        viewModel.setVisible(true)
    }

    override fun onStop() {
        viewModel.setVisible(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshAccess()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) viewModel.refreshAccess()
    }

    /** Les intents externes ne font que préremplir ou naviguer : jamais d'envoi. */
    private fun handle(intent: Intent) {
        val thread = intent.getLongExtra(EXTRA_THREAD, 0)
        if (thread > 0) return viewModel.openThread(thread)
        val data = intent.data
        if (intent.action != Intent.ACTION_SENDTO && intent.action != Intent.ACTION_SEND) return
        if (data?.scheme !in listOf("sms", "smsto", "mms", "mmsto")) return
        val part = data!!.schemeSpecificPart.orEmpty()
        val recipient = part.substringBefore('?').take(100)
        val body = (intent.getStringExtra("sms_body") ?: intent.getStringExtra(Intent.EXTRA_TEXT)
            ?: part.substringAfter("body=", "")).take(2000)
        viewModel.compose(recipient, body)
    }

    companion object {
        const val EXTRA_THREAD = "ci.optimum.razrmessages.THREAD"
    }
}
