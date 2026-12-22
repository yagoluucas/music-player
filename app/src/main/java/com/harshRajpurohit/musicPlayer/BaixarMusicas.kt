package com.harshRajpurohit.musicPlayer

import android.Manifest
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.harshRajpurohit.musicPlayer.databinding.ActivityBaixarMusicasBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BaixarMusicas : AppCompatActivity() {
    private lateinit var binding: ActivityBaixarMusicasBinding
    private var pendingUrl: String? = null
    private var importing = false
    private val requestPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val url = pendingUrl
        pendingUrl = null
        // Android 13+ allows foreground downloads even without notification permission.
        if (granted || Build.VERSION.SDK_INT >= 33) {
            if (url != null) DownloadService.start(this, url)
        } else {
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
        pendingUrl = savedInstanceState?.getString("pendingUrl")
        with(binding) {
            link.doAfterTextChanged { text ->
                linkError.isVisible = false
                paste.setText(if (text.isNullOrEmpty()) R.string.download_paste else R.string.download_clear)
                val parsed = YouTubeLink.parse(text.toString()) ?: return@doAfterTextChanged
                when {
                    parsed.videoId == null -> playlistMode.isChecked = true
                    parsed.playlistId == null -> trackMode.isChecked = true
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
                render(DownloadService.state.value)
            }
            link.setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) {
                    hideKeyboard()
                    true
                } else false
            }
            start.setOnClickListener {
                if (DownloadService.state.value.running) DownloadService.cancel(this@BaixarMusicas)
                else startDownload()
            }
            optionsToggle.setOnClickListener { showOptions(!options.isVisible) }
            showOptions(savedInstanceState?.getBoolean("options") == true)
            session.setOnClickListener {
                if (youtubeSession.exists()) {
                    if (!youtubeSession.delete()) {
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
                DownloadService.state.collect(::render)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingUrl", pendingUrl)
        outState.putBoolean("options", binding.options.isVisible)
        super.onSaveInstanceState(outState)
    }

    private fun startDownload() {
        val link = YouTubeLink.parse(binding.link.text.toString())
            ?: return showError(R.string.download_missing_link)
        val playlist = binding.playlistMode.isChecked
        val url = link.url(playlist) ?: return showError(
            if (playlist) R.string.download_missing_list else R.string.download_missing_track
        )
        binding.linkError.isVisible = false
        hideKeyboard()
        val prefs = getSharedPreferences("downloads", MODE_PRIVATE)
        val permission = when {
            Build.VERSION.SDK_INT <= Build.VERSION_CODES.P -> Manifest.permission.WRITE_EXTERNAL_STORAGE
            Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("askedNotifications", false) ->
                Manifest.permission.POST_NOTIFICATIONS
            else -> null
        }
        if (permission != null && checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            pendingUrl = url
            if (permission == Manifest.permission.POST_NOTIFICATIONS) {
                prefs.edit().putBoolean("askedNotifications", true).apply()
            }
            requestPermission.launch(permission)
        } else {
            DownloadService.start(this, url)
        }
    }

    private fun render(value: DownloadStatus) = with(binding) {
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
        start.setIconResource(if (value.running) 0 else R.drawable.download_arrow)
        statusPanel.isVisible = value.message.isNotBlank()
        status.text = value.message + (value.progress?.let { "  •  $it%" } ?: "")
        status.setTextColor(if (value.error) linkError.currentTextColor else getColor(R.color.ink))
        progress.isVisible = value.running
        progress.isIndeterminate = value.progress == null
        value.progress?.let { progress.progress = it }
        Unit
    }

    private fun renderSession() {
        val hasSession = youtubeSession.isFile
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
