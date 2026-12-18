package com.appshare.net


import com.appshare.I18n
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pDeviceList
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** 搜索到的 WLAN 直连（Wi-Fi Direct）设备 */
data class P2pDeviceInfo(
    val name: String,
    val address: String,
    val status: Int,
    val isGroupOwner: Boolean = false
) {
    val statusText: String
        get() = when (status) {
            WifiP2pDevice.CONNECTED -> I18n.t("已连接")
            WifiP2pDevice.INVITED -> I18n.t("等待确认…")
            WifiP2pDevice.FAILED -> I18n.t("连接失败")
            WifiP2pDevice.AVAILABLE -> I18n.t("可连接")
            WifiP2pDevice.UNAVAILABLE -> I18n.t("不可用")
            else -> ""
        }
}

/** 免路由器直连状态 */
data class P2pState(
    val supported: Boolean = true,
    val enabled: Boolean = false,
    val discovering: Boolean = false,
    val devices: List<P2pDeviceInfo> = emptyList(),
    val connectingAddress: String? = null,
    val connectingName: String? = null,
    val connected: Boolean = false,
    val isOwner: Boolean = false,
    val ownerAddress: String? = null,
    val ownName: String = "",
    val message: String? = null,
    val error: String? = null
)

/**
 * WLAN 直连（Wi-Fi Direct）封装：
 * - 搜索附近开启 WLAN 直连的设备
 * - 一键与对方建立点对点连接（无需路由器 / 热点）
 * - 组网成功后通过 onConnected 回调告知引擎（连接端拿到组主 IP，组主等待对方通告）
 */
class WifiDirectManager(
    context: Context,
    private val onConnected: (isOwner: Boolean, ownerAddress: String?) -> Unit,
    private val onDisconnected: () -> Unit
) {
    private val appContext = context.applicationContext
    private val manager: WifiP2pManager? = try {
        appContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    } catch (_: Exception) {
        null
    }
    private var channel: WifiP2pManager.Channel? = null
    private val _state = MutableStateFlow(P2pState(supported = manager != null))
    val state: StateFlow<P2pState> = _state
    private var registered = false
    private val handler = Handler(Looper.getMainLooper())
    private var stopDiscoverTask: Runnable? = null
    private var connectTimeoutTask: Runnable? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            when (intent?.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val st = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                    val enabled = st == WifiP2pManager.WIFI_P2P_STATE_ENABLED
                    _state.update {
                        if (enabled) it.copy(enabled = true)
                        else it.copy(
                            enabled = false,
                            discovering = false,
                            devices = emptyList(),
                            connectingAddress = null,
                            connectingName = null,
                            message = null,
                            error = if (it.connected) I18n.t("WLAN 已关闭，直连已中断") else null
                        )
                    }
                }

                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> requestPeers()

                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> requestConnection()

                WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION -> {
                    val dev: WifiP2pDevice? = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE, WifiP2pDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_DEVICE)
                    }
                    if (dev != null && !dev.deviceName.isNullOrBlank()) {
                        _state.update { it.copy(ownName = dev.deviceName) }
                    }
                }
            }
        }
    }

    private fun ensureChannel(): WifiP2pManager.Channel? {
        val m = manager ?: return null
        if (channel == null) {
            try {
                channel = m.initialize(appContext, Looper.getMainLooper()) {
                    channel = null
                    _state.update { it.copy(error = I18n.t("WLAN 直连通道已断开，请关闭后重试")) }
                }
            } catch (_: Exception) {
                _state.update { it.copy(error = I18n.t("当前设备无法使用 WLAN 直连"), supported = false) }
            }
        }
        return channel
    }

    /** 注册系统广播并初始化状态（应用启动时调用一次） */
    fun register() {
        if (registered) return
        if (manager == null) {
            _state.update { it.copy(supported = false) }
            return
        }
        ensureChannel()
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }
        try {
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
        } catch (_: Exception) {
        }
        val wifiOn = try {
            (appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.isWifiEnabled == true
        } catch (_: Exception) {
            false
        }
        _state.update { it.copy(enabled = wifiOn || it.enabled) }
        requestPeers()
        requestConnection()
    }

    fun unregister() {
        if (!registered) return
        try {
            appContext.unregisterReceiver(receiver)
        } catch (_: Exception) {
        }
        registered = false
    }

    private fun isLocationEnabled(): Boolean {
        return try {
            val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm.isLocationEnabled
            } else {
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        } catch (_: Exception) {
            true
        }
    }

    private fun cancelStopTask() {
        stopDiscoverTask?.let { handler.removeCallbacks(it) }
        stopDiscoverTask = null
    }

    private fun cancelConnectTimeout() {
        connectTimeoutTask?.let { handler.removeCallbacks(it) }
        connectTimeoutTask = null
    }

    private fun stopDiscoverOnly() {
        val m = manager
        val ch = channel
        if (m != null && ch != null) {
            try {
                m.stopPeerDiscovery(ch, null)
            } catch (_: Exception) {
            }
        }
    }

    fun startDiscovery() {
        val m = manager
        val ch = ensureChannel()
        if (m == null || ch == null) {
            _state.update { it.copy(error = I18n.t("此设备不支持 WLAN 直连"), discovering = false) }
            return
        }
        if (_state.value.connected) {
            _state.update { it.copy(discovering = false, message = I18n.t("已建立直连，可直接互传文件")) }
            return
        }
        // 搜索 WLAN 直连设备依赖定位开关（Android 12 及以下必现；部分新系统同样要求）
        if (!isLocationEnabled()) {
            _state.update {
                it.copy(
                    discovering = false,
                    error = I18n.t("请开启系统「位置信息」开关（搜索 WLAN 直连设备需要）")
                )
            }
            return
        }
        if (!_state.value.enabled) {
            _state.update { it.copy(discovering = false, error = I18n.t("请先开启系统 WLAN")) }
            return
        }
        cancelStopTask()
        _state.update { it.copy(discovering = true, error = null, message = null) }
        try {
            m.discoverPeers(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _state.update { it.copy(discovering = true, error = null) }
                }

                override fun onFailure(reason: Int) {
                    _state.update {
                        it.copy(
                            discovering = false,
                            error = when (reason) {
                                WifiP2pManager.P2P_UNSUPPORTED -> I18n.t("此设备不支持 WLAN 直连")
                                WifiP2pManager.BUSY -> I18n.t("系统忙碌，请稍后重试")
                                else -> I18n.t("搜索失败：%s", reasonText(reason))
                            }
                        )
                    }
                }
            })
            // 30 秒后自动停止搜索，避免持续占用 Wi-Fi 模块
            val task = Runnable {
                if (_state.value.discovering && !_state.value.connected) {
                    stopDiscoverOnly()
                    _state.update { it.copy(discovering = false, message = I18n.t("搜索结束，可点「重新搜索」")) }
                }
            }
            stopDiscoverTask = task
            handler.postDelayed(task, 30_000L)
        } catch (e: SecurityException) {
            _state.update { it.copy(discovering = false, error = I18n.t("缺少附近设备/位置信息权限，请授权后重试")) }
        } catch (e: Exception) {
            _state.update { it.copy(discovering = false, error = I18n.t("搜索失败：%s", e.message ?: I18n.t("未知错误"))) }
        }
    }

    fun stopDiscovery() {
        cancelStopTask()
        if (_state.value.discovering) stopDiscoverOnly()
        _state.update { it.copy(discovering = false) }
    }

    fun connect(address: String, name: String) {
        val m = manager
        val ch = ensureChannel()
        if (m == null || ch == null) {
            _state.update { it.copy(error = I18n.t("此设备不支持 WLAN 直连")) }
            return
        }
        if (_state.value.connected) return
        cancelStopTask()
        cancelConnectTimeout()
        val config = WifiP2pConfig().apply {
            deviceAddress = address
            // 0：发起方倾向作为客户端，对方成为组主（热点端）
            groupOwnerIntent = 0
            wps.setup = WpsInfo.PBC
        }
        _state.update {
            it.copy(
                discovering = false,
                connectingAddress = address,
                connectingName = name,
                error = null,
                message = I18n.t("正在与 %s 建立直连，如系统弹出确认请点「同意」…", name)
            )
        }
        try {
            m.connect(ch, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    // 实际组网结果通过 WIFI_P2P_CONNECTION_CHANGED 广播回调
                }

                override fun onFailure(reason: Int) {
                    cancelConnectTimeout()
                    _state.update {
                        it.copy(
                            connectingAddress = null,
                            connectingName = null,
                            message = null,
                            error = when (reason) {
                                WifiP2pManager.BUSY -> I18n.t("正在处理上一个连接请求，请稍后重试")
                                WifiP2pManager.P2P_UNSUPPORTED -> I18n.t("对方或本机不支持 WLAN 直连")
                                else -> reasonText(reason)
                            }
                        )
                    }
                }
            })
            val task = Runnable {
                val s = _state.value
                if (!s.connected && s.connectingAddress == address) {
                    try {
                        m.cancelConnect(ch, null)
                    } catch (_: Exception) {
                    }
                    _state.update {
                        it.copy(
                            connectingAddress = null,
                            connectingName = null,
                            message = null,
                            error = I18n.t("连接超时，请确认对方已打开 WLAN 直连页面后重试")
                        )
                    }
                }
            }
            connectTimeoutTask = task
            handler.postDelayed(task, 30_000L)
        } catch (e: SecurityException) {
            _state.update {
                it.copy(
                    connectingAddress = null,
                    connectingName = null,
                    message = null,
                    error = I18n.t("缺少附近设备/位置信息权限，请授权后重试")
                )
            }
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    connectingAddress = null,
                    connectingName = null,
                    message = null,
                    error = I18n.t("连接失败：%s", e.message ?: I18n.t("未知错误"))
                )
            }
        }
    }

    fun disconnect() {
        val m = manager
        val ch = channel
        cancelStopTask()
        cancelConnectTimeout()
        val wasConnected = _state.value.connected
        val wasConnecting = _state.value.connectingAddress != null
        if (m != null && ch != null) {
            try {
                if (wasConnecting) m.cancelConnect(ch, null)
                m.removeGroup(ch, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {}
                    override fun onFailure(reason: Int) {}
                })
            } catch (_: Exception) {
            }
        }
        _state.update {
            it.copy(
                connected = false,
                isOwner = false,
                ownerAddress = null,
                connectingAddress = null,
                connectingName = null,
                discovering = false,
                message = null,
                error = null
            )
        }
        if (wasConnected) onDisconnected()
    }

    private fun requestPeers() {
        val m = manager ?: return
        val ch = channel ?: return
        try {
            m.requestPeers(ch) { list: WifiP2pDeviceList? ->
                val devs = list?.deviceList?.map { d ->
                    P2pDeviceInfo(
                        name = d.deviceName?.ifBlank { d.deviceAddress } ?: d.deviceAddress,
                        address = d.deviceAddress ?: "",
                        status = d.status,
                        isGroupOwner = try {
                            d.isGroupOwner
                        } catch (_: Exception) {
                            false
                        }
                    )
                }?.filter { it.address.isNotBlank() }
                    ?.sortedWith(compareBy({ if (it.status == WifiP2pDevice.CONNECTED) 0 else 1 }, { it.name.lowercase() }))
                    ?: emptyList()
                _state.update { it.copy(devices = devs) }
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    private fun requestConnection() {
        val m = manager ?: return
        val ch = channel ?: return
        try {
            m.requestConnectionInfo(ch) { info: WifiP2pInfo? ->
                if (info == null) return@requestConnectionInfo
                val owner = info.groupOwnerAddress?.hostAddress
                if (info.groupFormed) {
                    cancelConnectTimeout()
                    val wasConnected = _state.value.connected
                    _state.update {
                        it.copy(
                            connected = true,
                            isOwner = info.isGroupOwner,
                            ownerAddress = owner,
                            connectingAddress = null,
                            connectingName = null,
                            discovering = false,
                            message = null,
                            error = null
                        )
                    }
                    if (!wasConnected) onConnected(info.isGroupOwner, owner)
                } else if (_state.value.connected) {
                    _state.update {
                        it.copy(
                            connected = false,
                            isOwner = false,
                            ownerAddress = null,
                            message = null
                        )
                    }
                    onDisconnected()
                }
            }
        } catch (_: SecurityException) {
            _state.update { it.copy(error = I18n.t("缺少附近设备/位置信息权限")) }
        } catch (_: Exception) {
        }
    }

    private fun reasonText(reason: Int): String = when (reason) {
        WifiP2pManager.P2P_UNSUPPORTED -> I18n.t("此设备不支持 WLAN 直连")
        WifiP2pManager.BUSY -> I18n.t("系统忙碌，请稍后重试")
        WifiP2pManager.NO_SERVICE_REQUESTS -> I18n.t("请先重新搜索设备")
        WifiP2pManager.ERROR -> I18n.t("WLAN 直连操作失败")
        else -> I18n.t("WLAN 直连失败（%s）", reason)
    }
}
