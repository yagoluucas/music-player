package com.harshRajpurohit.musicPlayer

import android.os.Looper
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioButton
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QaDownloadTest {
    private val url = "https://www.youtube.com/playlist?list=PLtest123456"
    private val items = listOf(
        PlaylistTrack("abcdefghijk", "Alpha", 121, null),
        PlaylistTrack("_9876543210", "Beta", 221, null)
    )

    // Populate the link before STARTED so the fixture never calls the network.
    private fun prepare() = Robolectric.buildActivity(BaixarMusicas::class.java).create().also {
        it.get().findViewById<RadioButton>(R.id.playlistMode)!!.isChecked = true
        it.get().findViewById<EditText>(R.id.link)!!.setText(url)
    }

    @Suppress("UNCHECKED_CAST")
    @Test fun rotatePreviewDoesNotResetUnselectedSongs() {
        val controller = prepare()
        val model = ViewModelProvider(controller.get())[PlaylistPreviewModel::class.java]
        val flow = PlaylistPreviewModel::class.java.getDeclaredField("current")
            .apply { isAccessible = true }.get(model) as MutableStateFlow<PlaylistPreview>
        val selection = PlaylistSelection(items)
        selection.toggle(1)
        selection.createPlaylist = true
        flow.value = PlaylistPreview.Ready(selection, false)
        controller.start().postCreate(null).resume().visible()
        shadowOf(Looper.getMainLooper()).idle()
        assertSame(selection, (model.state.value as PlaylistPreview.Ready).selection)
        assertTrue(controller.get().findViewById<CheckBox>(R.id.createList)!!.isChecked)
        controller.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        val b = controller.get()
        val newer = ViewModelProvider(b)[PlaylistPreviewModel::class.java]
        assertSame(model, newer)
        assertEquals(url, b.findViewById<EditText>(R.id.link)!!.text.toString())
        assertTrue("Expected restored Ready state. Got " + newer.state.value, newer.state.value is PlaylistPreview.Ready)
        assertSame(selection, (newer.state.value as PlaylistPreview.Ready).selection)
        assertEquals(listOf(items.first().id), selection.batch().selectedIds)
        assertTrue(selection.createPlaylist)
        assertTrue(b.findViewById<CheckBox>(R.id.createList)!!.isChecked)
        controller.pause().stop().destroy()
    }

    @Suppress("UNCHECKED_CAST")
    private fun resultAfterRotation(missing: Boolean) {
        val controller = prepare()
        val status = DownloadService::class.java.getDeclaredField("mutableState")
            .apply { isAccessible = true }.get(null) as MutableStateFlow<DownloadStatus>
        val index = items.take(if (missing) 1 else 2).associate {
            it.id to Music(it.id, it.title, "", "", path = "test")
        }
        val result = PlaylistSelection(items).batch().resolve(index)
        status.value = DownloadStatus(message = "OK", result = result)
        try {
            controller.start().postCreate(null).resume().visible()
            shadowOf(Looper.getMainLooper()).idle()
            assertSame(result, status.value.result)
            controller.recreate()
            shadowOf(Looper.getMainLooper()).idle()
            val restored = controller.get()
            val model = ViewModelProvider(restored)[PlaylistPreviewModel::class.java]
            assertSame("Prior result survived recreation", result, status.value.result)
            assertSame("Restoration should not auto-reload playlist", PlaylistPreview.Idle, model.state.value)
            assertEquals(View.VISIBLE, restored.findViewById<View>(R.id.listenSelection)!!.visibility)
            assertEquals(if (missing) View.VISIBLE else View.GONE,
                restored.findViewById<View>(R.id.retrySelection)!!.visibility)
            // A real edit after restoration should still clear a completed result and retain a retry.
            restored.findViewById<EditText>(R.id.link)!!.text.clear()
            if (missing) assertSame(result, status.value.result) else assertNull(status.value.result)
            controller.pause().stop().destroy()
        } finally {
            status.value = DownloadStatus()
        }
    }

    @Test fun rotateAfterSuccessfulDownload() = resultAfterRotation(false)
    @Test fun rotateAfterPartialDownload() = resultAfterRotation(true)
}
