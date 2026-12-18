package com.appshare

import com.appshare.util.QrCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class QrCodecTest {
    @Test
    fun connectUri_roundTrip() {
        val uri = QrCodec.connectUri("192.168.1.5", 47891, "dev123", "我的 手机&1")
        val peer = QrCodec.parse(uri)
        assertNotNull(peer)
        assertEquals("192.168.1.5", peer!!.host)
        assertEquals(47891, peer.port)
        assertEquals("dev123", peer.id)
        assertEquals("我的 手机&1", peer.name)
    }

    @Test
    fun parse_plainIpPort() {
        val peer = QrCodec.parse("10.233.4.10:47891")
        assertEquals("10.233.4.10", peer?.host)
        assertEquals(47891, peer?.port)
        assertNull(peer?.id)
        assertNull(QrCodec.parse("10.0.0.1:99999"))
        assertNull(QrCodec.parse("10.0.0.1:0"))
    }

    @Test
    fun parse_httpAndAppshareShortcuts() {
        val http = QrCodec.parse("http://10.0.0.3:8080")
        assertEquals("10.0.0.3", http?.host)
        assertEquals(8080, http?.port)

        val httpDefault = QrCodec.parse("http://10.0.0.3")
        assertEquals(47891, httpDefault?.port)

        val short = QrCodec.parse("appshare://10.0.0.4:5000")
        assertEquals("10.0.0.4", short?.host)
        assertEquals(5000, short?.port)
    }

    @Test
    fun parse_appshareQueryDefaultsPort() {
        val peer = QrCodec.parse("appshare://connect?host=10.0.0.2&name=Mac%20Book")
        assertEquals("10.0.0.2", peer?.host)
        assertEquals(47891, peer?.port)
        assertEquals("Mac Book", peer?.name)
    }

    @Test
    fun parse_invalid() {
        assertNull(QrCodec.parse(""))
        assertNull(QrCodec.parse("not a qr code"))
        assertNull(QrCodec.parse("appshare://connect?port=47891"))
        assertNull(QrCodec.parse("appshare://connect?host=10.0.0.2&port=70000"))
        assertNull(QrCodec.parse("ftp://10.0.0.2:21"))
    }
}
