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
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
    val unread = messages.count { !it.read }

    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf(
                    "Collègues" to Icons.Rounded.People,
                    "Appels" to Icons.Rounded.History,
                    (if (unread > 0) "Messages ($unread)" else "Messages") to Icons.AutoMirrored.Rounded.Chat,
                ).forEachIndexed { index, (title, icon) ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = {
                            BadgedBox(badge = { if (index == 2 && unread > 0) Badge() }) { Icon(icon, null) }
                        },
                        label = { Text(title) },
                    )
                }
            }
        },
    ) { insets ->
        Column(Modifier.padding(bottom = insets.calculateBottomPadding()).fillMaxSize()) {
            Header(name.ifBlank { "Sans nom" }, online, address, onSettings = { settings = true }, onConnect)
            when (tab) {
                0 -> Directory(phone, online, onCall, onConversation)
                1 -> CallLog(phone, onCall)
                else -> Conversations(messages, onConversation)
            }
        }
    }

    if (settings || name.isBlank()) SettingsDialog(phone) { settings = false }
}

@Composable
private fun Header(
    name: String,
    online: Boolean,
    address: String?,
    onSettings: () -> Unit,
    onConnect: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
            .background(HeaderBrush)
            .statusBarsPadding()
            .padding(20.dp, 12.dp, 8.dp, 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "WiFi Téléphone",
                Modifier.weight(1f),
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Réglages", tint = Color.White) }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(name, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = Color.White, style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (online) Color(0xFF5CF29A) else Orange))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (online) "En ligne · ${address ?: "pas de réseau"}" else "Hors ligne",
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (!online) {
                Button(
                    onClick = onConnect,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Indigo),
                ) { Text("Se connecter") }
            }
        }
    }
}

/** Écran vide : une icône et une explication. */
@Composable
private fun Empty(icon: ImageVector, title: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

/** Ligne sur fond de carte arrondie. */
@Composable
private fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Surface(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)
            .shadow(2.dp, shape)
            .then(if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = shape,
    ) { content() }
}

@Composable
private fun CircleIcon(icon: ImageVector, description: String, color: Color, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        modifier = Modifier.size(44.dp),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = color, contentColor = Color.White),
    ) { Icon(icon, description, Modifier.size(22.dp)) }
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
        FlowRow(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
            if (conference) {
                Button(
                    onClick = { onCall(chosen.map { it.target() }, false); leaveConference() },
                    enabled = chosen.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Green),
                ) { ButtonLabel(Icons.Rounded.Call, "Conférence audio") }
                Button(
                    onClick = { onCall(chosen.map { it.target() }, true); leaveConference() },
                    enabled = chosen.isNotEmpty(),
                ) { ButtonLabel(Icons.Rounded.Videocam, "Conférence vidéo") }
                TextButton(onClick = ::leaveConference) { Text("Annuler") }
            } else {
                Button(onClick = { conference = true }, enabled = peers.isNotEmpty()) {
                    ButtonLabel(Icons.Rounded.Groups, "Appel en conférence")
                }
                TextButton(onClick = { dial = true }, enabled = online) {
                    ButtonLabel(Icons.Rounded.Dialpad, "Adresse IP")
                }
            }
        }
        if (conference) {
            Text(
                "Cochez jusqu'à $MAX_PARTICIPANTS personnes (${chosen.size} choisie(s)).",
                Modifier.padding(horizontal = 16.dp),
            )
        }
        if (peers.isEmpty()) {
            Empty(
                Icons.Rounded.WifiFind,
                "Aucun collègue détecté",
                "Vérifiez que les téléphones sont sur le même Wi-Fi et que l'application y est ouverte.",
            )
        }
        // Les collègues sont classés par service ; ceux qui n'en ont pas viennent à la fin.
        val services = peers.groupBy { it.service }.entries
            .sortedWith(compareBy({ it.key.isEmpty() }, { it.key.lowercase() }))
        LazyColumn(Modifier.fillMaxSize()) {
            services.forEach { (service, members) ->
                if (services.size > 1 || service.isNotEmpty()) {
                    item(key = "service:$service") {
                        Text(
                            service.ifEmpty { "Autres" }.uppercase(),
                            Modifier.padding(24.dp, 12.dp, 16.dp, 4.dp),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                items(members, key = { it.id }) { peer ->
                    val name = peer.name.ifBlank { "Sans nom" }
                    val checked = peer.id in selected
                    val toggle = {
                        if (checked) selected = selected - peer.id
                        else if (chosen.size < MAX_PARTICIPANTS) selected = selected + peer.id
                    }
                    Panel(onClick = if (conference) toggle else null) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(name, online = true)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                name,
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (conference) {
                                Checkbox(checked, onCheckedChange = { toggle() })
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CircleIcon(Icons.Rounded.Call, "Appel audio", Green) {
                                        onCall(listOf(peer.target()), false)
                                    }
                                    CircleIcon(Icons.Rounded.Videocam, "Appel vidéo", Indigo) {
                                        onCall(listOf(peer.target()), true)
                                    }
                                    CircleIcon(Icons.AutoMirrored.Rounded.Chat, "Message", Orange) {
                                        onConversation(peer.id)
                                    }
                                }
                            }
                        }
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
private fun ButtonLabel(icon: ImageVector, text: String) {
    Icon(icon, null, Modifier.size(18.dp))
    Spacer(Modifier.width(8.dp))
    Text(text)
}

@Composable
private fun CallLog(phone: Phone, onCall: OnCall) {
    val calls by phone.journal.calls.collectAsStateWithLifecycle()
    if (calls.isEmpty()) Empty(Icons.Rounded.History, "Aucun appel", "Vos appels apparaîtront ici.")
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(calls) { record ->
            val redial = { video: Boolean ->
                onCall(listOf(phone.target(record.peerId, record.peerName, record.host, record.port)), video)
            }
            val missed = record.reason == "Appel manqué"
            val color = when {
                missed -> MaterialTheme.colorScheme.error
                record.outgoing -> MaterialTheme.colorScheme.primary
                else -> Green
            }
            Panel {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(record.peerName)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            record.peerName,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (missed) color else MaterialTheme.colorScheme.onSurface,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                when {
                                    missed -> Icons.AutoMirrored.Rounded.CallMissed
                                    record.outgoing -> Icons.AutoMirrored.Rounded.CallMade
                                    else -> Icons.AutoMirrored.Rounded.CallReceived
                                },
                                null, Modifier.size(14.dp), tint = color,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(describe(record), style = MaterialTheme.typography.bodySmall)
                        }
                        Text(date(record.startedAtMs), style = MaterialTheme.typography.labelSmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CircleIcon(Icons.Rounded.Call, "Audio", Green) { redial(false) }
                        CircleIcon(Icons.Rounded.Videocam, "Vidéo", Indigo) { redial(true) }
                    }
                }
            }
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
    if (messages.isEmpty()) {
        Empty(Icons.AutoMirrored.Rounded.Chat, "Aucun message", "Écrivez à un collègue depuis la liste.")
    }
    val latest = messages.groupBy { it.peerId }.values.sortedByDescending { it.last().timeMs }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(latest, key = { it.first().peerId }) { thread ->
            val last = thread.last()
            val unread = thread.count { !it.read }
            Panel(onClick = { onConversation(last.peerId) }) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(last.peerName)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            last.peerName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (unread > 0) FontWeight.Bold else null,
                        )
                        Text(
                            last.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(date(last.timeMs), style = MaterialTheme.typography.labelSmall)
                        if (unread > 0) Badge { Text("$unread") }
                    }
                }
            }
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
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(target?.name ?: "?", 36.dp, online = peer != null)
                        Spacer(Modifier.width(10.dp))
                        Text(target?.name ?: "Message", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") }
                },
                actions = {
                    target?.let {
                        IconButton(onClick = { onCall(listOf(it), false) }) { Icon(Icons.Rounded.Call, "Audio") }
                        IconButton(onClick = { onCall(listOf(it), true) }) { Icon(Icons.Rounded.Videocam, "Vidéo") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Indigo,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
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
                    shape = RoundedCornerShape(24.dp),
                )
                Spacer(Modifier.width(8.dp))
                FilledIconButton(
                    enabled = draft.isNotBlank() && target != null,
                    modifier = Modifier.size(52.dp),
                    onClick = {
                        phone.sendMessage(target!!, draft.trim())
                        draft = ""
                    },
                ) { Icon(Icons.AutoMirrored.Rounded.Send, "Envoyer") }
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
            color = if (message.outgoing) Indigo else MaterialTheme.colorScheme.surfaceContainer,
            contentColor = if (message.outgoing) Color.White else MaterialTheme.colorScheme.onSurface,
            shadowElevation = 1.dp,
            shape = RoundedCornerShape(
                topStart = 18.dp, topEnd = 18.dp,
                bottomStart = if (message.outgoing) 18.dp else 4.dp,
                bottomEnd = if (message.outgoing) 4.dp else 18.dp,
            ),
        ) { Text(message.text, Modifier.widthIn(max = 280.dp).padding(14.dp, 10.dp)) }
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
