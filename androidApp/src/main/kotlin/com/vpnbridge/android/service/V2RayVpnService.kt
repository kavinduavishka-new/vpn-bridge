package com.vpnbridge.android.service

import android.content.Intent
import android.net.TrafficStats
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.os.Process
import com.vpnbridge.shared.model.BridgeConfig
import com.vpnbridge.shared.proxy.LocalProxyBridge
import com.vpnbridge.shared.stats.TrafficTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray

/**
 * Android [VpnService] hosting the embedded Xray-core (`libv2ray.aar`).
 *
 * 1) Creates the system TUN interface (`tunFd`) and passes it to `CoreController.startLoop`.
 * 2) Disallows our own package (`addDisallowedApplication`) so Xray's outbound sockets do not loop.
 * 3) Exposes SOCKS5/HTTP/PAC on the hotspot IP so tethered PCs/phones share the V2Ray tunnel.
 */
class V2RayVpnService : VpnService() {

    private var tunInterface: ParcelFileDescriptor? = null
    private var coreController: CoreController? = null
    private var pacServer: LocalProxyBridge? = null
    private var statsJob: Job? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdownTunnel()
            stopSelf()
            return START_NOT_STICKY
        }

        val configJson = pendingConfigJson
        val cfg = activeConfig ?: BridgeConfig()
        val tracker = activeTracker ?: TrafficTracker()
        if (configJson.isNullOrBlank()) {
            activeLogger?.invoke("ERROR", "Missing Xray configuration JSON.")
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = BridgeNotification.build(
            this,
            "VpnBridge V2Ray Active",
            "V2Ray VPN + Hotspot Proxy (:10808 / :10809)"
        )
        startForeground(BridgeNotification.V2RAY_NOTIFICATION_ID, notification)

        startXrayTunnel(configJson, cfg, tracker)
        return START_STICKY
    }

    private fun startXrayTunnel(
        configJson: String,
        cfg: BridgeConfig,
        tracker: TrafficTracker
    ) {
        serviceScope.launch {
            try {
                Libv2ray.initCoreEnv(filesDir.absolutePath, "")

                val builder = Builder()
                    .setSession("VpnBridge V2Ray")
                    .setMtu(1500)
                    .addAddress("10.0.0.2", 30)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer(cfg.dnsServer)
                    .addDisallowedApplication(packageName)

                val pfd = builder.establish()
                    ?: error("Failed to establish Android VpnService TUN interface")
                tunInterface = pfd

                val callback = object : CoreCallbackHandler {
                    override fun startup(): Long {
                        activeLogger?.invoke("INFO", "Xray-core started (${Libv2ray.checkVersionX()})")
                        return 0L
                    }

                    override fun shutdown(): Long {
                        activeLogger?.invoke("INFO", "Xray-core shutdown complete.")
                        return 0L
                    }

                    override fun onEmitStatus(code: Long, msg: String?): Long {
                        if (!msg.isNullOrBlank()) {
                            activeLogger?.invoke("INFO", "Xray[$code]: $msg")
                        }
                        return 0L
                    }
                }

                val controller = Libv2ray.newCoreController(callback)
                coreController = controller
                controller.startLoop(configJson, pfd.fd)

                startStatsPolling(controller, tracker)
            } catch (e: Exception) {
                activeLogger?.invoke("ERROR", "V2Ray service failed: ${e.message}")
                shutdownTunnel()
                stopSelf()
            }
        }
    }

    private fun startStatsPolling(controller: CoreController, tracker: TrafficTracker) {
        statsJob?.cancel()
        statsJob = serviceScope.launch {
            val uid = Process.myUid()
            var lastUidRx = TrafficStats.getUidRxBytes(uid).coerceAtLeast(0L)
            var lastUidTx = TrafficStats.getUidTxBytes(uid).coerceAtLeast(0L)

            while (isActive && controller.isRunning) {
                delay(1000L)
                var recordedFromXray = false
                val raw = runCatching { controller.queryAllOutboundTrafficStats() }.getOrNull().orEmpty()
                if (raw.isNotBlank()) {
                    // Format: "tag,direction,value;tag,direction,value;"
                    raw.split(';').forEach { entry ->
                        val parts = entry.split(',')
                        if (parts.size == 3 && parts[0] == "proxy") {
                            val bytes = parts[2].toLongOrNull() ?: 0L
                            if (bytes > 0L) recordedFromXray = true
                            when (parts[1]) {
                                "downlink" -> tracker.recordDownload(bytes)
                                "uplink" -> tracker.recordUpload(bytes)
                            }
                        }
                    }
                }

                // Fallback to Android UID byte delta when Xray stats manager returns 0
                val nowRx = TrafficStats.getUidRxBytes(uid).coerceAtLeast(0L)
                val nowTx = TrafficStats.getUidTxBytes(uid).coerceAtLeast(0L)
                val deltaRx = (nowRx - lastUidRx).coerceAtLeast(0L)
                val deltaTx = (nowTx - lastUidTx).coerceAtLeast(0L)
                lastUidRx = nowRx
                lastUidTx = nowTx

                if (!recordedFromXray) {
                    if (deltaRx > 0L) tracker.recordDownload(deltaRx)
                    if (deltaTx > 0L) tracker.recordUpload(deltaTx)
                }
            }
        }
    }

    private fun shutdownTunnel() {
        statsJob?.cancel()
        statsJob = null
        runCatching { coreController?.stopLoop() }
        coreController = null
        runCatching { pacServer?.stop() }
        pacServer = null
        runCatching { tunInterface?.close() }
        tunInterface = null
    }

    override fun onDestroy() {
        shutdownTunnel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.vpnbridge.action.START_V2RAY_VPN"
        const val ACTION_STOP = "com.vpnbridge.action.STOP_V2RAY_VPN"

        @Volatile var pendingConfigJson: String? = null
        @Volatile var activeTracker: TrafficTracker? = null
        @Volatile var activeConfig: BridgeConfig? = null
        @Volatile var activeLogger: ((String, String) -> Unit)? = null
    }
}
