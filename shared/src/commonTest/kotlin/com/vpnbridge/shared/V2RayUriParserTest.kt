package com.vpnbridge.shared

import com.vpnbridge.shared.model.V2RayProtocol
import com.vpnbridge.shared.v2ray.V2RayUriParser
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class V2RayUriParserTest {

    @Test
    fun parsesVlessRealityUri() {
        val uri = "vless://11111111-2222-3333-4444-555555555555@sg.example.com:443?type=tcp&security=reality&sni=www.cloudflare.com&pbk=ABC123&sid=01ab&flow=xtls-rprx-vision#Singapore%20Fast"
        val profile = V2RayUriParser.parse(uri).getOrThrow()

        assertEquals(V2RayProtocol.VLESS, profile.protocol)
        assertEquals("Singapore Fast", profile.name)
        assertEquals("sg.example.com", profile.address)
        assertEquals(443, profile.port)
        assertEquals("reality", profile.security)
        assertEquals("www.cloudflare.com", profile.sni)
        assertEquals("ABC123", profile.publicKey)
        assertEquals("01ab", profile.shortId)
        assertEquals("xtls-rprx-vision", profile.flow)
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun parsesVmessBase64Uri() {
        val json = """{"v":"2","ps":"Tokyo WS","add":"jp.example.com","port":"8443","id":"aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee","net":"ws","tls":"tls","host":"cdn.example.com","path":"/ws"}"""
        val encoded = Base64.encode(json.encodeToByteArray())
        val profile = V2RayUriParser.parse("vmess://$encoded").getOrThrow()

        assertEquals(V2RayProtocol.VMESS, profile.protocol)
        assertEquals("Tokyo WS", profile.name)
        assertEquals("jp.example.com", profile.address)
        assertEquals(8443, profile.port)
        assertEquals("ws", profile.network)
        assertEquals("tls", profile.security)
        assertEquals("/ws", profile.path)
    }

    @Test
    fun parsesTrojanUri() {
        val profile = V2RayUriParser.parse("trojan://secretpass@de.example.com:443?sni=de.example.com#Frankfurt").getOrThrow()
        assertEquals(V2RayProtocol.TROJAN, profile.protocol)
        assertEquals("secretpass", profile.secret)
        assertEquals("Frankfurt", profile.name)
    }

    @Test
    fun rejectsUnsupportedScheme() {
        val result = V2RayUriParser.parse("http://example.com")
        assertTrue(result.isFailure)
    }
}
