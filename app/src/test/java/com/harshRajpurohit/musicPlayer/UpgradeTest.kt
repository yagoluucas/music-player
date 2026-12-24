package com.harshRajpurohit.musicPlayer

import java.io.File
import java.time.Duration
import java.util.UUID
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
class UpgradeTest {
    @After fun closeHistory() = runBlocking { ListeningHistory.closeForTest() }

    private val app get() = RuntimeEnvironment.getApplication()
    private val track = Music("3", "A Banda - Uma Canção (Legendado)", "", "A Banda", 120000, "content://media/3", fileSize = 1234)
    private val oldId = "old:Sol%20live.mp3"

    @Test fun legacyLibraryRoundTrip() {
        val first = """{"id":"3","title":"Uma Canção (Legendado)","album":"","artist":"A Banda","duration":120000,"path":"content://media/3","modifiedAt":123,"fileSize":1234,"generation":1}"""
        val second = """{"id":"$oldId","title":"Uma Canção (Ao Vivo)","album":"","artist":"A Banda","duration":123000,"path":"/Music/Sol live.mp3","modifiedAt":456,"fileSize":4567,"generation":0}"""
        app.getSharedPreferences("FAVOURITES",0).edit()
            .putString("FavouriteSongs","[$second,$first]")
            .putString("MusicPlaylist","""{"ref":[{"name":"Ouvir","playlist":[$first,$second,$first],"createdBy":"Teste","createdOn":"2025-03-01"}]}""").commit()
        repeat(2) {
            app.restoreLibrary()
            assertEquals(listOf(oldId,"3"), FavouriteActivity.favouriteSongs.map{it.id})
            val list = PlaylistActivity.musicPlaylist.ref.single()
            assertEquals("Ouvir", list.name)
            assertEquals("Teste", list.createdBy)
            assertEquals(listOf("3", oldId, "3"),list.playlist.map{it.id})
            assertEquals(4567L, list.playlist[1].fileSize)
            app.saveLibrary()
        }
    }

    @Test fun legacyQueueRepeatAndResume() {
        app.getSharedPreferences("PLAYBACK_QUEUE",0).edit()
            .putString("ids","3,$oldId,3").putBoolean("manual", true).putBoolean("shuffle", true).commit()
        for (repeat in listOf(true, false)) {
            app.getSharedPreferences("PLAYBACK_PROGRESS",0).edit()
                .putString("id","3").putInt("index",2).putInt("position",12600).putBoolean("repeat", repeat).commit()
            val state = PlaybackStore(app).read()!!
            assertEquals(if(repeat) RepeatMode.ONE else RepeatMode.QUEUE, state.repeatMode)
            assertTrue(state.manualQueue && state.shuffled)
            assertNull(state.cycle)
            assertFalse(state.finished)
            val restored = state.restore(mapOf("3" to track))!!
            assertEquals(listOf(track,track),restored.tracks)
            assertEquals(1,restored.index)
            assertEquals(12600,restored.positionMs)
        }
    }

    @Test fun offlineLegacyCacheAndOffset() {
        app.getSharedPreferences("lyrics_privacy",0).edit().putString("mode","OFFLINE").commit()
        val legacy = UUID.nameUUIDFromBytes("1234:abanda:umacancaolegendado".toByteArray()).toString()
        val dir = File(app.noBackupFilesDir, "lyrics").apply { mkdirs() }
        File(dir, "$legacy.json").writeText("""{"plainLyrics":"Trecho de teste"}""")
        app.getSharedPreferences("lyrics_offsets",0).edit().putInt(legacy,500).commit()
        assertEquals(legacy, track.lyricsKey())
        assertEquals(500,LyricsRepository.offsetMs(app, track))
        assertEquals(LyricsResult.Plain("Trecho de teste"),runBlocking { LyricsRepository.load(app,track) })
    }

    @Test fun optInPauseResumeAndClear() {
        val prefs = app.getSharedPreferences("HISTORY",0)
        prefs.edit().putString("tracks","3,$oldId").commit()
        assertFalse(app.statsEnabled)
        assertEquals(listOf("3",oldId), app.recentIds())
        fun play(seconds:Long, resume:Boolean = true) {
            val recorder = ListeningRecorder(app)
            recorder.prepare(track,track.duration, restore=resume)
            recorder.start()
            ShadowSystemClock.advanceBy(Duration.ofSeconds(seconds))
            recorder.release()
        }
        fun totals() = runBlocking { ListeningHistory.read(app,0)!! }
        play(45,false)
        assertFalse(File(app.noBackupFilesDir,"listening.db").exists())
        prefs.edit().putBoolean("statistics",true).commit()
        play(19,false)
        assertEquals(0L,totals().single().plays)
        prefs.edit().putBoolean("paused",true).commit()
        play(60)
        assertEquals(19000L,totals().single().millis)
        prefs.edit().putBoolean("paused",false).commit()
        play(11)
        assertEquals(1L,totals().single().plays)
        play(42)
        assertEquals(1L,totals().single().plays)
        assertEquals(72000L,totals().single().millis)
        ListeningHistory.forget(app,track.id)
        assertTrue(totals().isEmpty())
        play(35,false)
        assertEquals(1L,totals().single().plays)
        assertTrue(runBlocking{ ListeningHistory.clear(app) })
        assertTrue(totals().isEmpty())
        assertEquals(listOf("3",oldId),app.recentIds())
    }

    @Test fun legacySynchronizedLyricsStayAvailableAfterRemovingManualChoice() {
        app.getSharedPreferences("lyrics_privacy",0).edit().putString("mode","OFFLINE").commit()
        val old = track.copy(id=oldId, fileSize=0L)
        val key = UUID.nameUUIDFromBytes("$oldId:120000:abanda:umacancaolegendado".toByteArray()).toString()
        val dir = File(app.noBackupFilesDir,"lyrics").apply { mkdirs() }
        File(dir,"$key.json").writeText("""{"syncedLyrics":"[00:25.12]Canção de teste\n[00:27.55]verso seguinte"}""")
        app.getSharedPreferences("lyrics_offsets",0).edit().putInt(key,720).commit()
        runBlocking {
            suspend fun search() = LyricsRepository.searchSaved(app,LyricsSearch(),listOf(old),"cancao de teste verso")
            assertEquals(25840,search().single().positionMs)
            val manual = LyricsRecord("A Banda", "Uma Canção", plainLyrics="Letra escolhida")
            assertTrue(LyricsRepository.choose(app,old,manual))
            assertTrue(search().isEmpty())
            assertEquals(LyricsResult.Plain("Letra escolhida"),LyricsRepository.load(app,old))
            assertTrue(LyricsRepository.choose(app,old,null))
            assertEquals(25840,search().single().positionMs)
        }
    }

    @Test fun cycleStateScopedAndPersistent() {
        val old = track.copy(id=oldId)
        val tracks = listOf(track,old)
        val cycle = cycleScope("Playlist", "Acústicas")
        val store = PlaybackStore(app)
        store.saveQueue(tracks,false,true)
        store.markHeard(cycle, track.id)
        store.savePosition(track.id,0,23100,RepeatMode.STOP,cycle,false)
        val fresh = PlaybackStore(app)
        assertTrue(fresh.heard(cycleScope("Playlist", "Acústicas 2")).isEmpty())
        val state = fresh.read()!!
        assertEquals(cycle,state.cycle)
        val saved = state.restore(tracks.associateBy(Music::id),fresh.heard(cycle))!!
        assertEquals(23100,saved.positionMs)
        assertEquals(1,queueStep(saved.tracks,saved.index,true,state.repeatMode,fresh.heard(cycle)))
        fresh.markHeard(cycle,old.id)
        assertNull(queueStep(saved.tracks,1,true,state.repeatMode,fresh.heard(cycle)))
        fresh.resetCycle(cycle)
        assertTrue(store.heard(cycle).isEmpty())
    }
}
