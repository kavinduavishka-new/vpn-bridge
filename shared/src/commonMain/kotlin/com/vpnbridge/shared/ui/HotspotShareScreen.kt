package com.vpnbridge.shared.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vpnbridge.shared.model.TrafficSnapshot
import com.vpnbridge.shared.state.VpnBridgeController
import com.vpnbridge.shared.state.VpnBridgeUiState
import com.vpnbridge.shared.stats.TrafficFormatter

@Composable
fun HotspotShareScreen(
    state: VpnBridgeUiState,
    traffic: TrafficSnapshot,
    controller: VpnBridgeController
) {
    val ip = state.hotspotInfo.hotspotIp
    val cfg = state.bridgeConfig
    val activeSocks = state.hotspotInfo.activeSocksPort ?: cfg.socksPort
    val activeHttp = state.hotspotInfo.activeHttpPort ?: cfg.httpPort

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Hotspot Sharing & Clients", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            OutlinedButton(
                onClick = controller::refreshHotspotInfo,
                border = BorderStroke(1.dp, BridgeColors.Border)
            ) {
                Text("Detect IP", fontSize = 12.sp)
            }
        }

        // Endpoint Card
        Card(
            colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
            border = BorderStroke(1.dp, BridgeColors.Border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EndpointRow("Detected Interface", "${state.hotspotInfo.interfaceName} ($ip)")
                EndpointRow("SOCKS5 Proxy (TCP/UDP)", "$ip:$activeSocks")
                EndpointRow("HTTP / HTTPS Proxy", "$ip:$activeHttp")
                EndpointRow("PAC Auto-Config URL", "http://$ip:${cfg.pacPort}/proxy.pac")
            }
        }

        // Port & Routing Settings
        Card(
            colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
            border = BorderStroke(1.dp, BridgeColors.Border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Bridge Settings", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = cfg.socksPort.toString(),
                        onValueChange = { txt ->
                            txt.toIntOrNull()?.let { p ->
                                controller.updateBridgeConfig { it.copy(socksPort = p) }
                            }
                        },
                        label = { Text("SOCKS5 Port", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cfg.httpPort.toString(),
                        onValueChange = { txt ->
                            txt.toIntOrNull()?.let { p ->
                                controller.updateBridgeConfig { it.copy(httpPort = p) }
                            }
                        },
                        label = { Text("HTTP Port", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Bypass LAN / Hotspot Subnets", fontSize = 13.sp)
                    Switch(
                        checked = cfg.bypassLan,
                        onCheckedChange = { b -> controller.updateBridgeConfig { it.copy(bypassLan = b) } }
                    )
                }
            }
        }

        // Setup Guide for Windows / Android / iOS
        Card(
            colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
            border = BorderStroke(1.dp, BridgeColors.Border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Quick Client Setup", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "• Windows PC: Run VpnBridge Desktop in 'Receive Phone VPN' mode, or open Windows Proxy Settings and enter $ip:${cfg.httpPort} (or PAC URL).",
                    fontSize = 12.sp,
                    color = BridgeColors.TextMuted
                )
                Text(
                    "• Android / iPhone Client: Long-press the hotspot Wi-Fi -> Proxy -> Manual -> Host: $ip, Port: ${cfg.httpPort}.",
                    fontSize = 12.sp,
                    color = BridgeColors.TextMuted
                )
            }
        }

        // Connected Clients
        Text("Connected Clients (${traffic.clients.size})", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        if (traffic.clients.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
                border = BorderStroke(1.dp, BridgeColors.Border),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "No active client connections yet. Connect your PC or phone to the hotspot and browse.",
                    fontSize = 12.sp,
                    color = BridgeColors.TextMuted,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            traffic.clients.forEach { client ->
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
                        Column {
                            Text(client.ipAddress, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                            Text("${client.activeConnections} active sockets", fontSize = 12.sp, color = BridgeColors.TextMuted)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("↓ ${TrafficFormatter.formatBytes(client.bytesDown)}", fontSize = 12.sp, color = BridgeColors.Success, fontFamily = FontFamily.Monospace)
                            Text("↑ ${TrafficFormatter.formatBytes(client.bytesUp)}", fontSize = 12.sp, color = BridgeColors.Primary, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EndpointRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 12.sp, color = BridgeColors.TextMuted)
        Text(value, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)
    }
}
