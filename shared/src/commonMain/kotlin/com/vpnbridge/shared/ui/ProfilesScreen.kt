package com.vpnbridge.shared.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vpnbridge.shared.state.VpnBridgeController
import com.vpnbridge.shared.state.VpnBridgeUiState

@Composable
fun ProfilesScreen(
    state: VpnBridgeUiState,
    controller: VpnBridgeController
) {
    var showImport by remember { mutableStateOf(false) }
    var uriInput by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }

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
            Text("V2Ray / Xray Profiles", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = controller::pingAllProfiles,
                    border = BorderStroke(1.dp, BridgeColors.Border)
                ) {
                    Text("Test Ping", fontSize = 12.sp)
                }
                Button(onClick = { showImport = !showImport }) {
                    Text(if (showImport) "Close" else "+ Import", fontSize = 12.sp)
                }
            }
        }

        if (showImport) {
            Card(
                colors = CardDefaults.cardColors(containerColor = BridgeColors.Surface),
                border = BorderStroke(1.dp, BridgeColors.Primary),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Paste VLESS, VMess, Trojan, or Shadowsocks URI", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    OutlinedTextField(
                        value = uriInput,
                        onValueChange = {
                            uriInput = it
                            importError = null
                        },
                        placeholder = { Text("vless://uuid@host:443?security=reality...", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3
                    )
                    if (importError != null) {
                        Text(importError!!, fontSize = 12.sp, color = BridgeColors.Error)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(onClick = {
                            controller.importV2RayUri(uriInput)
                                .onSuccess {
                                    uriInput = ""
                                    showImport = false
                                }
                                .onFailure { err ->
                                    importError = err.message ?: "Invalid URI"
                                }
                        }) {
                            Text("Save Profile", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        state.profiles.forEach { profile ->
            val selected = profile.id == state.selectedProfile?.id
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) BridgeColors.Primary.copy(alpha = 0.1f) else BridgeColors.Surface
                ),
                border = BorderStroke(1.dp, if (selected) BridgeColors.Primary else BridgeColors.Border),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { controller.selectProfile(profile.id) }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(BridgeColors.SurfaceVariant)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(profile.protocol.name, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                            Text(
                                profile.name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            "${profile.address}:${profile.port} • ${profile.network}/${profile.security}",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = BridgeColors.TextMuted
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val pingLabel = profile.latencyMs?.let { "${it} ms" } ?: "--"
                        Text(
                            pingLabel,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = if (profile.latencyMs != null) BridgeColors.Success else BridgeColors.TextMuted,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        IconButton(onClick = { controller.removeProfile(profile.id) }) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Delete profile",
                                tint = BridgeColors.TextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}
