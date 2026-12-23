package com.tanonb.wifitel

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.tanonb.wifitel.core.CallRecord
import com.tanonb.wifitel.core.CallState
import com.tanonb.wifitel.core.MAX_MESSAGE_CHARS
import com.tanonb.wifitel.core.MAX_PARTICIPANTS
import com.tanonb.wifitel.core.Peer
import com.tanonb.wifitel.core.Target
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

typealias OnCall = (targets: List<Target>, video: Boolean) -> Unit

@Composable
fun PhoneScreen(
    phone: Phone,
    call: CallState,
    conversation: String?,
    onConversation: (String?) -> Unit,
    onCall: OnCall,
    onAnswer: (video: Boolean) -> Unit,
    onCamera: () -> Unit,
    onConnect: () -> Unit,
) {
    Surface(Modifier.fillMaxSize()) {
        when {
            call != CallState.Idle -> CallScreen(phone, call, onAnswer, onCamera, onCall)
            conversation != null -> Conversation(phone, conversation, onCall) { onConversation(null) }
            else -> Home(phone, onCall, onConversation, onConnect)
        }
    }
}

private fun Peer.target() = Target(name.ifBlank { "Sans nom" }, host, port, id)

@Composable
private fun Home(phone: Phone, onCall: OnCall, onConversation: (String) -> Unit, onConnect: () -> Unit) {
    val name by phone.name.collectAsStateWithLifecycle()
    val online by phone.online.collectAsStateWithLifecycle()
    val messages by phone.journal.messages.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var settings by rememberSaveable { mutableStateOf(false) }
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
                title = { Text("WiFi Téléphone") },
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
            if (!online) Button(onClick = onConnect, Modifier.padding(16.dp)) { Text("Se connecter") }
            val unread = messages.count { !it.read }
            TabRow(selectedTabIndex = tab) {
                listOf("Collègues", "Appels", if (unread > 0) "Messages ($unread)" else "Messages")
                    .forEachIndexed { index, title ->
                        Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) })
                    }
            }
            when (tab) {
                0 -> Directory(phone, online, onCall, onConversation)
                1 -> CallLog(phone, onCall)
                else -> Conversations(messages, onConversation)
            }
        }
    }

    if (settings || name.isBlank()) SettingsDialog(phone) { settings = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Directory(
    phone: Phone,
    online: Boolean,
    onCall: OnCall,
    onConversation: (String) -> Unit,
) {
    val peers by phone.discovery.peers.collectAsStateWithLifecycle()
    var conference by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var dial by rememberSaveable { mutableStateOf(false) }
    val chosen = peers.filter { it.id in selected }

    fun leaveConference() {
        conference = false
        selected = emptySet()
    }
    BackHandler(conference) { leaveConference() }

    Column(Modifier.fillMaxSize()) {
        FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            if (conference) {
                Button(
                    onClick = { onCall(chosen.map { it.target() }, false); leaveConference() },
                    enabled = chosen.isNotEmpty(),
                ) { Text("Conférence audio") }
                Button(
                    onClick = { onCall(chosen.map { it.target() }, true); leaveConference() },
                    enabled = chosen.isNotEmpty(),
                ) { Text("Conférence vidéo") }
                TextButton(onClick = ::leaveConference) { Text("Annuler") }
            } else {
                FilledTonalButton(onClick = { conference = true }, enabled = peers.isNotEmpty()) {
                    Text("Appel en conférence")
                }
                TextButton(onClick = { dial = true }, enabled = online) { Text("Appeler par adresse IP") }
            }
        }
        if (conference) {
            Text(
                "Cochez jusqu'à $MAX_PARTICIPANTS personnes (${chosen.size} choisie(s)).",
                Modifier.padding(horizontal = 16.dp),
            )
        }
        HorizontalDivider()
        if (peers.isEmpty()) {
            Text(
                "Aucun collègue détecté. Vérifiez que les téléphones sont sur le même Wi-Fi et que l'application y est ouverte.",
                Modifier.padding(16.dp),
            )
        }
        // Les collègues sont classés par service ; ceux qui n'en ont pas viennent à la fin.
        val services = peers.groupBy { it.service }.entries
            .sortedWith(compareBy({ it.key.isEmpty() }, { it.key.lowercase() }))
        LazyColumn {
            services.forEach { (service, members) ->
                if (services.size > 1 || service.isNotEmpty()) {
                    item(key = "service:$service") {
                        Text(
                            service.ifEmpty { "Autres" },
                            Modifier.padding(16.dp, 12.dp, 16.dp, 0.dp),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
                items(members, key = { it.id }) { peer ->
                    val name = peer.name.ifBlank { "Sans nom" }
                    if (conference) {
                        val checked = peer.id in selected
                        val toggle = {
                            if (checked) selected = selected - peer.id
                            else if (chosen.size < MAX_PARTICIPANTS) selected = selected + peer.id
                        }
                        ListItem(
                            headlineContent = { Text(name) },
                            leadingContent = { Checkbox(checked, onCheckedChange = { toggle() }) },
                            modifier = Modifier.clickable(onClick = toggle),
                        )
                    } else {
                        ListItem(
                            headlineContent = { Text(name) },
                            supportingContent = {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { onCall(listOf(peer.target()), false) }) { Text("Appel audio") }
                                    Button(onClick = { onCall(listOf(peer.target()), true) }) { Text("Appel vidéo") }
                                    TextButton(onClick = { onConversation(peer.id) }) { Text("Message") }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (dial) DialDialog(onDismiss = { dial = false }) { host, video ->
        dial = false
        onCall(listOf(Target(host, host, CALL_PORT)), video)
    }
}

private fun date(timeMs: Long) = SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date(timeMs))

private fun duration(ms: Long) = "%02d:%02d".format(ms / 60_000, ms / 1_000 % 60)

@Composable
private fun CallLog(phone: Phone, onCall: OnCall) {
    val calls by phone.journal.calls.collectAsStateWithLifecycle()
    if (calls.isEmpty()) Text("Aucun appel pour le moment.", Modifier.padding(16.dp))
    LazyColumn {
        items(calls) { record ->
            val redial = { video: Boolean ->
                onCall(listOf(phone.target(record.peerId, record.peerName, record.host, record.port)), video)
            }
            ListItem(
                headlineContent = {
                    Text(
                        record.peerName,
                        color = if (record.reason == "Appel manqué") MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface,
                    )
                },
                supportingContent = { Text("${date(record.startedAtMs)} · ${describe(record)}") },
                trailingContent = {
                    Row {
                        TextButton(onClick = { redial(false) }) { Text("Audio") }
                        TextButton(onClick = { redial(true) }) { Text("Vidéo") }
                    }
                },
            )
        }
    }
}

private fun describe(record: CallRecord): String {
    val direction = if (record.outgoing) "Sortant" else "Entrant"
    val kind = if (record.video) "vidéo" else "audio"
    val outcome = if (record.durationMs > 0) duration(record.durationMs) else record.reason
    return "$direction $kind · $outcome"
}

@Composable
private fun Conversations(messages: List<Message>, onConversation: (String) -> Unit) {
    if (messages.isEmpty()) Text("Aucun message. Utilisez « Message » sur un collègue.", Modifier.padding(16.dp))
    val latest = messages.groupBy { it.peerId }.values.sortedByDescending { it.last().timeMs }
    LazyColumn {
        items(latest, key = { it.first().peerId }) { thread ->
            val last = thread.last()
            val unread = thread.count { !it.read }
            ListItem(
                headlineContent = { Text(if (unread > 0) "${last.peerName} ($unread)" else last.peerName) },
                supportingContent = { Text(last.text, maxLines = 1) },
                trailingContent = { Text(date(last.timeMs)) },
                modifier = Modifier.clickable { onConversation(last.peerId) },
            )
        }
    }
}

@Composable
private fun Conversation(phone: Phone, peerId: String, onCall: OnCall, onBack: () -> Unit) {
    val all by phone.journal.messages.collectAsStateWithLifecycle()
    val peers by phone.discovery.peers.collectAsStateWithLifecycle()
    val messages = all.filter { it.peerId == peerId }
    val peer = peers.firstOrNull { it.id == peerId }
    val last = messages.lastOrNull()
    val target = peer?.target() ?: last?.let { Target(it.peerName, it.host, CALL_PORT, peerId) }
    var draft by rememberSaveable(peerId) { mutableStateOf("") }
    val list = rememberLazyListState()

    BackHandler(onBack = onBack)
    DisposableEffect(peerId) {
        phone.openConversation = peerId
        onDispose { phone.openConversation = null }
    }
    LaunchedEffect(messages.size) {
        phone.journal.markRead(peerId)
        if (messages.isNotEmpty()) list.scrollToItem(messages.size - 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(target?.name ?: "Message") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Retour") } },
                actions = {
                    target?.let {
                        TextButton(onClick = { onCall(listOf(it), false) }) { Text("Audio") }
                        TextButton(onClick = { onCall(listOf(it), true) }) { Text("Vidéo") }
                    }
                },
            )
        },
    ) { insets ->
        Column(Modifier.padding(insets).imePadding().fillMaxSize()) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list) {
                items(messages, key = { it.id }) { message -> Bubble(phone, message, target) }
            }
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    draft, { draft = it.take(MAX_MESSAGE_CHARS) },
                    Modifier.weight(1f), label = { Text("Message") }, maxLines = 4,
                )
                TextButton(
                    enabled = draft.isNotBlank() && target != null,
                    onClick = {
                        phone.sendMessage(target!!, draft.trim())
                        draft = ""
                    },
                ) { Text("Envoyer") }
            }
        }
    }
}

@Composable
private fun Bubble(phone: Phone, message: Message, target: Target?) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = if (message.outgoing) Alignment.End else Alignment.Start,
    ) {
        Surface(
            color = if (message.outgoing) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
        ) { Text(message.text, Modifier.padding(12.dp, 8.dp)) }
        val status = when {
            message.sending -> " · envoi…"
            message.error != null -> " · ${message.error}"
            else -> ""
        }
        Text(date(message.timeMs) + status, style = MaterialTheme.typography.labelSmall)
        if (message.error != null && target != null) {
            TextButton(onClick = { phone.sendMessage(target, message.text) }) { Text("Renvoyer") }
        }
    }
}

@Composable
private fun SettingsDialog(phone: Phone, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(phone.name.value) }
    var service by rememberSaveable { mutableStateOf(phone.service.value) }
    var code by rememberSaveable { mutableStateOf(phone.code.value) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Réglages") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Votre nom") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    service, { service = it.take(40) },
                    label = { Text("Service (facultatif)") }, singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    code, { code = it }, label = { Text("Code entreprise") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Text(
                    "Le même code sur tous les téléphones. Sans ce code, on ne peut pas vous joindre.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    phone.saveSettings(name, service, code)
                    onClose()
                },
            ) { Text("Enregistrer") }
        },
    )
}

@Composable
private fun DialDialog(onDismiss: () -> Unit, onDial: (host: String, video: Boolean) -> Unit) {
    var host by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Appeler par adresse IP") },
        text = {
            OutlinedTextField(host, { host = it }, label = { Text("Ex. 192.168.1.20") }, singleLine = true)
        },
        confirmButton = {
            Row {
                TextButton(onClick = { onDial(host.trim(), false) }, enabled = host.isNotBlank()) { Text("Appel audio") }
                TextButton(onClick = { onDial(host.trim(), true) }, enabled = host.isNotBlank()) { Text("Appel vidéo") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
