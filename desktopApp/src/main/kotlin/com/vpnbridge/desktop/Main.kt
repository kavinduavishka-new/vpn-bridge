package com.vpnbridge.desktop

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.vpnbridge.shared.state.VpnBridgeController
import com.vpnbridge.shared.ui.VpnBridgeApp
import kotlinx.coroutines.runBlocking

fun main() {
    val platformBridge = DesktopPlatformBridge()
    val controller = VpnBridgeController(platformBridge)

    Runtime.getRuntime().addShutdownHook(Thread {
        runBlocking { platformBridge.stopAll() }
    })

    application {
        Window(
            onCloseRequest = {
                runBlocking { platformBridge.stopAll() }
                exitApplication()
            },
            title = "VpnBridge — Hotspot VPN & V2Ray",
            state = rememberWindowState(width = 960.dp, height = 680.dp)
        ) {
            VpnBridgeApp(controller)
        }
    }
}
