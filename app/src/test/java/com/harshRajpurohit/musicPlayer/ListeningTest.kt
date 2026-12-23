package com.harshRajpurohit.musicPlayer

import org.junit.Assert.*
import org.junit.Test
import java.util.GregorianCalendar
import java.util.TimeZone

class ListeningTest {
    @Test fun elapsedOnlyWhilePlayingAndThresholdOnlyOnce() {
        val c = ListenCounter(180_000)
        assertNull(c.sample(40_000))
        c.start(41_000)
        c.start(42_000)
        assertEquals(ListenDelta(10_000, 0), c.sample(51_000, pause = true))
        assertNull(c.sample(120_000))
        c.start(125_000)
        assertEquals(ListenDelta(19_999, 0), c.sample(144_999))
        assertEquals(ListenDelta(1, 1), c.sample(145_000))
        assertEquals(ListenDelta(60_000, 0), c.sample(205_000))
        assertEquals(90_000L, c.heardMs)
    }

    @Test fun shortTracksNeedHalfAndRestoresDoNotDuplicate() {
        val c = ListenCounter(15_001)
        c.start(0)
        assertEquals(0, c.sample(7500)?.plays)
        val resumed = ListenCounter(15_001, c.heardMs)
        resumed.start(41_000)
        assertEquals(1, resumed.sample(41_001)?.plays)
        val again = ListenCounter(15_001, resumed.heardMs)
        again.start(0)
        assertEquals(0, again.sample(14_000)?.plays)
    }

    @Test fun localWindowsRespectLeapYearsAndDaylightSaving() {
        val tz = TimeZone.getTimeZone("America/New_York")
        fun at(month: Int, day: Int) = GregorianCalendar(tz).apply {
            set(2024, month - 1, day, 0, 5, 0)
        }.timeInMillis
        assertEquals(20240229, dayKey(at(3, 1), 1, tz))
        assertEquals(20240310, dayKey(at(3, 11), 1, tz))
        assertEquals(20231231, dayKey(at(1, 6), 6, tz))
        assertEquals(20240101, dayKey(at(1, 30), 29, tz))
    }

    private val library = (1..4).map {
        Music(it.toString(), "Mesmo título", "", if (it <= 2) "Dupla" else "Solo", 120_000, "", it.toLong())
    }
    private val summary = ListeningSummary(listOf(
        ListeningTotal("1", 5, 250_000, 20261222),
        ListeningTotal("2", 2, 62_000, 20261204),
        ListeningTotal("3", 0, 5_000, 0)
    ), library)

    @Test fun distinctRecordingsSkipsAndMinutes() {
        assertEquals(7L, summary.plays)
        assertEquals(2, summary.unique)
        assertEquals(317_000L, summary.millis)
        assertEquals(listOf("Dupla" to 7L), summary.artists)
        assertEquals(listOf("1","2"), summary.top.map { it.track.id })
    }

    @Test fun mixesRespectAvailabilityIdentityRecencyAndBudget() {
        assertEquals(listOf("4", "3"), summary.discover().map { it.id })
        assertEquals(listOf("2", "1"), summary.rediscover().map { it.id })
        assertEquals(listOf("3", "2"), summary.favouriteMix(setOf("3","2","1"), 240_000).map { it.id })
        val missing = ListeningSummary(summary.totals, library.drop(2))
        assertTrue(missing.top.isEmpty())
        assertTrue(missing.rediscover().isEmpty())
        assertEquals(7L, missing.plays)
    }
}
