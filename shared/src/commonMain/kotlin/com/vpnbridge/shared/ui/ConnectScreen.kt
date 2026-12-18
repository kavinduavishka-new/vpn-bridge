package com.vpnbridge.shared.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vpnbridge.shared.model.ConnectionState
import com.vpnbridge.shared.model.PlatformCapabilities
import com.vpnbridge.shared.model.TrafficSnapshot
import com.vpnbridge.shared.state.VpnBridgeController
import com.vpnbridge.shared.state.VpnBridgeUiState
import com.vpnbridge.shared.stats.TrafficFormatter

@Composable
fun ConnectScreen(
    state: VpnBridgeUiState,
    traffic: TrafficSnapshot,
    capabilities: PlatformCapabilities,
    controller: VpnBridgeController,
    onOpenProfiles: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Live Duration & Speed Telemetry
        LiveTelemetrySection(state = state, traffic = traffic)

        // 1. Separate Built-in V2Ray + Hotspot Card & Button
        if (capabilities.supportsBuiltInV2Ray) {
            V2RayHotspotCard(
                state = state,
                controller = controller,
                onSwitchProfile = onOpenProfiles
            )
        }

        // 2. Separate Local VPN + Hotspot Bridge Card & Button
        if (capabilities.supportsLocalVpnBridge) {
            LocalVpnHotspotCard(
                state = state,
                controller = controller
            )
        }

        // 3. Separate PC Receiver Card & Button (Desktop only)
        if (capabilities.supportsPcClientMode) {
            PcClientReceiverCard(
                state = state,
                controller = controller
            )
        }

        // Hotspot Proxy Endpoints Card
        val activeSocks = state.hotspotInfo.activeSocksPort ?: state.bridgeConfig.socksPort
        val activeHttp = state.hotspotInfo.activeHttpPort ?: state.bridgeConfig.httpPort
        Card(
            colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
            border = BorderStroke(1.dp, BridgeColors.Border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Hotspot Proxy", fontSize = 13.sp, color = BridgeColors.TextMuted)
                Text(
                    "${state.hotspotInfo.hotspotIp}:$activeSocks (SOCKS5) / :$activeHttp (HTTP)",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = BridgeColors.TextPrimary
                )
            }
        }
    }
}

@Composable
private fun LiveTelemetrySection(
    state: VpnBridgeUiState,
    traffic: TrafficSnapshot
) {
    val activeLabel = when {
        state.v2rayState == ConnectionState.CONNECTED -> "V2Ray + Hotspot Active"
        state.localBridgeState == ConnectionState.CONNECTED -> "Local VPN + Hotspot Active"
        state.pcClientState == ConnectionState.CONNECTED -> "PC Receiving Phone VPN"
        state.connectionState == ConnectionState.CONNECTING -> "Starting..."
        else -> "Idle — Choose a mode below"
    }
    val statusColor = when (state.connectionState) {
        ConnectionState.CONNECTED -> BridgeColors.Success
        ConnectionState.CONNECTING -> BridgeColors.Warning
        else -> BridgeColors.TextMuted
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
            border = BorderStroke(1.dp, if (state.connectionState == ConnectionState.CONNECTED) BridgeColors.Success else BridgeColors.Border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = activeLabel,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor
                )
                Text(
                    text = "Duration: ${TrafficFormatter.formatDuration(traffic.durationSeconds)}",
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    color = BridgeColors.TextPrimary
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SpeedCard(
                modifier = Modifier.weight(1f),
                title = "Download",
                speed = TrafficFormatter.formatSpeed(traffic.downloadBytesPerSec),
                total = TrafficFormatter.formatBytes(traffic.totalDownloadBytes),
                accent = BridgeColors.Success,
                isDownload = true
            )
            SpeedCard(
                modifier = Modifier.weight(1f),
                title = "Upload",
                speed = TrafficFormatter.formatSpeed(traffic.uploadBytesPerSec),
                total = TrafficFormatter.formatBytes(traffic.totalUploadBytes),
                accent = BridgeColors.Primary,
                isDownload = false
            )
        }

        ThroughputChartCard(
            downloadHistory = traffic.downloadHistoryMbps,
            uploadHistory = traffic.uploadHistoryMbps,
            clientCount = traffic.clients.size
        )
    }
}

@Composable
private fun V2RayHotspotCard(
    state: VpnBridgeUiState,
    controller: VpnBridgeController,
    onSwitchProfile: () -> Unit
) {
    val isConnected = state.v2rayState == ConnectionState.CONNECTED
    val isConnecting = state.v2rayState == ConnectionState.CONNECTING
    val profile = state.selectedProfile

    Card(
        colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
        border = BorderStroke(1.dp, if (isConnected) BridgeColors.Primary else BridgeColors.Border),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("1. Built-in V2Ray + Hotspot", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        profile?.name ?: "No V2Ray profile selected",
                        fontSize = 12.sp,
                        color = BridgeColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (profile != null) {
                        val pingText = profile.latencyMs?.let { "${it} ms" } ?: "Not tested"
                        Text(
                            "${profile.protocol.name} • ${profile.address}:${profile.port} • Ping: $pingText",
                            fontSize = 12.sp,
                            color = BridgeColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.size(8.dp))
                OutlinedButton(
                    onClick = onSwitchProfile,
                    border = BorderStroke(1.dp, BridgeColors.Border)
                ) {
                    Text("Switch", fontSize = 12.sp)
                }
            }

            if (!state.v2rayError.isNullOrBlank()) {
                Text(state.v2rayError, fontSize = 12.sp, color = BridgeColors.Error)
            }

            Button(
                onClick = controller::toggleV2RayHotspot,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isConnected) BridgeColors.Error else BridgeColors.Primary,
                    contentColor = if (isConnected) BridgeColors.TextPrimary else BridgeColors.OnPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(
                    when {
                        isConnected -> "Stop V2Ray + Hotspot"
                        isConnecting -> "Starting V2Ray + Hotspot..."
                        else -> "Start V2Ray + Hotspot"
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun LocalVpnHotspotCard(
    state: VpnBridgeUiState,
    controller: VpnBridgeController
) {
    val isConnected = state.localBridgeState == ConnectionState.CONNECTED
    val isConnecting = state.localBridgeState == ConnectionState.CONNECTING
    val info = state.hotspotInfo

    Card(
        colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
        border = BorderStroke(1.dp, if (isConnected) BridgeColors.Success else BridgeColors.Border),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("2. Local VPN + Hotspot Bridge", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (info.externalVpnDetected) {
                            "Active VPN: ${info.vpnDetail ?: info.vpnInterfaceName ?: "VPN"}"
                        } else {
                            "No active external VPN tunnel detected"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (info.externalVpnDetected) BridgeColors.Success else BridgeColors.Warning
                    )
                    Text(
                        "Shares your existing VPN app over hotspot without disconnecting it",
                        fontSize = 12.sp,
                        color = BridgeColors.TextMuted
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = controller::scanVpnApps,
                    enabled = !state.isScanningVpns,
                    border = BorderStroke(1.dp, BridgeColors.Primary),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (state.isScanningVpns) "Scanning..." else "Scan VPNs", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = controller::openHotspotSettings,
                    border = BorderStroke(1.dp, BridgeColors.Border),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Hotspot Settings", fontSize = 12.sp)
                }
            }

            if (state.scannedVpnApps.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Detected VPN Apps & Tunnels (${state.scannedVpnApps.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = BridgeColors.TextMuted
                    )
                    state.scannedVpnApps.take(5).forEach { vpnApp ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(BridgeColors.SurfaceVariant)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    vpnApp.name,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (vpnApp.isActive) "${vpnApp.kind} • Active" else vpnApp.kind,
                                    fontSize = 12.sp,
                                    color = if (vpnApp.isActive) BridgeColors.Success else BridgeColors.TextMuted
                                )
                            }
                            if (vpnApp.kind == "Android VPN App" || vpnApp.kind == "Installed PC VPN") {
                                OutlinedButton(
                                    onClick = { controller.launchVpnApp(vpnApp.identifier) },
                                    border = BorderStroke(1.dp, BridgeColors.Border)
                                ) {
                                    Text("Open", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Kill Switch", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "Stop hotspot bridge if external VPN drops",
                        fontSize = 12.sp,
                        color = BridgeColors.TextMuted
                    )
                }
                Switch(
                    checked = state.bridgeConfig.killSwitchEnabled,
                    onCheckedChange = { enabled ->
                        controller.updateBridgeConfig { it.copy(killSwitchEnabled = enabled) }
                    }
                )
            }

            if (!state.localBridgeError.isNullOrBlank()) {
                Text(state.localBridgeError, fontSize = 12.sp, color = BridgeColors.Error)
            }

            Button(
                onClick = controller::toggleLocalVpnHotspot,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isConnected) BridgeColors.Error else BridgeColors.Success,
                    contentColor = BridgeColors.TextPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(
                    when {
                        isConnected -> "Stop Local VPN + Hotspot"
                        isConnecting -> "Starting Local VPN Bridge..."
                        else -> "Connect Local VPN + Hotspot"
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun PcClientReceiverCard(
    state: VpnBridgeUiState,
    controller: VpnBridgeController
) {
    val isConnected = state.pcClientState == ConnectionState.CONNECTED
    val isConnecting = state.pcClientState == ConnectionState.CONNECTING

    Card(
        colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
        border = BorderStroke(1.dp, if (isConnected) BridgeColors.Success else BridgeColors.Border),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("3. Receive Phone Hotspot VPN (PC Client)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = state.bridgeConfig.remoteHostIp,
                onValueChange = { ip -> controller.updateBridgeConfig { it.copy(remoteHostIp = ip) } },
                singleLine = true,
                label = { Text("Phone Hotspot IP (auto-detected or 192.168.43.1)", fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth()
            )
            if (!state.pcClientError.isNullOrBlank()) {
                Text(state.pcClientError, fontSize = 12.sp, color = BridgeColors.Error)
            }
            Button(
                onClick = controller::togglePcClient,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isConnected) BridgeColors.Error else BridgeColors.Primary,
                    contentColor = if (isConnected) BridgeColors.TextPrimary else BridgeColors.OnPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(
                    when {
                        isConnected -> "Disconnect Phone VPN"
                        isConnecting -> "Connecting PC to Phone..."
                        else -> "Connect PC to Phone VPN"
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun SpeedCard(
    modifier: Modifier,
    title: String,
    speed: String,
    total: String,
    accent: Color,
    isDownload: Boolean
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
        border = BorderStroke(1.dp, BridgeColors.Border),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, fontSize = 12.sp, color = BridgeColors.TextMuted)
                Icon(
                    imageVector = if (isDownload) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(speed, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            Text("Total: $total", fontSize = 12.sp, color = BridgeColors.TextMuted, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun ThroughputChartCard(
    downloadHistory: List<Float>,
    uploadHistory: List<Float>,
    clientCount: Int
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
        border = BorderStroke(1.dp, BridgeColors.Border),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Live Throughput (Mbps)", fontSize = 12.sp, color = BridgeColors.TextMuted)
                Text("$clientCount active clients", fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
            ) {
                val maxMbps = maxOf(
                    4f,
                    downloadHistory.maxOrNull() ?: 0f,
                    uploadHistory.maxOrNull() ?: 0f
                )

                drawLine(
                    color = BridgeColors.Border.copy(alpha = 0.5f),
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = 1f
                )

                fun drawSeries(values: List<Float>, color: Color) {
                    if (values.size < 2) return
                    val path = Path()
                    values.forEachIndexed { index, v ->
                        val x = (index.toFloat() / (values.size - 1)) * size.width
                        val y = size.height - 6f - (v / maxMbps) * (size.height - 12f)
                        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, color = color, style = Stroke(width = 3f, cap = StrokeCap.Round))
                }

                drawSeries(downloadHistory, BridgeColors.Success)
                drawSeries(uploadHistory, BridgeColors.Primary)
            }
        }
    }
}
