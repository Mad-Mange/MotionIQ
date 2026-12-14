package se.motioniq.app.data

import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import se.motioniq.core.EndReason
import se.motioniq.core.LightMode
import se.motioniq.core.SessionLog
import se.motioniq.core.SessionRecord
import se.motioniq.core.SessionStart
import se.motioniq.core.StartSource

@Entity(tableName = "sessions", indices = [Index("startUtcMs")])
data class SessionRow(
    @PrimaryKey val id: String,
    val startUtcMs: Long,
    val zoneId: String,
    val mode: LightMode,
    val source: StartSource,
    val timeoutSeconds: Int,
    val autoExtensions: Int = 0,
    val manualExtensions: Int = 0,
    val durationMs: Long? = null,
    val endReason: EndReason? = null,
)

@Dao
interface SessionDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(row: SessionRow)

    @Query(
        "UPDATE sessions SET autoExtensions = :auto, manualExtensions = :manual " +
            "WHERE id = :id AND endReason IS NULL",
    )
    suspend fun extend(id: String, auto: Int, manual: Int): Int

    /** Villkoret på endReason gör att en session bara kan avslutas en gång. */
    @Query(
        "UPDATE sessions SET durationMs = :durationMs, endReason = :reason, " +
            "autoExtensions = :auto, manualExtensions = :manual WHERE id = :id AND endReason IS NULL",
    )
    suspend fun finish(id: String, durationMs: Long, reason: EndReason, auto: Int, manual: Int): Int

    /** Rader som blev kvar när processen dog. Längden är okänd och gissas aldrig. */
    @Query("UPDATE sessions SET endReason = 'INTERRUPTED' WHERE endReason IS NULL")
    suspend fun interruptOpen(): Int

    @Query("SELECT * FROM sessions ORDER BY startUtcMs")
    fun observeAll(): Flow<List<SessionRow>>

    @Query("DELETE FROM sessions")
    suspend fun deleteAll()
}

@Database(entities = [SessionRow::class], version = 1, exportSchema = true)
abstract class SessionDb : RoomDatabase() {
    abstract fun sessions(): SessionDao
}

/** Alla skrivningar går genom en kö, så att start, förlängning och avslut hamnar i rätt ordning. */
class SessionRepository(private val dao: SessionDao, scope: CoroutineScope) : SessionLog {
    private val writes = Channel<suspend SessionDao.() -> Unit>(Channel.UNLIMITED)

    init {
        // Först i kön: städa efter en tidigare process innan någon ny session kan skrivas.
        enqueue { interruptOpen() }
        scope.launch {
            for (write in writes) {
                try {
                    dao.write()
                } catch (e: SQLiteException) {
                    // Full disk eller liknande får aldrig påverka möjligheten att släcka.
                    Log.w("MotionIQ", "Statistiken kunde inte sparas", e)
                }
            }
        }
    }

    val records: Flow<List<SessionRecord>> = dao.observeAll().map { rows -> rows.map(::toRecord) }

    override fun started(start: SessionStart) = enqueue {
        insert(
            SessionRow(
                id = start.id,
                startUtcMs = start.startUtcMs,
                zoneId = start.zoneId,
                mode = start.mode,
                source = start.source,
                timeoutSeconds = start.timeoutSeconds,
            ),
        )
    }

    override fun extended(id: String, autoExtensions: Int, manualExtensions: Int) =
        enqueue { extend(id, autoExtensions, manualExtensions) }

    override fun ended(
        id: String,
        durationMs: Long,
        reason: EndReason,
        autoExtensions: Int,
        manualExtensions: Int,
    ) = enqueue { finish(id, durationMs, reason, autoExtensions, manualExtensions) }

    fun deleteAll() = enqueue { deleteAll() }

    private fun enqueue(write: suspend SessionDao.() -> Unit) {
        writes.trySend(write)
    }

    private fun toRecord(row: SessionRow) = SessionRecord(
        id = row.id,
        startUtcMs = row.startUtcMs,
        zoneId = row.zoneId,
        mode = row.mode,
        source = row.source,
        timeoutSeconds = row.timeoutSeconds,
        autoExtensions = row.autoExtensions,
        manualExtensions = row.manualExtensions,
        durationMs = row.durationMs,
        endReason = row.endReason,
    )
}
