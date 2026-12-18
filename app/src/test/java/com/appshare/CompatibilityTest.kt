package com.appshare

import com.appshare.data.AppFacts
import com.appshare.model.Peer
import com.appshare.model.RemoteAppInfo
import com.appshare.share.CompatLevel
import com.appshare.share.Compatibility
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

class CompatibilityTest {
    private lateinit var original: Locale
    private val mb = 1024L * 1024

    @Before
    fun setUp() {
        original = Locale.getDefault()
        I18n.refresh(Locale.SIMPLIFIED_CHINESE)
    }

    @After
    fun tearDown() {
        I18n.refresh(original)
    }

    private fun facts(
        abis: List<String> = listOf("arm64-v8a"),
        minSdk: Int = 26,
        targetSdk: Int = 35,
        sizeBytes: Long = 10 * mb,
        versionCode: Long = 10,
        sig: String = "sig-a"
    ) = AppFacts("com.demo.app", "Demo", "1.0", versionCode, minSdk, targetSdk, abis, sig, sizeBytes)

    private fun peer(
        abis: List<String> = listOf("arm64-v8a"),
        sdk: Int = 34,
        freeBytes: Long = 1024 * mb,
        canInstall: Boolean = true
    ) = Peer(
        id = "peer1", name = "Peer", model = "Test", host = "10.0.0.2", port = 47891,
        lastSeen = 0L, abis = abis, sdk = sdk, freeBytes = freeBytes, canInstall = canInstall
    )

    @Test
    fun compatibleDevice_passes() {
        val r = Compatibility.check(facts(), peer(), RemoteAppInfo(false))
        assertEquals(CompatLevel.OK, r.level)
        assertFalse(r.blocked)
    }

    @Test
    fun abiMismatch_blocked() {
        val r = Compatibility.check(facts(abis = listOf("arm64-v8a")), peer(abis = listOf("armeabi-v7a")), null)
        assertTrue(r.blocked)
        assertEquals("架构不符", r.tag)
        assertNotNull(r.reason)
        assertTrue(r.reason!!.contains("arm64-v8a"))
    }

    @Test
    fun unknownAbis_skipAbiRule() {
        val r = Compatibility.check(facts(), peer(abis = emptyList()), null)
        assertEquals(CompatLevel.OK, r.level)
    }

    @Test
    fun minSdkTooHigh_blocked() {
        val r = Compatibility.check(facts(minSdk = 33), peer(sdk = 31), null)
        assertTrue(r.blocked)
        assertEquals("系统过低", r.tag)
        assertTrue(r.reason!!.contains("13"))
        assertTrue(r.reason!!.contains("12"))
    }

    @Test
    fun android14RejectsOldTargetSdk() {
        val r = Compatibility.check(facts(targetSdk = 22), peer(sdk = 34), null)
        assertTrue(r.blocked)
        assertEquals("系统限制", r.tag)
        // Android 13 上同规则不生效
        val r13 = Compatibility.check(facts(targetSdk = 22), peer(sdk = 33), null)
        assertEquals(CompatLevel.OK, r13.level)
    }

    @Test
    fun lowStorage_blocked() {
        val r = Compatibility.check(facts(sizeBytes = 100 * mb), peer(freeBytes = 150 * mb), null)
        assertTrue(r.blocked)
        assertEquals("空间不足", r.tag)
    }

    @Test
    fun installedWithDifferentSignature_blocked() {
        val r = Compatibility.check(facts(sig = "sig-a"), peer(), RemoteAppInfo(true, 10, "sig-b"))
        assertTrue(r.blocked)
        assertEquals("签名冲突", r.tag)
    }

    @Test
    fun installedHigherVersion_blocked() {
        val r = Compatibility.check(facts(versionCode = 10), peer(), RemoteAppInfo(true, 11, "sig-a"))
        assertTrue(r.blocked)
        assertEquals("禁止降级", r.tag)
    }

    @Test
    fun installedSameOrOlderVersion_warnsOnly() {
        val same = Compatibility.check(facts(versionCode = 10), peer(), RemoteAppInfo(true, 10, "sig-a"))
        assertEquals(CompatLevel.OK, same.level)
        assertEquals("覆盖", same.tag)

        val older = Compatibility.check(facts(versionCode = 10), peer(), RemoteAppInfo(true, 9, "sig-a"))
        assertEquals(CompatLevel.OK, older.level)
        assertEquals("升级", older.tag)
    }

    @Test
    fun noInstallPermission_warn() {
        val r = Compatibility.check(facts(), peer(canInstall = false), null)
        assertEquals(CompatLevel.WARN, r.level)
        assertFalse(r.blocked)
        assertEquals("需授权", r.tag)
    }

    @Test
    fun legacyPeerWithoutInfo_warn() {
        val r = Compatibility.check(facts(), peer(abis = emptyList(), sdk = 0), null)
        assertEquals(CompatLevel.WARN, r.level)
        assertTrue(r.note!!.contains("较旧"))
    }

    @Test
    fun englishLabels() {
        I18n.refresh(Locale.ENGLISH)
        val r = Compatibility.check(facts(abis = listOf("x86")), peer(abis = listOf("arm64-v8a")), null)
        assertTrue(r.blocked)
        assertEquals("Wrong architecture", r.tag)
    }
}
