package ci.optimum.razrmessages.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ci.optimum.razrmessages.core.Phone
import ci.optimum.razrmessages.telephony.Role

@Composable
fun ComposeScreen(vm: AppViewModel) {
    val context = LocalContext.current
    var asked by remember { mutableStateOf(false) }
    val contacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked = true }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour, le brouillon est conservé") }
            Text("Nouveau message", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = vm::discardNew) { Icon(Icons.Filled.Delete, "Abandonner le brouillon") }
        }
        OutlinedTextField(
            state = rememberSyncedText(vm.recipient, vm::editRecipient),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            label = { Text("À : nom ou numéro") }, lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        )
        if (!asked && vm.store?.isDemo == false && !Role.granted(context, Manifest.permission.READ_CONTACTS)) {
            TextButton(onClick = { contacts.launch(Manifest.permission.READ_CONTACTS) }) { Text("Rechercher dans mes contacts") }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(vm.suggestions.filter { Phone.dialable(it.number) != Phone.dialable(vm.recipient) }) { c ->
                ListItem(
                    modifier = Modifier.clickable { vm.pickContact(c) },
                    leadingContent = { Avatar(c.name, 40.dp) },
                    headlineContent = { Text(c.name) },
                    supportingContent = { Text("${c.type} · ${c.number}") },
                )
            }
        }
        if (Phone.isReplyable(vm.recipient)) {
            Composer(vm, vm.newBody, vm::editNewBody, vm::sendNew, shortCode = Phone.isShortCode(vm.recipient))
        } else {
            Text(
                if (vm.recipient.isBlank()) "Saisissez un destinataire." else "Choisissez un contact ou saisissez un numéro valide.",
                Modifier.padding(16.dp),
            )
        }
    }
}
