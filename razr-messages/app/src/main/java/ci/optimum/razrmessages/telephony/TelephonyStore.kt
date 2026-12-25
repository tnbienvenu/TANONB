package ci.optimum.razrmessages.telephony

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.provider.Telephony.Sms
import android.telephony.SubscriptionManager
import ci.optimum.razrmessages.core.*
import ci.optimum.razrmessages.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext

internal val MMS_URI: Uri = Uri.parse("content://mms")
internal val MMS_PART_URI: Uri = Uri.parse("content://mms/part")
internal const val PDU_FROM = 137
internal const val PDU_TO = 151

private const val UNCONFIRMED_AFTER = 5 * 60_000L

internal inline fun Context.forEachRow(
    uri: Uri, projection: Array<String>, selection: String? = null, args: Array<String>? = null,
    order: String? = null, block: (Cursor) -> Unit,
) {
    contentResolver.query(uri, projection, selection, args, order)?.use { while (it.moveToNext()) block(it) }
}

/** Lecture et écriture du stockage SMS/MMS Android. Sans rôle SMS actif, ne renvoie rien. */
class TelephonyStore(private val context: Context) : MessageStore {
    override val isDemo = false
    private val db = AppDatabase.get(context)
    val contacts = ContactResolver(context)
    private val mmsAddresses = HashMap<Long, String>()

    @OptIn(FlowPreview::class)
    override val changes: Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        val registered = runCatching {
            context.contentResolver.registerContentObserver(Uri.parse("content://mms-sms/"), true, observer)
        }.isSuccess
        // SIM insérée, retirée, ou retour du mode avion.
        val subscriptions = context.getSystemService(SubscriptionManager::class.java)
        val simListener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
            override fun onSubscriptionsChanged() { trySend(Unit) }
        }
        val listening = runCatching { subscriptions.addOnSubscriptionsChangedListener(simListener) }.isSuccess
        trySend(Unit)
        awaitClose {
            if (registered) context.contentResolver.unregisterContentObserver(observer)
            if (listening) subscriptions.removeOnSubscriptionsChangedListener(simListener)
        }
    }.debounce(200)

    /** Messages de tous les fils ou d'un seul, sans copie locale. */
    private suspend fun load(threadId: Long?): List<Message> {
        if (!Role.canAccess(context)) return emptyList()
        val dao = db.dao()
        val progress = dao.progress().associate { it.messageKey to it.toProgress() }
        val now = System.currentTimeMillis()
        val result = ArrayList<Message>()

        context.forEachRow(
            Sms.CONTENT_URI,
            arrayOf(Sms._ID, Sms.THREAD_ID, Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.TYPE, Sms.READ, Sms.STATUS, Sms.SUBSCRIPTION_ID),
            threadId?.let { "${Sms.THREAD_ID} = ?" }, threadId?.let { arrayOf(it.toString()) },
        ) { c ->
            val type = c.getInt(5)
            if (type == Sms.MESSAGE_TYPE_DRAFT) return@forEachRow
            val key = "sms:${c.getLong(0)}"
            val date = c.getLong(4)
            val incoming = type == Sms.MESSAGE_TYPE_INBOX
            var state = when {
                incoming -> SendState.NONE
                type == Sms.MESSAGE_TYPE_FAILED -> SendState.FAILED
                type == Sms.MESSAGE_TYPE_OUTBOX || type == Sms.MESSAGE_TYPE_QUEUED -> SendState.SENDING
                c.getInt(7) == Sms.STATUS_COMPLETE -> SendState.DELIVERED
                else -> SendState.SENT
            }
            progress[key]?.let { if (!incoming) state = it.state }
            if (state == SendState.SENDING && now - date > UNCONFIRMED_AFTER) state = SendState.UNCONFIRMED
            result += Message(
                key, c.getLong(1), c.getString(2).orEmpty(), c.getString(3).orEmpty(), date,
                if (incoming) Box.INCOMING else Box.OUTGOING, c.getInt(6) != 0, state,
                if (c.isNull(8)) -1 else c.getInt(8),
            )
        }
        loadMms(threadId, progress, now, result)

        for (p in dao.pending()) {
            if (threadId != null && p.threadId != threadId) continue
            result += Message(
                "pending:${p.id}", p.threadId, p.address, p.error ?: "MMS en cours de téléchargement",
                p.date, Box.INCOMING, true, subId = p.subId, pendingMms = true,
            )
        }
        return result
    }

    private fun loadMms(threadId: Long?, progress: Map<String, SendProgress>, now: Long, out: MutableList<Message>) {
        class Row(val id: Long, val thread: Long, val date: Long, val box: Int, val read: Boolean, val sub: Int, val subject: String)
        val rows = ArrayList<Row>()
        context.forEachRow(
            MMS_URI, arrayOf("_id", "thread_id", "date", "msg_box", "read", "sub_id", "sub", "m_type"),
            threadId?.let { "thread_id = ?" }, threadId?.let { arrayOf(it.toString()) },
        ) { c ->
            val type = c.getInt(7)
            if (type != 128 && type != 132 || c.getInt(3) == 3) return@forEachRow
            rows += Row(c.getLong(0), c.getLong(1), c.getLong(2) * 1000, c.getInt(3), c.getInt(4) != 0,
                if (c.isNull(5)) -1 else c.getInt(5), decodeSubject(c.getString(6)))
        }
        if (rows.isEmpty()) return

        val texts = HashMap<Long, StringBuilder>()
        val files = HashMap<Long, MutableList<Attachment>>()
        val selection = if (rows.size <= 500) "mid IN (${rows.joinToString(",") { it.id.toString() }})" else null
        context.forEachRow(MMS_PART_URI, arrayOf("_id", "mid", "ct", "text", "cl", "name"), selection) { c ->
            val mid = c.getLong(1)
            val mime = c.getString(2).orEmpty()
            when (mime) {
                "application/smil" -> Unit
                "text/plain" -> texts.getOrPut(mid) { StringBuilder() }.apply {
                    if (isNotEmpty()) append('\n')
                    append(c.getString(3).orEmpty())
                }
                else -> files.getOrPut(mid) { mutableListOf() } += Attachment(
                    "content://mms/part/${c.getLong(0)}", mime, c.getString(4) ?: c.getString(5) ?: "pièce jointe",
                )
            }
        }

        for (r in rows) {
            val incoming = r.box == 1
            val key = "mms:${r.id}"
            var state = when (r.box) {
                1 -> SendState.NONE
                2 -> SendState.SENT
                5 -> SendState.FAILED
                else -> SendState.SENDING
            }
            progress[key]?.let { if (!incoming) state = it.state }
            if (state == SendState.SENDING && now - r.date > UNCONFIRMED_AFTER) state = SendState.UNCONFIRMED
            val body = listOf(r.subject, texts[r.id]?.toString().orEmpty()).filter { it.isNotBlank() }.joinToString("\n")
            out += Message(key, r.thread, mmsAddress(r.id, incoming), body, r.date,
                if (incoming) Box.INCOMING else Box.OUTGOING, r.read, state, r.sub, files[r.id].orEmpty())
        }
    }

    /** Le fournisseur renvoie le sujet UTF-8 comme des octets Latin-1. */
    private fun decodeSubject(s: String?): String =
        if (s == null) "" else String(s.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)

    private fun mmsAddress(id: Long, incoming: Boolean): String = synchronized(mmsAddresses) {
        mmsAddresses.getOrPut(id) {
            var found = ""
            context.forEachRow(Uri.parse("content://mms/$id/addr"), arrayOf("address"), "type = ${if (incoming) PDU_FROM else PDU_TO}") {
                if (found.isEmpty()) found = it.getString(0).orEmpty()
            }
            found
        }
    }

    /** Numéros d'un fil, lus dans la table des adresses du système. */
    private fun recipientsByThread(): Map<Long, List<String>> {
        val addresses = HashMap<String, String>()
        val result = HashMap<Long, List<String>>()
        runCatching {
            context.forEachRow(Uri.parse("content://mms-sms/canonical-addresses"), arrayOf("_id", "address")) {
                addresses[it.getString(0)] = it.getString(1).orEmpty()
            }
            context.forEachRow(
                Telephony.Threads.CONTENT_URI.buildUpon().appendQueryParameter("simple", "true").build(),
                arrayOf("_id", "recipient_ids"),
            ) { c ->
                result[c.getLong(0)] = c.getString(1).orEmpty().split(' ').mapNotNull { addresses[it] }
            }
        }
        return result
    }

    private fun summarize(messages: List<Message>): List<RawThread> {
        val recipients = recipientsByThread()
        return messages.groupBy { it.threadId }.map { (id, list) ->
            val last = list.maxBy { it.date }
            val to = recipients[id]?.takeIf { it.isNotEmpty() } ?: listOf(last.address)
            RawThread(
                id, to, to.joinToString { contacts.name(it) },
                last.body.ifBlank { if (last.attachments.isNotEmpty()) "Pièce jointe" else "" },
                last.date, list.count { !it.read && it.box == Box.INCOMING }, last.subId,
            )
        }
    }

    override suspend fun threads() = withContext(Dispatchers.IO) { summarize(load(null)) }

    override suspend fun messages(threadId: Long) = withContext(Dispatchers.IO) { load(threadId).sortedBy { it.date } }

    override suspend fun search(query: String) = withContext(Dispatchers.IO) {
        val all = load(null)
        val threads = summarize(all).associateBy { it.threadId }
        all.sortedByDescending { it.date }.asSequence()
            .mapNotNull { m -> threads[m.threadId]?.let { it to m } }
            .filter { (t, m) -> TextSearch.matches(query, t.title, m.address, m.body) }
            .take(200).toList()
    }

    override suspend fun setRead(threadId: Long, read: Boolean): Unit = withContext(Dispatchers.IO) {
        if (!Role.canAccess(context)) return@withContext
        val values = ContentValues().apply { put("read", if (read) 1 else 0); if (read) put("seen", 1) }
        val args = arrayOf(threadId.toString())
        if (read) {
            context.contentResolver.update(Sms.CONTENT_URI, values, "thread_id = ? AND read = 0", args)
            context.contentResolver.update(MMS_URI, values, "thread_id = ? AND read = 0", args)
        } else {
            // « Marquer non lu » ne porte que sur le dernier message reçu.
            val last = load(threadId).filter { it.box == Box.INCOMING && !it.pendingMms }.maxByOrNull { it.date }
                ?: return@withContext
            val (kind, id) = last.key.split(':')
            val base = if (kind == "sms") Sms.CONTENT_URI else MMS_URI
            context.contentResolver.update(ContentUris.withAppendedId(base, id.toLong()), values, null, null)
        }
    }

    override suspend fun deleteThread(threadId: Long): Unit = withContext(Dispatchers.IO) {
        if (!Role.canAccess(context)) return@withContext
        val args = arrayOf(threadId.toString())
        context.contentResolver.delete(Sms.CONTENT_URI, "thread_id = ?", args)
        context.contentResolver.delete(MMS_URI, "thread_id = ?", args)
        db.dao().deletePendingOfThread(threadId)
    }

    override suspend fun threadIdFor(address: String): Long = withContext(Dispatchers.IO) {
        if (!Role.canAccess(context)) 0L else Telephony.Threads.getOrCreateThreadId(context, address)
    }

    override suspend fun send(threadId: Long, recipients: List<String>, body: String, attachments: List<Attachment>, subId: Int): String? =
        Sender(context).send(threadId, recipients, body, attachments, subId)

    override suspend fun retryDownload(messageKey: String): String? =
        MmsTransport(context).download(messageKey.substringAfter(':').toLong())

    override fun sims() = if (Role.canAccess(context)) Sims.active(context) else emptyList()
    override fun defaultSmsSubId() = SubscriptionManager.getDefaultSmsSubscriptionId()
    override suspend fun contacts(query: String) = withContext(Dispatchers.IO) { contacts.search(query) }
}
