package com.harshRajpurohit.musicPlayer

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withStarted
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.harshRajpurohit.musicPlayer.databinding.ActivityBaixarMusicasBinding
import com.harshRajpurohit.musicPlayer.databinding.DownloadListNameBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BaixarMusicas : AppCompatActivity() {
    private lateinit var binding: ActivityBaixarMusicasBinding
    private val playlist by lazy { ViewModelProvider(this)[PlaylistPreviewModel::class.java] }
    private val backFromPreview = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = playlist.close()
    }
    private var actionDialog: AlertDialog? = null
    private var importing = false
    private var restoringViews = false
    private val requestPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val batch = playlist.pendingBatch ?: return@registerForActivityResult
        playlist.pendingBatch = null
        // Android 13+ allows foreground downloads even without notification permission.
        if (granted || Build.VERSION.SDK_INT >= 33) {
            submit(batch)
        } else {
            playlist.close()
            showError(R.string.download_storage_denied)
        }
    }

    private val selectSession = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || DownloadService.state.value.running) return@registerForActivityResult
        lifecycleScope.launch {
            importing = true
            render(DownloadService.state.value)
            val imported = withContext(Dispatchers.IO) {
                runCatching { importSession(applicationContext, uri) }.isSuccess
            }
            importing = false
            render(DownloadService.state.value)
            renderSession()
            if (!imported) Toast.makeText(this@BaixarMusicas, R.string.download_import_error, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(MainActivity.currentTheme[MainActivity.themeIndex])
        super.onCreate(savedInstanceState)
        binding = ActivityBaixarMusicasBinding.inflate(layoutInflater)
        setContentView(binding.root)
        onBackPressedDispatcher.addCallback(this, backFromPreview)
        with(binding) {
            preview.back.setOnClickListener { playlist.close() }
            preview.tracks.itemAnimator = null
            preview.toggleAll.setOnClickListener {
                val adapter = preview.tracks.adapter as? PlaylistPreviewAdapter ?: return@setOnClickListener
                adapter.selection.toggleAll()
                adapter.notifyItemRangeChanged(0, adapter.itemCount)
                showCount(adapter.selection)
            }
            preview.createList.setOnCheckedChangeListener { _, checked ->
                val ready = playlist.state.value as? PlaylistPreview.Ready ?: return@setOnCheckedChangeListener
                ready.selection.createPlaylist = checked
                showCount(ready.selection)
            }
            preview.confirm.setOnClickListener {
                val ready = playlist.state.value as? PlaylistPreview.Ready ?: return@setOnClickListener
                val batch = ready.selection.batch()
                when {
                    ready.selection.createPlaylist -> askPlaylistName(batch)
                    batch.toDownload.isEmpty() -> listen(batch)
                    else -> requestDownload(batch)
                }
            }
            listenSelection.setOnClickListener {
                DownloadService.state.value.result?.batch?.let(::listen)
            }
            retrySelection.setOnClickListener {
                val result = DownloadService.state.value.result ?: return@setOnClickListener
                val titles = result.batch.titles.orEmpty()
                val dialog = MaterialAlertDialogBuilder(this@BaixarMusicas)
                    .setTitle(R.string.playlist_pending)
                    .setMessage(result.missing.joinToString("\n") { titles[it].orEmpty() })
                    .setPositiveButton(R.string.playlist_retry) { _, _ -> requestDownload(result.retry(), continuing = true) }
                    .setNegativeButton(R.string.cancel, null)
                if (result.batch.playlistName != null && result.ready.isNotEmpty()) {
                    dialog.setNeutralButton(R.string.playlist_save_available) { _, _ ->
                        requestDownload(result.availableOnly(), continuing = true)
                    }
                }
                actionDialog = dialog.show()
            }
            link.doOnTextChanged { text, _, _, added ->
                linkError.isVisible = false
                paste.setText(if (text.isNullOrEmpty()) R.string.download_paste else R.string.download_clear)
                val parsed = YouTubeLink.parse(text.toString())
                updateSubtitle(parsed)
                // A view restored after rotation must not replace the user's current selection.
                if (restoringViews || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@doOnTextChanged
                playlist.close()
                DownloadService.clearResult()
                if (parsed == null) return@doOnTextChanged
                when {
                    parsed.videoId == null -> playlistMode.isChecked = true
                    parsed.playlistId == null -> trackMode.isChecked = true
                }
                // Both paste and Android shares may preview a list, never download audio.
                if (added > 1 && playlistMode.isChecked && parsed.playlistId != null &&
                    !importing && !DownloadService.state.value.running
                ) {
                    hideKeyboard()
                    playlist.open(parsed)
                }
            }
            paste.setOnClickListener {
                if (link.text.isNotEmpty()) {
                    link.text.clear()
                } else {
                    val clip = getSystemService(ClipboardManager::class.java).primaryClip
                    val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim()
                    if (text.isNullOrBlank()) showError(R.string.download_missing_link)
                    else link.setText(text)
                }
            }
            modes.setOnCheckedChangeListener { _, _ ->
                linkError.isVisible = false
                updateSubtitle(YouTubeLink.parse(link.text.toString()))
                if (!restoringViews && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    playlist.close()
                    DownloadService.clearResult()
                }
                render(DownloadService.state.value)
            }
            playlistMode.setOnClickListener {
                if (YouTubeLink.parse(link.text.toString())?.playlistId != null) startDownload()
            }
            link.setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) {
                    hideKeyboard()
                    if (playlistMode.isChecked) startDownload()
                    true
                } else false
            }
            start.setOnClickListener {
                when {
                    DownloadService.state.value.running -> DownloadService.cancel(this@BaixarMusicas)
                    playlist.state.value is PlaylistPreview.Loading -> playlist.close()
                    else -> startDownload()
                }
            }
            previewWithSession.setOnClickListener {
                if (playlist.state.value !is PlaylistPreview.Failed || !hasYouTubeSession) return@setOnClickListener
                val parsed = YouTubeLink.parse(link.text.toString()) ?: return@setOnClickListener
                playlist.open(parsed, authorized = true)
            }
            optionsToggle.setOnClickListener { showOptions(!options.isVisible) }
            showOptions(savedInstanceState?.getBoolean("options") == true)
            session.setOnClickListener {
                if (hasYouTubeSession) {
                    if (!removeYouTubeSession()) {
                        Toast.makeText(this@BaixarMusicas, R.string.download_remove_error, Toast.LENGTH_SHORT).show()
                    }
                    renderSession()
                } else {
                    selectSession.launch(arrayOf("text/*", "application/octet-stream"))
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                renderSession()
                combine(DownloadService.state, playlist.state) { download, preview -> download to preview }
                    .collect { (download, preview) -> render(download, preview) }
            }
        }
        if (savedInstanceState == null) receiveShare(intent)
    }

    override fun onDestroy() {
        actionDialog?.dismiss()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveShare(intent)
    }

    private fun receiveShare(request: Intent) {
        if (request.action != Intent.ACTION_SEND || request.type != "text/plain") return
        val url = try {
            // Only read text. Never open a sender-provided URI or stream.
            val text = request.getCharSequenceExtra(Intent.EXTRA_TEXT)
                ?: request.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
            YouTubeLink.sharedUrl(text)
        } catch (_: RuntimeException) {
            null // Malformed extras received from another app.
        }
        if (url == null) {
            Toast.makeText(this, R.string.share_invalid_youtube, Toast.LENGTH_LONG).show()
            return
        }
        lifecycleScope.launch {
            // Wait until the same text listener used by paste can update modes and preview.
            lifecycle.withStarted {
                if (playlist.pendingBatch != null || actionDialog?.isShowing == true ||
                    importing || DownloadService.state.value.running
                ) {
                    Toast.makeText(this@BaixarMusicas, R.string.download_finish_first, Toast.LENGTH_SHORT).show()
                    return@withStarted
                }
                val openShared = {
                    showOptions(false)
                    hideKeyboard()
                    binding.trackMode.isChecked = true
                    binding.link.setText(url)
                    binding.downloadForm.scrollTo(0, 0)
                }
                if (playlist.state.value is PlaylistPreview.Ready) {
                    confirmReplace(R.string.playlist_replace_preview, openShared)
                } else openShared()
            }
        }
    }

    private fun updateSubtitle(parsed: YouTubeLink?) = with(binding) {
        subtitle.setText(when {
            parsed?.videoId != null && parsed.playlistId != null -> R.string.share_track_and_playlist
            playlistMode.isChecked -> R.string.playlist_subtitle
            else -> R.string.download_subtitle
        })
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        // Android restores EditText and radio buttons after onStart. Keep the existing
        // preview and download result when those views replay their listeners.
        restoringViews = true
        try {
            super.onRestoreInstanceState(savedInstanceState)
        } finally {
            restoringViews = false
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("options", binding.options.isVisible)
        super.onSaveInstanceState(outState)
    }

    private fun startDownload() {
        if (importing || DownloadService.state.value.running || playlist.state.value is PlaylistPreview.Loading) return
        val link = YouTubeLink.parse(binding.link.text.toString())
            ?: return showError(R.string.download_missing_link)
        binding.linkError.isVisible = false
        hideKeyboard()
        if (binding.playlistMode.isChecked) {
            if (link.playlistId == null) return showError(R.string.download_missing_list)
            DownloadService.clearResult()
            playlist.open(link)
        } else {
            requestDownload(DownloadBatch(listOf(link.videoId ?: return showError(R.string.download_missing_track))))
        }
    }

    private fun askPlaylistName(batch: DownloadBatch) {
        val fields = DownloadListNameBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.playlist_create_local)
            .setView(fields.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.playlist_create_continue, null)
            .show()
        actionDialog = dialog
        val create = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        fields.playlistName.doOnTextChanged { _, _, _, _ -> fields.nameInput.error = null }
        fields.playlistName.setOnEditorActionListener { _, action, _ ->
            action == EditorInfo.IME_ACTION_DONE && create.performClick()
        }
        create.setOnClickListener {
            val name = fields.playlistName.text.toString().trim()
            when {
                name.isEmpty() -> fields.nameInput.error = getString(R.string.pla_missing_name)
                PlaylistActivity.musicPlaylist.ref.any { it.name.equals(name, ignoreCase = true) } ->
                    fields.nameInput.error = getString(R.string.pla_duplicate)
                else -> {
                    dialog.dismiss()
                    requestDownload(batch.copy(playlistName = name))
                }
            }
        }
    }

    private fun listen(batch: DownloadBatch) {
        lifecycleScope.launch {
            // Downloads may have been removed since this result was first shown.
            val tracks = withContext(Dispatchers.IO) {
                runCatching {
                    val current = DownloadStorage(applicationContext).indexedDownloads(batch.selectedIds.toSet())
                    batch.resolve(current).ready
                }.getOrDefault(emptyList())
            }
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
            if (tracks.isEmpty()) {
                Toast.makeText(this@BaixarMusicas, R.string.playlist_unavailable_selection, Toast.LENGTH_SHORT).show()
            } else playSelection(tracks)
        }
    }

    private fun confirmReplace(message: Int, proceed: () -> Unit) {
        actionDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.playlist_replace_title)
            .setMessage(message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.playlist_create_continue) { _, _ -> proceed() }
            .show()
    }

    private fun requestDownload(batch: DownloadBatch, continuing: Boolean = false) {
        val previous = DownloadService.state.value.result
        if (!continuing && previous != null && previous.missing.isNotEmpty()) {
            confirmReplace(R.string.playlist_replace_pending) { requestDownload(batch, continuing = true) }
            return
        }
        if (batch.selectedIds.isEmpty() || playlist.pendingBatch != null || DownloadService.state.value.running) return
        val prefs = getSharedPreferences("downloads", MODE_PRIVATE)
        val permission = when {
            batch.toDownload.isEmpty() -> null
            Build.VERSION.SDK_INT <= Build.VERSION_CODES.P -> Manifest.permission.WRITE_EXTERNAL_STORAGE
            Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("askedNotifications", false) ->
                Manifest.permission.POST_NOTIFICATIONS
            else -> null
        }
        if (permission != null && checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            playlist.pendingBatch = batch
            if (permission == Manifest.permission.POST_NOTIFICATIONS) {
                prefs.edit().putBoolean("askedNotifications", true).apply()
            }
            requestPermission.launch(permission)
        } else {
            submit(batch)
        }
    }

    private fun submit(batch: DownloadBatch) {
        fun start(authorized: Boolean = false) {
            playlist.close()
            DownloadService.start(this, batch, authorized)
        }
        if (!hasYouTubeSession || batch.toDownload.isEmpty()) return start()
        // Consent applies only to this snapshot, never to pasted or subsequently shared links.
        actionDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.download_account_title)
            .setMessage(R.string.download_account_description)
            .setPositiveButton(R.string.download_anonymous) { _, _ -> start() }
            .setNeutralButton(R.string.download_with_session) { _, _ ->
                start(authorized = true)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showCount(selection: PlaylistSelection) = with(binding.preview) {
        count.text = getString(R.string.playlist_selected_count, selection.count, selection.tracks.size)
        toggleAll.setText(if (selection.allSelected) R.string.playlist_clear_all else R.string.playlist_choose_all)
        toggleAll.isVisible = selection.availableCount > 0
        val newCount = selection.downloadIds().size
        confirm.text = when {
            selection.count == 0 -> getString(R.string.playlist_download_selected)
            newCount > 0 -> resources.getQuantityString(R.plurals.playlist_download_count, newCount, newCount)
            selection.createPlaylist -> getString(R.string.playlist_create_local)
            else -> getString(R.string.playlist_listen_selection)
        }
        confirm.setIconResource(if (newCount > 0) R.drawable.download_arrow else 0)
        confirm.isEnabled = selection.count > 0
        confirm.alpha = if (confirm.isEnabled) 1f else 0.45f
    }

    private fun render(download: DownloadStatus, state: PlaylistPreview = playlist.state.value) = with(binding) {
        backFromPreview.isEnabled = state is PlaylistPreview.Ready || state is PlaylistPreview.Loading
        downloadForm.isVisible = state !is PlaylistPreview.Ready
        preview.root.isVisible = state is PlaylistPreview.Ready
        if (state is PlaylistPreview.Ready) {
            if ((preview.tracks.adapter as? PlaylistPreviewAdapter)?.selection !== state.selection) {
                preview.createList.isChecked = state.selection.createPlaylist
                preview.tracks.adapter = PlaylistPreviewAdapter(state.selection) { showCount(state.selection) }
                val unavailable = state.selection.tracks.size - state.selection.availableCount
                val notes = listOfNotNull(
                    if (state.mix) getString(R.string.playlist_mix_note, MIX_PREVIEW_LIMIT) else null,
                    if (unavailable > 0) resources.getQuantityString(
                        R.plurals.playlist_unavailable_count, unavailable, unavailable
                    ) else null
                )
                preview.note.text = notes.joinToString(" · ")
                preview.note.isVisible = notes.isNotEmpty()
                showCount(state.selection)
            }
            return@with
        }
        if (preview.tracks.adapter != null) preview.tracks.adapter = null
        val value = when (state) {
            PlaylistPreview.Loading -> DownloadStatus(getString(R.string.playlist_loading), running = true)
            is PlaylistPreview.Failed -> DownloadStatus(state.message, error = true)
            else -> download
        }
        link.setHint(if (playlistMode.isChecked) R.string.playlist_link_hint else R.string.download_link_hint)
        val enabled = !value.running && !importing
        listOf(link, paste, trackMode, playlistMode, session).forEach {
            it.isEnabled = enabled
            it.alpha = if (enabled) 1f else 0.6f
        }
        start.isEnabled = !importing
        start.setText(when {
            value.running -> R.string.download_stop
            playlistMode.isChecked -> R.string.download_start_playlist
            else -> R.string.download_start
        })
        start.setIconResource(when {
            value.running -> 0
            playlistMode.isChecked -> R.drawable.playlist_icon
            else -> R.drawable.download_arrow
        })
        previewWithSession.isVisible = state is PlaylistPreview.Failed && hasYouTubeSession && enabled
        listenSelection.isVisible = !value.result?.ready.isNullOrEmpty()
        val pending = value.result?.missing.orEmpty().size
        retrySelection.isVisible = pending > 0
        if (pending > 0) retrySelection.text = getString(R.string.playlist_pending_count, pending)
        statusPanel.isVisible = value.message.isNotBlank()
        status.text = value.message + (value.progress?.let { "  •  $it%" } ?: "")
        status.setTextColor(if (value.error) linkError.currentTextColor else getColor(R.color.ink))
        progress.isVisible = value.running
        progress.isIndeterminate = value.progress == null
        value.progress?.let { progress.progress = it }
        Unit
    }

    private fun renderSession() {
        val hasSession = hasYouTubeSession
        binding.previewWithSession.isVisible = hasSession && playlist.state.value is PlaylistPreview.Failed && !importing
        binding.session.setText(if (hasSession) R.string.download_remove else R.string.download_import)
        binding.sessionInfo.setText(if (hasSession) R.string.download_session_loaded else R.string.download_session_info)
    }

    private fun showOptions(visible: Boolean) {
        binding.options.isVisible = visible
        binding.chevron.rotation = if (visible) 180f else 0f
    }

    private fun hideKeyboard() {
        binding.link.clearFocus()
        WindowInsetsControllerCompat(window, binding.root).hide(WindowInsetsCompat.Type.ime())
    }

    private fun showError(message: Int) {
        binding.linkError.setText(message)
        binding.linkError.isVisible = true
    }
}
