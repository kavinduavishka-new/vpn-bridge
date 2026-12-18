package com.vpnbridge.android.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import com.vpnbridge.shared.model.BridgeConfig
import com.vpnbridge.shared.network.NetworkDiscovery
import com.vpnbridge.shared.proxy.LocalProxyBridge
import com.vpnbridge.shared.stats.TrafficTracker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that runs [LocalProxyBridge] (SOCKS5 + HTTP + PAC)
 * so hotspot clients route through the device's already-active third-party VPN.
 */
class HotspotBridgeService : Service() {

    private var proxyBridge: LocalProxyBridge? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopBridge()
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = BridgeNotification.build(
            this,
            "VpnBridge Hotspot Active",
            "Sharing local VPN via SOCKS5/HTTP proxy"
        )
        startForeground(BridgeNotification.HOTSPOT_NOTIFICATION_ID, notification)

        val tracker = activeTracker ?: TrafficTracker()
        val cfg = activeConfig ?: BridgeConfig()

        acquireWakeLock()

        serviceScope.launch {
            try {
                proxyBridge?.stop()

                // If another local VPN app (e.g., v2rayNG) already listens on cfg.socksPort,
                // chain upstream to it and expose hotspot ports +10 to avoid EADDRINUSE.
                val externalSocks = cfg.upstreamProxyPort ?: listOf(10808, 1080)
                    .firstOrNull { NetworkDiscovery.isLocalPortOpen(it) }

                val listenSocks = if (externalSocks == cfg.socksPort) cfg.socksPort + 10 else cfg.socksPort
                val listenHttp = if (NetworkDiscovery.isLocalPortOpen(cfg.httpPort)) cfg.httpPort + 10 else cfg.httpPort
                val listenPac = if (NetworkDiscovery.isLocalPortOpen(cfg.pacPort)) cfg.pacPort + 10 else cfg.pacPort

                val hotspotIp = detectedHotspotIpOverride ?: NetworkDiscovery.detectHotspotAndVpn().hotspotIp
                val bridge = LocalProxyBridge(
                    tracker = tracker,
                    bindAddress = cfg.bindAddress,
                    socksPort = listenSocks,
                    httpPort = listenHttp,
                    pacPort = listenPac,
                    upstreamSocksHost = if (externalSocks != null) "127.0.0.1" else null,
                    upstreamSocksPort = externalSocks,
                    pacAdvertisedIp = hotspotIp,
                    onLog = { lvl, msg -> activeLogger?.invoke(lvl, msg) }
                )
                bridge.start()
                proxyBridge = bridge
                isBridgeRunning = true
                activeSocksPort = listenSocks
                activeHttpPort = listenHttp
                if (externalSocks != null) {
                    activeLogger?.invoke("INFO", "Chaining hotspot traffic through local VPN proxy 127.0.0.1:$externalSocks")
                }
                pendingStartResult?.complete(Result.success(listenSocks to listenHttp))
                pendingStartResult = null
            } catch (e: Exception) {
                isBridgeRunning = false
                activeSocksPort = null
                activeHttpPort = null
                activeLogger?.invoke("ERROR", "Failed to start hotspot proxy bridge: ${e.message}")
                pendingStartResult?.complete(Result.failure(e))
                pendingStartResult = null
                stopBridge()
                stopSelf()
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        stopBridge()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun stopBridge() {
        isBridgeRunning = false
        activeSocksPort = null
        activeHttpPort = null
        runCatching { proxyBridge?.stop() }
        proxyBridge = null
        releaseWakeLock()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VpnBridge::HotspotWakeLock")
            .apply { acquire(10 * 60 * 60 * 1000L) }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    companion object {
        const val ACTION_START = "com.vpnbridge.action.START_HOTSPOT_BRIDGE"
        const val ACTION_STOP = "com.vpnbridge.action.STOP_HOTSPOT_BRIDGE"

        @Volatile var isBridgeRunning: Boolean = false
        @Volatile var activeSocksPort: Int? = null
        @Volatile var activeHttpPort: Int? = null
        @Volatile var detectedHotspotIpOverride: String? = null
        @Volatile var activeTracker: TrafficTracker? = null
        @Volatile var activeConfig: BridgeConfig? = null
        @Volatile var activeLogger: ((String, String) -> Unit)? = null
        @Volatile var pendingStartResult: CompletableDeferred<Result<Pair<Int, Int>>>? = null
    }
}
