package com.vpnbridge.shared.state

import com.vpnbridge.shared.model.BridgeConfig
import com.vpnbridge.shared.model.ConnectionState
import com.vpnbridge.shared.model.DetectedVpnApp
import com.vpnbridge.shared.model.EngineMode
import com.vpnbridge.shared.model.HotspotInfo
import com.vpnbridge.shared.model.LogEntry
import com.vpnbridge.shared.model.PlatformCapabilities
import com.vpnbridge.shared.model.TrafficSnapshot
import com.vpnbridge.shared.model.V2RayProfile
import com.vpnbridge.shared.model.V2RayProtocol
import com.vpnbridge.shared.platform.PlatformBridge
import com.vpnbridge.shared.stats.TrafficFormatter
import com.vpnbridge.shared.stats.TrafficTracker
import com.vpnbridge.shared.update.AppBuildInfo
import com.vpnbridge.shared.update.UpdateCheckResult
import com.vpnbridge.shared.v2ray.V2RayUriParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class VpnBridgeUiState(
    val v2rayState: ConnectionState = ConnectionState.IDLE,
    val v2rayError: String? = null,
    val localBridgeState: ConnectionState = ConnectionState.IDLE,
    val localBridgeError: String? = null,
    val pcClientState: ConnectionState = ConnectionState.IDLE,
    val pcClientError: String? = null,
    val profiles: List<V2RayProfile> = defaultSampleProfiles(),
    val selectedProfileId: String? = defaultSampleProfiles().firstOrNull()?.id,
    val bridgeConfig: BridgeConfig = BridgeConfig(),
    val hotspotInfo: HotspotInfo = HotspotInfo(
        hotspotIp = "192.168.43.1",
        interfaceName = "ap0",
        externalVpnDetected = false
    ),
    val publicIpResult: String? = null,
    val isCheckingIp: Boolean = false,
    val scannedVpnApps: List<DetectedVpnApp> = emptyList(),
    val isScanningVpns: Boolean = false,
    val updateCheckResult: UpdateCheckResult? = null,
    val isCheckingUpdate: Boolean = false,
    val isDownloadingUpdate: Boolean = false,
    val updateDownloadProgress: Int = 0,
    val updateStatusMessage: String? = null,
    val logs: List<LogEntry> = listOf(
        LogEntry("00:00:00", "INFO", "VpnBridge v${AppBuildInfo.VERSION_NAME} ready.")
    )
) {
    val selectedProfile: V2RayProfile?
        get() = profiles.firstOrNull { it.id == selectedProfileId } ?: profiles.firstOrNull()

    val connectionState: ConnectionState
        get() = when {
            v2rayState == ConnectionState.CONNECTED ||
                localBridgeState == ConnectionState.CONNECTED ||
                pcClientState == ConnectionState.CONNECTED -> ConnectionState.CONNECTED
            v2rayState == ConnectionState.CONNECTING ||
                localBridgeState == ConnectionState.CONNECTING ||
                pcClientState == ConnectionState.CONNECTING -> ConnectionState.CONNECTING
            else -> ConnectionState.IDLE
        }

    val activeEngineMode: EngineMode?
        get() = when {
            v2rayState == ConnectionState.CONNECTED -> EngineMode.BUILT_IN_V2RAY
            localBridgeState == ConnectionState.CONNECTED -> EngineMode.LOCAL_VPN_BRIDGE
            pcClientState == ConnectionState.CONNECTED -> EngineMode.PC_CLIENT_RECEIVER
            else -> null
        }
}

private fun defaultSampleProfiles(): List<V2RayProfile> = listOf(
    V2RayProfile(
        id = "sample-vless",
        name = "Sample VLESS Reality (Replace with yours)",
        protocol = V2RayProtocol.VLESS,
        address = "example.com",
        port = 443,
        secret = "00000000-0000-0000-0000-000000000000",
        network = "tcp",
        security = "reality",
        sni = "www.cloudflare.com",
        flow = "xtls-rprx-vision"
    )
)

class VpnBridgeController(
    private val platform: PlatformBridge
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val tracker = TrafficTracker()

    val capabilities: PlatformCapabilities = platform.capabilities
    val traffic: StateFlow<TrafficSnapshot> = tracker.snapshot

    private val _uiState = MutableStateFlow(VpnBridgeUiState())
    val uiState: StateFlow<VpnBridgeUiState> = _uiState.asStateFlow()

    private var tickerJob: Job? = null

    init {
        refreshHotspotInfo()
        scanVpnApps()
        if (_uiState.value.bridgeConfig.autoCheckUpdates) {
            checkForUpdates(silent = true)
        }
    }

    fun refreshHotspotInfo() {
        val info = platform.detectHotspotInfo()
        _uiState.update { state ->
            val updatedRemote = if (
                platform.capabilities.isDesktop &&
                state.bridgeConfig.remoteHostIp == "192.168.43.1" &&
                !info.detectedGatewayIp.isNullOrBlank()
            ) {
                state.bridgeConfig.copy(remoteHostIp = info.detectedGatewayIp)
            } else {
                state.bridgeConfig
            }
            state.copy(hotspotInfo = info, bridgeConfig = updatedRemote)
        }
    }

    fun scanVpnApps() {
        if (_uiState.value.isScanningVpns) return
        _uiState.update { it.copy(isScanningVpns = true) }
        scope.launch {
            val info = platform.detectHotspotInfo()
            val found = runCatching { platform.scanVpnApps() }.getOrDefault(emptyList())
            _uiState.update {
                it.copy(
                    hotspotInfo = info,
                    scannedVpnApps = found,
                    isScanningVpns = false
                )
            }
            val activeCount = found.count { it.isActive }
            appendLog(
                "INFO",
                "VPN scan found ${found.size} VPN app(s)/adapter(s)" +
                    if (info.externalVpnDetected) " • Active tunnel: ${info.vpnInterfaceName ?: "VPN"}"
                    else if (activeCount > 0) " • $activeCount local proxy active"
                    else " • No active VPN tunnel yet"
            )
        }
    }

    fun launchVpnApp(identifier: String) {
        val ok = platform.launchVpnApp(identifier)
        if (!ok) {
            appendLog("WARN", "Could not open app ($identifier) directly. Open it manually and connect.")
        } else {
            appendLog("INFO", "Opening VPN app ($identifier)...")
        }
    }

    fun openHotspotSettings() {
        val ok = platform.openHotspotSettings()
        if (!ok) {
            appendLog("WARN", "Could not open Hotspot settings automatically. Open your device Hotspot settings manually.")
        }
    }

    fun selectProfile(profileId: String) {
        _uiState.update { it.copy(selectedProfileId = profileId) }
    }

    fun importV2RayUri(uriText: String): Result<V2RayProfile> {
        val parsed = V2RayUriParser.parse(uriText)
        parsed.onSuccess { profile ->
            _uiState.update { state ->
                val withoutSample = state.profiles.filterNot { it.id == "sample-vless" }
                state.copy(
                    profiles = listOf(profile) + withoutSample.filterNot { it.id == profile.id },
                    selectedProfileId = profile.id
                )
            }
            appendLog("INFO", "Imported ${profile.protocol.name} profile: ${profile.name}")
        }.onFailure { err ->
            appendLog("ERROR", "Import failed: ${err.message}")
        }
        return parsed
    }

    fun removeProfile(profileId: String) {
        _uiState.update { state ->
            val next = state.profiles.filterNot { it.id == profileId }
            val nextSelected = if (state.selectedProfileId == profileId) next.firstOrNull()?.id else state.selectedProfileId
            state.copy(profiles = next, selectedProfileId = nextSelected)
        }
    }

    fun updateBridgeConfig(transform: (BridgeConfig) -> BridgeConfig) {
        _uiState.update { it.copy(bridgeConfig = transform(it.bridgeConfig)) }
    }

    // =====================================================================
    // 1. Separate Built-in V2Ray + Hotspot Control
    // =====================================================================
    fun toggleV2RayHotspot() {
        when (_uiState.value.v2rayState) {
            ConnectionState.IDLE, ConnectionState.ERROR -> startV2RayHotspot()
            ConnectionState.CONNECTING, ConnectionState.CONNECTED -> stopV2RayHotspot()
        }
    }

    fun startV2RayHotspot() {
        val state = _uiState.value
        if (state.v2rayState == ConnectionState.CONNECTED || state.v2rayState == ConnectionState.CONNECTING) return
        val profile = state.selectedProfile
        if (profile == null) {
            _uiState.update { it.copy(v2rayState = ConnectionState.ERROR, v2rayError = "No V2Ray profile selected.") }
            return
        }

        _uiState.update { it.copy(v2rayState = ConnectionState.CONNECTING, v2rayError = null) }
        scope.launch {
            if (_uiState.value.localBridgeState != ConnectionState.IDLE) {
                platform.stopLocalVpnBridge()
                _uiState.update { it.copy(localBridgeState = ConnectionState.IDLE, localBridgeError = null) }
            }
            if (_uiState.value.pcClientState != ConnectionState.IDLE) {
                platform.stopPcClientReceiver()
                _uiState.update { it.copy(pcClientState = ConnectionState.IDLE, pcClientError = null) }
            }

            refreshHotspotInfo()
            tracker.startSession()
            val res = platform.startBuiltInV2Ray(profile, _uiState.value.bridgeConfig, tracker, ::appendLog)
            res.onSuccess {
                _uiState.update { it.copy(v2rayState = ConnectionState.CONNECTED) }
                ensureTickerRunning()
            }.onFailure { err ->
                tracker.stopSession()
                _uiState.update {
                    it.copy(v2rayState = ConnectionState.ERROR, v2rayError = err.message ?: "Failed to start V2Ray")
                }
                appendLog("ERROR", err.message ?: "V2Ray start failed")
            }
        }
    }

    fun stopV2RayHotspot(reason: String? = null) {
        scope.launch {
            platform.stopBuiltInV2Ray()
            _uiState.update { it.copy(v2rayState = ConnectionState.IDLE, v2rayError = reason) }
            stopTickerIfNothingActive()
            appendLog("INFO", reason ?: "Built-in V2Ray + Hotspot stopped.")
        }
    }

    // =====================================================================
    // 2. Separate Local VPN + Hotspot Bridge Control
    // =====================================================================
    fun toggleLocalVpnHotspot() {
        when (_uiState.value.localBridgeState) {
            ConnectionState.IDLE, ConnectionState.ERROR -> startLocalVpnHotspot()
            ConnectionState.CONNECTING, ConnectionState.CONNECTED -> stopLocalVpnHotspot()
        }
    }

    fun startLocalVpnHotspot() {
        val state = _uiState.value
        if (state.localBridgeState == ConnectionState.CONNECTED || state.localBridgeState == ConnectionState.CONNECTING) return

        _uiState.update { it.copy(localBridgeState = ConnectionState.CONNECTING, localBridgeError = null) }
        scope.launch {
            // Only stop conflicting V2Ray/PC modes if they were active; never touches external local VPN apps
            if (_uiState.value.v2rayState != ConnectionState.IDLE) {
                platform.stopBuiltInV2Ray()
                _uiState.update { it.copy(v2rayState = ConnectionState.IDLE, v2rayError = null) }
            }
            if (_uiState.value.pcClientState != ConnectionState.IDLE) {
                platform.stopPcClientReceiver()
                _uiState.update { it.copy(pcClientState = ConnectionState.IDLE, pcClientError = null) }
            }

            refreshHotspotInfo()
            tracker.startSession()
            val res = platform.startLocalVpnBridge(_uiState.value.bridgeConfig, tracker, ::appendLog)
            res.onSuccess {
                refreshHotspotInfo()
                _uiState.update { it.copy(localBridgeState = ConnectionState.CONNECTED) }
                ensureTickerRunning()
            }.onFailure { err ->
                tracker.stopSession()
                _uiState.update {
                    it.copy(localBridgeState = ConnectionState.ERROR, localBridgeError = err.message ?: "Bridge failed")
                }
                appendLog("ERROR", err.message ?: "Local VPN bridge failed")
            }
        }
    }

    fun stopLocalVpnHotspot(reason: String? = null) {
        scope.launch {
            platform.stopLocalVpnBridge()
            _uiState.update { it.copy(localBridgeState = ConnectionState.IDLE, localBridgeError = reason) }
            stopTickerIfNothingActive()
            appendLog("INFO", reason ?: "Local VPN Hotspot bridge stopped (external VPN left untouched).")
        }
    }

    // =====================================================================
    // 3. Separate PC Client Receiver Control (Desktop)
    // =====================================================================
    fun togglePcClient() {
        when (_uiState.value.pcClientState) {
            ConnectionState.IDLE, ConnectionState.ERROR -> startPcClient()
            ConnectionState.CONNECTING, ConnectionState.CONNECTED -> stopPcClient()
        }
    }

    fun startPcClient() {
        val state = _uiState.value
        if (state.pcClientState == ConnectionState.CONNECTED || state.pcClientState == ConnectionState.CONNECTING) return

        _uiState.update { it.copy(pcClientState = ConnectionState.CONNECTING, pcClientError = null) }
        scope.launch {
            if (_uiState.value.v2rayState != ConnectionState.IDLE) {
                platform.stopBuiltInV2Ray()
                _uiState.update { it.copy(v2rayState = ConnectionState.IDLE, v2rayError = null) }
            }
            if (_uiState.value.localBridgeState != ConnectionState.IDLE) {
                platform.stopLocalVpnBridge()
                _uiState.update { it.copy(localBridgeState = ConnectionState.IDLE, localBridgeError = null) }
            }

            refreshHotspotInfo()
            tracker.startSession()
            val res = platform.startPcClientReceiver(_uiState.value.bridgeConfig, tracker, ::appendLog)
            res.onSuccess {
                refreshHotspotInfo()
                _uiState.update { it.copy(pcClientState = ConnectionState.CONNECTED) }
                ensureTickerRunning()
            }.onFailure { err ->
                tracker.stopSession()
                _uiState.update {
                    it.copy(pcClientState = ConnectionState.ERROR, pcClientError = err.message ?: "PC connect failed")
                }
                appendLog("ERROR", err.message ?: "PC receiver failed")
            }
        }
    }

    fun stopPcClient(reason: String? = null) {
        scope.launch {
            platform.stopPcClientReceiver()
            _uiState.update { it.copy(pcClientState = ConnectionState.IDLE, pcClientError = reason) }
            stopTickerIfNothingActive()
            appendLog("INFO", reason ?: "PC phone-VPN receiver disconnected.")
        }
    }

    fun stopAll() {
        tickerJob?.cancel()
        tickerJob = null
        scope.launch {
            platform.stopAll()
            tracker.stopSession()
            _uiState.update {
                it.copy(
                    v2rayState = ConnectionState.IDLE,
                    localBridgeState = ConnectionState.IDLE,
                    pcClientState = ConnectionState.IDLE
                )
            }
            appendLog("INFO", "All bridges stopped.")
        }
    }

    fun pingAllProfiles() {
        scope.launch {
            appendLog("INFO", "Testing TCP latency for all V2Ray profiles...")
            val current = _uiState.value.profiles
            val updated = current.map { p ->
                val ms = platform.testProfileLatency(p)
                p.copy(latencyMs = ms)
            }
            _uiState.update { it.copy(profiles = updated) }
            appendLog("INFO", "Latency test finished.")
        }
    }

    fun checkPublicExitIp() {
        if (_uiState.value.isCheckingIp) return
        _uiState.update { it.copy(isCheckingIp = true) }
        scope.launch {
            val state = _uiState.value
            val useProxy = state.connectionState == ConnectionState.CONNECTED
            val host = when {
                !useProxy -> null
                state.pcClientState == ConnectionState.CONNECTED -> state.bridgeConfig.remoteHostIp
                else -> "127.0.0.1"
            }
            val port = if (useProxy) (state.hotspotInfo.activeSocksPort ?: state.bridgeConfig.socksPort) else null
            val res = platform.checkPublicIp(host, port)
            val label = res.fold(
                onSuccess = { ip -> if (useProxy) "$ip (Via Bridge)" else "$ip (Direct)" },
                onFailure = { err -> "Check failed: ${err.message}" }
            )
            _uiState.update { it.copy(publicIpResult = label, isCheckingIp = false) }
            appendLog("INFO", "Exit IP check: $label")
        }
    }

    private fun ensureTickerRunning() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            var vpnWasObservedActive = _uiState.value.hotspotInfo.externalVpnDetected
            while (isActive) {
                delay(1000L)
                val current = _uiState.value
                if (current.connectionState == ConnectionState.IDLE) break

                tracker.tickOneSecond()
                val info = platform.detectHotspotInfo()
                if (info.externalVpnDetected) {
                    vpnWasObservedActive = true
                }
                _uiState.update { it.copy(hotspotInfo = info) }

                if (current.localBridgeState == ConnectionState.CONNECTED &&
                    current.bridgeConfig.killSwitchEnabled &&
                    vpnWasObservedActive &&
                    !info.externalVpnDetected
                ) {
                    appendLog("ERROR", "Kill-switch triggered: external VPN tunnel dropped!")
                    stopLocalVpnHotspot("Kill-switch stopped hotspot bridge because external VPN disconnected.")
                    break
                }
            }
        }
    }

    private fun stopTickerIfNothingActive() {
        val s = _uiState.value
        if (s.v2rayState != ConnectionState.CONNECTED &&
            s.localBridgeState != ConnectionState.CONNECTED &&
            s.pcClientState != ConnectionState.CONNECTED
        ) {
            tickerJob?.cancel()
            tickerJob = null
            tracker.stopSession()
        }
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_uiState.value.isCheckingUpdate) return
        _uiState.update {
            it.copy(
                isCheckingUpdate = true,
                updateStatusMessage = if (silent) it.updateStatusMessage else "Checking online for updates..."
            )
        }

        scope.launch {
            val primary = platform.checkForUpdates(AppBuildInfo.OFFICIAL_UPDATE_URL)
            val result = if (primary.isSuccess) {
                primary
            } else {
                platform.checkForUpdates(AppBuildInfo.FALLBACK_MANIFEST_URL)
            }

            result.onSuccess { res ->
                val msg = if (res.hasUpdate) {
                    "New version v${res.latestVersion} available!"
                } else {
                    "You are on the latest version (v${res.currentVersion})."
                }
                _uiState.update {
                    it.copy(
                        isCheckingUpdate = false,
                        updateCheckResult = res,
                        updateStatusMessage = msg
                    )
                }
                if (!silent || res.hasUpdate) {
                    appendLog("INFO", msg)
                }
            }.onFailure { err ->
                val rawErr = err.message.orEmpty()
                val msg = when {
                    silent -> "Auto-update enabled (v${AppBuildInfo.VERSION_NAME})"
                    rawErr.contains("404") ->
                        "No online release published yet (publish a release on kavinduavishka-new/vpn-bridge to enable online OTA updates)."
                    else -> "Online update check unavailable ($rawErr)."
                }
                _uiState.update { it.copy(isCheckingUpdate = false, updateStatusMessage = msg) }
                if (!silent) {
                    appendLog("WARN", msg)
                }
            }
        }
    }

    fun downloadAndInstallUpdate() {
        val url = _uiState.value.updateCheckResult?.downloadUrl
        if (url.isNullOrBlank()) {
            _uiState.update { it.copy(updateStatusMessage = "No installer URL found for this platform.") }
            return
        }
        if (_uiState.value.isDownloadingUpdate) return
        _uiState.update {
            it.copy(isDownloadingUpdate = true, updateDownloadProgress = 0, updateStatusMessage = "Downloading update...")
        }
        scope.launch {
            platform.downloadAndInstallUpdate(url) { pct ->
                _uiState.update { it.copy(updateDownloadProgress = pct) }
            }.onSuccess { msg ->
                _uiState.update { it.copy(isDownloadingUpdate = false, updateStatusMessage = msg) }
                appendLog("INFO", msg)
            }.onFailure { err ->
                val msg = "Download failed: ${err.message}"
                _uiState.update { it.copy(isDownloadingUpdate = false, updateStatusMessage = msg) }
                appendLog("ERROR", msg)
            }
        }
    }

    fun appendLog(level: String, message: String) {
        val elapsed = TrafficFormatter.formatDuration(tracker.snapshot.value.durationSeconds)
        _uiState.update { state ->
            val updated = (listOf(LogEntry(elapsed, level, message)) + state.logs).take(100)
            state.copy(logs = updated)
        }
    }
}
