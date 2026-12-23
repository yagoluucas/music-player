package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.security.GeneralSecurityException
import javax.crypto.KeyGenerator

class DownloadSessionTest {
    private val generator = KeyGenerator.getInstance("AES")
    private val key = generator.generateKey()
    private val data = "synthetic session, test only".toByteArray()

    @Test fun roundTripUsesFreshIvForEachImport() {
        val first = sealSession(data, key)
        val second = sealSession(data, key)
        assertFalse(first.contentEquals(second))
        assertArrayEquals(data, openSession(first, key))
        assertArrayEquals(data, openSession(second, key))
    }

    @Test fun migrationRetainsOldFileUntilEncryptedWriteSucceeds() {
        val source = File.createTempFile("session", ".txt")
        val target = File(source.parentFile, source.name + ".enc")
        try {
            source.writeText("# Netscape HTTP Cookie File\n.youtube.com\tTRUE\t/\tTRUE\t0\tTEST\tfake\n")
            val original = source.readBytes()
            assertThrows(GeneralSecurityException::class.java) {
                migrateSession(source, target, key) { throw GeneralSecurityException("Unavailable") }
            }
            assertArrayEquals(original, source.readBytes())
            migrateSession(source, target, key) { target.writeBytes(sealSession(it.toByteArray(), key)) }
            assertFalse(source.exists())
            assertTrue(String(openSession(target.readBytes(), key)).contains("TEST"))
        } finally {
            source.delete()
            target.delete()
        }
    }

    @Test fun migrationKeepsBothFilesWhenExistingTargetCannotBeAuthenticated() {
        val source = File.createTempFile("session", ".txt")
        val target = File.createTempFile("session", ".enc")
        try {
            source.writeText("# Netscape HTTP Cookie File\n.youtube.com\tTRUE\t/\tTRUE\t0\tTEST\tlegacy\n")
            val original = source.readBytes()
            val newer = sealSession(data, key)
            val corrupted = newer.copyOf().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
            target.writeBytes(corrupted)
            assertThrows(GeneralSecurityException::class.java) {
                migrateSession(source, target, key) { error("Do not replace the existing session") }
            }
            assertArrayEquals(original, source.readBytes())
            assertArrayEquals(corrupted, target.readBytes())

            target.writeBytes(newer)
            migrateSession(source, target, key) { error("Do not switch accounts") }
            assertFalse(source.exists())
            assertArrayEquals(newer, target.readBytes())
        } finally {
            source.delete()
            target.delete()
        }
    }

    @Test fun invalidSessionNeverReturnsPlaintext() {
        val sealed = sealSession(data, key)
        assertThrows(GeneralSecurityException::class.java) { openSession(sealed, generator.generateKey()) }
        assertThrows(IllegalArgumentException::class.java) { openSession(byteArrayOf(1), key) }
        sealed[sealed.lastIndex] = (sealed.last().toInt() xor 1).toByte()
        assertThrows(GeneralSecurityException::class.java) { openSession(sealed, key) }
    }
}
