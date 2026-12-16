package com.appshare

import android.content.Context
import android.os.Build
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
}
