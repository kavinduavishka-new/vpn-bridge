package com.vpnbridge.shared.network

import com.vpnbridge.shared.model.HotspotInfo
import com.vpnbridge.shared.model.V2RayProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.Socket
import java.net.URL

/**
 * Shared JVM/Android network utilities for hotspot IP detection, active VPN tunnel
 * detection, local VPN proxy port probing, latency testing, and exit-IP verification.
 */
object NetworkDiscovery {

    private val vpnKeywords = listOf(
        "tun", "ppp", "wg", "wintun", "wireguard", "tap", "openvpn",
        "nordlynx", "proton", "tailscale", "warp", "zerotier", "anyconnect", "forti"
    )

    private val cellularKeywords = listOf("rmnet", "ccmni", "pdp", "wwan", "clat", "v4-")

    fun isVpnInterfaceName(name: String, displayName: String = ""): Boolean {
        val combined = "$name $displayName".lowercase()
        return vpnKeywords.any { combined.contains(it) }
    }

    fun detectHotspotAndVpn(upstreamInterfaceName: String? = null): HotspotInfo {
        var hotspotIp: String? = null
        var hotspotIface = "ap0"
        var vpnDetected = false
        var vpnIface: String? = null
        var vpnDetail: String? = null
        var fallbackLanGatewayIp: String? = null
        var fallbackLanIface: String? = null

        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() }
            .getOrDefault(emptyList())

        for (ni in interfaces) {
            if (!ni.isUp || ni.isLoopback) continue
            val name = ni.name.orEmpty()
            val display = ni.displayName.orEmpty()
            val lowerName = name.lowercase()

            if (isVpnInterfaceName(name, display)) {
                vpnDetected = true
                vpnIface = name
                vpnDetail = display.ifBlank { name }
                continue
            }

            if (cellularKeywords.any { lowerName.contains(it) }) continue

            val ipv4 = ni.inetAddresses.toList()
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress }
                ?.hostAddress ?: continue

            val isKnownHotspotName = lowerName.contains("ap") ||
                lowerName.contains("swlan") ||
                lowerName.contains("rndis") ||
                lowerName.contains("p2p") ||
                lowerName.contains("local") ||
                lowerName == "wlan1" ||
                lowerName == "wlan2"

            val isKnownHotspotIp = ipv4.startsWith("192.168.43.") ||
                ipv4.startsWith("192.168.49.") ||
                ipv4.startsWith("192.168.137.")

            if (isKnownHotspotName || isKnownHotspotIp) {
                hotspotIp = ipv4
                hotspotIface = name
            } else if (
                name != upstreamInterfaceName &&
                ipv4.endsWith(".1") &&
                (ipv4.startsWith("192.168.") || ipv4.startsWith("172."))
            ) {
                // Modern Android versions randomize tethering subnets (e.g. 192.168.148.1)
                fallbackLanGatewayIp = ipv4
                fallbackLanIface = name
            }
        }

        val resolvedIp = hotspotIp ?: fallbackLanGatewayIp ?: "192.168.43.1"
        val resolvedIface = if (hotspotIp != null) hotspotIface else (fallbackLanIface ?: "ap0")

        return HotspotInfo(
            hotspotIp = resolvedIp,
            interfaceName = resolvedIface,
            externalVpnDetected = vpnDetected,
            vpnInterfaceName = vpnIface,
            vpnDetail = vpnDetail
        )
    }

    fun isLocalPortOpen(port: Int, host: String = "127.0.0.1", timeoutMs: Int = 250): Boolean {
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            }
            true
        }.getOrDefault(false)
    }

    suspend fun measureTcpLatency(profile: V2RayProfile, timeoutMs: Int = 3500): Int? =
        withContext(Dispatchers.IO) {
            val start = System.nanoTime()
            runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(profile.address, profile.port), timeoutMs)
                }
                ((System.nanoTime() - start) / 1_000_000L).toInt()
            }.getOrNull()
        }

    suspend fun fetchPublicIp(socksHost: String?, socksPort: Int?): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("https://api.ipify.org")
                val conn = if (!socksHost.isNullOrBlank() && socksPort != null) {
                    val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(socksHost, socksPort))
                    url.openConnection(proxy) as HttpURLConnection
                } else {
                    url.openConnection() as HttpURLConnection
                }
                conn.connectTimeout = 7_000
                conn.readTimeout = 7_000
                conn.requestMethod = "GET"
                conn.inputStream.use { stream ->
                    BufferedReader(InputStreamReader(stream)).readText().trim()
                }
            }
        }
}
