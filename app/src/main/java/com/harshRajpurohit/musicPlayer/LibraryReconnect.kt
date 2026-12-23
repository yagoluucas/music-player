package com.harshRajpurohit.musicPlayer

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal fun offerLibraryReconnect(granted: Boolean, previouslyUsed: Boolean, savedIds: Sequence<String>) =
    !granted && (previouslyUsed || savedIds.any { it.startsWith("old:") })

// Do not offer a general folder picker. Expose this only when a previously
// connected library lost its read grant. No write access is persisted here.
internal fun AppCompatActivity.bindLibraryReconnect(row: View) {
    val resolver = contentResolver
    fun active() = resolver.persistedUriPermissions.any { it.isReadPermission && PreviousLibrary.matches(it.uri) }
    val ids = sequence {
        yieldAll(FavouriteActivity.favouriteSongs.map { it.id })
        for (playlist in PlaylistActivity.musicPlaylist.ref) {
            for (song in playlist.playlist) yield(song.id)
        }
        yieldAll(recentIds())
    }
    val prefs = getSharedPreferences("previous_library", Activity.MODE_PRIVATE)
    row.isVisible = offerLibraryReconnect(active(), prefs.getBoolean("used", false), ids)
    val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val uri = result.data?.data ?: return@registerForActivityResult
        if (!PreviousLibrary.matches(uri)) {
            Toast.makeText(this, R.string.delete_wrong_folder, Toast.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        val connected = try {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            active()
        } catch (_: SecurityException) { false }
        row.isVisible = !connected
        Toast.makeText(this, if (connected) R.string.old_reconnected else R.string.old_reconnect_failed,
            Toast.LENGTH_LONG).show()
    }
    row.setOnClickListener {
        MaterialAlertDialogBuilder(this).setTitle(R.string.old_reconnect)
            .setMessage(R.string.old_reconnect_explanation)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete_choose_folder) { _, _ ->
                val request = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    request.putExtra(DocumentsContract.EXTRA_INITIAL_URI, PreviousLibrary.folderUri)
                }
                try {
                    picker.launch(request)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(this, R.string.delete_folder_unavailable, Toast.LENGTH_LONG).show()
                }
            }.show()
    }
}
