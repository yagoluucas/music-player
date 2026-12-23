package com.harshRajpurohit.musicPlayer

import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.harshRajpurohit.musicPlayer.databinding.ActivityPlaylistBinding
import com.harshRajpurohit.musicPlayer.databinding.AddPlaylistDialogBinding
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class PlaylistActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlaylistBinding
    private lateinit var adapter: PlaylistViewAdapter

    companion object {
        var musicPlaylist = MusicPlaylist()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(MainActivity.currentTheme[MainActivity.themeIndex])
        super.onCreate(savedInstanceState)
        binding = ActivityPlaylistBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = PlaylistViewAdapter(this, musicPlaylist.ref) {
            saveLibrary()
            binding.instructionPA.isVisible = musicPlaylist.ref.isEmpty()
        }
        binding.playlistRV.layoutManager = GridLayoutManager(this, 2)
        binding.playlistRV.adapter = adapter
        binding.addPlaylistBtn.setOnClickListener {
            showCreatePlaylist(emptyList()) {
                startActivity(Intent(this, PlaylistDetails::class.java).putExtra("index", musicPlaylist.ref.lastIndex))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshDownloads {
            adapter.refreshPlaylist()
            binding.instructionPA.isVisible = musicPlaylist.ref.isEmpty()
        }
    }
}

internal fun AppCompatActivity.showCreatePlaylist(
    tracks: List<Music>, titleRes: Int = R.string.new_playlist, created: () -> Unit
) {
    val musicPlaylist = PlaylistActivity.musicPlaylist
    val fields = AddPlaylistDialogBinding.inflate(layoutInflater)
    val dialog = MaterialAlertDialogBuilder(this)
        .setTitle(titleRes)
        .setView(fields.root)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.pla_create, null)
        .show()
    val create = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    fields.playlistName.doAfterTextChanged { fields.nameInput.error = null }
    fields.yourName.setOnEditorActionListener { _, action, _ ->
        action == EditorInfo.IME_ACTION_DONE && create.performClick()
    }
    create.setOnClickListener {
        val title = fields.playlistName.text.toString().trim()
        when {
            title.isEmpty() -> fields.nameInput.error = getString(R.string.pla_missing_name)
            musicPlaylist.ref.any { it.name.equals(title, ignoreCase = true) } ->
                fields.nameInput.error = getString(R.string.pla_duplicate)
            else -> {
                val dateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale("pt", "BR"))
                musicPlaylist.ref.add(Playlist().apply {
                    name = title
                    playlist = ArrayList(tracks)
                    createdBy = fields.yourName.text.toString().trim()
                    createdOn = dateFormat.format(Date())
                })
                saveLibrary()
                dialog.dismiss()
                created()
                return@setOnClickListener
            }
        }
        fields.playlistName.requestFocus()
    }
}
