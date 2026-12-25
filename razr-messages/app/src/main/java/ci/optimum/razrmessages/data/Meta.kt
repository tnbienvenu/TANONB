package ci.optimum.razrmessages.data

import android.content.Context
import androidx.room.*
import ci.optimum.razrmessages.core.Folder
import ci.optimum.razrmessages.core.SendProgress
import ci.optimum.razrmessages.core.ThreadMeta
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Métadonnées locales uniquement : l'historique reste dans le stockage Android. */
@Entity(tableName = "thread_meta")
data class ThreadMetaRow(
    @PrimaryKey val threadId: Long,
    val folder: String,
    val favoriteRank: Int?,
    val draft: String,
    val subId: Int?,
    val trashedAt: Long?,
)

@Entity(tableName = "blocked")
data class BlockedRow(@PrimaryKey val address: String)

@Entity(tableName = "send_progress")
data class ProgressRow(@PrimaryKey val messageKey: String, val parts: Int, val sent: Long, val failed: Long, val delivered: Long) {
    fun toProgress() = SendProgress(parts, sent, failed, delivered)
}

@Entity(tableName = "pending_mms")
data class PendingMmsRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val location: String,
    val transactionId: String,
    val address: String,
    val threadId: Long,
    val date: Long,
    val subId: Int,
    val error: String? = null,
)

@Dao
abstract class MetaDao {
    @Query("SELECT * FROM thread_meta") abstract suspend fun metas(): List<ThreadMetaRow>
    @Query("SELECT * FROM thread_meta WHERE threadId = :id") abstract suspend fun meta(id: Long): ThreadMetaRow?
    @Upsert abstract suspend fun upsert(row: ThreadMetaRow)
    @Query("DELETE FROM thread_meta WHERE threadId = :id") abstract suspend fun deleteMeta(id: Long)

    @Query("SELECT address FROM blocked ORDER BY address") abstract suspend fun blocked(): List<String>
    @Upsert abstract suspend fun block(row: BlockedRow)
    @Query("DELETE FROM blocked WHERE address = :address") abstract suspend fun unblock(address: String)

    @Query("SELECT * FROM send_progress") abstract suspend fun progress(): List<ProgressRow>
    @Query("SELECT * FROM send_progress WHERE messageKey = :key") abstract suspend fun progress(key: String): ProgressRow?
    @Upsert abstract suspend fun upsert(row: ProgressRow)

    /** Lecture puis écriture atomiques : les accusés de segments arrivent en parallèle. */
    @Transaction
    open suspend fun updateProgress(key: String, change: (SendProgress) -> SendProgress): SendProgress? {
        val row = progress(key) ?: return null
        val p = change(row.toProgress())
        upsert(ProgressRow(key, p.parts, p.sent, p.failed, p.delivered))
        return p
    }

    @Query("SELECT * FROM pending_mms") abstract suspend fun pending(): List<PendingMmsRow>
    @Query("SELECT * FROM pending_mms WHERE id = :id") abstract suspend fun pending(id: Long): PendingMmsRow?
    @Query("SELECT COUNT(*) FROM pending_mms WHERE location = :location") abstract suspend fun countPending(location: String): Int
    @Insert abstract suspend fun insert(row: PendingMmsRow): Long
    @Query("UPDATE pending_mms SET error = :error WHERE id = :id") abstract suspend fun pendingError(id: Long, error: String?)
    @Query("DELETE FROM pending_mms WHERE id = :id") abstract suspend fun deletePending(id: Long)
    @Query("DELETE FROM pending_mms WHERE threadId = :threadId") abstract suspend fun deletePendingOfThread(threadId: Long)
}

@Database(entities = [ThreadMetaRow::class, BlockedRow::class, ProgressRow::class, PendingMmsRow::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): MetaDao

    companion object {
        @Volatile private var instance: AppDatabase? = null
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "meta.db")
                .build().also { instance = it }
        }
    }
}

/** Favoris, dossiers, brouillons, préférence SIM, blocage. */
interface MetaStore {
    val changes: Flow<Unit>
    suspend fun all(): Map<Long, ThreadMeta>
    suspend fun update(threadId: Long, change: (ThreadMeta) -> ThreadMeta)
    suspend fun delete(threadId: Long)
    suspend fun blocked(): Set<String>
    suspend fun setBlocked(address: String, blocked: Boolean)
}

class RoomMetaStore(private val db: AppDatabase) : MetaStore {
    private val dao = db.dao()
    override val changes: Flow<Unit> =
        db.invalidationTracker.createFlow("thread_meta", "blocked", "send_progress", "pending_mms").map { }

    private fun ThreadMetaRow.toMeta() =
        ThreadMeta(threadId, Folder.valueOf(folder), favoriteRank, draft, subId)

    override suspend fun all() = dao.metas().associate { it.threadId to it.toMeta() }

    override suspend fun update(threadId: Long, change: (ThreadMeta) -> ThreadMeta) = db.withTransaction {
        val old = dao.meta(threadId)
        val m = change(old?.toMeta() ?: ThreadMeta(threadId))
        val trashedAt = if (m.folder == Folder.TRASH) old?.trashedAt ?: System.currentTimeMillis() else null
        dao.upsert(ThreadMetaRow(threadId, m.folder.name, m.favoriteRank, m.draft, m.subId, trashedAt))
    }

    override suspend fun delete(threadId: Long) = dao.deleteMeta(threadId)
    override suspend fun blocked() = dao.blocked().toSet()
    override suspend fun setBlocked(address: String, blocked: Boolean) =
        if (blocked) dao.block(BlockedRow(address)) else dao.unblock(address)
}

/** Utilisé par le mode démonstration et les tests : rien n'est écrit sur disque. */
class MemoryMetaStore : MetaStore {
    private val metas = mutableMapOf<Long, ThreadMeta>()
    private val blocked = mutableSetOf<String>()
    private val tick = MutableStateFlow(0)
    override val changes: Flow<Unit> = tick.map { }
    override suspend fun all() = synchronized(metas) { metas.toMap() }
    override suspend fun update(threadId: Long, change: (ThreadMeta) -> ThreadMeta) {
        synchronized(metas) { metas[threadId] = change(metas[threadId] ?: ThreadMeta(threadId)) }
        tick.value++
    }
    override suspend fun delete(threadId: Long) { synchronized(metas) { metas.remove(threadId) }; tick.value++ }
    override suspend fun blocked() = blocked.toSet()
    override suspend fun setBlocked(address: String, blocked: Boolean) {
        if (blocked) this.blocked += address else this.blocked -= address
        tick.value++
    }
}
