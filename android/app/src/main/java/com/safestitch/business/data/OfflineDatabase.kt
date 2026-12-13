package com.safestitch.business.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import java.io.File

// ========================================================================
// OFFLINE DATABASE START
// The small database on the phone for work saved without internet.
// ========================================================================

/**
 * A request waiting to reach the server: a chat message, an inspection, a hazard report.
 * [clientKey] is also sent to the server, which uses it to ignore a repeated delivery.
 */
@Entity(tableName = "outbox", indices = [Index(value = ["clientKey"], unique = true), Index("threadId")])
data class OutboxItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientKey: String,
    val kind: String,
    val method: String = "POST",
    val path: String,
    val body: String,
    /** JSON list of files to upload first: {path, name, mime, purpose, business, target}. */
    val files: String = "[]",
    val label: String,
    val threadId: Long? = null,
    val state: String = PENDING,
    val attempts: Int = 0,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val PENDING = "PENDING"
        const val FAILED = "FAILED"
        const val MESSAGE = "MESSAGE"
        const val INSPECTION = "INSPECTION"
        const val HAZARD = "HAZARD"
        const val HAZARD_ACTION = "HAZARD_ACTION"
    }
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox ORDER BY id")
    fun observeAll(): Flow<List<OutboxItem>>

    @Query("SELECT * FROM outbox WHERE threadId = :thread ORDER BY id")
    fun observeThread(thread: Long): Flow<List<OutboxItem>>

    @Query("SELECT * FROM outbox WHERE state = 'PENDING' ORDER BY id")
    suspend fun pending(): List<OutboxItem>

    @Query("SELECT COUNT(*) FROM outbox")
    fun count(): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox")
    suspend fun countNow(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: OutboxItem): Long

    @Update
    suspend fun update(item: OutboxItem)

    @Query("UPDATE outbox SET state = 'PENDING', lastError = NULL WHERE id = :id")
    suspend fun retry(id: Long)

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun delete(id: Long)
}

/** An inspection being filled in. Kept until it is submitted, so it survives no signal and restarts. */
@Entity(tableName = "inspection_drafts")
data class InspectionDraft(
    @PrimaryKey val clientUuid: String,
    val equipmentId: Int,
    val businessId: Int,
    val equipmentJson: String,
    val checklistJson: String,
    /** {itemKey: {"result": "PASS|FAIL|NA", "note": "...", "photo": "/local/path.jpg"}} */
    val answersJson: String = "{}",
    val notes: String = "",
    /** ISO-8601 instant when the inspection started; sent as performed_at. */
    val startedAt: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val submitted: Boolean = false,
)

@Dao
interface DraftDao {
    @Query("SELECT * FROM inspection_drafts WHERE submitted = 0 ORDER BY updatedAt DESC")
    fun observeOpen(): Flow<List<InspectionDraft>>

    @Query("SELECT * FROM inspection_drafts WHERE clientUuid = :uuid")
    suspend fun get(uuid: String): InspectionDraft?

    @Query("SELECT * FROM inspection_drafts WHERE equipmentId = :equipmentId AND submitted = 0 LIMIT 1")
    suspend fun openFor(equipmentId: Int): InspectionDraft?

    @Upsert
    suspend fun upsert(draft: InspectionDraft)

    @Query("DELETE FROM inspection_drafts WHERE clientUuid = :uuid")
    suspend fun delete(uuid: String)
}

/** Last copy of lists needed offline (equipment and checklists for inspections). */
@Entity(tableName = "cache")
data class CacheEntry(@PrimaryKey val key: String, val json: String, val savedAt: Long = System.currentTimeMillis())

@Dao
interface CacheDao {
    @Query("SELECT * FROM cache WHERE `key` = :key")
    suspend fun get(key: String): CacheEntry?

    @Upsert
    suspend fun put(entry: CacheEntry)
}

@Database(entities = [OutboxItem::class, InspectionDraft::class, CacheEntry::class], version = 1, exportSchema = true)
abstract class LocalDb : RoomDatabase() {
    abstract fun outbox(): OutboxDao
    abstract fun drafts(): DraftDao
    abstract fun cache(): CacheDao
}

/**
 * Each account on a shared phone has its own database and its own folder for photos and
 * drafts. Another person signing in on the same phone opens a different database and cannot
 * see them.
 */
class Account(val userId: Int, val db: LocalDb, val dir: File) {
    val photos: File get() = File(dir, "photos").apply { mkdirs() }

    companion object {
        fun dbName(userId: Int) = "ss_$userId.db"

        fun dir(context: Context, userId: Int): File = File(context.filesDir, "accounts/$userId").apply { mkdirs() }

        fun open(context: Context, userId: Int): Account {
            val db = Room.databaseBuilder(context.applicationContext, LocalDb::class.java, dbName(userId)).build()
            return Account(userId, db, dir(context, userId))
        }

        /** Removes everything this account kept on the phone. */
        fun wipe(context: Context, userId: Int) {
            context.deleteDatabase(dbName(userId))
            dir(context, userId).deleteRecursively()
        }
    }
}

// ========================================================================
// OFFLINE DATABASE END
// ========================================================================
