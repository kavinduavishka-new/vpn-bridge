package com.vpnbridge.shared.model

import kotlinx.serialization.Serializable

enum class EngineMode {
    BUILT_IN_V2RAY,
    LOCAL_VPN_BRIDGE,
    PC_CLIENT_RECEIVER
}

enum class ConnectionState {
    IDLE,
    CONNECTING,
    CONNECTED,
    ERROR
}

enum class V2RayProtocol {
    VLESS,
    VMESS,
    TROJAN,
    SHADOWSOCKS
}

@Serializable
data class V2RayProfile(
    val id: String,
    val name: String,
    val protocol: V2RayProtocol,
    val address: String,
    val port: Int,
    val secret: String, // UUID for VLESS/VMess, password for Trojan/SS
    val method: String = "none", // Encryption or SS cipher method
    val network: String = "tcp", // tcp, ws, grpc
    val security: String = "none", // none, tls, reality
    val sni: String = "",
    val publicKey: String = "", // Reality pbk
    val shortId: String = "", // Reality sid
    val flow: String = "", // xtls-rprx-vision
    val path: String = "/",
    val hostHeader: String = "",
    val fingerprint: String = "chrome",
    val latencyMs: Int? = null,
    val rawUri: String = ""
)

data class ConnectedClient(
    val ipAddress: String,
    val bytesDown: Long,
    val bytesUp: Long,
    val activeConnections: Int,
    val lastSeenEpochMs: Long
)

data class TrafficSnapshot(
    val downloadBytesPerSec: Long = 0L,
    val uploadBytesPerSec: Long = 0L,
    val totalDownloadBytes: Long = 0L,
    val totalUploadBytes: Long = 0L,
    val durationSeconds: Long = 0L,
    val downloadHistoryMbps: List<Float> = List(30) { 0f },
    val uploadHistoryMbps: List<Float> = List(30) { 0f },
    val clients: List<ConnectedClient> = emptyList()
)

@Serializable
data class BridgeConfig(
    val bindAddress: String = "0.0.0.0",
    val socksPort: Int = 10808,
    val httpPort: Int = 10809,
    val pacPort: Int = 10810,
    val killSwitchEnabled: Boolean = true,
    val bypassLan: Boolean = true,
    val dnsServer: String = "1.1.1.1",
    val remoteHostIp: String = "192.168.43.1",
    val upstreamProxyPort: Int? = null,
    val autoCheckUpdates: Boolean = true
)

data class HotspotInfo(
    val hotspotIp: String,
    val interfaceName: String,
    val externalVpnDetected: Boolean,
    val vpnInterfaceName: String? = null,
    val vpnDetail: String? = null,
    val detectedGatewayIp: String? = null,
    val activeSocksPort: Int? = null,
    val activeHttpPort: Int? = null
)

data class DetectedVpnApp(
    val name: String,
    val identifier: String,
    val kind: String, // "Android VPN App", "VPN Adapter", "Local Proxy"
    val isActive: Boolean = false,
    val localProxyPort: Int? = null
)

data class LogEntry(
    val timestamp: String,
    val level: String,
    val message: String
)

data class PlatformCapabilities(
    val isDesktop: Boolean,
    val supportsBuiltInV2Ray: Boolean,
    val supportsLocalVpnBridge: Boolean,
    val supportsPcClientMode: Boolean
)
