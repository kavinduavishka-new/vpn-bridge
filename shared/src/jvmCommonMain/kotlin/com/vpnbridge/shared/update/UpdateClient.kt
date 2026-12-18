package com.vpnbridge.shared.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Fetches either a custom `update-manifest.json` or a GitHub Releases API `latest` JSON
 * and downloads the platform-specific installer (`.apk` on Android, `.exe` on Windows).
 */
object UpdateClient {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun checkForUpdate(feedUrl: String, isDesktop: Boolean): Result<UpdateCheckResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanUrl = feedUrl.trim()
                require(cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
                    "Enter a valid http:// or https:// update feed URL."
                }

                val conn = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "VpnBridge/${AppBuildInfo.VERSION_NAME}")
                }

                val code = conn.responseCode
                if (code !in 200..299) {
                    error("Server returned HTTP $code")
                }

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                parseUpdateResponse(body, isDesktop)
            }
        }

    fun parseUpdateResponse(body: String, isDesktop: Boolean): UpdateCheckResult {
        val obj = json.parseToJsonElement(body) as? JsonObject
            ?: error("Invalid JSON update manifest")

        // Detect GitHub Releases API format (`tag_name` + `assets`) vs custom UpdateManifest
        return if (obj.containsKey("tag_name")) {
            val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty().removePrefix("v")
            val notes = obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val htmlUrl = obj["html_url"]?.jsonPrimitive?.contentOrNull
            val assets = obj["assets"] as? JsonArray
            var apkUrl: String? = null
            var exeUrl: String? = null
            assets?.forEach { elem ->
                val assetObj = elem as? JsonObject ?: return@forEach
                val name = assetObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                val dl = assetObj["browser_download_url"]?.jsonPrimitive?.contentOrNull
                if (name.endsWith(".apk")) apkUrl = dl
                if (name.endsWith(".exe")) exeUrl = dl
            }
            val targetUrl = if (isDesktop) exeUrl else apkUrl
            val newer = VersionComparator.isNewer(tag, AppBuildInfo.VERSION_NAME)
            UpdateCheckResult(
                hasUpdate = newer,
                currentVersion = AppBuildInfo.VERSION_NAME,
                latestVersion = tag.ifBlank { AppBuildInfo.VERSION_NAME },
                releaseNotes = notes.ifBlank { "New version $tag available." },
                downloadUrl = targetUrl,
                releasePageUrl = htmlUrl
            )
        } else {
            val manifest = json.decodeFromString(UpdateManifest.serializer(), body)
            val newerByName = manifest.versionName.isNotBlank() &&
                VersionComparator.isNewer(manifest.versionName, AppBuildInfo.VERSION_NAME)
            val newerByCode = manifest.versionCode > AppBuildInfo.VERSION_CODE
            val targetUrl = if (isDesktop) manifest.windowsExeUrl else manifest.androidApkUrl
            UpdateCheckResult(
                hasUpdate = newerByName || newerByCode,
                currentVersion = AppBuildInfo.VERSION_NAME,
                latestVersion = manifest.versionName.ifBlank { AppBuildInfo.VERSION_NAME },
                releaseNotes = manifest.notes,
                downloadUrl = targetUrl.takeIf { it.isNotBlank() },
                releasePageUrl = manifest.releasePageUrl.takeIf { it.isNotBlank() }
            )
        }
    }

    suspend fun downloadFile(
        fileUrl: String,
        destination: File,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            destination.parentFile?.mkdirs()
            val conn = (URL(fileUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "VpnBridge/${AppBuildInfo.VERSION_NAME}")
            }
            val total = conn.contentLengthLong
            var downloaded = 0L
            conn.inputStream.use { input ->
                destination.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0L) {
                            onProgress(((downloaded * 100L) / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
            onProgress(100)
            destination
        }
    }
}
