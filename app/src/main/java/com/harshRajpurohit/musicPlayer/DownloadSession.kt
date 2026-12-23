package com.harshRajpurohit.musicPlayer

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.InputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val KEY_NAME = "muusica.youtube.v1"
private const val CIPHER = "AES/GCM/NoPadding"
private const val IV_LENGTH = 12
private val sessionLock = Any()
private val Context.encryptedSession get() = File(noBackupFilesDir, "youtube-session.v1")
private val Context.legacySession get() = File(noBackupFilesDir, "youtube-cookies.txt")
private val Context.workingSession get() = File(cacheDir, "youtube-session.tmp")
internal val Context.hasYouTubeSession get() = encryptedSession.isFile || legacySession.isFile

private fun sessionKey(): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey(KEY_NAME, null) as? SecretKey)?.let { return it }
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    generator.init(KeyGenParameterSpec.Builder(
        KEY_NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
    ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .build())
    return generator.generateKey()
}

// The provider supplies a fresh IV on every import. Never persist the plaintext export.
internal fun sealSession(contents: ByteArray, key: SecretKey): ByteArray {
    val cipher = Cipher.getInstance(CIPHER)
    cipher.init(Cipher.ENCRYPT_MODE, key)
    require(cipher.iv.size == IV_LENGTH)
    return cipher.iv + cipher.doFinal(contents)
}

internal fun openSession(contents: ByteArray, key: SecretKey): ByteArray {
    require(contents.size > IV_LENGTH + 16)
    val cipher = Cipher.getInstance(CIPHER)
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, contents, 0, IV_LENGTH))
    return cipher.doFinal(contents, IV_LENGTH, contents.size - IV_LENGTH)
}

private fun Context.storeSession(data: String, key: SecretKey) {
    val temp = File.createTempFile("session", ".tmp", noBackupFilesDir)
    try {
        temp.writeBytes(sealSession(data.toByteArray(), key))
        check(temp.renameTo(encryptedSession))
    } finally {
        temp.delete()
    }
}

// Never erase a valid legacy export on transient Keystore or filesystem failure.
// The previous copy is private, excluded from backups and never passed to yt-dlp.
internal fun migrateSession(source: File, target: File, key: SecretKey, persist: (String) -> Unit) {
    if (!source.isFile) return
    if (!target.isFile) persist(source.inputStream().use(::readYouTubeCookies))
    // A previous attempt may have left both files. Authenticate the complete target
    // before removing the legacy copy. Never fall back to another account on error.
    openSession(target.readBytes(), key).fill(0)
    source.delete()
}

private fun Context.migrateLegacySession(key: SecretKey) {
    migrateSession(legacySession, encryptedSession, key) { storeSession(it, key) }
}

internal fun Context.prepareSessionStorage() {
    // A killed yt-dlp process may have left its private working copy behind.
    workingSession.delete()
    if (legacySession.exists()) CoroutineScope(Dispatchers.IO).launch {
        synchronized(sessionLock) {
            runCatching { migrateLegacySession(sessionKey()) }
        }
    }
}

internal fun Context.removeYouTubeSession(): Boolean = synchronized(sessionLock) {
    listOf(legacySession, encryptedSession, workingSession).map { !it.exists() || it.delete() }.all { it }
}

/** Copy only YouTube cookies, even when the selected export contains other sites. */
internal fun importSession(context: Context, uri: Uri) {
    val data = requireNotNull(context.contentResolver.openInputStream(uri)).use(::readYouTubeCookies)
    synchronized(sessionLock) {
        val key = sessionKey()
        context.storeSession(data, key)
        if (context.legacySession.isFile) {
            openSession(context.encryptedSession.readBytes(), key).fill(0)
            context.legacySession.delete()
        }
    }
}

internal class SessionUnavailable : Exception("Sessão indisponível. Importe o arquivo novamente.")

// Only invoked inside YouTubeDownload's mutex. yt-dlp expects a writable Netscape file.
// Keep any updates local to this operation and never persist them automatically.
internal suspend fun <T> Context.withDownloadSession(
    authorized: Boolean, action: suspend (File?) -> T
): T {
    if (!authorized) return action(null)
    val file = workingSession
    try {
        try {
            synchronized(sessionLock) {
                val key = sessionKey()
                migrateLegacySession(key)
                file.writeBytes(openSession(encryptedSession.readBytes(), key))
            }
        } catch (_: Exception) {
            throw SessionUnavailable()
        }
        return action(file)
    } finally {
        file.delete()
    }
}

internal fun readYouTubeCookies(input: InputStream): String {
    val bytes = ByteArray(512 * 1024 + 1)
    var size = 0
    while (size < bytes.size) {
        val count = input.read(bytes, size, bytes.size - size)
        if (count <= 0) break
        size += count
    }
    require(size < bytes.size)
    val lines = String(bytes, 0, size, Charsets.UTF_8).lineSequence().iterator()
    val header = lines.next().removePrefix("\uFEFF").trim()
    require(header == "# Netscape HTTP Cookie File" || header == "# HTTP Cookie File")
    val records = lines.asSequence().filter {
        val fields = it.removePrefix("#HttpOnly_").split('\t')
        val domain = fields[0].removePrefix(".").lowercase()
        (domain == "youtube.com" || domain.endsWith(".youtube.com")) &&
            fields.size == 7 && fields[1] in setOf("TRUE", "FALSE") &&
            fields[2].startsWith('/') && fields[3] in setOf("TRUE", "FALSE") &&
            (fields[4].isEmpty() || fields[4].toLongOrNull() != null) &&
            fields[5].isNotBlank()
    }.toList()
    require(records.isNotEmpty())
    return records.joinToString("\n", prefix = "# Netscape HTTP Cookie File\n\n", postfix = "\n")
}
