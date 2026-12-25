package ci.optimum.razrmessages.core

import java.text.Normalizer

object Phone {
    private val separators = Regex("[\\s().\\-\\u00a0]")
    private val numberShape = Regex("\\+?\\d{3,15}")

    /**
     * Forme de comparaison. Le numéro d'origine est toujours conservé pour l'envoi.
     * Les expéditeurs alphanumériques sont seulement mis en minuscules.
     * Côte d'Ivoire : +225 / 00225 sont ramenés au format local à 10 chiffres.
     */
    fun normalize(raw: String): String {
        val compact = raw.trim().replace(separators, "")
        if (!numberShape.matches(compact)) return raw.trim().lowercase()
        var n = if (compact.startsWith("00")) "+" + compact.drop(2) else compact
        if (n.startsWith("+225") && n.length == 14) n = n.drop(4)
        return n
    }

    /** Vrai pour un numéro (y compris code court) ; faux pour un nom d'expéditeur. */
    fun isReplyable(raw: String): Boolean = numberShape.matches(raw.trim().replace(separators, ""))

    fun isShortCode(raw: String): Boolean = isReplyable(raw) && normalize(raw).removePrefix("+").length <= 6

    fun dialable(raw: String): String = raw.trim().replace(separators, "")
}

object TextSearch {
    private val marks = Regex("\\p{Mn}+")

    /** Sans accents ni casse. */
    fun fold(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(marks, "").lowercase()

    fun matches(query: String, vararg fields: String): Boolean {
        val q = fold(query.trim())
        if (q.isEmpty()) return true
        if (fields.any { fold(it).contains(q) }) return true
        // Recherche de numéro indépendante des espaces et de l'indicatif.
        if (!Phone.isReplyable(q)) return false
        val n = Phone.normalize(q)
        return fields.any { Phone.isReplyable(it) && Phone.normalize(it).contains(n) }
    }
}

object Filters {
    fun matches(c: Conversation, f: Filter): Boolean {
        val folder = c.meta.folder
        return when (f) {
            Filter.ALL -> folder == Folder.INBOX
            Filter.UNREAD -> folder == Folder.INBOX && c.unread > 0
            Filter.DRAFTS -> folder == Folder.INBOX && c.meta.draft.isNotBlank()
            Filter.SPAM -> folder == Folder.SPAM
            Filter.ARCHIVE -> folder == Folder.ARCHIVE
            Filter.TRASH -> folder == Folder.TRASH
        }
    }

    fun favorites(all: List<Conversation>): List<Conversation> =
        all.filter { it.meta.folder == Folder.INBOX && it.meta.favoriteRank != null }
            .sortedBy { it.meta.favoriteRank }
}

object Favorites {
    const val MAX = 12

    /** Renvoie la nouvelle liste ordonnée, ou null si la limite est atteinte. */
    fun pin(current: List<Long>, id: Long): List<Long>? =
        if (id in current) current else if (current.size >= MAX) null else current + id

    fun move(current: List<Long>, id: Long, delta: Int): List<Long> {
        val from = current.indexOf(id)
        if (from < 0) return current
        val to = (from + delta).coerceIn(0, current.lastIndex)
        return current.toMutableList().apply { add(to, removeAt(from)) }
    }
}

object SimChoice {
    /**
     * SIM à utiliser, ou null si l'utilisateur doit choisir. Aucune bascule silencieuse :
     * une préférence devenue indisponible impose un nouveau choix.
     */
    fun resolve(active: List<SimLine>, preferred: Int?, systemDefault: Int): Int? {
        val ids = active.map { it.subId }
        return when {
            preferred != null -> preferred.takeIf { it in ids }
            ids.size == 1 -> ids.first()
            systemDefault in ids -> systemDefault
            else -> null
        }
    }
}

/** État d'un envoi multi-segments, un bit par segment. */
data class SendProgress(val parts: Int, val sent: Long = 0, val failed: Long = 0, val delivered: Long = 0) {
    private val full: Long get() = if (parts >= 64) -1L else (1L shl parts) - 1

    fun onSent(part: Int, ok: Boolean) =
        if (ok) copy(sent = sent or (1L shl part)) else copy(failed = failed or (1L shl part))

    fun onDelivered(part: Int) = copy(delivered = delivered or (1L shl part))

    val state: SendState
        get() = when {
            delivered == full -> SendState.DELIVERED
            sent == full -> SendState.SENT
            (sent or failed) != full -> SendState.SENDING
            sent == 0L -> SendState.FAILED
            else -> SendState.PARTIAL
        }

    val sentCount: Int get() = java.lang.Long.bitCount(sent)
}
