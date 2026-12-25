package ci.optimum.razrmessages.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Patterns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ci.optimum.razrmessages.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PAGE = 50

@Composable
fun ConversationScreen(vm: AppViewModel, screen: Screen.Thread, showBack: Boolean) {
    val c = vm.conversations.firstOrNull { it.threadId == screen.id }
    var shown by remember(screen.id) { mutableIntStateOf(PAGE) }
    val all = vm.messages.filter { it.threadId == screen.id }
    // Un résultat de recherche ancien doit rester dans la fenêtre affichée.
    val wanted = all.indexOfFirst { it.key == screen.highlight }
    val count = maxOf(shown, if (wanted >= 0) all.size - wanted else 0)
    val page = all.takeLast(count)
    val list = rememberLazyListState()

    LaunchedEffect(screen.id, screen.highlight, all.lastOrNull()?.key) {
        if (page.isEmpty()) return@LaunchedEffect
        val header = if (all.size > page.size) 1 else 0
        val target = page.indexOfFirst { it.key == screen.highlight }.takeIf { it >= 0 } ?: page.lastIndex
        list.scrollToItem(target + header)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Header(vm, c, showBack)
        HorizontalDivider()
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = list,
            contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (all.size > page.size) item {
                TextButton(onClick = { shown = count + PAGE }, Modifier.fillMaxWidth()) { Text("Charger les messages plus anciens") }
            }
            itemsIndexed(page, key = { _, m -> m.key }) { i, m ->
                Column(Modifier.fillMaxWidth()) {
                    val day = longDate(m.date)
                    if (i == 0 || longDate(page[i - 1].date) != day) {
                        Text(day, Modifier.align(Alignment.CenterHorizontally).padding(8.dp), style = MaterialTheme.typography.labelMedium)
                    }
                    Bubble(vm, m, highlighted = m.key == screen.highlight)
                }
            }
        }
        if (c != null && c.recipients.size > 1) {
            NoReply("Conversation de groupe : la réponse de groupe n'est pas prise en charge dans cette version.")
        } else if (c != null && !c.recipients.all(Phone::isReplyable)) {
            NoReply("Cet expéditeur ne permet pas de réponse (nom commercial).")
        } else if (c != null) key(c.threadId) {
            Composer(
                vm, vm.draft, vm::editDraft, vm::sendInThread,
                shortCode = c.recipients.any(Phone::isShortCode),
            )
        }
    }
}

@Composable
private fun NoReply(text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(text, Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Header(vm: AppViewModel, c: Conversation?, showBack: Boolean) {
    var menu by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (showBack) IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
        else Spacer(Modifier.width(12.dp))
        if (c == null) return@Row
        Avatar(c.title, 40.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(c.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (c.title != c.recipients.joinToString()) Text(c.recipients.joinToString(), style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Actions de la conversation") }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                fun close(action: () -> Unit): () -> Unit = { menu = false; action() }
                val id = setOf(c.threadId)
                DropdownMenuItem({ Text(if (c.meta.favoriteRank != null) "Désépingler" else "Épingler") }, close { vm.togglePin(id) })
                if (c.meta.folder != Folder.INBOX) DropdownMenuItem({ Text("Restaurer") }, close { vm.move(id, Folder.INBOX) })
                if (c.meta.folder != Folder.ARCHIVE) DropdownMenuItem({ Text("Archiver") }, close { vm.move(id, Folder.ARCHIVE); vm.back() })
                if (c.meta.folder != Folder.SPAM) DropdownMenuItem({ Text("Classer indésirable") }, close { vm.move(id, Folder.SPAM); vm.back() })
                if (c.recipients.size == 1) {
                    val address = c.recipients.first()
                    val isBlocked = Phone.normalize(address) in vm.blocked
                    DropdownMenuItem({ Text(if (isBlocked) "Débloquer" else "Bloquer l'expéditeur") }, close {
                        vm.setBlocked(address, !isBlocked)
                        vm.move(id, if (isBlocked) Folder.INBOX else Folder.SPAM)
                    })
                }
                if (c.meta.folder != Folder.TRASH) DropdownMenuItem({ Text("Mettre à la corbeille") }, close { vm.move(id, Folder.TRASH); vm.back() })
                DropdownMenuItem({ Text("Détails") }, close { details = true })
            }
        }
    }
    if (details && c != null) AlertDialog(
        onDismissRequest = { details = false },
        title = { Text(c.title) },
        text = { Text(c.recipients.joinToString("\n") + "\n\nSMS/MMS de l'opérateur : non chiffrés de bout en bout.") },
        confirmButton = { TextButton(onClick = { details = false }) { Text("Fermer") } },
    )
}

/** Les liens ne s'ouvrent que si l'utilisateur les touche. */
private fun linkify(text: String): AnnotatedString = buildAnnotatedString {
    append(text)
    val matcher = Patterns.WEB_URL.matcher(text)
    while (matcher.find()) {
        val raw = matcher.group()
        val url = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) raw
        else if ("://" in raw || '@' in text.substring(maxOf(0, matcher.start() - 1), matcher.start())) continue
        else "https://$raw"
        addLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))), matcher.start(), matcher.end())
    }
}

private fun stateLabel(s: SendState) = when (s) {
    SendState.NONE -> ""
    SendState.SENDING -> "Envoi en cours"
    SendState.SENT -> "Envoyé"
    SendState.DELIVERED -> "Remis"
    SendState.FAILED -> "Échec de l'envoi"
    SendState.PARTIAL -> "Échec partiel : une partie seulement est partie"
    SendState.UNCONFIRMED -> "Envoi non confirmé"
}

@Composable
private fun Bubble(vm: AppViewModel, m: Message, highlighted: Boolean) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    val out = m.box == Box.OUTGOING
    val bubbles = LocalBubbles.current
    val bad = m.state == SendState.FAILED || m.state == SendState.PARTIAL || m.state == SendState.UNCONFIRMED
    val sim = vm.sims.firstOrNull { it.subId == m.subId }?.let { "SIM ${it.slot + 1}" }
    val status = listOfNotNull(hour(m.date), sim, stateLabel(m.state).ifEmpty { null }).joinToString(" · ")

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Column(
            Modifier.align(if (out) Alignment.CenterEnd else Alignment.CenterStart).widthIn(max = maxWidth * 0.82f),
            horizontalAlignment = if (out) Alignment.End else Alignment.Start,
        ) {
            Box {
                Surface(
                    color = if (out) bubbles.outgoing else bubbles.incoming,
                    shape = RoundedCornerShape(18.dp),
                    border = if (highlighted) ButtonDefaults.outlinedButtonBorder() else null,
                    modifier = Modifier
                        .combinedClickable(
                            onClick = { if (m.pendingMms) vm.retryDownload(m) else menu = true },
                            onLongClick = { menu = true }, onLongClickLabel = "Actions du message",
                        )
                        .semantics { contentDescription = if (out) "Message envoyé" else "Message reçu" },
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        m.attachments.forEach { AttachmentView(it) }
                        if (m.body.isNotEmpty()) Text(remember(m.body) { linkify(m.body) })
                        if (m.pendingMms) Text("Toucher pour télécharger à nouveau", style = MaterialTheme.typography.bodySmall)
                    }
                }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem({ Text("Copier") }, { menu = false; copy(context, m.body) })
                    DropdownMenuItem({ Text("Partager") }, { menu = false; share(context, m.body) })
                    DropdownMenuItem({ Text("Détails") }, { menu = false; details = true })
                    if (bad) DropdownMenuItem({ Text("Reprendre le texte pour le renvoyer") }, { menu = false; vm.editDraft(m.body) })
                }
            }
            Text(
                status, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall,
                color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (details) AlertDialog(
        onDismissRequest = { details = false },
        title = { Text("Détails du message") },
        text = {
            Text(
                listOfNotNull(
                    if (m.key.startsWith("sms")) "Type : SMS" else "Type : MMS",
                    (if (out) "À : " else "De : ") + m.address,
                    longDate(m.date) + " à " + hour(m.date),
                    vm.sims.firstOrNull { it.subId == m.subId }?.label,
                    stateLabel(m.state).ifEmpty { null },
                ).joinToString("\n"),
            )
        },
        confirmButton = { TextButton(onClick = { details = false }) { Text("Fermer") } },
    )
}

private fun copy(context: Context, text: String) =
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Message", text))

private fun share(context: Context, text: String) =
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))

private fun decodeBounded(context: Context, uri: Uri): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1024) sample *= 2
    context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    }?.asImageBitmap()
}.getOrNull()

/** Images affichées ; tout autre fichier n'est jamais ouvert, seulement enregistrable à la demande. */
@Composable
private fun AttachmentView(a: Attachment) {
    val context = LocalContext.current
    var image by remember(a.uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(a.uri) {
        if (a.mime.startsWith("image/")) image = withContext(Dispatchers.IO) { decodeBounded(context, Uri.parse(a.uri)) }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(a.mime.ifBlank { "*/*" })) { target ->
        if (target != null) runCatching {
            context.contentResolver.openInputStream(Uri.parse(a.uri))?.use { input ->
                context.contentResolver.openOutputStream(target)?.use { input.copyTo(it) }
            }
        }
    }
    Column {
        image?.let { Image(it, "Image reçue ou envoyée : ${a.name}", Modifier.widthIn(max = 260.dp).heightIn(max = 260.dp)) }
        TextButton(onClick = { save.launch(a.name) }) { Text("Enregistrer ${a.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
fun Composer(vm: AppViewModel, text: String, onText: (String) -> Unit, onSend: () -> Unit, shortCode: Boolean = false) {
    val image = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::attach) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::attach) }
    var menu by remember { mutableStateOf(false) }
    var confirmShort by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SimSelector(vm.sims, vm.chosenSim, vm::chooseSim)
                Spacer(Modifier.weight(1f))
                val info = when {
                    vm.attachments.isNotEmpty() -> "MMS"
                    text.isNotEmpty() -> android.telephony.SmsMessage.calculateLength(text, false)[0].let { if (it > 1) "$it SMS" else "" }
                    else -> ""
                }
                Text(info, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.labelMedium)
            }
            vm.attachments.forEach { a ->
                InputChip(
                    selected = false, onClick = { vm.removeAttachment(a) },
                    label = { Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = { Icon(Icons.Filled.Close, "Retirer la pièce jointe") },
                )
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.AttachFile, "Joindre (MMS)") }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem({ Text("Photo") }, {
                            menu = false
                            image.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        })
                        DropdownMenuItem({ Text("Autre fichier") }, {
                            menu = false
                            file.launch(arrayOf("audio/*", "video/*", "text/x-vcard", "application/pdf"))
                        })
                    }
                }
                OutlinedTextField(
                    state = rememberSyncedText(text, onText), modifier = Modifier.weight(1f),
                    placeholder = { Text("Message") }, shape = RoundedCornerShape(18.dp),
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
                )
                FilledIconButton(
                    onClick = { if (shortCode) confirmShort = true else onSend() },
                    enabled = !vm.sending && (text.isNotBlank() || vm.attachments.isNotEmpty()) && vm.chosenSim != null,
                    modifier = Modifier.padding(start = 4.dp),
                ) { Icon(Icons.AutoMirrored.Filled.Send, "Envoyer") }
            }
        }
    }
    if (confirmShort) ConfirmDialog(
        "Numéro court", "Les messages vers un numéro court peuvent être surtaxés. Envoyer ?",
        "Envoyer", onSend, { confirmShort = false },
    )
}
