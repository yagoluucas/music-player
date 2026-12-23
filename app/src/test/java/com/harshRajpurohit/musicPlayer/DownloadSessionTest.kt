package com.harshRajpurohit.musicPlayer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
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

    @Test fun invalidSessionNeverReturnsPlaintext() {
        val sealed = sealSession(data, key)
        assertThrows(GeneralSecurityException::class.java) { openSession(sealed, generator.generateKey()) }
        assertThrows(IllegalArgumentException::class.java) { openSession(byteArrayOf(1), key) }
        sealed[sealed.lastIndex] = (sealed.last().toInt() xor 1).toByte()
        assertThrows(GeneralSecurityException::class.java) { openSession(sealed, key) }
    }
}
