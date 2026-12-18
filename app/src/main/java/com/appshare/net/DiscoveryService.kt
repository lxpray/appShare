package com.appshare.net


import com.appshare.I18n
import com.appshare.model.APP_PROTO_VERSION
import com.appshare.model.DISCOVERY_PORT
import com.appshare.model.Peer
import com.appshare.model.Protocol
import com.appshare.util.DeviceProfile
import com.appshare.util.NetUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/**
 * UDP 广播发现：每 2 秒广播一次 hello，同时监听其他 appShare 设备的 hello。
 * 新设备首次出现时立即单播回复，加速互相发现。
 */
class DiscoveryService(
    private val selfId: String,
    private val selfName: () -> String,
    private val selfModel: String,
    private val httpPort: () -> Int,
    private val selfCaps: () -> DeviceProfile,
    private val selfPub: () -> String = { "" },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val peerMap = ConcurrentHashMap<String, Peer>()
    private val _peers = MutableStateFlow<List<Peer>>(emptyList())
    val peers: StateFlow<List<Peer>> = _peers
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { runLoop() }
    }

    fun stop() {
        job?.cancel()
        job = null
        peerMap.clear()
        publish()
    }

    fun addManual(host: String, port: Int, ping: PingResult) {
        val id = ping.id.ifEmpty { "manual:$host:$port" }
        peerMap[id] = Peer(
            id = id, name = ping.name, model = ping.model, host = host, port = port,
            lastSeen = System.currentTimeMillis(), manual = true,
            abis = ping.caps.abis, sdk = ping.caps.sdk, freeBytes = ping.caps.freeBytes,
            canInstall = ping.caps.canInstall, pubKey = ping.pubKey
        )
        publish()
    }

    /** 移除某个地址对应的手工设备（WLAN 直连断开时清理） */
    fun removeManualByHost(host: String) {
        var changed = false
        val it = peerMap.entries.iterator()
        while (it.hasNext()) {
            val p = it.next().value
            if (p.manual && p.host == host) {
                it.remove()
                changed = true
            }
        }
        if (changed) publish()
    }

    /** 立即广播一次 hello 并顺带探测已知手工地址，用于「刷新附近设备」按钮 */
    fun refreshNow(onDone: (() -> Unit)? = null) {
        scope.launch {
            try {
                val data = helloBytes()
                DatagramSocket().use { s ->
                    s.broadcast = true
                    for (b in NetUtils.netInfo().broadcasts) {
                        try {
                            s.send(DatagramPacket(data, data.size, InetAddress.getByName(b), DISCOVERY_PORT))
                        } catch (_: Exception) {
                        }
                    }
                    // 对已知手工设备单播 hello，刷新其能力字段
                    for (p in peerMap.values.filter { it.manual }) {
                        try {
                            s.send(DatagramPacket(data, data.size, InetAddress.getByName(p.host), DISCOVERY_PORT))
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (_: Exception) {
            }
            try {
                onDone?.invoke()
            } catch (_: Exception) {
            }
        }
    }

    private fun publish() {
        _peers.value = peerMap.values.sortedBy { it.name.lowercase() }
    }

    private fun helloBytes(): ByteArray = JSONObject().apply {
        put("t", "hello")
        put("v", APP_PROTO_VERSION)
        put("id", selfId)
        put("name", selfName())
        put("model", selfModel)
        put("port", httpPort())
        Protocol.putCaps(this, selfCaps())
        selfPub().takeIf { it.isNotBlank() }?.let { put("pub", it) }
    }.toString().toByteArray(Charsets.UTF_8)

    private suspend fun runLoop() {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(DISCOVERY_PORT))
                soTimeout = 600
            }
            var lastHello = 0L
            val buf = ByteArray(2048)
            while (coroutineContext.isActive) {
                val now = System.currentTimeMillis()
                if (now - lastHello >= 2000) {
                    lastHello = now
                    broadcastHello(socket)
                }
                try {
                    val pkt = DatagramPacket(buf, buf.size)
                    socket.receive(pkt)
                    val host = pkt.address?.hostAddress
                    if (host != null) {
                        handlePacket(socket, String(pkt.data, 0, pkt.length, Charsets.UTF_8), host)
                    }
                } catch (_: SocketTimeoutException) {
                } catch (_: Exception) {
                }
                prune()
            }
        } catch (_: Exception) {
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun broadcastHello(socket: DatagramSocket) {
        val data = helloBytes()
        val info = NetUtils.netInfo()
        for (b in info.broadcasts) {
            try {
                socket.send(DatagramPacket(data, data.size, InetAddress.getByName(b), DISCOVERY_PORT))
            } catch (_: Exception) {
            }
        }
    }

    private fun handlePacket(socket: DatagramSocket, text: String, host: String) {
        val o = try {
            JSONObject(text)
        } catch (_: Exception) {
            return
        }
        if (o.optString("t") != "hello") return
        val id = o.optString("id")
        if (id.isEmpty() || id == selfId) return
        val port = o.optInt("port", 0)
        if (port <= 0) return
        val now = System.currentTimeMillis()
        val prev = peerMap[id]
        val isNew = prev == null || now - prev.lastSeen > 8000
        val caps = Protocol.readCaps(o)
        val peer = Peer(
            id = id,
            name = o.optString("name", I18n.t("设备")),
            model = o.optString("model", ""),
            host = host,
            port = port,
            lastSeen = now,
            manual = prev?.manual ?: false,
            abis = caps.abis,
            sdk = caps.sdk,
            freeBytes = caps.freeBytes,
            canInstall = caps.canInstall,
            pubKey = o.optString("pub", "")
        )
        peerMap[id] = peer
        if (isNew) {
            // 单播回复，让对方立刻发现我
            try {
                val data = helloBytes()
                socket.send(DatagramPacket(data, data.size, InetAddress.getByName(host), DISCOVERY_PORT))
            } catch (_: Exception) {
            }
        }
        publish()
    }

    private fun prune() {
        val now = System.currentTimeMillis()
        var changed = false
        val it = peerMap.entries.iterator()
        while (it.hasNext()) {
            val p = it.next().value
            if (!p.manual && now - p.lastSeen > 12000) {
                it.remove()
                changed = true
            }
        }
        if (changed) publish()
    }
}
