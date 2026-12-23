package com.harshRajpurohit.musicPlayer

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.app.RecoverableSecurityException
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Preserve the confirmed snapshot while the system picker is open. Never replace
// it with a fresh library lookup by ID after an activity or process recreation.
internal class PendingDeletion(private val state: SavedStateHandle) : ViewModel() {
    fun save(track: Music) {
        state["track"] = Gson().toJson(track)
    }

    fun consume(): Music? = state.remove<String>("track")?.let { Gson().fromJson(it, Music::class.java) }
}

internal class TrackDeletion(
    private val activity: AppCompatActivity,
    private val render: () -> Unit
) {
    private val pending by lazy { ViewModelProvider(activity)[PendingDeletion::class.java] }

    private val legacyWrite = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val track = pending.consume() ?: return@registerForActivityResult
        if (granted) delete(track) else message(R.string.track_delete_permission)
    }

    private val chooseFolder = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val track = pending.consume() ?: return@registerForActivityResult
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val data = result.data ?: return@registerForActivityResult
        val uri = data.data
        when {
            uri == null || !PreviousLibrary.matches(uri) -> message(R.string.delete_wrong_folder)
            !PreviousLibrary.acceptWriteGrant(activity, uri, data.flags) -> message(R.string.delete_folder_read_only)
            else -> confirmFile(track)
        }
    }

    private val systemPrompt = activity.registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val track = pending.consume() ?: return@registerForActivityResult
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // createDeleteRequest has already deleted the single document.
            activity.applicationContext.forgetDeletedTrack(track.id)
            render()
            message(R.string.track_deleted)
        } else {
            // Android 10 only granted access. Check the original snapshot again.
            delete(track, allowSystemPrompt = false)
        }
    }

    fun confirm(track: Music) {
        if (PreviousLibrary.fileName(track) != null && !PreviousLibrary.hasWriteGrant(activity)) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.delete_folder_title)
                .setMessage(R.string.delete_folder_instructions)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete_choose_folder) { _, _ -> requestFolder(track) }
                .show()
        } else confirmFile(track)
    }

    private fun requestFolder(track: Music) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, PreviousLibrary.folderUri)
        }
        pending.save(track)
        try {
            chooseFolder.launch(intent)
        } catch (_: ActivityNotFoundException) {
            pending.consume()
            message(R.string.delete_folder_unavailable)
        }
    }

    private fun confirmFile(track: Music) {
        val previousName = PreviousLibrary.fileName(track)
        val text = if (previousName == null) activity.getString(R.string.track_delete_message, track.title)
            else activity.getString(R.string.delete_old_file_message, track.title, previousName)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.track_delete_title)
            .setMessage(text)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.track_delete_confirm) { _, _ ->
                if (previousName == null && Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                    activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    pending.save(track)
                    legacyWrite.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else delete(track)
            }.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(activity.getColor(R.color.danger))
    }

    private sealed interface Result {
        object Removed : Result
        data class Consent(val intent: PendingIntent) : Result
        data class Failed(val message: Int) : Result
    }

    private fun remove(app: Context, track: Music, allowSystemPrompt: Boolean): Result {
        if (PreviousLibrary.fileName(track) != null) {
            return if (PreviousLibrary.deleteTrack(app, track)) Result.Removed
                else Result.Failed(R.string.delete_file_changed)
        }
        val storage = DownloadStorage(app)
        try {
            if (storage.deleteTrack(track)) return Result.Removed
        } catch (failure: RuntimeException) {
            if (failure is CancellationException || !allowSystemPrompt) throw failure
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && failure is RecoverableSecurityException) {
                return Result.Consent(failure.userAction.actionIntent)
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) throw failure
        }
        // Some providers reject selection on an item URI. Ask the system about
        // that one item, only if it still passes every ownership/identity check.
        if (allowSystemPrompt && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            storage.systemDeleteRequest(track)?.let { return Result.Consent(it) }
        }
        return Result.Failed(R.string.delete_file_changed)
    }

    private fun delete(track: Music, allowSystemPrompt: Boolean = true) {
        val app = activity.applicationContext
        activity.lifecycleScope.launch {
            val result = withContext(NonCancellable) {
                val outcome = withContext(Dispatchers.IO) {
                    try {
                        remove(app, track, allowSystemPrompt)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: SecurityException) {
                        Result.Failed(if (track.id.startsWith("old:")) R.string.delete_folder_read_only
                            else R.string.track_delete_permission)
                    } catch (_: UnsupportedOperationException) {
                        Result.Failed(R.string.delete_unsupported)
                    } catch (_: Exception) {
                        Result.Failed(R.string.track_delete_failed)
                    }
                }
                if (outcome == Result.Removed) app.forgetDeletedTrack(track.id)
                outcome
            }
            if (activity.isDestroyed || activity.isFinishing) return@launch
            when (result) {
                Result.Removed -> {
                    render()
                    message(R.string.track_deleted)
                }
                is Result.Consent -> {
                    pending.save(track)
                    systemPrompt.launch(IntentSenderRequest.Builder(result.intent).build())
                }
                is Result.Failed -> message(result.message)
            }
        }
    }

    private fun message(text: Int) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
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
    MusicService.onTrackDeleted(id, queue)
    ListeningHistory.forget(applicationContext, id)
}

internal fun removeSavedTrack(id: String, favourites: MutableList<Music>, playlists: List<Playlist>) {
    favourites.removeAll { it.id == id }
    for (playlist in playlists) playlist.playlist.removeAll { it.id == id }
}

internal data class RemainingQueue(val tracks: ArrayList<Music>, val position: Int, val wrapped: Boolean) {
    fun nextIndex(mode: RepeatMode, heard: Set<String>?): Int? = when {
        heard != null -> firstUnheard(tracks, position, heard)
        tracks.isEmpty() || (wrapped && mode == RepeatMode.STOP) -> null
        else -> position
    }
}

internal fun queueAfterDeletion(tracks: List<Music>, position: Int, id: String): RemainingQueue {
    val remaining = arrayListOf<Music>()
    var next = 0
    tracks.forEachIndexed { index, track ->
        if (track.id != id) {
            if (index < position) next++
            remaining.add(track)
        }
    }
    // Keep a valid cursor and let the repeat mode decide whether to wrap.
    val wrapped = next !in remaining.indices
    return RemainingQueue(remaining, if (wrapped) 0 else next, wrapped)
}
