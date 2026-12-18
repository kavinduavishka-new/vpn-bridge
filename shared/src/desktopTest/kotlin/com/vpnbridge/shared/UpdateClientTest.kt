package com.vpnbridge.shared

import com.vpnbridge.shared.update.UpdateClient
import com.vpnbridge.shared.update.VersionComparator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpdateClientTest {

    @Test
    fun comparesSemverVersionsCorrectly() {
        assertTrue(VersionComparator.isNewer("1.3.0", "1.2.0"))
        assertTrue(VersionComparator.isNewer("v2.0.0", "1.2.0"))
        assertFalse(VersionComparator.isNewer("1.2.0", "1.2.0"))
        assertFalse(VersionComparator.isNewer("1.1.9", "1.2.0"))
    }

    @Test
    fun parsesCustomUpdateManifestJson() {
        val manifest = """
            {
              "versionCode": 99,
              "versionName": "9.9.0",
              "notes": "Faster relay and bug fixes",
              "androidApkUrl": "https://example.com/VpnBridge-Android.apk",
              "windowsExeUrl": "https://example.com/VpnBridge-9.9.0-Windows-Setup.exe"
            }
        """.trimIndent()

        val desktopRes = UpdateClient.parseUpdateResponse(manifest, isDesktop = true)
        assertTrue(desktopRes.hasUpdate)
        assertEquals("9.9.0", desktopRes.latestVersion)
        assertEquals("https://example.com/VpnBridge-9.9.0-Windows-Setup.exe", desktopRes.downloadUrl)

        val androidRes = UpdateClient.parseUpdateResponse(manifest, isDesktop = false)
        assertTrue(androidRes.hasUpdate)
        assertEquals("https://example.com/VpnBridge-Android.apk", androidRes.downloadUrl)
    }

    @Test
    fun parsesGitHubLatestReleaseJson() {
        val gh = """
            {
              "tag_name": "v1.3.0",
              "html_url": "https://github.com/user/vpnbridge/releases/tag/v1.3.0",
              "body": "Release 1.3.0 notes",
              "assets": [
                { "name": "VpnBridge-Android.apk", "browser_download_url": "https://gh.example/VpnBridge-Android.apk" },
                { "name": "VpnBridge-1.3.0-Windows-Setup.exe", "browser_download_url": "https://gh.example/VpnBridge-1.3.0-Windows-Setup.exe" }
              ]
            }
        """.trimIndent()

        val res = UpdateClient.parseUpdateResponse(gh, isDesktop = true)
        assertTrue(res.hasUpdate)
        assertEquals("1.3.0", res.latestVersion)
        assertEquals("https://gh.example/VpnBridge-1.3.0-Windows-Setup.exe", res.downloadUrl)
    }
}
