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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vpnbridge.shared.state.VpnBridgeController
import com.vpnbridge.shared.state.VpnBridgeUiState

@Composable
fun MonitorScreen(
    state: VpnBridgeUiState,
    controller: VpnBridgeController
) {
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
            Text("Diagnostics & Logs", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            OutlinedButton(
                onClick = controller::checkPublicExitIp,
                enabled = !state.isCheckingIp,
                border = BorderStroke(1.dp, BridgeColors.Border)
            ) {
                Text(if (state.isCheckingIp) "Checking..." else "Check Exit IP", fontSize = 12.sp)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
            border = BorderStroke(1.dp, BridgeColors.Border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Detected Exit IP", fontSize = 12.sp, color = BridgeColors.TextMuted)
                    Text(
                        state.publicIpResult ?: "Tap 'Check Exit IP' to verify",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = BridgeColors.Primary
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("External VPN Interface", fontSize = 12.sp, color = BridgeColors.TextMuted)
                    Text(
                        state.hotspotInfo.vpnInterfaceName ?: "None detected",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
            border = BorderStroke(1.dp, BridgeColors.Border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Event Log", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                state.logs.forEach { entry ->
                    val color = when (entry.level) {
                        "ERROR" -> BridgeColors.Error
                        "WARN" -> BridgeColors.Warning
                        else -> BridgeColors.TextMuted
                    }
                    Text(
                        "[${entry.timestamp}] [${entry.level}] ${entry.message}",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = color
                    )
                    HorizontalDivider(color = BridgeColors.Border.copy(alpha = 0.4f))
                }
            }
        }
    }
}
