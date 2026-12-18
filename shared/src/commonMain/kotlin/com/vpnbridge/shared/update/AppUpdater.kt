package com.vpnbridge.shared.update

import kotlinx.serialization.Serializable

object AppBuildInfo {
    const val VERSION_NAME = "1.2.0"
    const val VERSION_CODE = 3

    // Built-in official release endpoints checked automatically online (no user URL input needed)
    const val OFFICIAL_UPDATE_URL =
        "https://api.github.com/repos/kavinduavishka-new/vpn-bridge/releases/latest"
    const val FALLBACK_MANIFEST_URL =
        "https://raw.githubusercontent.com/kavinduavishka-new/vpn-bridge/main/dist/update-manifest.json"

    val releaseHistory: List<ReleaseNote> = listOf(
        ReleaseNote(
            versionName = "1.2.0",
            versionCode = 3,
            highlights = listOf(
                "Separated Built-in V2Ray + Hotspot and Local VPN + Hotspot into two independent buttons",
                "Stopping Local VPN + Hotspot never disconnects your running third-party VPN",
                "Added Hotspot Settings shortcut button alongside Scan VPNs",
                "Automatic online update check on startup without manual URL input"
            )
        ),
        ReleaseNote(
            versionName = "1.1.0",
            versionCode = 2,
            highlights = listOf(
                "Added 1-tap Connect button on scanned VPN apps & local proxies",
                "Added in-app Update Checker & installer for future Android/PC updates",
                "Fixed live Upload & Download speed tracking across PC & Android modes",
                "Fixed randomized Android hotspot IP detection & WinINet proxy refresh",
                "Added auto-chaining to external SOCKS5 proxies (e.g. :10808 -> :10818)"
            )
        ),
        ReleaseNote(
            versionName = "1.0.0",
            versionCode = 1,
            highlights = listOf(
                "Initial Kotlin Multiplatform release for Android & Windows PC",
                "Built-in Xray/V2Ray core + Existing Local VPN Bridge mode",
                "SOCKS5, HTTP/HTTPS, and PAC auto-config hotspot sharing"
            )
        )
    )
}

data class ReleaseNote(
    val versionName: String,
    val versionCode: Int,
    val highlights: List<String>
)

@Serializable
data class UpdateManifest(
    val versionCode: Int = 0,
    val versionName: String = "",
    val notes: String = "",
    val androidApkUrl: String = "",
    val windowsExeUrl: String = "",
    val releasePageUrl: String = ""
)

data class UpdateCheckResult(
    val hasUpdate: Boolean,
    val currentVersion: String,
    val latestVersion: String,
    val releaseNotes: String,
    val downloadUrl: String?,
    val releasePageUrl: String?
)

object VersionComparator {
    /**
     * Returns true if [remoteVersion] is strictly newer than [currentVersion] (semver comparison).
     */
    fun isNewer(remoteVersion: String, currentVersion: String): Boolean {
        val remoteParts = parseParts(remoteVersion)
        val currentParts = parseParts(currentVersion)
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    private fun parseParts(version: String): List<Int> =
        version.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .split('.')
            .map { it.toIntOrNull() ?: 0 }
}
