package ci.optimum.razrmessages.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ci.optimum.razrmessages.core.*

@Composable
fun InboxScreen(vm: AppViewModel, short: Boolean) {
    val selecting = vm.selection.isNotEmpty()
    val visible = vm.conversations.filter { Filters.matches(it, vm.filter) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (selecting) SelectionBar(vm, visible) else TitleBar(vm)
            if (!short) SearchField(vm)
            var searching by remember { mutableStateOf(false) }
            if (short) {
                if (searching || vm.query.isNotEmpty()) SearchField(vm)
                else TextButton(onClick = { searching = true }) { Text("Rechercher") }
            }
            if (vm.query.isNotEmpty()) SearchResults(vm)
            else {
                val favorites = Filters.favorites(vm.conversations)
                if (!short && !selecting && vm.filter == Filter.ALL && favorites.isNotEmpty()) FavoriteRail(vm, favorites)
                FilterRow(vm)
                when {
                    vm.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    visible.isEmpty() -> Empty(
                        if (vm.filter == Filter.ALL) "Aucune conversation." else "Aucune conversation dans « ${vm.filter.label} ».",
                    )
                    else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                        if (vm.filter == Filter.TRASH) item {
                            Text(
                                "Messages masqués dans cette application seulement. Ils restent sur le téléphone tant que " +
                                    "vous ne les supprimez pas définitivement. Aucune purge automatique.",
                                Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        items(visible, key = { it.threadId }) { c -> ThreadRow(vm, c) }
                    }
                }
            }
        }
        if (!selecting) ExtendedFloatingActionButton(
            onClick = { vm.compose() },
            icon = { Icon(Icons.Filled.Edit, null) },
            text = { Text("Nouveau") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
}

@Composable
private fun Empty(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) { Text(text, textAlign = TextAlign.Center) }
}

@Composable
private fun TitleBar(vm: AppViewModel) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Messages", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
        Box {
            IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "Menu") }
            DropdownMenu(open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text("Réglages") }, onClick = { open = false; vm.settings() })
                DropdownMenuItem(text = { Text("Indésirables") }, onClick = { open = false; vm.selectFilter(Filter.SPAM) })
                DropdownMenuItem(text = { Text("Corbeille") }, onClick = { open = false; vm.selectFilter(Filter.TRASH) })
            }
        }
    }
}

@Composable
private fun SelectionBar(vm: AppViewModel, visible: List<Conversation>) {
    var confirm by remember { mutableStateOf(false) }
    val ids = vm.selection
    val trash = vm.filter == Filter.TRASH
    Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.selection = emptySet() }) { Icon(Icons.Filled.Close, "Annuler la sélection") }
            Text("${ids.size} sélectionné(s)", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { vm.selection = visible.map { it.threadId }.toSet() }) { Text("Tout") }
        }
        val actions = buildList<Pair<String, () -> Unit>> {
            add("Lu" to { vm.markRead(ids, true) })
            add("Non lu" to { vm.markRead(ids, false) })
            add("Épingler" to { vm.togglePin(ids) })
            if (vm.filter != Filter.ARCHIVE) add("Archiver" to { vm.move(ids, Folder.ARCHIVE) })
            if (vm.filter != Filter.SPAM) add("Indésirable" to { vm.move(ids, Folder.SPAM) })
            if (vm.filter in listOf(Filter.ARCHIVE, Filter.SPAM, Filter.TRASH)) add("Restaurer" to { vm.move(ids, Folder.INBOX) })
            if (!trash) add("Corbeille" to { vm.move(ids, Folder.TRASH) })
            if (trash) add("Supprimer définitivement" to { confirm = true })
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(actions, key = { it.first }) { (label, run) -> AssistChip(onClick = run, label = { Text(label) }) }
        }
    }
    if (confirm) ConfirmDialog(
        "Supprimer définitivement ?",
        "${ids.size} conversation(s) seront effacées du téléphone, pour toutes les applications. Action irréversible.",
        "Supprimer", { vm.deleteForever(ids) }, { confirm = false },
    )
}

@Composable
private fun SearchField(vm: AppViewModel) {
    OutlinedTextField(
        state = rememberSyncedText(vm.query, vm::setSearch),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        placeholder = { Text("Rechercher") }, lineLimits = TextFieldLineLimits.SingleLine, shape = CircleShape,
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = {
            if (vm.query.isNotEmpty()) IconButton(onClick = { vm.setSearch("") }) { Icon(Icons.Filled.Close, "Effacer la recherche") }
        },
    )
}

@Composable
private fun SearchResults(vm: AppViewModel) {
    if (vm.results.isEmpty()) return Empty("Aucun résultat.")
    LazyColumn(Modifier.fillMaxSize()) {
        items(vm.results, key = { it.second.key }) { (c, m) ->
            ListItem(
                modifier = Modifier.combinedClickable(onClick = { vm.openThread(c.threadId, m.key) }),
                leadingContent = { Avatar(c.title) },
                headlineContent = { Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(m.body, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                trailingContent = { Text(shortDate(m.date), style = MaterialTheme.typography.bodySmall) },
            )
        }
    }
}

@Composable
private fun FavoriteRail(vm: AppViewModel, favorites: List<Conversation>) {
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(favorites, key = { it.threadId }) { c ->
            var menu by remember { mutableStateOf(false) }
            Box {
                Column(
                    Modifier.width(76.dp)
                        .combinedClickable(
                            onClick = { vm.openThread(c.threadId) },
                            onLongClick = { menu = true }, onLongClickLabel = "Organiser ce favori",
                        )
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Favori ${c.title}" + if (c.unread > 0) ", ${c.unread} non lu(s)" else ""
                        }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BadgedBox(badge = { if (c.unread > 0) Badge { Text("${c.unread}") } }) { Avatar(c.title, 52.dp) }
                    Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Déplacer vers la gauche") }, onClick = { menu = false; vm.moveFavorite(c.threadId, -1) })
                    DropdownMenuItem(text = { Text("Déplacer vers la droite") }, onClick = { menu = false; vm.moveFavorite(c.threadId, 1) })
                    DropdownMenuItem(text = { Text("Désépingler") }, onClick = { menu = false; vm.togglePin(setOf(c.threadId)) })
                }
            }
        }
    }
}

@Composable
private fun FilterRow(vm: AppViewModel) {
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(Filter.entries) { f ->
            val count = if (f == Filter.ALL) 0 else vm.conversations.count { Filters.matches(it, f) }
            FilterChip(
                selected = vm.filter == f, onClick = { vm.selectFilter(f) },
                label = { Text(if (count > 0) "${f.label} $count" else f.label) },
            )
        }
    }
}

@Composable
private fun ThreadRow(vm: AppViewModel, c: Conversation) {
    val selecting = vm.selection.isNotEmpty()
    val isSelected = c.threadId in vm.selection
    fun toggle() { vm.selection = if (isSelected) vm.selection - c.threadId else vm.selection + c.threadId }
    val weight = if (c.unread > 0) FontWeight.Bold else FontWeight.Normal
    ListItem(
        modifier = Modifier
            .combinedClickable(
                onClick = { if (selecting) toggle() else vm.openThread(c.threadId) },
                onLongClick = { toggle() }, onLongClickLabel = "Sélectionner",
            )
            .semantics { if (selecting) selected = isSelected },
        colors = ListItemDefaults.colors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
        ),
        leadingContent = { if (selecting) Checkbox(isSelected, onCheckedChange = null) else Avatar(c.title) },
        headlineContent = { Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = weight) },
        supportingContent = {
            Text(
                if (c.meta.draft.isNotBlank()) "Brouillon : ${c.meta.draft}" else c.snippet,
                maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = weight,
            )
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(shortDate(c.date), style = MaterialTheme.typography.bodySmall)
                if (c.unread > 0) Badge(
                    Modifier.padding(top = 6.dp).semantics { contentDescription = "${c.unread} non lu(s)" },
                    containerColor = MaterialTheme.colorScheme.primary,
                ) { Text("${c.unread}") }
            }
        },
    )
}
