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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import com.vpnbridge.shared.update.AppBuildInfo

@Composable
fun UpdatesScreen(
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
        // Installed Version & Auto-Check Card
        Card(
            colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
            border = BorderStroke(1.dp, BridgeColors.Border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Installed Version", fontSize = 12.sp, color = BridgeColors.TextMuted)
                        Text(
                            "VpnBridge v${AppBuildInfo.VERSION_NAME} (Build ${AppBuildInfo.VERSION_CODE})",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = BridgeColors.Primary
                        )
                    }
                    OutlinedButton(
                        onClick = { controller.checkForUpdates(silent = false) },
                        enabled = !state.isCheckingUpdate && !state.isDownloadingUpdate,
                        border = BorderStroke(1.dp, BridgeColors.Primary)
                    ) {
                        Text(if (state.isCheckingUpdate) "Checking..." else "Check Now", fontSize = 12.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Check Online on Startup", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "Automatically checks for new Android/PC releases when opened",
                            fontSize = 12.sp,
                            color = BridgeColors.TextMuted
                        )
                    }
                    Switch(
                        checked = state.bridgeConfig.autoCheckUpdates,
                        onCheckedChange = { enabled ->
                            controller.updateBridgeConfig { it.copy(autoCheckUpdates = enabled) }
                        }
                    )
                }

                if (!state.updateStatusMessage.isNullOrBlank()) {
                    Text(
                        state.updateStatusMessage,
                        fontSize = 12.sp,
                        color = if (state.updateCheckResult?.hasUpdate == true) BridgeColors.Success else BridgeColors.TextMuted
                    )
                }

                if (state.isDownloadingUpdate) {
                    LinearProgressIndicator(
                        progress = { state.updateDownloadProgress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Downloading update: ${state.updateDownloadProgress}%",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                val available = state.updateCheckResult
                if (available != null && available.hasUpdate) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = BridgeColors.SurfaceVariant),
                        border = BorderStroke(1.dp, BridgeColors.Success),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "New Update Ready: v${available.latestVersion}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = BridgeColors.Success
                            )
                            if (available.releaseNotes.isNotBlank()) {
                                Text(available.releaseNotes, fontSize = 12.sp, color = BridgeColors.TextMuted)
                            }
                            if (!available.downloadUrl.isNullOrBlank()) {
                                Button(
                                    onClick = controller::downloadAndInstallUpdate,
                                    enabled = !state.isDownloadingUpdate
                                ) {
                                    Text("Download & Install Update", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Built-in Release Notes History
        Text("Release Notes", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        AppBuildInfo.releaseHistory.forEach { release ->
            Card(
                colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
                border = BorderStroke(1.dp, BridgeColors.Border),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "v${release.versionName} (Build ${release.versionCode})",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (release.versionCode == AppBuildInfo.VERSION_CODE) BridgeColors.Primary else BridgeColors.TextPrimary
                    )
                    release.highlights.forEach { item ->
                        Text("• $item", fontSize = 12.sp, color = BridgeColors.TextMuted)
                    }
                }
            }
        }
    }
}
