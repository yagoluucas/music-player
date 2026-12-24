package com.harshRajpurohit.musicPlayer

import android.view.View
import com.google.android.material.bottomnavigation.BottomNavigationView
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LyricsInflateTest {
    @After fun closeHistory() = runBlocking { ListeningHistory.closeForTest() }

    @Test fun listeningOptIn() {
        val controller = Robolectric.buildActivity(ListeningActivity::class.java).setup()
        val a = controller.get()
        assertFalse(a.statsEnabled)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.intro)!!.visibility)
        assertEquals(View.GONE, a.findViewById<View>(R.id.ranges)!!.visibility)
        val bar = a.findViewById<BottomNavigationView>(R.id.bottomNavigationView)!!
        assertEquals(4, bar.menu.size())
        assertEquals(R.id.library, bar.selectedItemId)
        assertTrue(a.findViewById<View>(R.id.enable)!!.performClick())
        assertTrue(a.statsEnabled)
        assertEquals(View.GONE, a.findViewById<View>(R.id.intro)!!.visibility)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.ranges)!!.visibility)
        controller.pause().stop().destroy()
    }
    @Test fun settings() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val a = controller.get()
        assertEquals(View.GONE, a.findViewById<View>(R.id.reconnect)!!.visibility)
        assertTrue(a.findViewById<View>(R.id.shuffleMode)!!.isClickable)
        assertTrue(a.findViewById<View>(R.id.lyricsPrivacy)!!.isClickable)
        assertTrue(a.findViewById<View>(R.id.listening)!!.performClick())
        assertEquals(ListeningActivity::class.java.name, shadowOf(a).nextStartedActivity.component!!.className)
        controller.pause().stop().destroy()
    }
}
