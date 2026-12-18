package com.vpnbridge.shared.proxy

import com.vpnbridge.shared.stats.TrafficTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * Lightweight, pure-Kotlin SOCKS5 + HTTP/HTTPS CONNECT + PAC Auto-Config server.
 *
 * When running on an Android phone while a third-party VPN is active, outbound
 * [Socket] connections opened by this server automatically route through the active
 * VPN tunnel (`tun0`), allowing hotspot-connected devices (PCs/phones) to share the VPN
 * without root access.
 */
class LocalProxyBridge(
    private val tracker: TrafficTracker,
    private val bindAddress: String = "0.0.0.0",
    private val socksPort: Int = 10808,
    private val httpPort: Int = 10809,
    private val pacPort: Int = 10810,
    private val upstreamSocksHost: String? = null,
    private val upstreamSocksPort: Int? = null,
    private val pacAdvertisedIp: String = "192.168.43.1",
    private val onLog: (level: String, message: String) -> Unit = { _, _ -> }
) {
    private var scope: CoroutineScope? = null
    private var socksServer: ServerSocket? = null
    private var httpServer: ServerSocket? = null
    private var pacServer: ServerSocket? = null
    private val jobs = mutableListOf<Job>()

    @Volatile
    var isRunning: Boolean = false
        private set

    fun start() {
        if (isRunning) return
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope
        isRunning = true

        try {
            val bindAddr = InetAddress.getByName(bindAddress)

            socksServer = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(bindAddr, socksPort), 128)
            }.also { ss ->
                jobs += newScope.launch {
                    onLog("INFO", "SOCKS5 bridge listening on $bindAddress:$socksPort")
                    acceptLoop(ss) { client -> handleSocks5(client, newScope) }
                }
            }

            httpServer = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(bindAddr, httpPort), 128)
            }.also { ss ->
                jobs += newScope.launch {
                    onLog("INFO", "HTTP/HTTPS proxy listening on $bindAddress:$httpPort")
                    acceptLoop(ss) { client -> handleHttpProxy(client, newScope) }
                }
            }

            pacServer = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(bindAddr, pacPort), 32)
            }.also { ss ->
                jobs += newScope.launch {
                    onLog("INFO", "PAC auto-config server listening on $bindAddress:$pacPort")
                    acceptLoop(ss) { client -> handlePacRequest(client) }
                }
            }
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    fun stop() {
        isRunning = false
        runCatching { socksServer?.close() }
        runCatching { httpServer?.close() }
        runCatching { pacServer?.close() }
        socksServer = null
        httpServer = null
        pacServer = null
        jobs.forEach { it.cancel() }
        jobs.clear()
        scope?.cancel()
        scope = null
        onLog("INFO", "Local proxy bridge stopped.")
    }

    private fun CoroutineScope.acceptLoop(
        serverSocket: ServerSocket,
        handler: (Socket) -> Unit
    ) {
        while (isActive && !serverSocket.isClosed) {
            try {
                val client = serverSocket.accept()
                client.tcpNoDelay = true
                launch { handler(client) }
            } catch (_: Exception) {
                if (serverSocket.isClosed) break
            }
        }
    }

    private fun handleSocks5(client: Socket, parentScope: CoroutineScope) {
        val clientIp = client.inetAddress.hostAddress ?: "unknown"
        val now = System.currentTimeMillis()
        tracker.onClientOpened(clientIp, now)
        var remote: Socket? = null
        try {
            client.soTimeout = 30_000
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())

            val ver = input.read()
            val nMethods = input.read()
            if (ver != 0x05 || nMethods <= 0) return
            val methods = ByteArray(nMethods)
            if (!readFully(input, methods)) return

            // Respond with NO AUTHENTICATION REQUIRED (0x00)
            output.write(byteArrayOf(0x05, 0x00))
            output.flush()

            // Request: VER | CMD | RSV | ATYP | DST.ADDR | DST.PORT
            val reqVer = input.read()
            val cmd = input.read()
            input.read() // RSV
            val atyp = input.read()
            if (reqVer != 0x05 || cmd != 0x01) {
                output.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                output.flush()
                return
            }

            val targetHost = when (atyp) {
                0x01 -> {
                    val ipBytes = ByteArray(4)
                    if (!readFully(input, ipBytes)) return
                    InetAddress.getByAddress(ipBytes).hostAddress ?: return
                }
                0x03 -> {
                    val len = input.read()
                    if (len <= 0) return
                    val domainBytes = ByteArray(len)
                    if (!readFully(input, domainBytes)) return
                    String(domainBytes, StandardCharsets.UTF_8)
                }
                0x04 -> {
                    val ipBytes = ByteArray(16)
                    if (!readFully(input, ipBytes)) return
                    InetAddress.getByAddress(ipBytes).hostAddress ?: return
                }
                else -> return
            }

            val portBytes = ByteArray(2)
            if (!readFully(input, portBytes)) return
            val targetPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)

            remote = openTargetSocket(targetHost, targetPort)
            remote.tcpNoDelay = true
            client.soTimeout = 0

            output.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            output.flush()

            relayBidirectional(client, remote, input, output, clientIp, parentScope)
        } catch (e: Exception) {
            onLog("WARN", "SOCKS5 $clientIp error: ${e.message}")
        } finally {
            runCatching { remote?.close() }
            runCatching { client.close() }
            tracker.onClientClosed(clientIp, System.currentTimeMillis())
        }
    }

    private fun handleHttpProxy(client: Socket, parentScope: CoroutineScope) {
        val clientIp = client.inetAddress.hostAddress ?: "unknown"
        tracker.onClientOpened(clientIp, System.currentTimeMillis())
        var remote: Socket? = null
        try {
            client.soTimeout = 30_000
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())

            val headerBlock = readHttpHeaderBlock(input) ?: return
            val lines = headerBlock.split("\r\n").filter { it.isNotEmpty() }
            if (lines.isEmpty()) return

            val requestLine = lines.first().split(" ")
            if (requestLine.size < 3) return
            val method = requestLine[0].uppercase()
            val target = requestLine[1]
            val version = requestLine[2]

            if (method == "CONNECT") {
                val (host, port) = parseHostPort(target, 443)
                remote = openTargetSocket(host, port)
                remote.tcpNoDelay = true
                client.soTimeout = 0

                val ok = "$version 200 Connection Established\r\nProxy-Agent: VpnBridge/1.0\r\n\r\n"
                output.write(ok.toByteArray(StandardCharsets.ISO_8859_1))
                output.flush()

                relayBidirectional(client, remote, input, output, clientIp, parentScope)
            } else {
                // Plain HTTP proxy request (e.g. GET http://example.com/path HTTP/1.1)
                val withoutScheme = target.removePrefix("http://")
                val slashIdx = withoutScheme.indexOf('/')
                val authority = if (slashIdx >= 0) withoutScheme.substring(0, slashIdx) else withoutScheme
                val path = if (slashIdx >= 0) withoutScheme.substring(slashIdx) else "/"
                val hostHeader = lines.drop(1)
                    .firstOrNull { it.startsWith("Host:", ignoreCase = true) }
                    ?.substringAfter(":")?.trim()
                val effectiveAuthority = authority.ifBlank { hostHeader.orEmpty() }
                if (effectiveAuthority.isBlank()) return

                val (host, port) = parseHostPort(effectiveAuthority, 80)
                remote = openTargetSocket(host, port)
                remote.tcpNoDelay = true
                client.soTimeout = 0

                val rebuiltHeaders = buildString {
                    append("$method $path $version\r\n")
                    for (line in lines.drop(1)) {
                        if (!line.startsWith("Proxy-Connection:", ignoreCase = true)) {
                            append(line).append("\r\n")
                        }
                    }
                    append("Connection: close\r\n\r\n")
                }.toByteArray(StandardCharsets.ISO_8859_1)

                val remoteOut = remote.getOutputStream()
                remoteOut.write(rebuiltHeaders)
                remoteOut.flush()
                tracker.recordUpload(rebuiltHeaders.size.toLong(), clientIp, System.currentTimeMillis())

                relayBidirectional(client, remote, input, output, clientIp, parentScope)
            }
        } catch (e: Exception) {
            onLog("WARN", "HTTP proxy $clientIp error: ${e.message}")
        } finally {
            runCatching { remote?.close() }
            runCatching { client.close() }
            tracker.onClientClosed(clientIp, System.currentTimeMillis())
        }
    }

    private fun handlePacRequest(client: Socket) {
        try {
            client.soTimeout = 5_000
            val input = BufferedInputStream(client.getInputStream())
            readHttpHeaderBlock(input)
            val pacBody = """
                function FindProxyForURL(url, host) {
                    if (isPlainHostName(host) ||
                        shExpMatch(host, "*.local") ||
                        isInNet(dnsResolve(host), "10.0.0.0", "255.0.0.0") ||
                        isInNet(dnsResolve(host), "172.16.0.0", "255.240.0.0") ||
                        isInNet(dnsResolve(host), "192.168.0.0", "255.255.0.0") ||
                        isInNet(dnsResolve(host), "127.0.0.0", "255.0.0.0")) {
                        return "DIRECT";
                    }
                    return "PROXY $pacAdvertisedIp:$httpPort; SOCKS5 $pacAdvertisedIp:$socksPort; DIRECT";
                }
            """.trimIndent()
            val bodyBytes = pacBody.toByteArray(StandardCharsets.UTF_8)
            val headers = (
                "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: application/x-ns-proxy-autoconfig\r\n" +
                    "Content-Length: ${bodyBytes.size}\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(StandardCharsets.ISO_8859_1)

            val out = client.getOutputStream()
            out.write(headers)
            out.write(bodyBytes)
            out.flush()
        } catch (_: Exception) {
        } finally {
            runCatching { client.close() }
        }
    }

    private fun openTargetSocket(host: String, port: Int): Socket {
        if (!upstreamSocksHost.isNullOrBlank() && upstreamSocksPort != null) {
            return openViaUpstreamSocks5(upstreamSocksHost, upstreamSocksPort, host, port)
        }
        return Socket().apply {
            connect(InetSocketAddress(host, port), 15_000)
        }
    }

    private fun openViaUpstreamSocks5(
        proxyHost: String,
        proxyPort: Int,
        targetHost: String,
        targetPort: Int
    ): Socket {
        val s = Socket()
        s.connect(InetSocketAddress(proxyHost, proxyPort), 15_000)
        val input = s.getInputStream()
        val output = s.getOutputStream()

        output.write(byteArrayOf(0x05, 0x01, 0x00))
        output.flush()
        val authResp = ByteArray(2)
        if (!readFully(input, authResp) || authResp[1].toInt() != 0x00) {
            s.close()
            error("Upstream SOCKS5 auth rejected")
        }

        val hostBytes = targetHost.toByteArray(StandardCharsets.UTF_8)
        val req = ByteArray(4 + 1 + hostBytes.size + 2)
        req[0] = 0x05
        req[1] = 0x01
        req[2] = 0x00
        req[3] = 0x03
        req[4] = hostBytes.size.toByte()
        hostBytes.copyInto(req, destinationOffset = 5)
        req[5 + hostBytes.size] = ((targetPort ushr 8) and 0xFF).toByte()
        req[6 + hostBytes.size] = (targetPort and 0xFF).toByte()

        output.write(req)
        output.flush()

        val respHead = ByteArray(4)
        if (!readFully(input, respHead) || respHead[1].toInt() != 0x00) {
            s.close()
            error("Upstream SOCKS5 connect failed (code=${respHead[1].toInt()})")
        }
        when (respHead[3].toInt()) {
            0x01 -> readFully(input, ByteArray(4 + 2))
            0x03 -> {
                val len = input.read()
                if (len > 0) readFully(input, ByteArray(len + 2))
            }
            0x04 -> readFully(input, ByteArray(16 + 2))
        }
        return s
    }

    private fun relayBidirectional(
        client: Socket,
        remote: Socket,
        clientIn: InputStream,
        clientOut: OutputStream,
        clientIp: String,
        parentScope: CoroutineScope
    ) {
        val remoteIn = remote.getInputStream()
        val remoteOut = remote.getOutputStream()

        val uploadJob = parentScope.launch(Dispatchers.IO) {
            val buf = ByteArray(16 * 1024)
            try {
                while (true) {
                    val read = clientIn.read(buf)
                    if (read <= 0) break
                    remoteOut.write(buf, 0, read)
                    remoteOut.flush()
                    tracker.recordUpload(read.toLong(), clientIp, System.currentTimeMillis())
                }
            } catch (_: Exception) {
            } finally {
                runCatching { remote.shutdownOutput() }
            }
        }

        val buf = ByteArray(16 * 1024)
        try {
            while (true) {
                val read = remoteIn.read(buf)
                if (read <= 0) break
                clientOut.write(buf, 0, read)
                clientOut.flush()
                tracker.recordDownload(read.toLong(), clientIp, System.currentTimeMillis())
            }
        } catch (_: Exception) {
        } finally {
            runCatching { client.shutdownOutput() }
        }

        uploadJob.cancel()
    }

    private fun readHttpHeaderBlock(input: InputStream): String? {
        val buffer = ByteArrayOutputStream()
        var matched = 0
        while (buffer.size() < 32 * 1024) {
            val b = input.read()
            if (b == -1) return null
            buffer.write(b)
            matched = when {
                (matched == 0 || matched == 2) && b == '\r'.code -> matched + 1
                matched == 1 && b == '\n'.code -> 2
                matched == 3 && b == '\n'.code -> 4
                b == '\r'.code -> 1
                else -> 0
            }
            if (matched == 4) break
        }
        return buffer.toString(StandardCharsets.ISO_8859_1.name())
    }

    private fun readFully(input: InputStream, target: ByteArray): Boolean {
        var offset = 0
        while (offset < target.size) {
            val n = input.read(target, offset, target.size - offset)
            if (n < 0) return false
            offset += n
        }
        return true
    }

    private fun parseHostPort(authority: String, defaultPort: Int): Pair<String, Int> {
        val trimmed = authority.trim()
        if (trimmed.startsWith('[')) {
            val end = trimmed.indexOf(']')
            if (end > 0) {
                val host = trimmed.substring(1, end)
                val rest = trimmed.substring(end + 1)
                val port = if (rest.startsWith(':')) rest.drop(1).toIntOrNull() ?: defaultPort else defaultPort
                return host to port
            }
        }
        val idx = trimmed.lastIndexOf(':')
        return if (idx > 0) {
            trimmed.substring(0, idx) to (trimmed.substring(idx + 1).toIntOrNull() ?: defaultPort)
        } else {
            trimmed to defaultPort
        }
    }
}
