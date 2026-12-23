package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.harshRajpurohit.musicPlayer.ReleaseChecker.Result
import com.harshRajpurohit.musicPlayer.databinding.ActivitySettingsBinding
import kotlinx.coroutines.launch

fun Context.savedOrder() = getSharedPreferences("SORTING", Context.MODE_PRIVATE)
    .getInt("sortOrder", 0).coerceIn(resources.getStringArray(R.array.sort_labels).indices)

fun Context.selectOrder(after: () -> Unit) {
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.sort_by)
        .setSingleChoiceItems(R.array.sort_labels, savedOrder()) { dialog, order ->
            getSharedPreferences("SORTING", Context.MODE_PRIVATE).edit().putInt("sortOrder", order).apply()
            dialog.dismiss()
            after()
        }.show()
}

class SettingsActivity : AppCompatActivity() {
    private val chooseFolder = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        if (PreviousLibrary.connect(this, uri)) finish()
        else MaterialAlertDialogBuilder(this).setMessage(R.string.old_folder_hint)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(MainActivity.currentTheme[MainActivity.themeIndex])
        super.onCreate(savedInstanceState)
        val binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.back.setOnClickListener { finish() }
        binding.about.setOnClickListener { startActivity(Intent(this, AboutActivity::class.java)) }
        binding.versionName.text = getString(R.string.version, BuildConfig.VERSION_NAME)
        binding.checkUpdate.setOnClickListener { checkUpdate(binding) }
        if (intent.getBooleanExtra(AppUpdates.CHECK_NOW, false)) {
            intent.removeExtra(AppUpdates.CHECK_NOW)
            checkUpdate(binding)
        }
        binding.oldMusic.setOnClickListener { chooseFolder.launch(PreviousLibrary.folderUri) }
        binding.sortBtn.setOnClickListener { selectOrder {} }
        val colors = listOf(R.color.cool_pink, R.color.cool_blue, R.color.purple_500, R.color.cool_green, R.color.accent)
        val names = listOf("Rosa", "Azul", "Lilás", "Menta", "Lima")
        val size = (48 * resources.displayMetrics.density).toInt()
        for (index in listOf(4, 3, 1, 2, 0)) {
            val swatch = ImageButton(this).apply {
                contentDescription = names[index]
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(getColor(colors[index]))
                }
                if (MainActivity.themeIndex == index) {
                    setImageResource(R.drawable.check_icon)
                    setColorFilter(getColor(R.color.surface_base))
                }
                setOnClickListener {
                    MainActivity.themeIndex = index
                    getSharedPreferences("THEMES", MODE_PRIVATE).edit().putInt("themeIndex", index).apply()
                    recreate()
                }
            }
            binding.swatches.addView(swatch, LinearLayout.LayoutParams(size, size).apply { marginEnd = size / 6 })
        }
    }

    private fun checkUpdate(binding: ActivitySettingsBinding) {
        binding.checkUpdate.isEnabled = false
        binding.updateStatus.isVisible = true
        binding.updateStatus.setText(R.string.update_checking)
        lifecycleScope.launch {
            val result = AppUpdates.check(this@SettingsActivity, manual = true)
            lifecycle.withResumed {
                binding.checkUpdate.isEnabled = true
                binding.updateStatus.text = when (result) {
                    is Result.Available -> {
                        AppUpdates.prompt(this@SettingsActivity, result)
                        getString(R.string.update_available, result.version)
                    }
                    Result.NoRelease -> getString(R.string.update_no_release)
                    Result.MissingApk -> getString(R.string.update_no_file)
                    Result.UpToDate -> getString(R.string.update_current)
                    Result.RateLimited -> getString(R.string.update_limit)
                    else -> getString(R.string.update_failed)
                }
            }
        }
    }
}
