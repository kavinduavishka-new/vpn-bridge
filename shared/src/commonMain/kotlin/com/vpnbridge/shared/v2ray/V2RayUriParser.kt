package com.vpnbridge.shared.v2ray

import com.vpnbridge.shared.model.V2RayProfile
import com.vpnbridge.shared.model.V2RayProtocol
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Parses standard V2Ray / Xray share URIs (`vless://`, `vmess://`, `trojan://`, `ss://`)
 * into a unified [V2RayProfile].
 */
object V2RayUriParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(rawInput: String): Result<V2RayProfile> = runCatching {
        val uri = rawInput.trim()
        when {
            uri.startsWith("vless://", ignoreCase = true) -> parseVless(uri)
            uri.startsWith("vmess://", ignoreCase = true) -> parseVmess(uri)
            uri.startsWith("trojan://", ignoreCase = true) -> parseTrojan(uri)
            uri.startsWith("ss://", ignoreCase = true) -> parseShadowsocks(uri)
            else -> error("Unsupported URI scheme. Use vless://, vmess://, trojan://, or ss://")
        }
    }

    private fun parseVless(uri: String): V2RayProfile {
        val bodyAndFragment = uri.removePrefix("vless://").removePrefix("VLESS://")
        val (mainPart, fragment) = splitOnce(bodyAndFragment, '#')
        val (authorityAndSecret, queryPart) = splitOnce(mainPart, '?')
        val (secret, hostPortRaw) = splitOnce(authorityAndSecret, '@')
        val hostPort = hostPortRaw?.takeIf { it.isNotBlank() } ?: error("Invalid VLESS authority")
        require(secret.isNotBlank()) { "Invalid VLESS authority" }

        val (host, port) = parseHostPort(hostPort, 443)
        val params = parseQueryParams(queryPart)
        val remark = fragment?.let(::urlDecode)?.takeIf { it.isNotBlank() } ?: "$host:$port"

        return V2RayProfile(
            id = generateId(uri),
            name = remark,
            protocol = V2RayProtocol.VLESS,
            address = host,
            port = port,
            secret = urlDecode(secret),
            method = params["encryption"] ?: "none",
            network = params["type"] ?: "tcp",
            security = params["security"] ?: "none",
            sni = params["sni"] ?: params["peer"] ?: "",
            publicKey = params["pbk"] ?: "",
            shortId = params["sid"] ?: "",
            flow = params["flow"] ?: "",
            path = params["path"]?.let(::urlDecode) ?: "/",
            hostHeader = params["host"]?.let(::urlDecode) ?: "",
            fingerprint = params["fp"] ?: "chrome",
            rawUri = uri
        )
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun parseVmess(uri: String): V2RayProfile {
        val encoded = uri.substringAfter("://").trim()
        val decodedJson = decodeBase64Flexible(encoded)
        val obj = json.parseToJsonElement(decodedJson) as? JsonObject
            ?: error("Invalid VMess JSON payload")

        fun str(key: String): String = obj[key]?.jsonPrimitive?.contentOrNull.orEmpty()
        val port = obj["port"]?.jsonPrimitive?.intOrNull
            ?: str("port").toIntOrNull()
            ?: error("Missing VMess port")
        val address = str("add")
        val id = str("id")
        require(address.isNotBlank() && id.isNotBlank()) { "Invalid VMess host or UUID" }

        val name = str("ps").ifBlank { "$address:$port" }
        val tls = str("tls").ifBlank { "none" }

        return V2RayProfile(
            id = generateId(uri),
            name = name,
            protocol = V2RayProtocol.VMESS,
            address = address,
            port = port,
            secret = id,
            method = str("scy").ifBlank { "auto" },
            network = str("net").ifBlank { "tcp" },
            security = if (tls.equals("tls", ignoreCase = true)) "tls" else "none",
            sni = str("sni").ifBlank { str("host") },
            path = str("path").ifBlank { "/" },
            hostHeader = str("host"),
            fingerprint = str("fp").ifBlank { "chrome" },
            rawUri = uri
        )
    }

    private fun parseTrojan(uri: String): V2RayProfile {
        val bodyAndFragment = uri.substringAfter("://")
        val (mainPart, fragment) = splitOnce(bodyAndFragment, '#')
        val (authorityAndSecret, queryPart) = splitOnce(mainPart, '?')
        val (password, hostPortRaw) = splitOnce(authorityAndSecret, '@')
        val hostPort = hostPortRaw?.takeIf { it.isNotBlank() } ?: error("Invalid Trojan URI")
        require(password.isNotBlank()) { "Invalid Trojan URI" }

        val (host, port) = parseHostPort(hostPort, 443)
        val params = parseQueryParams(queryPart)
        val remark = fragment?.let(::urlDecode)?.takeIf { it.isNotBlank() } ?: "$host:$port"

        return V2RayProfile(
            id = generateId(uri),
            name = remark,
            protocol = V2RayProtocol.TROJAN,
            address = host,
            port = port,
            secret = urlDecode(password),
            network = params["type"] ?: "tcp",
            security = params["security"] ?: "tls",
            sni = params["sni"] ?: params["peer"] ?: host,
            path = params["path"]?.let(::urlDecode) ?: "/",
            hostHeader = params["host"]?.let(::urlDecode) ?: "",
            fingerprint = params["fp"] ?: "chrome",
            rawUri = uri
        )
    }

    private fun parseShadowsocks(uri: String): V2RayProfile {
        val body = uri.substringAfter("://")
        val (mainPart, fragment) = splitOnce(body, '#')
        val (cleanMain, _) = splitOnce(mainPart, '?')

        val userInfo: String
        val hostPort: String
        if ('@' in cleanMain) {
            val (left, right) = splitOnce(cleanMain, '@')
            userInfo = if (':' in left) left else decodeBase64Flexible(left)
            hostPort = right ?: error("Invalid Shadowsocks URI")
        } else {
            val decoded = decodeBase64Flexible(cleanMain)
            val (left, right) = splitOnce(decoded, '@')
            userInfo = left
            hostPort = right ?: error("Invalid Shadowsocks URI")
        }

        val (method, password) = splitOnce(userInfo, ':')
        val (host, port) = parseHostPort(hostPort, 8388)
        require(method.isNotBlank() && password != null && host.isNotBlank()) {
            "Invalid Shadowsocks URI"
        }

        val remark = fragment?.let(::urlDecode)?.takeIf { it.isNotBlank() } ?: "$host:$port"
        return V2RayProfile(
            id = generateId(uri),
            name = remark,
            protocol = V2RayProtocol.SHADOWSOCKS,
            address = host,
            port = port,
            secret = password,
            method = method,
            rawUri = uri
        )
    }

    private fun parseHostPort(raw: String, defaultPort: Int): Pair<String, Int> {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.startsWith('[')) {
            val endBracket = trimmed.indexOf(']')
            require(endBracket > 0) { "Malformed IPv6 host: $raw" }
            val host = trimmed.substring(1, endBracket)
            val rest = trimmed.substring(endBracket + 1)
            val port = if (rest.startsWith(':')) rest.drop(1).toInt() else defaultPort
            return host to port
        }
        val colonIdx = trimmed.lastIndexOf(':')
        return if (colonIdx > 0) {
            val host = trimmed.substring(0, colonIdx)
            val port = trimmed.substring(colonIdx + 1).toIntOrNull() ?: defaultPort
            host to port
        } else {
            trimmed to defaultPort
        }
    }

    private fun parseQueryParams(query: String?): Map<String, String> {
        if (query.isNullOrBlank()) return emptyMap()
        return query.split('&')
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else pair.substring(0, idx) to pair.substring(idx + 1)
            }
            .toMap()
    }

    private fun splitOnce(input: String, delimiter: Char): Pair<String, String?> {
        val idx = input.indexOf(delimiter)
        return if (idx < 0) input to null
        else input.substring(0, idx) to input.substring(idx + 1)
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun decodeBase64Flexible(input: String): String {
        val normalized = input.trim()
            .replace('-', '+')
            .replace('_', '/')
        val padLen = (4 - normalized.length % 4) % 4
        val padded = normalized + "=".repeat(padLen)
        return Base64.decode(padded).decodeToString()
    }

    private fun urlDecode(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            when {
                ch == '+' -> {
                    sb.append(' ')
                    i++
                }
                ch == '%' && i + 2 < value.length -> {
                    val hex = value.substring(i + 1, i + 3).toIntOrNull(16)
                    if (hex != null) {
                        val bytes = mutableListOf(hex.toByte())
                        var j = i + 3
                        while (j + 2 < value.length && value[j] == '%') {
                            val nextHex = value.substring(j + 1, j + 3).toIntOrNull(16) ?: break
                            if (nextHex < 0x80) break
                            bytes.add(nextHex.toByte())
                            j += 3
                        }
                        sb.append(bytes.toByteArray().decodeToString())
                        i = j
                    } else {
                        sb.append(ch)
                        i++
                    }
                }
                else -> {
                    sb.append(ch)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun generateId(seed: String): String {
        return seed.hashCode().toUInt().toString(16)
    }
}
