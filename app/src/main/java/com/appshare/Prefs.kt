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

    private fun defaultName(): String = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android 设备"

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
                        name = o.optString("name", "未知设备"),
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
}
