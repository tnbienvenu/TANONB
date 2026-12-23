package com.tanonb.wifitel

import com.tanonb.wifitel.core.CallRecord
import com.tanonb.wifitel.core.IncomingMessage
import com.tanonb.wifitel.core.Target
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Message(
    val id: Long,
    val peerId: String,
    val peerName: String,
    val host: String,
    val outgoing: Boolean,
    val text: String,
    val timeMs: Long,
    val read: Boolean = true,
    val sending: Boolean = false,
    val error: String? = null,
)

/** Historique des appels et messages, gardé sur le téléphone. */
class Journal(private val file: File) {
    private val _calls = MutableStateFlow<List<CallRecord>>(emptyList())
    /** Du plus récent au plus ancien. */
    val calls: StateFlow<List<CallRecord>> = _calls

    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    /** Du plus ancien au plus récent. */
    val messages: StateFlow<List<Message>> = _messages

    private var lastId = 0L

    init {
        runCatching { load() }
    }

    @Synchronized
    fun addCall(record: CallRecord) {
        _calls.value = (listOf(record) + _calls.value).take(MAX_CALLS)
        save()
    }

    @Synchronized
    fun addReceived(message: IncomingMessage, read: Boolean) {
        add(Message(++lastId, message.peerId, message.peerName, message.host, false, message.text, now(), read))
    }

    @Synchronized
    fun addSending(to: Target, text: String): Long {
        val peerId = to.id.ifEmpty { to.host }
        add(Message(++lastId, peerId, to.name, to.host, true, text, now(), sending = true))
        return lastId
    }

    @Synchronized
    fun setResult(id: Long, error: String?) {
        _messages.value = _messages.value.map { if (it.id == id) it.copy(sending = false, error = error) else it }
        save()
    }

    @Synchronized
    fun markRead(peerId: String) {
        if (_messages.value.none { it.peerId == peerId && !it.read }) return
        _messages.value = _messages.value.map { if (it.peerId == peerId) it.copy(read = true) else it }
        save()
    }

    private fun add(message: Message) {
        _messages.value = (_messages.value + message).takeLast(MAX_MESSAGES)
        save()
    }

    private fun now() = System.currentTimeMillis()

    private fun save() {
        val calls = JSONArray(
            _calls.value.map {
                JSONObject()
                    .put("peerId", it.peerId).put("peerName", it.peerName).put("host", it.host)
                    .put("port", it.port).put("outgoing", it.outgoing).put("video", it.video)
                    .put("start", it.startedAtMs).put("duration", it.durationMs).put("reason", it.reason)
            },
        )
        val messages = JSONArray(
            _messages.value.map {
                JSONObject()
                    .put("id", it.id).put("peerId", it.peerId).put("peerName", it.peerName)
                    .put("host", it.host).put("outgoing", it.outgoing).put("text", it.text)
                    .put("time", it.timeMs).put("read", it.read).put("sending", it.sending)
                    .put("error", it.error)
            },
        )
        runCatching {
            // Écriture dans un fichier temporaire : une coupure ne détruit pas le journal.
            val temp = File(file.path + ".tmp")
            temp.writeText(JSONObject().put("calls", calls).put("messages", messages).toString())
            temp.renameTo(file)
        }
    }

    private fun load() {
        if (!file.exists()) return
        val root = JSONObject(file.readText())
        _calls.value = root.getJSONArray("calls").objects().map {
            CallRecord(
                it.getString("peerId"), it.getString("peerName"), it.getString("host"), it.getInt("port"),
                it.getBoolean("outgoing"), it.getBoolean("video"), it.getLong("start"),
                it.getLong("duration"), it.getString("reason"),
            )
        }
        _messages.value = root.getJSONArray("messages").objects().map {
            // Un envoi resté en cours à la fermeture de l'application a échoué.
            val interrupted = it.getBoolean("sending")
            Message(
                it.getLong("id"), it.getString("peerId"), it.getString("peerName"), it.getString("host"),
                it.getBoolean("outgoing"), it.getString("text"), it.getLong("time"), it.getBoolean("read"),
                error = if (interrupted) "Message non remis" else it.optString("error").ifEmpty { null },
            )
        }
        lastId = _messages.value.maxOfOrNull { it.id } ?: 0
    }

    private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)

    private companion object {
        const val MAX_CALLS = 200
        const val MAX_MESSAGES = 1_000
    }
}
