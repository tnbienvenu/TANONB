package ci.optimum.razrmessages.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings as SystemSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ci.optimum.razrmessages.telephony.Role

@Composable
fun AppRoot(vm: AppViewModel) {
    RazrTheme(vm.theme) {
        val snackbar = remember { SnackbarHostState() }
        LaunchedEffect(vm.notice) {
            val n = vm.notice ?: return@LaunchedEffect
            val result = snackbar.showSnackbar(
                n.text, actionLabel = if (n.undo != null) "Annuler" else null,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) vm.undo(n)
            if (vm.notice === n) vm.notice = null
        }
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                Column(Modifier.fillMaxSize()) {
                    if (vm.access == Access.DEMO) DemoBanner(vm)
                    Box(Modifier.weight(1f)) {
                        if (vm.access == Access.READY || vm.access == Access.DEMO) Main(vm) else Onboarding(vm)
                    }
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp))
            }
        }
    }
}

@Composable
private fun DemoBanner(vm: AppViewModel) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("MODE DÉMONSTRATION · aucun SMS réel", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = vm::leaveDemo) { Text("Quitter") }
        }
    }
}

@Composable
private fun Main(vm: AppViewModel) {
    BackHandler(enabled = vm.screen != Screen.Inbox || vm.selection.isNotEmpty() || vm.query.isNotEmpty()) {
        when {
            vm.screen != Screen.Inbox -> vm.back()
            vm.selection.isNotEmpty() -> vm.selection = emptySet()
            else -> vm.setSearch("")
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Dimensions réelles de la fenêtre, jamais un modèle d'appareil.
        val wide = maxWidth >= 600.dp
        val short = maxHeight < 440.dp
        val screen = vm.screen
        when {
            screen == Screen.Settings -> SettingsScreen(vm)
            screen == Screen.Compose -> ComposeScreen(vm)
            wide -> Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(340.dp).fillMaxHeight()) { InboxScreen(vm, short) }
                VerticalDivider()
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (screen is Screen.Thread) ConversationScreen(vm, screen, showBack = false)
                    else Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Sélectionnez une conversation") }
                }
            }
            screen is Screen.Thread -> ConversationScreen(vm, screen, showBack = true)
            else -> InboxScreen(vm, short)
        }
    }
}

@Composable
private fun Onboarding(vm: AppViewModel) {
    val context = LocalContext.current
    var refused by remember { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refused = !Role.granted(context, Manifest.permission.READ_SMS)
        vm.refreshAccess()
    }
    val role = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Le rôle peut prendre effet après le retour du dialogue : on revérifie avant de conclure.
        refused = false
        if (it.resultCode == Activity.RESULT_OK || Role.isHeld(context)) permissions.launch(Role.permissions())
        vm.awaitAccess(onStillRefused = { refused = true })
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("RAZR MESSAGES", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Pour lire, recevoir et envoyer vos SMS et MMS, l'application doit devenir votre application SMS par défaut. " +
                "Rien n'est lu tant que vous n'avez pas accepté, et aucune donnée n'est envoyée sur Internet.",
        )
        Text(
            "Les conversations RCS (« chat ») de votre application actuelle et iMessage ne sont pas repris. " +
                "Désactivez le RCS dans cette application avant de changer. Vous pouvez revenir en arrière à tout moment " +
                "dans Réglages Android > Applications par défaut > Application de SMS.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "Version de test : les SMS et MMS n'ont pas été validés sur un Razr 50s avec une carte SIM réelle. " +
                "Gardez votre application actuelle installée.",
            color = MaterialTheme.colorScheme.error,
        )
        if (vm.access == Access.NO_PERMISSION) {
            Text("Le rôle SMS est accordé, mais l'autorisation de lire les SMS manque.")
            Button(onClick = { permissions.launch(Role.permissions()) }, Modifier.fillMaxWidth()) { Text("Autoriser les SMS") }
            if (refused) {
                TextButton(onClick = {
                    context.startActivity(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                }) { Text("Ouvrir les autorisations de l'application") }
            }
        } else {
            Button(onClick = { role.launch(Role.requestIntent(context)) }, Modifier.fillMaxWidth()) {
                Text("Définir comme application SMS", textAlign = TextAlign.Center)
            }
            if (refused) Text("Demande refusée : aucun message n'a été lu. Vous pouvez réessayer ou essayer la démonstration.")
        }
        OutlinedButton(onClick = vm::startDemo, Modifier.fillMaxWidth()) { Text("Essayer en mode démonstration") }
    }
}
