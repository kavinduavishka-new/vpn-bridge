package com.vpnbridge.shared.platform

import com.vpnbridge.shared.model.BridgeConfig
import com.vpnbridge.shared.model.DetectedVpnApp
import com.vpnbridge.shared.model.HotspotInfo
import com.vpnbridge.shared.model.PlatformCapabilities
import com.vpnbridge.shared.model.V2RayProfile
import com.vpnbridge.shared.stats.TrafficTracker
import com.vpnbridge.shared.update.UpdateCheckResult

/**
 * Platform abstraction implemented separately by Android (VpnService + libv2ray.aar)
 * and Desktop PC (xray.exe + Windows proxy / client bridge).
 */
interface PlatformBridge {
    val capabilities: PlatformCapabilities

    fun detectHotspotInfo(): HotspotInfo

    suspend fun scanVpnApps(): List<DetectedVpnApp>

    fun launchVpnApp(identifier: String): Boolean

    fun openHotspotSettings(): Boolean

    suspend fun checkForUpdates(feedUrl: String): Result<UpdateCheckResult>

    suspend fun downloadAndInstallUpdate(
        downloadUrl: String,
        onProgress: (Int) -> Unit
    ): Result<String>

    suspend fun startBuiltInV2Ray(
        profile: V2RayProfile,
        config: BridgeConfig,
        tracker: TrafficTracker,
        onLog: (level: String, message: String) -> Unit
    ): Result<Unit>

    suspend fun stopBuiltInV2Ray()

    suspend fun startLocalVpnBridge(
        config: BridgeConfig,
        tracker: TrafficTracker,
        onLog: (level: String, message: String) -> Unit
    ): Result<Unit>

    suspend fun stopLocalVpnBridge()

    suspend fun startPcClientReceiver(
        config: BridgeConfig,
        tracker: TrafficTracker,
        onLog: (level: String, message: String) -> Unit
    ): Result<Unit>

    suspend fun stopPcClientReceiver()

    suspend fun stopAll()

    suspend fun testProfileLatency(profile: V2RayProfile): Int?

    suspend fun checkPublicIp(proxyHost: String?, socksPort: Int?): Result<String>
}
