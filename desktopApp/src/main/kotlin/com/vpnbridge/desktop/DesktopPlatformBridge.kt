package com.vpnbridge.desktop

import com.vpnbridge.shared.model.BridgeConfig
import com.vpnbridge.shared.model.DetectedVpnApp
import com.vpnbridge.shared.model.HotspotInfo
import com.vpnbridge.shared.model.PlatformCapabilities
import com.vpnbridge.shared.model.V2RayProfile
import com.vpnbridge.shared.network.NetworkDiscovery
import com.vpnbridge.shared.platform.PlatformBridge
import com.vpnbridge.shared.proxy.LocalProxyBridge
import com.vpnbridge.shared.stats.TrafficTracker
import com.vpnbridge.shared.update.UpdateCheckResult
import com.vpnbridge.shared.update.UpdateClient
import com.vpnbridge.shared.v2ray.XrayConfigBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

class DesktopPlatformBridge : PlatformBridge {

    private val xrayRunner = XrayProcessRunner()
    private var localBridge: LocalProxyBridge? = null
    private var systemProxyApplied = false
    private var activeSocksPort: Int? = null
    private var activeHttpPort: Int? = null

    override val capabilities = PlatformCapabilities(
        isDesktop = true,
        supportsBuiltInV2Ray = true,
        supportsLocalVpnBridge = true,
        supportsPcClientMode = true
    )

    override fun detectHotspotInfo(): HotspotInfo {
        val base = NetworkDiscovery.detectHotspotAndVpn()
        val gatewayIp = detectWindowsDefaultGateway()
        if (base.externalVpnDetected || localBridge?.isRunning == true || xrayRunner.isRunning) {
            return base.copy(
                detectedGatewayIp = gatewayIp,
                activeSocksPort = activeSocksPort,
                activeHttpPort = activeHttpPort
            )
        }

        // Also detect if another local VPN proxy (e.g. v2rayN, Clash, Nekoray) is active on loopback
        val proxyPort = findExternalLocalSocksProxyPort()
        return if (proxyPort != null) {
            base.copy(
                externalVpnDetected = true,
                vpnInterfaceName = "127.0.0.1:$proxyPort",
                vpnDetail = "Local VPN Proxy (:$proxyPort)",
                detectedGatewayIp = gatewayIp,
                activeSocksPort = activeSocksPort,
                activeHttpPort = activeHttpPort
            )
        } else {
            base.copy(
                detectedGatewayIp = gatewayIp,
                activeSocksPort = activeSocksPort,
                activeHttpPort = activeHttpPort
            )
        }
    }

    override suspend fun scanVpnApps(): List<DetectedVpnApp> = withContext(Dispatchers.IO) {
        val found = mutableListOf<DetectedVpnApp>()

        // 1. Scan active VPN network adapters (WireGuard, Wintun, OpenVPN, NordLynx, Proton, WARP, Tailscale)
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() }
            .getOrDefault(emptyList())
        for (ni in interfaces) {
            if (!ni.isUp || ni.isLoopback) continue
            val name = ni.name.orEmpty()
            val display = ni.displayName.orEmpty()
            if (NetworkDiscovery.isVpnInterfaceName(name, display)) {
                found += DetectedVpnApp(
                    name = display.ifBlank { name },
                    identifier = name,
                    kind = "Active VPN Adapter",
                    isActive = true
                )
            }
        }

        // 2. Scan active local VPN proxy ports (when our own bridge isn't occupying them)
        if (localBridge?.isRunning != true && !xrayRunner.isRunning) {
            val commonLocalPorts = listOf(
                10808 to "v2rayN / Xray SOCKS5",
                10809 to "v2rayN / Xray HTTP",
                7890 to "Clash / Mihomo Proxy",
                7897 to "Clash Verge Proxy",
                2080 to "Nekoray / Sing-box",
                1080 to "Local SOCKS Proxy"
            )
            for ((port, label) in commonLocalPorts) {
                if (NetworkDiscovery.isLocalPortOpen(port)) {
                    found += DetectedVpnApp(
                        name = "$label (:$port)",
                        identifier = "127.0.0.1:$port",
                        kind = "Local Proxy",
                        isActive = true,
                        localProxyPort = port
                    )
                }
            }
        }

        // 3. Scan common installed Windows VPN desktop applications
        val candidates = listOf(
            "Proton VPN" to listOf(
                """C:\Program Files\Proton\VPN\ProtonVPN.Launcher.exe""",
                """C:\Program Files (x86)\Proton Technologies\ProtonVPN\ProtonVPN.exe"""
            ),
            "NordVPN" to listOf("""C:\Program Files\NordVPN\NordVPN.exe"""),
            "WireGuard" to listOf("""C:\Program Files\WireGuard\wireguard.exe"""),
            "Cloudflare WARP" to listOf("""C:\Program Files\Cloudflare\Cloudflare WARP\Cloudflare WARP.exe"""),
            "OpenVPN Connect" to listOf("""C:\Program Files\OpenVPN Connect\OpenVPNConnect.exe"""),
            "Tailscale" to listOf("""C:\Program Files\Tailscale\tailscale-ipn.exe""")
        )

        for ((appName, paths) in candidates) {
            val existing = paths.firstOrNull { File(it).exists() }
            if (existing != null) {
                val adapterRunning = found.any { it.isActive && it.name.contains(appName.split(" ").first(), ignoreCase = true) }
                found += DetectedVpnApp(
                    name = appName,
                    identifier = existing,
                    kind = "Installed PC VPN",
                    isActive = adapterRunning
                )
            }
        }

        found
    }

    override fun launchVpnApp(identifier: String): Boolean {
        val file = File(identifier)
        if (!file.exists()) return false
        return runCatching {
            ProcessBuilder(file.absolutePath).start()
            true
        }.getOrDefault(false)
    }

    override fun openHotspotSettings(): Boolean {
        if (!System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)) return false
        return runCatching {
            ProcessBuilder("cmd", "/c", "start", "ms-settings:network-mobilehotspot").start()
            true
        }.getOrDefault(false)
    }

    override suspend fun checkForUpdates(feedUrl: String): Result<UpdateCheckResult> {
        return UpdateClient.checkForUpdate(feedUrl, isDesktop = true)
    }

    override suspend fun downloadAndInstallUpdate(
        downloadUrl: String,
        onProgress: (Int) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val downloadsDir = File(System.getProperty("user.home"), "Downloads")
            val fileName = downloadUrl.substringAfterLast('/').substringBefore('?')
                .takeIf { it.endsWith(".exe", ignoreCase = true) || it.endsWith(".msi", ignoreCase = true) }
                ?: "VpnBridge-Update-Setup.exe"
            val dest = File(downloadsDir, fileName)
            UpdateClient.downloadFile(downloadUrl, dest, onProgress).getOrThrow()
            ProcessBuilder(dest.absolutePath).start()
            "Downloaded and launched ${dest.absolutePath}"
        }
    }

    override suspend fun startBuiltInV2Ray(
        profile: V2RayProfile,
        config: BridgeConfig,
        tracker: TrafficTracker,
        onLog: (level: String, message: String) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            // Run xray.exe on internal loopback ports so LocalProxyBridge meters every byte in TrafficTracker
            val internalConfig = config.copy(
                socksPort = config.socksPort + 100,
                httpPort = config.httpPort + 100
            )
            val xrayJson = XrayConfigBuilder.buildJson(profile, internalConfig, exposeToLan = false)
            xrayRunner.start(xrayJson, onLog).getOrThrow()

            val info = NetworkDiscovery.detectHotspotAndVpn()
            localBridge = LocalProxyBridge(
                tracker = tracker,
                bindAddress = config.bindAddress,
                socksPort = config.socksPort,
                httpPort = config.httpPort,
                pacPort = config.pacPort,
                upstreamSocksHost = "127.0.0.1",
                upstreamSocksPort = internalConfig.socksPort,
                pacAdvertisedIp = info.hotspotIp,
                onLog = onLog
            ).also { it.start() }

            activeSocksPort = config.socksPort
            activeHttpPort = config.httpPort

            WindowsProxyHelper.enableSystemProxy("127.0.0.1", config.httpPort)
                .onSuccess {
                    systemProxyApplied = true
                    onLog("INFO", "Windows system proxy set to 127.0.0.1:${config.httpPort}")
                }
                .onFailure { err ->
                    onLog("WARN", "Could not set Windows system proxy: ${err.message}")
                }
            Unit
        }
    }

    override suspend fun startLocalVpnBridge(
        config: BridgeConfig,
        tracker: TrafficTracker,
        onLog: (level: String, message: String) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val info = detectHotspotInfo()
            val externalSocks = config.upstreamProxyPort ?: findExternalLocalSocksProxyPort()

            val listenSocksPort = if (externalSocks == config.socksPort) config.socksPort + 10 else config.socksPort
            val listenHttpPort = if (NetworkDiscovery.isLocalPortOpen(config.httpPort)) config.httpPort + 10 else config.httpPort
            val listenPacPort = if (NetworkDiscovery.isLocalPortOpen(config.pacPort)) config.pacPort + 10 else config.pacPort

            if (externalSocks != null) {
                onLog("INFO", "Chaining hotspot bridge through local SOCKS5 proxy 127.0.0.1:$externalSocks")
            } else if (info.externalVpnDetected) {
                onLog("INFO", "Bridging active PC VPN adapter: ${info.vpnDetail ?: info.vpnInterfaceName}")
            } else {
                onLog("WARN", "No active VPN adapter/proxy detected yet; starting bridge.")
            }

            localBridge = LocalProxyBridge(
                tracker = tracker,
                bindAddress = config.bindAddress,
                socksPort = listenSocksPort,
                httpPort = listenHttpPort,
                pacPort = listenPacPort,
                upstreamSocksHost = if (externalSocks != null) "127.0.0.1" else null,
                upstreamSocksPort = externalSocks,
                pacAdvertisedIp = info.hotspotIp,
                onLog = onLog
            ).also { it.start() }

            activeSocksPort = listenSocksPort
            activeHttpPort = listenHttpPort
            onLog("INFO", "PC VPN bridge listening on ${info.hotspotIp}:$listenSocksPort (SOCKS5) & :$listenHttpPort (HTTP)")
        }
    }

    override suspend fun startPcClientReceiver(
        config: BridgeConfig,
        tracker: TrafficTracker,
        onLog: (level: String, message: String) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(config.remoteHostIp, config.socksPort), 4_000)
            }
            onLog("INFO", "Connected to phone hotspot bridge at ${config.remoteHostIp}:${config.socksPort}")

            localBridge = LocalProxyBridge(
                tracker = tracker,
                bindAddress = "127.0.0.1",
                socksPort = config.socksPort,
                httpPort = config.httpPort,
                pacPort = config.pacPort,
                upstreamSocksHost = config.remoteHostIp,
                upstreamSocksPort = config.socksPort,
                pacAdvertisedIp = "127.0.0.1",
                onLog = onLog
            ).also { it.start() }

            activeSocksPort = config.socksPort
            activeHttpPort = config.httpPort

            WindowsProxyHelper.enableSystemProxy("127.0.0.1", config.httpPort)
                .onSuccess {
                    systemProxyApplied = true
                    onLog("INFO", "Windows system proxy routed through phone VPN (127.0.0.1:${config.httpPort})")
                }
                .onFailure { err ->
                    onLog("WARN", "Windows proxy config skipped: ${err.message}")
                }
            Unit
        }
    }

    override suspend fun stopBuiltInV2Ray() {
        withContext(Dispatchers.IO) {
            runCatching { localBridge?.stop() }
            localBridge = null
            runCatching { xrayRunner.stop() }
            activeSocksPort = null
            activeHttpPort = null
            if (systemProxyApplied) {
                WindowsProxyHelper.disableSystemProxy()
                systemProxyApplied = false
            }
        }
    }

    override suspend fun stopLocalVpnBridge() {
        withContext(Dispatchers.IO) {
            runCatching { localBridge?.stop() }
            localBridge = null
            activeSocksPort = null
            activeHttpPort = null
        }
    }

    override suspend fun stopPcClientReceiver() {
        withContext(Dispatchers.IO) {
            runCatching { localBridge?.stop() }
            localBridge = null
            activeSocksPort = null
            activeHttpPort = null
            if (systemProxyApplied) {
                WindowsProxyHelper.disableSystemProxy()
                systemProxyApplied = false
            }
        }
    }

    override suspend fun stopAll() {
        stopBuiltInV2Ray()
    }

    override suspend fun testProfileLatency(profile: V2RayProfile): Int? {
        return NetworkDiscovery.measureTcpLatency(profile)
    }

    override suspend fun checkPublicIp(proxyHost: String?, socksPort: Int?): Result<String> {
        return NetworkDiscovery.fetchPublicIp(proxyHost, socksPort)
    }

    private fun findExternalLocalSocksProxyPort(): Int? {
        if (localBridge?.isRunning == true || xrayRunner.isRunning) return null
        return listOf(10808, 7890, 7897, 2080, 1080).firstOrNull { NetworkDiscovery.isLocalPortOpen(it) }
    }

    private fun detectWindowsDefaultGateway(): String? {
        if (!System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)) return null
        return runCatching {
            val proc = ProcessBuilder("route", "print", "0.0.0.0")
                .redirectErrorStream(true)
                .start()
            val output = proc.inputStream.bufferedReader().readText()
            proc.waitFor()
            // Match active default route lines: "0.0.0.0  0.0.0.0  <gatewayIp>  <ifaceIp>  <metric>"
            output.lineSequence()
                .map { it.trim().split(Regex("\\s+")) }
                .firstOrNull { parts ->
                    parts.size >= 4 &&
                        parts[0] == "0.0.0.0" &&
                        parts[1] == "0.0.0.0" &&
                        (parts[2].startsWith("192.168.") || parts[2].startsWith("172.") || parts[2].startsWith("10."))
                }
                ?.get(2)
        }.getOrNull()
    }
}
