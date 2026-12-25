package ci.optimum.razrmessages.core

/** Dossier local d'une conversation. Mutuellement exclusifs. */
enum class Folder { INBOX, ARCHIVE, SPAM, TRASH }

enum class Filter(val label: String) {
    ALL("Tout"), UNREAD("Non lus"), DRAFTS("Brouillons"),
    SPAM("Indésirables"), ARCHIVE("Archives"), TRASH("Corbeille")
}

enum class Box { INCOMING, OUTGOING }

enum class SendState { NONE, SENDING, SENT, DELIVERED, FAILED, PARTIAL, UNCONFIRMED }

data class SimLine(val subId: Int, val slot: Int, val label: String)

data class Attachment(val uri: String, val mime: String, val name: String)

data class Message(
    /** Identifiant qualifié par type : « sms:12 », « mms:4 » ou « pending:3 ». */
    val key: String,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val box: Box,
    val read: Boolean,
    val state: SendState = SendState.NONE,
    val subId: Int = -1,
    val attachments: List<Attachment> = emptyList(),
    /** MMS annoncé mais pas encore téléchargé. */
    val pendingMms: Boolean = false,
)

data class ThreadMeta(
    val threadId: Long,
    val folder: Folder = Folder.INBOX,
    val favoriteRank: Int? = null,
    val draft: String = "",
    val subId: Int? = null,
)

data class Conversation(
    val threadId: Long,
    val recipients: List<String>,
    val title: String,
    val snippet: String,
    val date: Long,
    val unread: Int,
    val meta: ThreadMeta,
    val subId: Int = -1,
)
