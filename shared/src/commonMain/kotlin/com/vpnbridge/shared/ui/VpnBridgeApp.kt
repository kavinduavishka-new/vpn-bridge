package com.vpnbridge.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vpnbridge.shared.state.VpnBridgeController

enum class BridgeTab(val label: String, val icon: ImageVector) {
    CONNECT("Connect", Icons.Rounded.Power),
    PROFILES("V2Ray", Icons.Rounded.Dns),
    HOTSPOT("Hotspot", Icons.Rounded.WifiTethering),
    MONITOR("Monitor", Icons.Rounded.Terminal),
    UPDATES("Updates", Icons.Rounded.SystemUpdate)
}

@Composable
fun VpnBridgeApp(controller: VpnBridgeController) {
    VpnBridgeTheme {
        Surface(
            color = BridgeColors.Background,
            contentColor = BridgeColors.TextPrimary,
            modifier = Modifier.fillMaxSize()
        ) {
            val uiState by controller.uiState.collectAsState()
            val traffic by controller.traffic.collectAsState()
            var currentTab by remember { mutableStateOf(BridgeTab.CONNECT) }
            val availableUpdate = uiState.updateCheckResult?.takeIf { it.hasUpdate }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(BridgeColors.Background)
            ) {
            val isWideScreen = maxWidth >= 680.dp

            if (isWideScreen) {
                Row(modifier = Modifier.fillMaxSize()) {
                    NavigationRail(
                        containerColor = BridgeColors.Surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Column(modifier = Modifier.padding(top = 12.dp, bottom = 16.dp)) {
                            Text(
                                "VB",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = BridgeColors.Primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                        BridgeTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label, fontSize = 12.sp) }
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        if (availableUpdate != null && currentTab != BridgeTab.UPDATES) {
                            UpdateAvailableBanner(
                                version = availableUpdate.latestVersion,
                                onOpenUpdates = { currentTab = BridgeTab.UPDATES }
                            )
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            TabContent(
                                tab = currentTab,
                                controller = controller,
                                state = uiState,
                                traffic = traffic,
                                onOpenProfiles = { currentTab = BridgeTab.PROFILES }
                            )
                        }
                    }
                }
            } else {
                Scaffold(
                    containerColor = BridgeColors.Background,
                    bottomBar = {
                        NavigationBar(containerColor = BridgeColors.Surface) {
                            BridgeTab.entries.forEach { tab ->
                                NavigationBarItem(
                                    selected = currentTab == tab,
                                    onClick = { currentTab = tab },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (availableUpdate != null && currentTab != BridgeTab.UPDATES) {
                            UpdateAvailableBanner(
                                version = availableUpdate.latestVersion,
                                onOpenUpdates = { currentTab = BridgeTab.UPDATES }
                            )
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            TabContent(
                                tab = currentTab,
                                controller = controller,
                                state = uiState,
                                traffic = traffic,
                                onOpenProfiles = { currentTab = BridgeTab.PROFILES }
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun UpdateAvailableBanner(
    version: String,
    onOpenUpdates: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(BridgeColors.Success.copy(alpha = 0.16f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "Update v$version is ready online",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = BridgeColors.Success
        )
        Button(onClick = onOpenUpdates) {
            Text("Update", fontSize = 12.sp)
        }
    }
}

@Composable
private fun TabContent(
    tab: BridgeTab,
    controller: VpnBridgeController,
    state: com.vpnbridge.shared.state.VpnBridgeUiState,
    traffic: com.vpnbridge.shared.model.TrafficSnapshot,
    onOpenProfiles: () -> Unit
) {
    when (tab) {
        BridgeTab.CONNECT -> ConnectScreen(
            state = state,
            traffic = traffic,
            capabilities = controller.capabilities,
            controller = controller,
            onOpenProfiles = onOpenProfiles
        )
        BridgeTab.PROFILES -> ProfilesScreen(state = state, controller = controller)
        BridgeTab.HOTSPOT -> HotspotShareScreen(state = state, traffic = traffic, controller = controller)
        BridgeTab.MONITOR -> MonitorScreen(state = state, controller = controller)
        BridgeTab.UPDATES -> UpdatesScreen(state = state, controller = controller)
    }
}
