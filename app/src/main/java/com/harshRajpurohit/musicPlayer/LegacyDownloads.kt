package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import java.io.File
import java.io.IOException

/** Android 7–9 only. Never treat every file in the shared music directory as ours. */
@Suppress("DEPRECATION")
internal class LegacyDownloads(private val context: Context) {
    private val directory = File(Environment.getExternalStorageDirectory(), DOWNLOAD_FOLDER)
    private val install = context.packageManager.getPackageInfo(context.packageName, 0)
    private val receipts = context.getSharedPreferences(
        "owned_downloads_${install.firstInstallTime}", Context.MODE_PRIVATE
    )

    private fun migrateOnce() {
        if (receipts.contains("migrated")) return
        val editor = receipts.edit()
        if (install.lastUpdateTime > install.firstInstallTime) {
            if (Environment.getExternalStorageState() !in
                setOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY)
            ) return
            if (directory.exists()) {
                val files = directory.listFiles() ?: return
                for (file in files) {
                    if (!isLegacyCandidate(file.name, file.lastModified(), install.firstInstallTime, install.lastUpdateTime)) continue
                    file.receipt()?.let { editor.putString(file.name, it) }
                }
            }
        }
        editor.putBoolean("migrated", true).apply()
    }

    // Only exact, still-present entries may appear in the library or block a download.
    fun files(): Map<String, DownloadName> {
        migrateOnce()
        val result = mutableMapOf<String, DownloadName>()
        for ((name, receipt) in receipts.all) {
            val download = downloadName(name) ?: continue
            val file = File(directory, name)
            if (receipt is String && receipt == file.receipt()) result[file.absolutePath] = download
        }
        return result
    }

    // Never run the migration to authorize deletion. It must have been recorded
    // when the library was read, before the user chose the track.
    fun deleteIfOwned(path: String, name: String, size: Long, deleteRow: () -> Boolean): Boolean {
        val file = File(directory, name)
        if (file.absolutePath != path) return false
        val expected = receipts.getString(name, null) ?: return false
        val root = Environment.getExternalStorageDirectory()
        if (!file.isRecordedDownload(root, expected, size)) return false
        if (!deleteRow() || file.exists()) return false
        if (receipts.getString(name, null) == expected) receipts.edit().remove(name).apply()
        return true
    }

    fun publish(track: File) {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException()
        var audio = File(directory, track.name)
        var suffix = 0
        while (!audio.createNewFile()) {
            audio = File(directory, "${track.nameWithoutExtension} (${++suffix}).m4a")
        }
        try {
            audio.outputStream().use { output -> track.inputStream().use { it.copyTo(output) } }
            val stamp = audio.receipt() ?: throw IOException()
            if (!receipts.edit().putString(audio.name, stamp).commit()) throw IOException()
        } catch (failure: Exception) {
            // Only roll back the incomplete file we created above.
            audio.delete()
            throw failure
        }
        MediaScannerConnection.scanFile(context, arrayOf(audio.absolutePath), arrayOf("audio/mp4"), null)
    }
}

internal fun File.receipt(): String? =
    if (isFile && length() > 0) "${length()}:${lastModified()}" else null

internal fun File.isRecordedDownload(root: File, stamp: String, size: Long): Boolean =
    downloadName(name) != null && parentFile == File(root, DOWNLOAD_FOLDER) &&
        canonicalFile == File(root.canonicalFile, DOWNLOAD_FOLDER + name) &&
        length() == size && receipt() == stamp
