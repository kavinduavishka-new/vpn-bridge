package com.vpnbridge.shared.v2ray

import com.vpnbridge.shared.model.BridgeConfig
import com.vpnbridge.shared.model.V2RayProfile
import com.vpnbridge.shared.model.V2RayProtocol
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Generates an Xray-core compatible JSON configuration that both:
 * 1) Connects outbound through the selected V2Ray profile, and
 * 2) Exposes SOCKS5 and HTTP inbounds for the local device & hotspot clients.
 */
object XrayConfigBuilder {

    private val prettyJson = Json { prettyPrint = true }

    fun buildJson(
        profile: V2RayProfile,
        config: BridgeConfig,
        exposeToLan: Boolean = true
    ): String {
        val listenAddr = if (exposeToLan) config.bindAddress else "127.0.0.1"

        val root = buildJsonObject {
            putJsonObject("log") {
                put("loglevel", "warning")
            }

            putJsonObject("stats") {}

            putJsonObject("policy") {
                putJsonObject("system") {
                    put("statsInboundUplink", true)
                    put("statsInboundDownlink", true)
                    put("statsOutboundUplink", true)
                    put("statsOutboundDownlink", true)
                }
            }

            putJsonObject("dns") {
                putJsonArray("servers") {
                    add(config.dnsServer)
                    add("8.8.8.8")
                }
            }

            putJsonArray("inbounds") {
                addJsonObject {
                    put("tag", "socks-in")
                    put("port", config.socksPort)
                    put("listen", listenAddr)
                    put("protocol", "socks")
                    putJsonObject("settings") {
                        put("auth", "noauth")
                        put("udp", true)
                        put("ip", if (exposeToLan) "0.0.0.0" else "127.0.0.1")
                    }
                    putJsonObject("sniffing") {
                        put("enabled", true)
                        putJsonArray("destOverride") {
                            add("http")
                            add("tls")
                            add("quic")
                        }
                    }
                }

                addJsonObject {
                    put("tag", "http-in")
                    put("port", config.httpPort)
                    put("listen", listenAddr)
                    put("protocol", "http")
                    putJsonObject("settings") {
                        put("allowTransparent", false)
                    }
                }
            }

            putJsonArray("outbounds") {
                add(buildProxyOutbound(profile))
                addJsonObject {
                    put("tag", "direct")
                    put("protocol", "freedom")
                    putJsonObject("settings") {}
                }
                addJsonObject {
                    put("tag", "block")
                    put("protocol", "blackhole")
                    putJsonObject("settings") {}
                }
            }

            putJsonObject("routing") {
                put("domainStrategy", "IPIfNonMatch")
                putJsonArray("rules") {
                    if (config.bypassLan) {
                        addJsonObject {
                            put("type", "field")
                            putJsonArray("ip") {
                                add("10.0.0.0/8")
                                add("172.16.0.0/12")
                                add("192.168.0.0/16")
                                add("127.0.0.0/8")
                            }
                            put("outboundTag", "direct")
                        }
                    }
                    addJsonObject {
                        put("type", "field")
                        put("network", "tcp,udp")
                        put("outboundTag", "proxy")
                    }
                }
            }
        }

        return prettyJson.encodeToString(JsonObject.serializer(), root)
    }

    private fun buildProxyOutbound(profile: V2RayProfile): JsonObject = buildJsonObject {
        put("tag", "proxy")
        when (profile.protocol) {
            V2RayProtocol.VLESS -> {
                put("protocol", "vless")
                putJsonObject("settings") {
                    putJsonArray("vnext") {
                        addJsonObject {
                            put("address", profile.address)
                            put("port", profile.port)
                            putJsonArray("users") {
                                addJsonObject {
                                    put("id", profile.secret)
                                    put("encryption", profile.method.ifBlank { "none" })
                                    if (profile.flow.isNotBlank()) {
                                        put("flow", profile.flow)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            V2RayProtocol.VMESS -> {
                put("protocol", "vmess")
                putJsonObject("settings") {
                    putJsonArray("vnext") {
                        addJsonObject {
                            put("address", profile.address)
                            put("port", profile.port)
                            putJsonArray("users") {
                                addJsonObject {
                                    put("id", profile.secret)
                                    put("security", profile.method.ifBlank { "auto" })
                                    put("alterId", 0)
                                }
                            }
                        }
                    }
                }
            }

            V2RayProtocol.TROJAN -> {
                put("protocol", "trojan")
                putJsonObject("settings") {
                    putJsonArray("servers") {
                        addJsonObject {
                            put("address", profile.address)
                            put("port", profile.port)
                            put("password", profile.secret)
                        }
                    }
                }
            }

            V2RayProtocol.SHADOWSOCKS -> {
                put("protocol", "shadowsocks")
                putJsonObject("settings") {
                    putJsonArray("servers") {
                        addJsonObject {
                            put("address", profile.address)
                            put("port", profile.port)
                            put("method", profile.method.ifBlank { "aes-256-gcm" })
                            put("password", profile.secret)
                        }
                    }
                }
            }
        }

        putJsonObject("streamSettings") {
            put("network", profile.network.ifBlank { "tcp" })
            put("security", profile.security.ifBlank { "none" })

            if (profile.security.equals("tls", ignoreCase = true)) {
                putJsonObject("tlsSettings") {
                    if (profile.sni.isNotBlank()) put("serverName", profile.sni)
                    put("fingerprint", profile.fingerprint.ifBlank { "chrome" })
                }
            } else if (profile.security.equals("reality", ignoreCase = true)) {
                putJsonObject("realitySettings") {
                    if (profile.sni.isNotBlank()) put("serverName", profile.sni)
                    put("fingerprint", profile.fingerprint.ifBlank { "chrome" })
                    put("publicKey", profile.publicKey)
                    if (profile.shortId.isNotBlank()) put("shortId", profile.shortId)
                }
            }

            if (profile.network.equals("ws", ignoreCase = true)) {
                putJsonObject("wsSettings") {
                    put("path", profile.path.ifBlank { "/" })
                    if (profile.hostHeader.isNotBlank()) {
                        putJsonObject("headers") {
                            put("Host", profile.hostHeader)
                        }
                    }
                }
            }
        }
    }
}
