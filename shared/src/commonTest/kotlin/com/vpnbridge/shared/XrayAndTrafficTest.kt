package com.vpnbridge.shared

import com.vpnbridge.shared.model.BridgeConfig
import com.vpnbridge.shared.model.V2RayProfile
import com.vpnbridge.shared.model.V2RayProtocol
import com.vpnbridge.shared.stats.TrafficFormatter
import com.vpnbridge.shared.stats.TrafficTracker
import com.vpnbridge.shared.v2ray.XrayConfigBuilder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class XrayAndTrafficTest {

    @Test
    fun buildsValidXrayJsonWithHotspotInboundsAndLanBypass() {
        val profile = V2RayProfile(
            id = "1",
            name = "Test",
            protocol = V2RayProtocol.VLESS,
            address = "1.2.3.4",
            port = 443,
            secret = "uuid-1234",
            security = "reality",
            sni = "example.com",
            publicKey = "pub123"
        )
        val json = XrayConfigBuilder.buildJson(profile, BridgeConfig(), exposeToLan = true)

        assertTrue(json.contains("\"socks-in\""))
        assertTrue(json.contains("\"http-in\""))
        assertTrue(json.contains("10808"))
        assertTrue(json.contains("10809"))
        assertTrue(json.contains("192.168.0.0/16"))
        assertTrue(json.contains("statsOutboundUplink"))
    }

    @Test
    fun tracksSpeedTotalsAndDuration() {
        val tracker = TrafficTracker()
        tracker.startSession()
        tracker.recordDownload(2048L, "192.168.43.50", 1000L)
        tracker.recordUpload(1024L, "192.168.43.50", 1000L)
        tracker.tickOneSecond()

        val snap = tracker.snapshot.value
        assertEquals(2048L, snap.downloadBytesPerSec)
        assertEquals(1024L, snap.uploadBytesPerSec)
        assertEquals(2048L, snap.totalDownloadBytes)
        assertEquals(1024L, snap.totalUploadBytes)
        assertEquals(1L, snap.durationSeconds)
        assertEquals(1, snap.clients.size)
        assertEquals("00:00:01", TrafficFormatter.formatDuration(snap.durationSeconds))
    }
}
