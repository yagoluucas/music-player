package com.harshRajpurohit.musicPlayer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Construct before onStart so the legacy storage permission has a registered callback. */
internal class TrackDeletion(
    private val activity: AppCompatActivity,
    private val render: () -> Unit
) {
    private var pending: Music? = null
    private val legacyWrite = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val track = pending
        pending = null
        if (granted && track != null) delete(track)
        else message(R.string.track_delete_permission)
    }

    fun confirm(track: Music) {
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.track_delete_title)
            .setMessage(activity.getString(R.string.track_delete_message, track.title))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.track_delete_confirm) { _, _ ->
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                    activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    pending = track
                    legacyWrite.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else {
                    delete(track)
                }
            }.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(activity.getColor(R.color.danger))
    }

    private fun delete(track: Music) {
        val app = activity.applicationContext
        activity.lifecycleScope.launch {
            // Finish updating the saved references even if the user switches screens
            // or closes this activity while MediaStore is removing the file.
            val removed = withContext(NonCancellable) {
                val deleted = withContext(Dispatchers.IO) {
                    try {
                        DownloadStorage(app).deleteTrack(track)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Permission revoked, file changed or provider unavailable.
                        false
                    }
                }
                if (deleted) app.forgetDeletedTrack(track.id)
                deleted
            }
            if (!activity.isDestroyed && !activity.isFinishing) {
                if (removed) render()
                message(if (removed) R.string.track_deleted else R.string.track_delete_failed)
            }
        }
    }

    private fun message(text: Int) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
}

private fun Context.forgetDeletedTrack(id: String) {
    MainActivity.MusicListMA = MainActivity.MusicListMA.filterNotTo(arrayListOf()) { it.id == id }
    MainActivity.musicListSearch.removeAll { it.id == id }
    removeSavedTrack(id, FavouriteActivity.favouriteSongs, PlaylistActivity.musicPlaylist.ref)
    saveLibrary()
    forgetRecentTrack(id)

    val queue = queueAfterDeletion(PlayerActivity.musicListPA, PlayerActivity.songPosition, id)
    PlayerActivity.musicListPA = queue.tracks
    PlayerActivity.songPosition = queue.position
    PlayNext.playNextList = PlayNext.playNextList.filterNotTo(arrayListOf()) { it.id == id }
    PlayerActivity.musicService?.onTrackDeleted(id)
}

internal fun removeSavedTrack(id: String, favourites: MutableList<Music>, playlists: List<Playlist>) {
    favourites.removeAll { it.id == id }
    for (playlist in playlists) playlist.playlist.removeAll { it.id == id }
}

internal data class RemainingQueue(val tracks: ArrayList<Music>, val position: Int)

internal fun queueAfterDeletion(tracks: List<Music>, position: Int, id: String): RemainingQueue {
    val remaining = arrayListOf<Music>()
    var next = 0
    tracks.forEachIndexed { index, track ->
        if (track.id != id) {
            if (index < position) next++
            remaining.add(track)
        }
    }
    // Keep the same occurrence of the current track. If deleted, choose the next
    // surviving track, wrapping like the player's Next button.
    return RemainingQueue(remaining, if (next in remaining.indices) next else 0)
}
