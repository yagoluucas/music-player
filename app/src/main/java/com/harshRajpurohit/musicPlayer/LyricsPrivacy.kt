package com.harshRajpurohit.musicPlayer

import android.content.Context
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal enum class LyricMode {
    WHEN_OPENED, AUTOMATIC, OFFLINE;

    fun allows(prefetch: Boolean) = this == AUTOMATIC || (this == WHEN_OPENED && !prefetch)
}

private const val PREFERENCES = "lyrics_privacy"
private const val MODE = "mode"

internal fun Context.lyricMode(): LyricMode {
    val saved = getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(MODE, null)
    return LyricMode.entries.firstOrNull { it.name == saved } ?: LyricMode.WHEN_OPENED
}

internal fun showLyricsPrivacy(context: Context) {
    MaterialAlertDialogBuilder(context)
        .setTitle(R.string.lyrics_privacy)
        .setSingleChoiceItems(R.array.lyrics_modes, context.lyricMode().ordinal) { dialog, which ->
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putString(MODE, LyricMode.entries[which].name).apply()
            dialog.dismiss()
        }
        .setNegativeButton(R.string.cancel, null)
        .show()
}
