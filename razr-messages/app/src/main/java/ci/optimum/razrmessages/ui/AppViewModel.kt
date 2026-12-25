package ci.optimum.razrmessages.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import ci.optimum.razrmessages.core.*
import ci.optimum.razrmessages.data.*
import ci.optimum.razrmessages.notify.Notifications
import ci.optimum.razrmessages.telephony.MmsTransport
import ci.optimum.razrmessages.telephony.Role
import ci.optimum.razrmessages.telephony.TelephonyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Inbox : Screen
    data class Thread(val id: Long, val highlight: String? = null) : Screen
    data object Compose : Screen
    data object Settings : Screen
}

enum class Access { NO_ROLE, NO_PERMISSION, READY, DEMO }

/** Action proposée après un déplacement, pour l'annuler. */
class Notice(val text: String, val undo: (suspend () -> Unit)? = null)

class AppViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    val prefs = Settings(app)
    private val realStore by lazy { TelephonyStore(app) }
    private val realMeta by lazy { RoomMetaStore(AppDatabase.get(app)) }
    var store: MessageStore? by mutableStateOf(null); private set
    private var meta: MetaStore = MemoryMetaStore()
    private var watcher: Job? = null

    var access by mutableStateOf(Access.NO_ROLE); private set
    var screen by mutableStateOf(restore()); private set
    var loading by mutableStateOf(false); private set
    var conversations by mutableStateOf(emptyList<Conversation>()); private set
    var messages by mutableStateOf(emptyList<Message>()); private set
    var blocked by mutableStateOf(emptySet<String>()); private set
    var filter by mutableStateOf(Filter.ALL); private set
    var query by mutableStateOf(""); private set
    var results by mutableStateOf(emptyList<Pair<Conversation, Message>>()); private set
    var selection by mutableStateOf(emptySet<Long>())
    var notice by mutableStateOf<Notice?>(null)
    var sims by mutableStateOf(emptyList<SimLine>()); private set
    var chosenSim by mutableStateOf<Int?>(null); private set
    var draft by mutableStateOf(""); private set
    var recipient by mutableStateOf(prefs.newRecipient); private set
    var newBody by mutableStateOf(prefs.newBody); private set
    var attachments by mutableStateOf(emptyList<Attachment>()); private set
    var suggestions by mutableStateOf(emptyList<Contact>()); private set
    var sending by mutableStateOf(false); private set
    var theme by mutableStateOf(prefs.theme); private set

    /** Faux quand l'application n'est pas à l'écran : rien ne doit alors passer en « lu ». */
    private var visible = false

    fun setVisible(value: Boolean) {
        visible = value
        if (value && store != null) viewModelScope.launch { refresh() }
    }

    private val refreshLock = Mutex()
    private var searchJob: Job? = null

    private fun restore(): Screen = when (val s = saved.get<String>("screen")) {
        null, "inbox" -> Screen.Inbox
        "new" -> Screen.Compose
        "settings" -> Screen.Settings
        else -> Screen.Thread(s.toLong())
    }

    private fun go(s: Screen) {
        screen = s
        saved["screen"] = when (s) {
            Screen.Inbox -> "inbox"
            Screen.Compose -> "new"
            Screen.Settings -> "settings"
            is Screen.Thread -> s.id.toString()
        }
    }

    // ---- Accès ----

    fun refreshAccess() {
        if (access == Access.DEMO) return
        val context = getApplication<Application>()
        val next = when {
            !Role.isHeld(context) -> Access.NO_ROLE
            !Role.canAccess(context) -> Access.NO_PERMISSION
            else -> Access.READY
        }
        if (next == Access.READY) {
            realStore.contacts.clear()
            access = next
            if (store == null) attach(realStore, realMeta) else viewModelScope.launch { refresh() }
        } else {
            // Rôle perdu : plus aucune donnée sensible affichée.
            if (access == Access.READY) Notifications.cancelAll(context)
            detach()
            access = next
        }
    }

    /** Revérifie quelques secondes après l'attribution du rôle. */
    fun awaitAccess(onStillRefused: () -> Unit = {}) {
        viewModelScope.launch {
            repeat(20) {
                refreshAccess()
                if (access != Access.NO_ROLE) return@launch
                delay(500)
            }
            onStillRefused()
        }
    }

    fun startDemo() {
        detach()
        access = Access.DEMO
        go(Screen.Inbox)
        recipient = ""; newBody = "" // aucun brouillon réel visible en démonstration
        attach(DemoStore(), MemoryMetaStore())
        viewModelScope.launch {
            meta.update(1) { it.copy(favoriteRank = 0) }
            meta.update(2) { it.copy(favoriteRank = 1) }
            meta.update(3) { it.copy(favoriteRank = 2) }
            meta.update(5) { it.copy(draft = "Je te confirme dans la journée.") }
        }
    }

    fun leaveDemo() {
        detach()
        access = Access.NO_ROLE
        recipient = prefs.newRecipient; newBody = prefs.newBody
        go(Screen.Inbox)
        refreshAccess()
    }

    private fun attach(s: MessageStore, m: MetaStore) {
        store = s
        meta = m
        loading = true
        watcher = viewModelScope.launch { combine(s.changes, m.changes) { _, _ -> }.collect { refresh() } }
    }

    private fun detach() {
        watcher?.cancel()
        searchJob?.cancel()
        store = null
        conversations = emptyList(); messages = emptyList(); results = emptyList()
        selection = emptySet(); suggestions = emptyList(); query = ""; draft = ""
    }

    private suspend fun refresh() = refreshLock.withLock {
        val s = store ?: return@withLock
        try {
            val metas = meta.all()
            val threads = s.threads()
            val list = threads.map { t ->
                Conversation(t.threadId, t.recipients, t.title, t.snippet, t.date, t.unread,
                    metas[t.threadId] ?: ThreadMeta(t.threadId), t.subId)
            }.sortedByDescending { it.date }
            val current = screen
            val msgs = if (current is Screen.Thread) s.messages(current.id) else emptyList()
            sims = s.sims()
            blocked = meta.blocked()
            if (store !== s) return@withLock
            conversations = list
            messages = msgs
            if (current is Screen.Thread) {
                if (chosenSim == null) resolveSim(current.id)
                if (visible && msgs.any { !it.read && it.box == Box.INCOMING }) {
                    s.setRead(current.id, true)
                    Notifications.cancel(getApplication(), current.id)
                }
            } else if (chosenSim == null) resolveSim(null)
        } catch (e: SecurityException) {
            refreshAccess()
        } finally {
            loading = false
        }
    }

    private suspend fun resolveSim(threadId: Long?) {
        val preferred = threadId?.let { meta.all()[it]?.subId }
        chosenSim = SimChoice.resolve(sims, preferred, store?.defaultSmsSubId() ?: -1)
    }

    // ---- Navigation ----

    fun openThread(id: Long, highlight: String? = null) {
        selection = emptySet()
        attachments = emptyList()
        chosenSim = null
        messages = emptyList()
        draft = ""
        go(Screen.Thread(id, highlight))
        viewModelScope.launch {
            val stored = meta.all()[id]?.draft.orEmpty()
            if (draft.isEmpty()) draft = stored // ne pas écraser une saisie déjà commencée
            refresh()
        }
    }

    fun compose(to: String = "", body: String = "") {
        if (to.isNotBlank()) editRecipient(to)
        if (body.isNotBlank()) editNewBody(body)
        attachments = emptyList()
        chosenSim = null
        go(Screen.Compose)
        viewModelScope.launch { resolveSim(null) }
    }

    fun settings() = go(Screen.Settings)

    fun back() {
        attachments = emptyList()
        suggestions = emptyList()
        messages = emptyList()
        chosenSim = null
        draft = ""
        go(Screen.Inbox)
    }

    // ---- Recherche et filtres ----

    fun selectFilter(f: Filter) { filter = f; selection = emptySet(); setSearch("") }

    fun setSearch(q: String) {
        query = q
        searchJob?.cancel()
        results = emptyList()
        if (q.isBlank()) return
        searchJob = viewModelScope.launch {
            delay(250)
            val s = store ?: return@launch
            val byId = conversations.associateBy { it.threadId }
            results = s.search(q).mapNotNull { (t, m) ->
                byId[t.threadId]?.takeIf { it.meta.folder != Folder.TRASH }?.let { it to m }
            }
        }
    }

    // ---- Saisie ----

    fun editDraft(text: String) {
        draft = text
        val id = (screen as? Screen.Thread)?.id ?: return
        val m = meta
        viewModelScope.launch { m.update(id) { it.copy(draft = text) } }
    }

    fun editRecipient(value: String) {
        recipient = value
        if (access != Access.DEMO) prefs.newRecipient = value
        viewModelScope.launch {
            suggestions = if (value.length >= 2) store?.contacts(value).orEmpty() else emptyList()
        }
    }

    fun pickContact(c: Contact) { editRecipient(Phone.dialable(c.number)); suggestions = emptyList() }

    fun editNewBody(value: String) {
        newBody = value
        if (access != Access.DEMO) prefs.newBody = value
    }

    fun discardNew() { editRecipient(""); editNewBody(""); back() }

    fun attach(uri: Uri) {
        val context = getApplication<Application>()
        if (uri.scheme != "content" || attachments.size >= 5) return
        viewModelScope.launch {
            val a = withContext(Dispatchers.IO) {
                runCatching {
                    Attachment(uri.toString(), context.contentResolver.getType(uri) ?: "application/octet-stream",
                        MmsTransport(context).displayName(uri))
                }.getOrNull()
            }
            if (a == null) notice = Notice("Fichier illisible.") else attachments = attachments + a
        }
    }

    fun removeAttachment(a: Attachment) { attachments = attachments - a }

    fun chooseSim(subId: Int) {
        chosenSim = subId
        val id = (screen as? Screen.Thread)?.id ?: return
        viewModelScope.launch { meta.update(id) { it.copy(subId = subId) } }
    }

    // ---- Envoi : uniquement sur action explicite ----

    fun sendInThread() {
        val id = (screen as? Screen.Thread)?.id ?: return
        val c = conversations.firstOrNull { it.threadId == id } ?: return
        dispatch(id, c.recipients, draft) { editDraft("") }
    }

    fun sendNew() {
        val to = Phone.dialable(recipient)
        if (!Phone.isReplyable(recipient)) { notice = Notice("Saisissez un numéro valide."); return }
        dispatch(0, listOf(to), newBody) {
            val s = store ?: return@dispatch
            val id = s.threadIdFor(to)
            editRecipient(""); editNewBody("")
            if (id > 0) openThread(id) else back()
        }
    }

    private fun dispatch(threadId: Long, to: List<String>, body: String, onSuccess: suspend () -> Unit) {
        val s = store ?: return
        val sim = chosenSim
        if (sim == null) { notice = Notice("Choisissez d'abord une SIM."); return }
        if (sending) return
        sending = true
        val files = attachments
        viewModelScope.launch {
            val error = s.send(threadId, to, body, files, sim)
            sending = false
            if (error != null) notice = Notice(error) else { attachments = emptyList(); onSuccess() }
        }
    }

    fun retryDownload(m: Message) {
        viewModelScope.launch { store?.retryDownload(m.key)?.let { notice = Notice(it) } }
    }

    // ---- Organisation ----

    private fun conversation(id: Long) = conversations.firstOrNull { it.threadId == id }

    fun markRead(ids: Set<Long>, read: Boolean) {
        selection = emptySet()
        viewModelScope.launch { ids.forEach { store?.setRead(it, read) }; refresh() }
    }

    fun move(ids: Set<Long>, folder: Folder) {
        selection = emptySet()
        val before = ids.associateWith { conversation(it)?.meta?.folder ?: Folder.INBOX }
        val m = meta
        viewModelScope.launch {
            ids.forEach { id -> m.update(id) { it.copy(folder = folder) } }
            val where = when (folder) {
                Folder.INBOX -> "Restauré"
                Folder.ARCHIVE -> "Archivé"
                Folder.SPAM -> "Classé indésirable"
                Folder.TRASH -> "Déplacé dans la corbeille"
            }
            notice = Notice(where) { before.forEach { (id, f) -> m.update(id) { it.copy(folder = f) } } }
        }
    }

    /** Blocage local : le fil passe en indésirable et ne notifie plus. */
    fun setBlocked(address: String, value: Boolean) {
        val m = meta
        viewModelScope.launch {
            m.setBlocked(Phone.normalize(address), value)
            notice = Notice(if (value) "Expéditeur bloqué localement" else "Expéditeur débloqué")
        }
    }

    fun undo(n: Notice) { viewModelScope.launch { n.undo?.invoke() } }

    fun deleteForever(ids: Set<Long>) {
        selection = emptySet()
        val s = store ?: return
        viewModelScope.launch {
            ids.forEach { s.deleteThread(it); meta.delete(it) }
            if ((screen as? Screen.Thread)?.id in ids) back()
            refresh()
        }
    }

    private fun favoriteIds() =
        conversations.filter { it.meta.favoriteRank != null }.sortedBy { it.meta.favoriteRank }.map { it.threadId }

    private fun saveFavorites(ids: List<Long>, removed: Set<Long> = emptySet()) {
        val m = meta
        viewModelScope.launch {
            ids.forEachIndexed { rank, id -> m.update(id) { it.copy(favoriteRank = rank) } }
            removed.forEach { id -> m.update(id) { it.copy(favoriteRank = null) } }
        }
    }

    fun togglePin(ids: Set<Long>) {
        selection = emptySet()
        var order = favoriteIds()
        if (ids.all { it in order }) return saveFavorites(order - ids, ids)
        for (id in ids) order = Favorites.pin(order, id)
            ?: return run { notice = Notice("Maximum ${Favorites.MAX} favoris.") }
        saveFavorites(order)
    }

    fun moveFavorite(id: Long, delta: Int) = saveFavorites(Favorites.move(favoriteIds(), id, delta))

    // ---- Préférences ----

    fun setThemeMode(mode: ThemeMode) { prefs.theme = mode; theme = mode }

    init {
        refreshAccess()
        (screen as? Screen.Thread)?.let { openThread(it.id) }
    }
}
