package ci.optimum.razrmessages.ui

import android.content.Intent
import android.provider.Settings as SystemSettings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ci.optimum.razrmessages.BuildConfig
import ci.optimum.razrmessages.data.LockPreview
import ci.optimum.razrmessages.data.ThemeMode

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val context = LocalContext.current
    var lock by remember { mutableStateOf(vm.prefs.lockPreview) }
    var reports by remember { mutableStateOf(vm.prefs.deliveryReports) }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
            Text("Réglages", style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Section("Apparence")
            ThemeMode.entries.forEach { Choice(it.label, vm.theme == it) { vm.setThemeMode(it) } }
            Section("Écran verrouillé")
            LockPreview.entries.forEach { Choice(it.label, lock == it) { lock = it; vm.prefs.lockPreview = it } }
            Section("Envoi")
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(reports, role = Role.Switch) { reports = it; vm.prefs.deliveryReports = it },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Demander un accusé de remise (peut être facturé)", Modifier.weight(1f))
                Switch(reports, onCheckedChange = null)
            }
            Section("SIM actives")
            if (vm.sims.isEmpty()) Text("Aucune") else vm.sims.forEach { Text(it.label) }
            Section("Expéditeurs bloqués")
            if (vm.blocked.isEmpty()) Text("Aucun") else vm.blocked.forEach { address ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(address, Modifier.weight(1f))
                    TextButton(onClick = { vm.setBlocked(address, false) }) { Text("Débloquer") }
                }
            }
            Section("Système")
            TextButton(onClick = { context.startActivity(Intent(SystemSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }) {
                Text("Changer l'application SMS par défaut")
            }
            TextButton(onClick = {
                context.startActivity(
                    Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName),
                )
            }) { Text("Notifications") }
            Section("À propos")
            Text(
                "RAZR MESSAGES ${BuildConfig.VERSION_NAME}. SMS/MMS uniquement, sans chiffrement de bout en bout, sans serveur. " +
                    "RCS et iMessage non pris en charge. MMS et écran externe à valider sur votre téléphone. " +
                    "Projet indépendant, non affilié à Motorola ni à Apple.",
                Modifier.padding(bottom = 24.dp), style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Section(title: String) =
    Text(title, Modifier.padding(top = 20.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)

@Composable
private fun Choice(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Text(label, Modifier.padding(start = 12.dp))
    }
}
