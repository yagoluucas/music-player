package com.harshRajpurohit.musicPlayer

import android.content.Context
import com.google.android.material.dialog.MaterialAlertDialogBuilder

private fun Context.shufflePreferences() = getSharedPreferences("SHUFFLE", Context.MODE_PRIVATE)

internal fun Context.shuffleMode() = ShuffleMode.entries.firstOrNull {
    it.name == shufflePreferences().getString("mode", null)
} ?: ShuffleMode.NORMAL

internal fun Context.showShuffleSettings() {
    MaterialAlertDialogBuilder(this)
        .setTitle("Próximo aleatório")
        .setSingleChoiceItems(ShuffleMode.entries.map { it.label }.toTypedArray(), shuffleMode().ordinal) { dialog, i ->
            shufflePreferences().edit().putString("mode", ShuffleMode.entries[i].name).apply()
            dialog.dismiss()
        }
        .setNegativeButton(R.string.cancel, null)
        .show()
}
