package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

internal val Context.historyPaused: Boolean
    get() = getSharedPreferences("HISTORY", Context.MODE_PRIVATE).getBoolean("paused", false)

internal val Context.statsEnabled: Boolean
    get() = getSharedPreferences("HISTORY", Context.MODE_PRIVATE).getBoolean("statistics", false)

// Single writer. Clearing, deleting, and reading a snapshot run in the same
// order as player events. Never open a database on the main thread.
internal object ListeningHistory {
    private val io = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val worker = CoroutineScope(SupervisorJob() + io)
    private val changed = MutableStateFlow(0L)
    val revision = changed.asStateFlow()
    private var database: SQLiteDatabase? = null
    @Volatile private var writeFailed = false

    // Robolectric resets SQLite between test applications. Release the connection
    // on the writer thread after pending operations and before that reset.
    @VisibleForTesting
    internal suspend fun closeForTest() = withContext(io) {
        database?.close()
        database = null
        writeFailed = false
    }

    private fun db(app: Context): SQLiteDatabase = database ?: SQLiteDatabase.openOrCreateDatabase(
        File(app.noBackupFilesDir, "listening.db"), null
    ).also { opened ->
        opened.execSQL("""CREATE TABLE IF NOT EXISTS daily (
            day INTEGER NOT NULL, track TEXT NOT NULL, plays INTEGER NOT NULL,
            millis INTEGER NOT NULL, PRIMARY KEY(day,track))""")
        database = opened
    }

    fun add(app: Context, id: String, delta: ListenDelta) {
        val at = System.currentTimeMillis()
        val zone = java.util.TimeZone.getDefault()
        worker.launch {
            try {
                val day = dayKey(at, zone = zone)
                val store = db(app)
                // SQLite versions before Android 11 may not support UPSERT.
                store.beginTransaction()
                try {
                    store.execSQL("INSERT OR IGNORE INTO daily VALUES (?,?,0,0)", arrayOf<Any>(day, id))
                    store.execSQL("UPDATE daily SET plays=plays+?, millis=millis+? WHERE day=? AND track=?",
                        arrayOf<Any>(delta.plays, delta.millis, day, id))
                    store.setTransactionSuccessful()
                } finally {
                    store.endTransaction()
                }
            } catch (_: RuntimeException) {
                // Failure to record history must never stop the actual player.
                writeFailed = true
            } finally {
                changed.value++
            }
        }
    }

    fun forget(app: Context, id: String) {
        if (!app.statsEnabled) return
        worker.launch {
            try {
                db(app).delete("daily", "track=?", arrayOf(id))
            } catch (_: RuntimeException) {
                writeFailed = true
            } finally {
                changed.value++
            }
        }
    }

    suspend fun clear(app: Context): Boolean = withContext(io) {
        try {
            db(app).delete("daily", null, null)
            writeFailed = false
            true
        } catch (_: RuntimeException) { false } finally { changed.value++ }
    }

    suspend fun read(app: Context, days: Int): List<ListeningTotal>? = withContext(io) {
        if (writeFailed) return@withContext null
        val now = System.currentTimeMillis()
        val start = if (days > 0) dayKey(now, days - 1) else 0
        try {
            db(app).rawQuery(
                """SELECT track, SUM(plays), SUM(millis), MAX(CASE WHEN plays > 0 THEN day ELSE 0 END)
                   FROM daily WHERE day BETWEEN ? AND ? GROUP BY track""",
                arrayOf(start.toString(), dayKey(now).toString())
            ).use { rows ->
                buildList {
                    while (rows.moveToNext()) add(ListeningTotal(
                        rows.getString(0), rows.getLong(1), rows.getLong(2), rows.getInt(3)
                    ))
                }
            }
        } catch (_: RuntimeException) { null }
    }
}

/** All player calls arrive on the main thread. No position deltas, file access
 * or network calls. Preserve the threshold across a paused session restore. */
internal class ListeningRecorder(private val app: Context) {
    private val prefs = app.getSharedPreferences("PLAYBACK_PROGRESS", Context.MODE_PRIVATE)
    private var id: String? = null
    private var counter: ListenCounter? = null

    fun prepare(track: Music, duration: Long, restore: Boolean = false) {
        sample(pause = true)
        val previous = if (restore && prefs.getString("counterId", null) == track.id)
            prefs.getLong("counterMs", 0) else 0L
        id = track.id
        counter = ListenCounter(duration, previous)
        if (!restore) resetProgress()
    }

    fun start() {
        if (app.statsEnabled && !app.historyPaused) counter?.start(SystemClock.elapsedRealtime())
    }

    fun sample(pause: Boolean = false) {
        val key = id ?: return
        val active = counter ?: return
        val delta = active.sample(SystemClock.elapsedRealtime(), pause) ?: return
        ListeningHistory.add(app, key, delta)
        prefs.edit().putString("counterId", key).putLong("counterMs", active.heardMs).apply()
    }

    fun release() {
        sample(pause = true)
        counter = null
        id = null
    }

    fun resetProgress() {
        prefs.edit().remove("counterId").remove("counterMs").apply()
    }
}
