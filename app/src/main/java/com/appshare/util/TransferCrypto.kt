package com.appshare.util

import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 设备间文件传输加密：
 * - ECDH(P-256) 协商共享密钥，HKDF-SHA256 按 requestId 派生 32 字节会话密钥
 * - 文件按固定 64KB 明文分块，每块 AES-256-GCM 加密并附加 16 字节 tag
 * - nonce = SHA-256(会话密钥) 前 8 字节 + 块序号（4 字节大端），每块独立可校验
 * - 支持按块边界断点续传（Range 偏移必须是 CIPHER_CHUNK 的整数倍）
 * - 不支持加密的对端（无公钥/旧版）自动降级为明文传输
 */
object TransferCrypto {
    const val CHUNK = 64 * 1024
    const val TAG = 16
    const val CIPHER_CHUNK = CHUNK + TAG
    private const val INFO = "appShare/file/v1"

    fun generateKeyPair(): KeyPair {
        val gen = KeyPairGenerator.getInstance("EC")
        gen.initialize(ECGenParameterSpec("secp256r1"))
        return gen.generateKeyPair()
    }

    fun privateKeyFromBase64(b64: String): PrivateKey =
        KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(Base64.decode(b64, Base64.NO_WRAP)))

    fun publicKeyFromBase64(b64: String): PublicKey =
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(b64, Base64.NO_WRAP)))

    /** ECDH + HKDF 派生会话密钥；对端公钥无效时返回 null（降级明文） */
    fun deriveKey(privateKey: PrivateKey, remotePubBase64: String, requestId: String): ByteArray? {
        if (remotePubBase64.isBlank()) return null
        return try {
            val ka = KeyAgreement.getInstance("ECDH")
            ka.init(privateKey)
            ka.doPhase(publicKeyFromBase64(remotePubBase64), true)
            val shared = ka.generateSecret()
            hkdfSha256(shared, requestId.toByteArray(Charsets.UTF_8), INFO.toByteArray(Charsets.UTF_8), 32)
        } catch (_: Exception) {
            null
        }
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, len: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(if (salt.isEmpty()) ByteArray(32) else salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        mac.update(info)
        mac.update(1.toByte())
        return mac.doFinal().copyOf(len)
    }

    /** 明文长度对应的密文总长度（每块附加 TAG 字节） */
    fun cipherLength(plainLen: Long): Long {
        if (plainLen <= 0) return 0
        val chunks = (plainLen + CHUNK - 1) / CHUNK
        return plainLen + chunks * TAG
    }

    /** 由会话密钥派生的 nonce 前缀（8 字节） */
    fun noncePrefix(key: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(key).copyOf(8)

    private fun nonce(prefix: ByteArray, index: Int): ByteArray {
        val n = ByteArray(12)
        System.arraycopy(prefix, 0, n, 0, 8)
        n[8] = (index ushr 24).toByte()
        n[9] = (index ushr 16).toByte()
        n[10] = (index ushr 8).toByte()
        n[11] = index.toByte()
        return n
    }

    fun encryptChunk(key: ByteArray, prefix: ByteArray, index: Int, plain: ByteArray, len: Int): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce(prefix, index)))
        return c.doFinal(plain, 0, len)
    }

    fun decryptChunk(key: ByteArray, prefix: ByteArray, index: Int, cipher: ByteArray, len: Int): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce(prefix, index)))
        return c.doFinal(cipher, 0, len)
    }
}
