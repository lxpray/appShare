package com.appshare.util

import java.net.Inet4Address
import java.net.NetworkInterface

object NetUtils {
    data class NetInfo(val ips: List<String>, val broadcasts: List<String>)

    fun netInfo(): NetInfo {
        val ips = ArrayList<String>()
        val broadcasts = LinkedHashSet<String>()
        try {
            val nis = NetworkInterface.getNetworkInterfaces() ?: return NetInfo(ips, broadcasts.toList())
            for (ni in nis) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) {
                    val addr = ia.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        addr.hostAddress?.let { ips.add(it) }
                        ia.broadcast?.hostAddress?.let { broadcasts.add(it) }
                    }
                }
            }
        } catch (_: Exception) {
        }
        broadcasts.add("255.255.255.255")
        return NetInfo(ips, broadcasts.toList())
    }
}
