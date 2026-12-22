package com.tanonb.wifitel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tanonb.wifitel.core.CALL_PORT
import com.tanonb.wifitel.core.CallState
import kotlinx.coroutines.delay

@Composable
fun PhoneScreen(
    phone: Phone,
    call: CallState,
    onAnswer: () -> Unit,
    onCall: (name: String, host: String, port: Int) -> Unit,
    onConnect: () -> Unit,
) {
    Surface(Modifier.fillMaxSize()) {
        if (call == CallState.Idle) Directory(phone, onCall, onConnect) else CallScreen(phone, call, onAnswer)
    }
}

@Composable
private fun Directory(phone: Phone, onCall: (String, String, Int) -> Unit, onConnect: () -> Unit) {
    val name by phone.name.collectAsStateWithLifecycle()
    val online by phone.online.collectAsStateWithLifecycle()
    val peers by phone.discovery.peers.collectAsStateWithLifecycle()
    var settings by rememberSaveable { mutableStateOf(false) }
    var dial by rememberSaveable { mutableStateOf(false) }
    var address by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(online) {
        while (true) {
            address = phone.localAddress()
            delay(3_000)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Collègues") },
                actions = { TextButton(onClick = { settings = true }) { Text("Réglages") } },
            )
        },
    ) { insets ->
        Column(Modifier.padding(insets).fillMaxSize()) {
            Text(
                if (online) "${name.ifBlank { "Sans nom" }} · ${address ?: "pas de réseau"}" else "Hors ligne",
                Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                if (!online) Button(onClick = onConnect) { Text("Se connecter") }
                FilledTonalButton(onClick = { dial = true }, enabled = online) { Text("Appeler par adresse IP") }
            }
            HorizontalDivider()
            if (peers.isEmpty()) {
                Text(
                    "Aucun collègue détecté. Vérifiez que les téléphones sont sur le même Wi-Fi et que l'application y est ouverte.",
                    Modifier.padding(16.dp),
                )
            }
            LazyColumn {
                items(peers, key = { it.id }) { peer ->
                    ListItem(
                        headlineContent = { Text(peer.name.ifBlank { "Sans nom" }) },
                        supportingContent = { Text(peer.host) },
                        trailingContent = {
                            Button(onClick = { onCall(peer.name, peer.host, peer.port) }) { Text("Appeler") }
                        },
                        modifier = Modifier.clickable { onCall(peer.name, peer.host, peer.port) },
                    )
                }
            }
        }
    }

    if (settings || name.isBlank()) SettingsDialog(phone) { settings = false }
    if (dial) DialDialog(onDismiss = { dial = false }) { host ->
        dial = false
        onCall(host, host, CALL_PORT)
    }
}

@Composable
private fun SettingsDialog(phone: Phone, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(phone.name.value) }
    var code by rememberSaveable { mutableStateOf(phone.code.value) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Réglages") },
        text = {
            Column {
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Votre nom") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    code, { code = it }, label = { Text("Code entreprise") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Text(
                    "Le même code sur tous les téléphones. Sans ce code, on ne peut pas vous appeler.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    phone.saveSettings(name, code)
                    onClose()
                },
            ) { Text("Enregistrer") }
        },
    )
}

@Composable
private fun DialDialog(onDismiss: () -> Unit, onDial: (String) -> Unit) {
    var host by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Appeler par adresse IP") },
        text = {
            OutlinedTextField(host, { host = it }, label = { Text("Ex. 192.168.1.20") }, singleLine = true)
        },
        confirmButton = {
            TextButton(onClick = { onDial(host.trim()) }, enabled = host.isNotBlank()) { Text("Appeler") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun CallScreen(phone: Phone, call: CallState, onAnswer: () -> Unit) {
    var muted by remember { mutableStateOf(phone.calls.muted) }
    var speaker by rememberSaveable { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(call) {
        while (call is CallState.Active) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    val (name, status) = when (call) {
        is CallState.Calling -> call.peerName to if (call.ringing) "Ça sonne…" else "Appel en cours…"
        is CallState.Incoming -> call.peerName to "Appel entrant"
        is CallState.Connecting -> call.peerName to "Connexion…"
        is CallState.Active -> {
            val seconds = ((now - call.startedAtMs) / 1000).coerceAtLeast(0)
            call.peerName to "%02d:%02d".format(seconds / 60, seconds % 60)
        }
        is CallState.Ended -> call.peerName to call.reason
        CallState.Idle -> "" to ""
    }
    val red = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError,
    )

    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(name, style = MaterialTheme.typography.headlineLarge)
            Text(status, style = MaterialTheme.typography.titleMedium)
        }
        if (call is CallState.Active) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = {
                    muted = !muted
                    phone.calls.muted = muted
                }) { Text(if (muted) "Réactiver le micro" else "Couper le micro") }
                FilledTonalButton(onClick = {
                    speaker = !speaker
                    phone.setSpeaker(speaker)
                }) { Text(if (speaker) "Écouteur" else "Haut-parleur") }
            }
        }
        when (call) {
            is CallState.Incoming -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                Button(onClick = phone.calls::hangUp, colors = red) { Text("Refuser") }
                Button(onClick = onAnswer) { Text("Décrocher") }
            }
            is CallState.Ended -> TextButton(onClick = phone.calls::dismiss) { Text("Fermer") }
            else -> Button(onClick = phone.calls::hangUp, colors = red) { Text("Raccrocher") }
        }
    }
}
