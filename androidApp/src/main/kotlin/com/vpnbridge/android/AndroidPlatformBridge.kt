package com.vpnbridge.android

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.vpnbridge.android.service.HotspotBridgeService
import com.vpnbridge.android.service.V2RayVpnService
import com.vpnbridge.shared.model.BridgeConfig
import com.vpnbridge.shared.model.DetectedVpnApp
import com.vpnbridge.shared.model.HotspotInfo
import com.vpnbridge.shared.model.PlatformCapabilities
import com.vpnbridge.shared.model.V2RayProfile
import com.vpnbridge.shared.network.NetworkDiscovery
import com.vpnbridge.shared.platform.PlatformBridge
import com.vpnbridge.shared.stats.TrafficTracker
import com.vpnbridge.shared.update.UpdateCheckResult
import com.vpnbridge.shared.update.UpdateClient
import com.vpnbridge.shared.v2ray.XrayConfigBuilder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File

class AndroidPlatformBridge(
    private val appContext: Context,
    private val requestVpnPermission: suspend () -> Boolean
) : PlatformBridge {

    override val capabilities = PlatformCapabilities(
        isDesktop = false,
        supportsBuiltInV2Ray = true,
        supportsLocalVpnBridge = true,
        supportsPcClientMode = false
    )

    override fun detectHotspotInfo(): HotspotInfo {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val upstreamIface = cm?.activeNetwork?.let { active ->
            val caps = cm.getNetworkCapabilities(active)
            if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                cm.getLinkProperties(active)?.interfaceName
            } else {
                null
            }
        }

        val base = NetworkDiscovery.detectHotspotAndVpn(upstreamIface)
        if (cm == null) return base

        var vpnActive = base.externalVpnDetected
        var vpnIface = base.vpnInterfaceName
        var vpnDetail = base.vpnDetail

        @Suppress("DEPRECATION")
        val networks = cm.allNetworks
        for (network in networks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                vpnActive = true
                val linkProps = cm.getLinkProperties(network)
                val iface = linkProps?.interfaceName
                if (!iface.isNullOrBlank()) {
                    vpnIface = iface
                }
                val dnsList = linkProps?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty()
                vpnDetail = if (dnsList.isNotEmpty()) {
                    "Android VPN (${vpnIface ?: "tun0"}, DNS: ${dnsList.first()})"
                } else {
                    "Android VPN (${vpnIface ?: "tun0"})"
                }
                break
            }
        }

        if (!vpnActive && !HotspotBridgeService.isBridgeRunning) {
            val localProxy = listOf(10808, 1080).firstOrNull { NetworkDiscovery.isLocalPortOpen(it) }
            if (localProxy != null) {
                vpnActive = true
                vpnIface = "127.0.0.1:$localProxy"
                vpnDetail = "Local VPN Proxy (:$localProxy)"
            }
        }

        return base.copy(
            externalVpnDetected = vpnActive,
            vpnInterfaceName = vpnIface ?: if (vpnActive) "tun0" else null,
            vpnDetail = vpnDetail,
            activeSocksPort = HotspotBridgeService.activeSocksPort,
            activeHttpPort = HotspotBridgeService.activeHttpPort
        )
    }

    @Suppress("DEPRECATION")
    override suspend fun scanVpnApps(): List<DetectedVpnApp> = withContext(Dispatchers.IO) {
        val pm = appContext.packageManager
        val vpnIntent = Intent("android.net.VpnService")
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentServices(vpnIntent, PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            pm.queryIntentServices(vpnIntent, PackageManager.GET_META_DATA)
        }

        val info = detectHotspotInfo()
        val apps = resolveInfos
            .mapNotNull { it.serviceInfo?.applicationInfo }
            .filter { it.packageName != appContext.packageName }
            .distinctBy { it.packageName }
            .map { appInfo ->
                val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
                    .getOrDefault(appInfo.packageName)
                DetectedVpnApp(
                    name = label,
                    identifier = appInfo.packageName,
                    kind = "Android VPN App",
                    isActive = info.externalVpnDetected
                )
            }
            .sortedBy { it.name.lowercase() }
            .toMutableList()

        // Also detect active local proxy ports exposed by external VPN apps (v2rayNG, HTTP Injector, etc.)
        if (!HotspotBridgeService.isBridgeRunning) {
            val commonPorts = listOf(10808 to "Local SOCKS5 Proxy", 10809 to "Local HTTP Proxy", 1080 to "SOCKS Proxy")
            for ((port, label) in commonPorts) {
                if (NetworkDiscovery.isLocalPortOpen(port)) {
                    apps.add(
                        0,
                        DetectedVpnApp(
                            name = "$label (:$port)",
                            identifier = "127.0.0.1:$port",
                            kind = "Local Proxy",
                            isActive = true,
                            localProxyPort = port
                        )
                    )
                }
            }
        }

        apps
    }

    override fun launchVpnApp(identifier: String): Boolean {
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(identifier) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            appContext.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    override fun openHotspotSettings(): Boolean {
        val candidates = listOf(
            Intent().apply {
                setClassName("com.android.settings", "com.android.settings.TetherSettings")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        for (intent in candidates) {
            if (runCatching { appContext.startActivity(intent); true }.getOrDefault(false)) {
                return true
            }
        }
        return false
    }

    override suspend fun checkForUpdates(feedUrl: String): Result<UpdateCheckResult> {
        return UpdateClient.checkForUpdate(feedUrl, isDesktop = false)
    }

    override suspend fun downloadAndInstallUpdate(
        downloadUrl: String,
        onProgress: (Int) -> Unit
    ): Result<String> = runCatching {
        val apkFile = File(File(appContext.cacheDir, "updates"), "VpnBridge-update.apk")
        UpdateClient.downloadFile(downloadUrl, apkFile, onProgress).getOrThrow()

        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        appContext.startActivity(installIntent)
        "Installer opened for ${apkFile.name}"
    }

    override suspend fun startBuiltInV2Ray(
        profile: V2RayProfile,
        config: BridgeConfig,
        tracker: TrafficTracker,
        onLog: (level: String, message: String) -> Unit
    ): Result<Unit> = runCatching {
        val granted = requestVpnPermission()
        require(granted) { "Android VPN permission was denied." }

        val configJson = XrayConfigBuilder.buildJson(profile, config, exposeToLan = true)
        V2RayVpnService.pendingConfigJson = configJson
        V2RayVpnService.activeTracker = tracker
        V2RayVpnService.activeConfig = config
        V2RayVpnService.activeLogger = onLog

        val intent = Intent(appContext, V2RayVpnService::class.java).apply {
            action = V2RayVpnService.ACTION_START
        }
        ContextCompat.startForegroundService(appContext, intent)
        onLog("INFO", "Launching V2Ray VPN tunnel for ${profile.name}")
    }

    override suspend fun stopBuiltInV2Ray() {
        appContext.startService(
            Intent(appContext, V2RayVpnService::class.java).apply {
                action = V2RayVpnService.ACTION_STOP
            }
        )
    }

    override suspend fun startLocalVpnBridge(
        config: BridgeConfig,
        tracker: TrafficTracker,
        onLog: (level: String, message: String) -> Unit
    ): Result<Unit> = runCatching {
        val info = detectHotspotInfo()
        if (info.externalVpnDetected) {
            onLog("INFO", "Detected active VPN tunnel: ${info.vpnDetail ?: info.vpnInterfaceName}")
        } else {
            onLog("WARN", "No active VPN tunnel detected yet. Open your VPN app and connect so hotspot traffic routes through it.")
        }

        val startDeferred = CompletableDeferred<Result<Pair<Int, Int>>>()
        HotspotBridgeService.pendingStartResult = startDeferred
        HotspotBridgeService.detectedHotspotIpOverride = info.hotspotIp
        HotspotBridgeService.activeTracker = tracker
        HotspotBridgeService.activeConfig = config
        HotspotBridgeService.activeLogger = onLog

        val intent = Intent(appContext, HotspotBridgeService::class.java).apply {
            action = HotspotBridgeService.ACTION_START
        }
        ContextCompat.startForegroundService(appContext, intent)

        val (socksPort, httpPort) = withTimeout(5_000L) { startDeferred.await() }.getOrThrow()
        onLog("INFO", "Hotspot bridge active on ${info.hotspotIp}:$socksPort (SOCKS5) & :$httpPort (HTTP)")
    }

    override suspend fun stopLocalVpnBridge() {
        appContext.startService(
            Intent(appContext, HotspotBridgeService::class.java).apply {
                action = HotspotBridgeService.ACTION_STOP
            }
        )
    }

    override suspend fun startPcClientReceiver(
        config: BridgeConfig,
        tracker: TrafficTracker,
        onLog: (level: String, message: String) -> Unit
    ): Result<Unit> = Result.failure(UnsupportedOperationException("PC receiver mode is desktop-only."))

    override suspend fun stopPcClientReceiver() {
        // Desktop-only
    }

    override suspend fun stopAll() {
        stopLocalVpnBridge()
        stopBuiltInV2Ray()
    }

    override suspend fun testProfileLatency(profile: V2RayProfile): Int? {
        return NetworkDiscovery.measureTcpLatency(profile)
    }

    override suspend fun checkPublicIp(proxyHost: String?, socksPort: Int?): Result<String> {
        return NetworkDiscovery.fetchPublicIp(proxyHost, socksPort)
    }
}
