package ci.optimum.razrmessages

import ci.optimum.razrmessages.core.*
import org.junit.Assert.*
import org.junit.Test

/** Numéros entièrement fictifs. */
class RulesTest {
    @Test fun normalisationIvoirienne() {
        assertEquals("0700000001", Phone.normalize("+225 07 00 00 00 01"))
        assertEquals("0700000001", Phone.normalize("00225-0700000001"))
        assertEquals("+33100000000", Phone.normalize("+33 1 00 00 00 00"))
        assertEquals("infodemo", Phone.normalize("InfoDemo"))
    }

    @Test fun reponsePossible() {
        assertTrue(Phone.isReplyable("1234"))
        assertTrue(Phone.isShortCode("1234"))
        assertFalse(Phone.isReplyable("InfoDemo"))
        assertFalse(Phone.isShortCode("0700000001"))
    }

    @Test fun rechercheSansAccentsNiEspaces() {
        assertTrue(TextSearch.matches("reunion", "La Réunion de demain"))
        assertTrue(TextSearch.matches("07 00 00", "+2250700000001"))
        assertFalse(TextSearch.matches("absent", "Bonjour"))
    }

    private fun conv(id: Long, folder: Folder = Folder.INBOX, unread: Int = 0, draft: String = "", rank: Int? = null) =
        Conversation(id, listOf("070000000$id"), "Démo $id", "", id, unread, ThreadMeta(id, folder, rank, draft))

    @Test fun filtresExclusifs() {
        val all = listOf(conv(1, unread = 2), conv(2, Folder.SPAM, unread = 1), conv(3, Folder.TRASH, draft = "x"), conv(4, Folder.ARCHIVE, rank = 0))
        fun ids(f: Filter) = all.filter { Filters.matches(it, f) }.map { it.threadId }
        assertEquals(listOf(1L), ids(Filter.ALL))
        assertEquals(listOf(1L), ids(Filter.UNREAD))
        assertEquals(emptyList<Long>(), ids(Filter.DRAFTS))
        assertEquals(listOf(2L), ids(Filter.SPAM))
        assertEquals(listOf(3L), ids(Filter.TRASH))
        assertEquals(emptyList<Conversation>(), Filters.favorites(all))
    }

    @Test fun favorisLimitesEtOrdonnes() {
        val full = (1L..12L).toList()
        assertNull(Favorites.pin(full, 13))
        assertEquals(listOf(2L, 1L, 3L), Favorites.move(listOf(1, 2, 3), 2, -1))
        assertEquals(listOf(1L, 2L, 3L), Favorites.move(listOf(1, 2, 3), 1, -1))
    }

    @Test fun aucuneBasculeDeSim() {
        val sims = listOf(SimLine(1, 0, "A"), SimLine(2, 1, "B"))
        assertNull(SimChoice.resolve(sims, null, -1))
        assertEquals(2, SimChoice.resolve(sims, null, 2))
        assertNull(SimChoice.resolve(sims, 3, 1))
        assertEquals(1, SimChoice.resolve(sims.take(1), null, -1))
        assertNull(SimChoice.resolve(emptyList(), null, 1))
    }

    @Test fun etatsMultipart() {
        val p = SendProgress(3)
        assertEquals(SendState.SENDING, p.onSent(0, true).state)
        val partiel = p.onSent(0, true).onSent(1, false).onSent(2, true)
        assertEquals(SendState.PARTIAL, partiel.state)
        assertEquals(2, partiel.sentCount)
        assertEquals(SendState.FAILED, p.onSent(0, false).onSent(1, false).onSent(2, false).state)
        val sent = p.onSent(0, true).onSent(1, true).onSent(2, true)
        assertEquals(SendState.SENT, sent.state)
        assertEquals(SendState.SENT, sent.onDelivered(0).state)
        assertEquals(SendState.DELIVERED, sent.onDelivered(0).onDelivered(1).onDelivered(2).state)
    }
}
