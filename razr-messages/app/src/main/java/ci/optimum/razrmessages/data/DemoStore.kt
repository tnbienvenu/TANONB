package ci.optimum.razrmessages.data

import ci.optimum.razrmessages.core.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Mode démonstration : noms et messages fictifs, en mémoire, aucun SMS. */
class DemoStore(private val now: Long = System.currentTimeMillis()) : MessageStore {
    override val isDemo = true
    private val tick = MutableStateFlow(0)
    override val changes: Flow<Unit> = tick.map { }

    private val names = mapOf(1L to "Camille D.", 2L to "Équipe projet", 3L to "Aline K.", 4L to "InfoDemo", 5L to "Nicolas B.")
    private val numbers = mapOf(1L to "0700000001", 2L to "0700000002", 3L to "0700000003", 4L to "InfoDemo", 5L to "0700000005")
    private var next = 0
    private val all = mutableListOf<Message>()

    private fun add(thread: Long, body: String, box: Box, minutesAgo: Long, read: Boolean = true, state: SendState = SendState.NONE) {
        all += Message("sms:${++next}", thread, numbers.getValue(thread), body, now - minutesAgo * 60_000, box, read, state, 1 + (thread % 2).toInt())
    }

    init {
        add(1, "Bonjour, peux-tu confirmer la réunion ?", Box.INCOMING, 55)
        add(1, "Oui, demain à 10 h.", Box.OUTGOING, 50, state = SendState.DELIVERED)
        add(1, "Parfait, merci !", Box.INCOMING, 5, read = false)
        add(2, "Le document de travail est prêt.", Box.INCOMING, 40, read = false)
        add(3, "Bonne journée !", Box.OUTGOING, 1500, state = SendState.SENT)
        add(3, "Merci, à toi aussi.", Box.INCOMING, 1490)
        add(4, "Notification de démonstration : votre espace client est à jour.", Box.INCOMING, 1600, read = false)
        add(5, "Peux-tu confirmer la disponibilité ?", Box.INCOMING, 4000)
    }

    private fun thread(id: Long): RawThread {
        val m = all.filter { it.threadId == id }
        val last = m.maxBy { it.date }
        return RawThread(id, listOf(numbers.getValue(id)), names.getValue(id), last.body, last.date, m.count { !it.read }, last.subId)
    }

    override suspend fun threads() = all.map { it.threadId }.distinct().map(::thread)
    override suspend fun messages(threadId: Long) = all.filter { it.threadId == threadId }.sortedBy { it.date }
    override suspend fun search(query: String) = all.sortedByDescending { it.date }
        .map { thread(it.threadId) to it }
        .filter { (t, m) -> TextSearch.matches(query, t.title, m.address, m.body) }

    override suspend fun setRead(threadId: Long, read: Boolean) {
        val idx = all.indices.filter { all[it].threadId == threadId && all[it].box == Box.INCOMING }
        for (i in if (read) idx else idx.takeLast(1)) all[i] = all[i].copy(read = read)
        tick.value++
    }

    override suspend fun deleteThread(threadId: Long) { all.removeAll { it.threadId == threadId }; tick.value++ }
    override suspend fun threadIdFor(address: String): Long =
        numbers.entries.firstOrNull { Phone.normalize(it.value) == Phone.normalize(address) }?.key ?: 0L

    override suspend fun send(threadId: Long, recipients: List<String>, body: String, attachments: List<Attachment>, subId: Int) =
        "Mode démonstration : aucun message n'est envoyé."

    override suspend fun retryDownload(messageKey: String): String? = null
    override fun sims() = listOf(SimLine(1, 0, "SIM 1 (démo)"), SimLine(2, 1, "SIM 2 (démo)"))
    override fun defaultSmsSubId() = -1
    override suspend fun contacts(query: String) = numbers.entries
        .filter { it.key != 4L && TextSearch.matches(query, names.getValue(it.key), it.value) }
        .map { Contact(names.getValue(it.key), it.value, "Démo") }
}
