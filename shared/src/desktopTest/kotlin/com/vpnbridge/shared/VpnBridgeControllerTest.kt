package com.vpnbridge.shared

import com.vpnbridge.shared.model.BridgeConfig
import com.vpnbridge.shared.model.ConnectionState
import com.vpnbridge.shared.model.DetectedVpnApp
import com.vpnbridge.shared.model.HotspotInfo
import com.vpnbridge.shared.model.PlatformCapabilities
import com.vpnbridge.shared.model.V2RayProfile
import com.vpnbridge.shared.platform.PlatformBridge
import com.vpnbridge.shared.state.VpnBridgeController
import com.vpnbridge.shared.stats.TrafficTracker
import com.vpnbridge.shared.update.UpdateCheckResult
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VpnBridgeControllerTest {

    private class FakePlatformBridge : PlatformBridge {
        var startedV2Ray = false
        var stoppedV2Ray = false
        var startedLocalBridge = false
        var stoppedLocalBridge = false
        var openedHotspotSettings = false
        var checkedFeedUrls = mutableListOf<String>()

        override val capabilities = PlatformCapabilities(
            isDesktop = false,
            supportsBuiltInV2Ray = true,
            supportsLocalVpnBridge = true,
            supportsPcClientMode = false
        )

        override fun detectHotspotInfo(): HotspotInfo = HotspotInfo(
            hotspotIp = "192.168.148.1",
            interfaceName = "wlan2",
            externalVpnDetected = true,
            vpnInterfaceName = "tun0"
        )

        override suspend fun scanVpnApps(): List<DetectedVpnApp> = listOf(
            DetectedVpnApp("Proton VPN", "ch.protonvpn.android", "Android VPN App", isActive = true)
        )

        override fun launchVpnApp(identifier: String): Boolean = true

        override fun openHotspotSettings(): Boolean {
            openedHotspotSettings = true
            return true
        }

        override suspend fun checkForUpdates(feedUrl: String): Result<UpdateCheckResult> {
            checkedFeedUrls += feedUrl
            return Result.success(
                UpdateCheckResult(
                    hasUpdate = true,
                    currentVersion = "1.2.0",
                    latestVersion = "1.3.0",
                    releaseNotes = "Auto online update ready",
                    downloadUrl = "https://example.com/VpnBridge-Android.apk",
                    releasePageUrl = null
                )
            )
        }

        override suspend fun downloadAndInstallUpdate(downloadUrl: String, onProgress: (Int) -> Unit): Result<String> =
            Result.success("OK")

        override suspend fun startBuiltInV2Ray(
            profile: V2RayProfile,
            config: BridgeConfig,
            tracker: TrafficTracker,
            onLog: (String, String) -> Unit
        ): Result<Unit> {
            startedV2Ray = true
            return Result.success(Unit)
        }

        override suspend fun stopBuiltInV2Ray() {
            stoppedV2Ray = true
        }

        override suspend fun startLocalVpnBridge(
            config: BridgeConfig,
            tracker: TrafficTracker,
            onLog: (String, String) -> Unit
        ): Result<Unit> {
            startedLocalBridge = true
            return Result.success(Unit)
        }

        override suspend fun stopLocalVpnBridge() {
            stoppedLocalBridge = true
        }

        override suspend fun startPcClientReceiver(
            config: BridgeConfig,
            tracker: TrafficTracker,
            onLog: (String, String) -> Unit
        ): Result<Unit> = Result.failure(UnsupportedOperationException())

        override suspend fun stopPcClientReceiver() {}
        override suspend fun stopAll() {}
        override suspend fun testProfileLatency(profile: V2RayProfile): Int? = 42
        override suspend fun checkPublicIp(proxyHost: String?, socksPort: Int?): Result<String> = Result.success("1.2.3.4")
    }

    @Test
    fun v2rayAndLocalVpnHotspotAreControlledSeparately() = runBlocking {
        val fake = FakePlatformBridge()
        val controller = VpnBridgeController(fake)

        // 1. Start and stop Local VPN + Hotspot without touching V2Ray
        controller.toggleLocalVpnHotspot()
        var attempts = 0
        while (controller.uiState.value.localBridgeState != ConnectionState.CONNECTED && attempts < 20) {
            Thread.sleep(50)
            attempts++
        }
        assertTrue(fake.startedLocalBridge)
        assertEquals(ConnectionState.CONNECTED, controller.uiState.value.localBridgeState)
        assertEquals(ConnectionState.IDLE, controller.uiState.value.v2rayState)

        controller.toggleLocalVpnHotspot()
        attempts = 0
        while (controller.uiState.value.localBridgeState != ConnectionState.IDLE && attempts < 20) {
            Thread.sleep(50)
            attempts++
        }
        assertTrue(fake.stoppedLocalBridge)

        // 2. Start V2Ray + Hotspot separately
        controller.toggleV2RayHotspot()
        attempts = 0
        while (controller.uiState.value.v2rayState != ConnectionState.CONNECTED && attempts < 20) {
            Thread.sleep(50)
            attempts++
        }
        assertTrue(fake.startedV2Ray)
        assertEquals(ConnectionState.CONNECTED, controller.uiState.value.v2rayState)

        // 3. Hotspot settings shortcut works
        controller.openHotspotSettings()
        assertTrue(fake.openedHotspotSettings)

        // 4. Startup auto-update check ran automatically without manual URL input
        attempts = 0
        while (controller.uiState.value.updateCheckResult == null && attempts < 20) {
            Thread.sleep(50)
            attempts++
        }
        assertTrue(fake.checkedFeedUrls.isNotEmpty())
        assertEquals("1.3.0", controller.uiState.value.updateCheckResult?.latestVersion)

        controller.stopAll()
    }
}
