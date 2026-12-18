package com.vpnbridge.shared.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object BridgeColors {
    val Background = Color(0xFF0B1120)
    val Surface = Color(0xFF111827)
    val SurfaceVariant = Color(0xFF1E293B)
    val Border = Color(0xFF334155)
    val Primary = Color(0xFF38BDF8)
    val OnPrimary = Color(0xFF082F49)
    val Success = Color(0xFF22C55E)
    val Warning = Color(0xFFF59E0B)
    val Error = Color(0xFFEF4444)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextMuted = Color(0xFF94A3B8)
}

private val VpnBridgeDarkScheme = darkColorScheme(
    primary = BridgeColors.Primary,
    onPrimary = BridgeColors.OnPrimary,
    background = BridgeColors.Background,
    onBackground = BridgeColors.TextPrimary,
    surface = BridgeColors.Surface,
    onSurface = BridgeColors.TextPrimary,
    surfaceVariant = BridgeColors.SurfaceVariant,
    onSurfaceVariant = BridgeColors.TextMuted,
    outline = BridgeColors.Border,
    error = BridgeColors.Error
)

@Composable
fun VpnBridgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VpnBridgeDarkScheme,
        content = content
    )
}
