package com.vpnbridge.shared

import com.vpnbridge.shared.proxy.LocalProxyBridge
import com.vpnbridge.shared.stats.TrafficTracker
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalProxyBridgeIntegrationTest {

    @Test
    fun chainedSocksAndHttpBridgeForwardsDataAndTracksSpeeds() {
        val targetPayload = "VPN_BRIDGE_PAYLOAD_" + "X".repeat(4096)

        // 1. Start a local target HTTP server on an ephemeral port
        val targetServer = ServerSocket(0)
        val targetPort = targetServer.localPort
        val serverThread = thread(isDaemon = true) {
            while (!targetServer.isClosed) {
                try {
                    val conn = targetServer.accept()
                    val reader = BufferedReader(InputStreamReader(conn.getInputStream()))
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val body = targetPayload.toByteArray()
                    val resp = ("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray()
                    conn.getOutputStream().write(resp)
                    conn.getOutputStream().write(body)
                    conn.getOutputStream().flush()
                    conn.close()
                } catch (_: Exception) {
                    if (targetServer.isClosed) break
                }
            }
        }

        // 2. Pick free ports for upstream (phone) and downstream (PC) bridges
        val upSocks = findFreePort()
        val upHttp = findFreePort()
        val upPac = findFreePort()
        val downSocks = findFreePort()
        val downHttp = findFreePort()
        val downPac = findFreePort()

        val upstreamTracker = TrafficTracker().apply { startSession() }
        val downstreamTracker = TrafficTracker().apply { startSession() }

        val upstreamBridge = LocalProxyBridge(
            tracker = upstreamTracker,
            bindAddress = "127.0.0.1",
            socksPort = upSocks,
            httpPort = upHttp,
            pacPort = upPac
        )
        val downstreamBridge = LocalProxyBridge(
            tracker = downstreamTracker,
            bindAddress = "127.0.0.1",
            socksPort = downSocks,
            httpPort = downHttp,
            pacPort = downPac,
            upstreamSocksHost = "127.0.0.1",
            upstreamSocksPort = upSocks
        )

        try {
            upstreamBridge.start()
            downstreamBridge.start()

            // Wait briefly for accept loops
            Thread.sleep(150)

            // 3. Make a real HTTP request through downstream HTTP proxy -> upstream SOCKS5 -> target server
            val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", downHttp))
            val conn = URL("http://127.0.0.1:$targetPort/test").openConnection(proxy)
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            val received = conn.getInputStream().bufferedReader().readText()

            assertEquals(targetPayload, received)

            // Also verify SOCKS5 direct connection through downstreamBridge
            Socket().use { s ->
                s.connect(InetSocketAddress("127.0.0.1", downSocks), 3000)
                val out = s.getOutputStream()
                val inp = s.getInputStream()
                out.write(byteArrayOf(0x05, 0x01, 0x00))
                out.flush()
                val auth = ByteArray(2)
                assertEquals(2, inp.read(auth))
                assertEquals(0x00, auth[1].toInt())
            }

            // 4. Tick 1 second and verify both trackers recorded upload & download speeds
            upstreamTracker.tickOneSecond()
            downstreamTracker.tickOneSecond()

            val upSnap = upstreamTracker.snapshot.value
            val downSnap = downstreamTracker.snapshot.value

            assertTrue(upSnap.totalDownloadBytes >= targetPayload.length, "Upstream DL=${upSnap.totalDownloadBytes}")
            assertTrue(upSnap.totalUploadBytes > 0L, "Upstream UL=${upSnap.totalUploadBytes}")
            assertTrue(upSnap.downloadBytesPerSec > 0L, "Upstream DL/s=${upSnap.downloadBytesPerSec}")
            assertTrue(upSnap.uploadBytesPerSec > 0L, "Upstream UL/s=${upSnap.uploadBytesPerSec}")

            assertTrue(downSnap.totalDownloadBytes >= targetPayload.length, "Downstream DL=${downSnap.totalDownloadBytes}")
            assertTrue(downSnap.totalUploadBytes > 0L, "Downstream UL=${downSnap.totalUploadBytes}")
            assertTrue(downSnap.downloadBytesPerSec > 0L, "Downstream DL/s=${downSnap.downloadBytesPerSec}")
            assertTrue(downSnap.uploadBytesPerSec > 0L, "Downstream UL/s=${downSnap.uploadBytesPerSec}")
            assertTrue(downSnap.clients.isNotEmpty())
        } finally {
            downstreamBridge.stop()
            upstreamBridge.stop()
            targetServer.close()
            serverThread.join(500)
        }
    }

    private fun findFreePort(): Int = ServerSocket(0).use { it.localPort }
}
