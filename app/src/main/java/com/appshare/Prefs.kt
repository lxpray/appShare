package com.appshare

import android.content.Context
import android.os.Build
import com.appshare.model.TrustedDevice
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("appshare", Context.MODE_PRIVATE)

    val deviceId: String = sp.getString("device_id", null) ?: run {
        val id = UUID.randomUUID().toString().replace("-", "").take(12)
        sp.edit().putString("device_id", id).apply()
        id
    }

    var deviceName: String
        get() = sp.getString("device_name", null)?.takeIf { it.isNotBlank() } ?: defaultName()
        set(value) {
            sp.edit().putString("device_name", value.trim()).apply()
        }

    private fun defaultName(): String = Build.MODEL?.takeIf { it.isNotBlank() } ?: I18n.t("Android 设备")

    // ---------------- 信任设备白名单 ----------------

    fun loadTrusted(): List<TrustedDevice> {
        val raw = sp.getString("trusted_devices", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<TrustedDevice>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                out.add(
                    TrustedDevice(
                        id = id,
                        name = o.optString("name", I18n.t("未知设备")),
                        model = o.optString("model", ""),
                        addedAt = o.optLong("addedAt", 0L)
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveTrusted(list: List<TrustedDevice>) {
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(
                JSONObject().apply {
                    put("id", d.id)
                    put("name", d.name)
                    put("model", d.model)
                    put("addedAt", d.addedAt)
                }
            )
        }
        sp.edit().putString("trusted_devices", arr.toString()).apply()
    }

    fun isTrustedId(id: String): Boolean = id.isNotBlank() && loadTrusted().any { it.id == id }

    /** 外观模式：0 跟随系统 1 浅色 2 深色 */
    var themeMode: Int
        get() = sp.getInt("theme_mode", 0)
        set(value) {
            sp.edit().putInt("theme_mode", value).apply()
        }

    /** 接收端安装应用成功后是否自动删除安装包 */
    var autoDeleteAfterInstall: Boolean
        get() = sp.getBoolean("auto_delete_after_install", true)
        set(value) {
            sp.edit().putBoolean("auto_delete_after_install", value).apply()
        }

    // ---------------- 设备加密身份（ECDH P-256 密钥对，首次使用时生成并持久化） ----------------

    @Volatile
    private var cachedPriv: java.security.PrivateKey? = null

    @Volatile
    private var cachedPubB64: String? = null

    private fun ensureKeys() {
        if (cachedPriv != null && cachedPubB64 != null) return
        synchronized(this) {
            if (cachedPriv != null && cachedPubB64 != null) return
            val privB64 = sp.getString("ec_priv", null)
            val pubB64 = sp.getString("ec_pub", null)
            if (!privB64.isNullOrBlank() && !pubB64.isNullOrBlank()) {
                try {
                    cachedPriv = com.appshare.util.TransferCrypto.privateKeyFromBase64(privB64)
                    cachedPubB64 = pubB64
                    return
                } catch (_: Exception) {
                    // 损坏则重新生成
                }
            }
            val kp = com.appshare.util.TransferCrypto.generateKeyPair()
            val newPriv = android.util.Base64.encodeToString(kp.private.encoded, android.util.Base64.NO_WRAP)
            val newPub = android.util.Base64.encodeToString(kp.public.encoded, android.util.Base64.NO_WRAP)
            sp.edit().putString("ec_priv", newPriv).putString("ec_pub", newPub).apply()
            cachedPriv = kp.private
            cachedPubB64 = newPub
        }
    }

    fun privateKey(): java.security.PrivateKey {
        ensureKeys()
        return cachedPriv!!
    }

    fun publicKeyBase64(): String {
        ensureKeys()
        return cachedPubB64!!
    }
}
