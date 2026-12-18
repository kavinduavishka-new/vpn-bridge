package com.vpnbridge.shared.stats

import com.vpnbridge.shared.model.ConnectedClient
import com.vpnbridge.shared.model.TrafficSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * Tracks real-time upload/download throughput, cumulative bytes, connected client sessions,
 * and connection duration across both Android and PC platforms.
 */
class TrafficTracker {

    private val lock = Any()
    private var totalDown: Long = 0L
    private var totalUp: Long = 0L
    private var intervalDown: Long = 0L
    private var intervalUp: Long = 0L
    private var durationSeconds: Long = 0L
    private var isRunning: Boolean = false

    private val downHistory = ArrayDeque<Float>(30).apply { repeat(30) { add(0f) } }
    private val upHistory = ArrayDeque<Float>(30).apply { repeat(30) { add(0f) } }

    private data class MutableClient(
        var bytesDown: Long = 0L,
        var bytesUp: Long = 0L,
        var activeConnections: Int = 0,
        var lastSeenEpochMs: Long = 0L
    )

    private val clients = mutableMapOf<String, MutableClient>()

    private val _snapshot = MutableStateFlow(TrafficSnapshot())
    val snapshot: StateFlow<TrafficSnapshot> = _snapshot.asStateFlow()

    fun startSession() {
        synchronized(lock) {
            totalDown = 0L
            totalUp = 0L
            intervalDown = 0L
            intervalUp = 0L
            durationSeconds = 0L
            isRunning = true
            clients.clear()
            downHistory.clear()
            upHistory.clear()
            repeat(30) {
                downHistory.add(0f)
                upHistory.add(0f)
            }
            _snapshot.value = TrafficSnapshot()
        }
    }

    fun stopSession() {
        synchronized(lock) {
            isRunning = false
            intervalDown = 0L
            intervalUp = 0L
            _snapshot.value = _snapshot.value.copy(
                downloadBytesPerSec = 0L,
                uploadBytesPerSec = 0L
            )
        }
    }

    fun onClientOpened(clientIp: String, nowMs: Long) {
        synchronized(lock) {
            val c = clients.getOrPut(clientIp) { MutableClient() }
            c.activeConnections += 1
            c.lastSeenEpochMs = nowMs
        }
    }

    fun onClientClosed(clientIp: String, nowMs: Long) {
        synchronized(lock) {
            val c = clients[clientIp] ?: return
            c.activeConnections = (c.activeConnections - 1).coerceAtLeast(0)
            c.lastSeenEpochMs = nowMs
        }
    }

    fun recordDownload(bytes: Long, clientIp: String? = null, nowMs: Long = 0L) {
        if (bytes <= 0L) return
        synchronized(lock) {
            totalDown += bytes
            intervalDown += bytes
            if (clientIp != null) {
                val c = clients.getOrPut(clientIp) { MutableClient() }
                c.bytesDown += bytes
                if (nowMs > 0L) c.lastSeenEpochMs = nowMs
            }
        }
    }

    fun recordUpload(bytes: Long, clientIp: String? = null, nowMs: Long = 0L) {
        if (bytes <= 0L) return
        synchronized(lock) {
            totalUp += bytes
            intervalUp += bytes
            if (clientIp != null) {
                val c = clients.getOrPut(clientIp) { MutableClient() }
                c.bytesUp += bytes
                if (nowMs > 0L) c.lastSeenEpochMs = nowMs
            }
        }
    }

    /**
     * Call once per second while connected to compute speeds and emit a fresh [TrafficSnapshot].
     */
    fun tickOneSecond() {
        synchronized(lock) {
            if (!isRunning) return
            durationSeconds += 1
            val downSpeed = intervalDown
            val upSpeed = intervalUp
            intervalDown = 0L
            intervalUp = 0L

            val downMbps = (downSpeed * 8f) / 1_000_000f
            val upMbps = (upSpeed * 8f) / 1_000_000f

            if (downHistory.size >= 30) downHistory.removeFirst()
            if (upHistory.size >= 30) upHistory.removeFirst()
            downHistory.add(downMbps)
            upHistory.add(upMbps)

            val clientList = clients.entries.map { (ip, data) ->
                ConnectedClient(
                    ipAddress = ip,
                    bytesDown = data.bytesDown,
                    bytesUp = data.bytesUp,
                    activeConnections = data.activeConnections,
                    lastSeenEpochMs = data.lastSeenEpochMs
                )
            }.sortedByDescending { it.bytesDown + it.bytesUp }

            _snapshot.value = TrafficSnapshot(
                downloadBytesPerSec = downSpeed,
                uploadBytesPerSec = upSpeed,
                totalDownloadBytes = totalDown,
                totalUploadBytes = totalUp,
                durationSeconds = durationSeconds,
                downloadHistoryMbps = downHistory.toList(),
                uploadHistoryMbps = upHistory.toList(),
                clients = clientList
            )
        }
    }
}

object TrafficFormatter {

    fun formatDuration(totalSeconds: Long): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return "${pad2(h)}:${pad2(m)}:${pad2(s)}"
    }

    fun formatSpeed(bytesPerSec: Long): String {
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return "${round1(kb)} KB"
        val mb = kb / 1024.0
        if (mb < 1024.0) return "${round2(mb)} MB"
        val gb = mb / 1024.0
        return "${round2(gb)} GB"
    }

    private fun pad2(v: Long): String = if (v < 10) "0$v" else "$v"
    private fun round1(v: Double): String = ((v * 10.0).roundToInt() / 10.0).toString()
    private fun round2(v: Double): String {
        val scaled = (v * 100.0).roundToInt()
        val whole = scaled / 100
        val frac = scaled % 100
        val fracStr = if (frac < 10) "0$frac" else "$frac"
        return "$whole.$fracStr"
    }
}
