package com.harshRajpurohit.musicPlayer

import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PausedQueueTest {
    // Robolectric may reuse the same JVM and the app's process-wide SQLite writer
    // across test classes. Do not leak this fixture into the migration tests.
    @After fun clearListeningFixture() {
        runBlocking {
            try {
                assertTrue(ListeningHistory.clear(RuntimeEnvironment.getApplication()))
            } finally {
                ListeningHistory.closeForTest()
            }
        }
    }

    @Test fun restoredQueueKeepsTheCounterOnlyUntilASkip() {
        val app = RuntimeEnvironment.getApplication()
        val first = Music("1", "Sol", "", "Cantor", 120000, "content://media/1")
        val tracks = listOf(first, first, first.copy(id = "2"))
        val store = PlaybackStore(app)
        store.saveQueue(tracks, manual = true, shuffled = false)
        store.savePosition(first.id, 0, 35000, RepeatMode.STOP, null, false)
        app.getSharedPreferences("HISTORY", 0).edit().putBoolean("statistics", true).commit()
        val recorder = ListeningRecorder(app)
        fun play(resume: Boolean) {
            recorder.prepare(first, first.duration, restore = resume)
            recorder.start()
            ShadowSystemClock.advanceBy(Duration.ofSeconds(35))
            recorder.release()
        }
        fun plays() = runBlocking { ListeningHistory.read(app, 0)!!.single().plays }
        play(false)
        runBlocking { MusicService.restore(app, tracks.associateBy { it.id }) }
        assertEquals(35000, MusicService.positionMs())
        play(true)
        assertEquals(1L, plays())
        MusicService.skip(true)
        assertEquals(1, store.read()!!.index)
        assertEquals(0, store.read()!!.positionMs)
        play(true)
        assertEquals(2L, plays())
    }
}
