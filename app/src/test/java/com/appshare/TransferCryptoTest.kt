package com.appshare

import com.appshare.util.TransferCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

class TransferCryptoTest {
    private fun pubB64(kp: java.security.KeyPair): String =
        Base64.getEncoder().encodeToString(kp.public.encoded)

    @Test
    fun ecdh_derivesSameKeyOnBothSides() {
        val a = TransferCrypto.generateKeyPair()
        val b = TransferCrypto.generateKeyPair()
        val keyA = TransferCrypto.deriveKey(a.private, pubB64(b), "request-1")
        val keyB = TransferCrypto.deriveKey(b.private, pubB64(a), "request-1")
        assertNotNull(keyA)
        assertEquals(32, keyA!!.size)
        assertArrayEquals(keyA, keyB)
    }

    @Test
    fun ecdh_differentRequestIdsGiveDifferentKeys() {
        val a = TransferCrypto.generateKeyPair()
        val b = TransferCrypto.generateKeyPair()
        val k1 = TransferCrypto.deriveKey(a.private, pubB64(b), "req-1")
        val k2 = TransferCrypto.deriveKey(a.private, pubB64(b), "req-2")
        assertNotNull(k1)
        assertNotNull(k2)
        assertFalse(k1.contentEquals(k2))
    }

    @Test
    fun ecdh_invalidPeerKeyFallsBackToNull() {
        val a = TransferCrypto.generateKeyPair()
        assertNull(TransferCrypto.deriveKey(a.private, "", "req"))
        assertNull(TransferCrypto.deriveKey(a.private, "not-base64!!", "req"))
        assertNull(TransferCrypto.deriveKey(a.private, Base64.getEncoder().encodeToString("bad".toByteArray()), "req"))
    }

    @Test
    fun keySerialization_roundTrip() {
        val kp = TransferCrypto.generateKeyPair()
        val priv = Base64.getEncoder().encodeToString(kp.private.encoded)
        val restored = TransferCrypto.privateKeyFromBase64(priv)
        val other = TransferCrypto.generateKeyPair()
        val k1 = TransferCrypto.deriveKey(kp.private, pubB64(other), "req")
        val k2 = TransferCrypto.deriveKey(restored, pubB64(other), "req")
        assertNotNull(k1)
        assertArrayEquals(k1, k2)
    }

    @Test
    fun cipherLength_countsTagPerChunk() {
        assertEquals(0L, TransferCrypto.cipherLength(0))
        assertEquals(17L, TransferCrypto.cipherLength(1))
        assertEquals((TransferCrypto.CHUNK + TransferCrypto.TAG).toLong(), TransferCrypto.cipherLength(TransferCrypto.CHUNK.toLong()))
        assertEquals(
            (TransferCrypto.CHUNK + 1).toLong() + 2L * TransferCrypto.TAG,
            TransferCrypto.cipherLength(TransferCrypto.CHUNK + 1L)
        )
        assertEquals(
            TransferCrypto.CHUNK * 3L + 3L * TransferCrypto.TAG,
            TransferCrypto.cipherLength(TransferCrypto.CHUNK * 3L)
        )
    }

    @Test
    fun encryptDecryptChunk_roundTrip() {
        val a = TransferCrypto.generateKeyPair()
        val b = TransferCrypto.generateKeyPair()
        val key = TransferCrypto.deriveKey(a.private, pubB64(b), "req")!!
        val prefix = TransferCrypto.noncePrefix(key)
        assertEquals(8, prefix.size)
        val plain = ByteArray(1000) { (it % 251).toByte() }
        val ct = TransferCrypto.encryptChunk(key, prefix, 3, plain, plain.size)
        assertEquals(plain.size + TransferCrypto.TAG, ct.size)
        val back = TransferCrypto.decryptChunk(key, prefix, 3, ct, ct.size)
        assertArrayEquals(plain, back)
    }

    @Test
    fun encryptedChunk_rejectsTamperingAndWrongIndex() {
        val a = TransferCrypto.generateKeyPair()
        val b = TransferCrypto.generateKeyPair()
        val key = TransferCrypto.deriveKey(a.private, pubB64(b), "req")!!
        val prefix = TransferCrypto.noncePrefix(key)
        val plain = ByteArray(4096) { it.toByte() }
        val ct = TransferCrypto.encryptChunk(key, prefix, 0, plain, plain.size)

        val tampered = ct.copyOf().also { it[10] = (it[10].toInt() xor 0x01).toByte() }
        try {
            TransferCrypto.decryptChunk(key, prefix, 0, tampered, tampered.size)
            fail("tampered ciphertext must fail authentication")
        } catch (_: Exception) {
        }
        try {
            TransferCrypto.decryptChunk(key, prefix, 1, ct, ct.size)
            fail("wrong chunk index must fail authentication")
        } catch (_: Exception) {
        }
        try {
            TransferCrypto.decryptChunk(key, prefix, 0, ct, ct.size - 1)
            fail("truncated ciphertext must fail authentication")
        } catch (_: Exception) {
        }
        assertTrue(ct.size > plain.size)
    }
}
