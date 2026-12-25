package ci.optimum.razrmessages.data

import ci.optimum.razrmessages.core.*
import kotlinx.coroutines.flow.Flow

data class RawThread(
    val threadId: Long,
    val recipients: List<String>,
    val title: String,
    val snippet: String,
    val date: Long,
    val unread: Int,
    val subId: Int,
)

data class Contact(val name: String, val number: String, val type: String)

/** Source des messages : le téléphone ([TelephonyStore]) ou des données fictives ([DemoStore]). */
interface MessageStore {
    val isDemo: Boolean
    val changes: Flow<Unit>
    suspend fun threads(): List<RawThread>
    suspend fun messages(threadId: Long): List<Message>
    suspend fun search(query: String): List<Pair<RawThread, Message>>
    suspend fun setRead(threadId: Long, read: Boolean)
    /** Effacement définitif : à n'appeler qu'après confirmation explicite. */
    suspend fun deleteThread(threadId: Long)
    suspend fun threadIdFor(address: String): Long
    /** @return null en cas de prise en charge, sinon le motif du refus. */
    suspend fun send(threadId: Long, recipients: List<String>, body: String, attachments: List<Attachment>, subId: Int): String?
    suspend fun retryDownload(messageKey: String): String?
    fun sims(): List<SimLine>
    fun defaultSmsSubId(): Int
    suspend fun contacts(query: String): List<Contact>
}
