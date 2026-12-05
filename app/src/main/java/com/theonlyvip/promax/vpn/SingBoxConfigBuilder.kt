package com.theonlyvip.promax.vpn

import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

object SingBoxConfigBuilder {

    fun buildConfigFromUri(rawUri: String): String {
        val uriStr = rawUri.trim()
        val outbound = when {
            uriStr.startsWith("vless://", ignoreCase = true) -> parseVless(uriStr)
            uriStr.startsWith("vmess://", ignoreCase = true) -> parseVmess(uriStr)
            uriStr.startsWith("trojan://", ignoreCase = true) -> parseTrojan(uriStr)
            uriStr.startsWith("ss://", ignoreCase = true) -> parseShadowsocks(uriStr)
            uriStr.startsWith("hysteria2://", ignoreCase = true) ||
            uriStr.startsWith("hy2://", ignoreCase = true) -> parseHysteria2(uriStr)
            else -> throw IllegalArgumentException("Unsupported URI protocol: ${uriStr.take(15)}")
        }

        val root = JSONObject()

        // Log
        root.put("log", JSONObject().apply {
            put("level", "info")
            put("timestamp", true)
        })

        // DNS
        root.put("dns", JSONObject().apply {
            put("servers", JSONArray().apply {
                put(JSONObject().apply {
                    put("tag", "dns-remote")
                    put("address", "https://1.1.1.1/dns-query")
                    put("detour", "proxy")
                })
                put(JSONObject().apply {
                    put("tag", "dns-direct")
                    put("address", "8.8.8.8")
                    put("detour", "direct")
                })
            })
            put("rules", JSONArray().apply {
                put(JSONObject().apply {
                    put("outbound", "any")
                    put("server", "dns-direct")
                })
            })
        })

        // Inbound TUN
        root.put("inbounds", JSONArray().apply {
            put(JSONObject().apply {
                put("type", "tun")
                put("tag", "tun-in")
                put("inet4_address", "172.19.0.1/30")
                put("mtu", 1400)
                put("auto_route", true)
                put("strict_route", false)
                put("stack", "gvisor")
                put("sniff", true)
            })
        })

        // Outbounds
        root.put("outbounds", JSONArray().apply {
            put(outbound)
            put(JSONObject().apply {
                put("type", "direct")
                put("tag", "direct")
            })
            put(JSONObject().apply {
                put("type", "block")
                put("tag", "block")
            })
            put(JSONObject().apply {
                put("type", "dns")
                put("tag", "dns-out")
            })
        })

        // Route
        root.put("route", JSONObject().apply {
            put("rules", JSONArray().apply {
                put(JSONObject().apply {
                    put("protocol", "dns")
                    put("outbound", "dns-out")
                })
                put(JSONObject().apply {
                    put("ip_is_private", true)
                    put("outbound", "direct")
                })
            })
            put("auto_detect_interface", true)
            put("final", "proxy")
        })

        return root.toString(2)
    }

    private fun parseVless(uriStr: String): JSONObject {
        val uri = Uri.parse(uriStr)
        val uuid = uri.userInfo ?: ""
        val host = uri.host ?: ""
        val port = if (uri.port > 0) uri.port else 443
        val security = uri.getQueryParameter("security") ?: "none"
        val type = uri.getQueryParameter("type") ?: "tcp"
        val sni = uri.getQueryParameter("sni") ?: uri.getQueryParameter("host") ?: host
        val path = uri.getQueryParameter("path") ?: "/"
        val wsHost = uri.getQueryParameter("host") ?: sni
        val flow = uri.getQueryParameter("flow") ?: ""

        return JSONObject().apply {
            put("type", "vless")
            put("tag", "proxy")
            put("server", host)
            put("server_port", port)
            put("uuid", uuid)
            if (flow.isNotBlank()) put("flow", flow)
            if (security == "tls" || security == "reality") {
                put("tls", JSONObject().apply {
                    put("enabled", true)
                    put("server_name", sni)
                    put("insecure", true)
                })
            }
            if (type == "ws") {
                put("transport", JSONObject().apply {
                    put("type", "ws")
                    put("path", path)
                    put("headers", JSONObject().apply {
                        put("Host", wsHost)
                    })
                })
            } else if (type == "grpc") {
                put("transport", JSONObject().apply {
                    put("type", "grpc")
                    put("service_name", uri.getQueryParameter("serviceName") ?: "")
                })
            }
        }
    }

    private fun parseVmess(uriStr: String): JSONObject {
        val raw = uriStr.removePrefix("vmess://").substringBefore("#").trim()
        val decoded = String(Base64.decode(raw, Base64.DEFAULT), Charsets.UTF_8)
        val obj = JSONObject(decoded)

        val host = obj.optString("add")
        val port = obj.optInt("port", 443)
        val uuid = obj.optString("id")
        val alterId = obj.optInt("aid", 0)
        val net = obj.optString("net", "tcp")
        val tls = obj.optString("tls", "")
        val sni = obj.optString("sni").ifBlank { obj.optString("host").ifBlank { host } }
        val path = obj.optString("path", "/")
        val wsHost = obj.optString("host").ifBlank { sni }

        return JSONObject().apply {
            put("type", "vmess")
            put("tag", "proxy")
            put("server", host)
            put("server_port", port)
            put("uuid", uuid)
            put("alter_id", alterId)
            put("security", "auto")
            if (tls.equals("tls", ignoreCase = true)) {
                put("tls", JSONObject().apply {
                    put("enabled", true)
                    put("server_name", sni)
                    put("insecure", true)
                })
            }
            if (net == "ws") {
                put("transport", JSONObject().apply {
                    put("type", "ws")
                    put("path", path)
                    put("headers", JSONObject().apply {
                        put("Host", wsHost)
                    })
                })
            }
        }
    }

    private fun parseTrojan(uriStr: String): JSONObject {
        val uri = Uri.parse(uriStr)
        val password = uri.userInfo ?: ""
        val host = uri.host ?: ""
        val port = if (uri.port > 0) uri.port else 443
        val type = uri.getQueryParameter("type") ?: "tcp"
        val sni = uri.getQueryParameter("sni") ?: uri.getQueryParameter("host") ?: host
        val path = uri.getQueryParameter("path") ?: "/"
        val wsHost = uri.getQueryParameter("host") ?: sni

        return JSONObject().apply {
            put("type", "trojan")
            put("tag", "proxy")
            put("server", host)
            put("server_port", port)
            put("password", password)
            put("tls", JSONObject().apply {
                put("enabled", true)
                put("server_name", sni)
                put("insecure", true)
            })
            if (type == "ws") {
                put("transport", JSONObject().apply {
                    put("type", "ws")
                    put("path", path)
                    put("headers", JSONObject().apply {
                        put("Host", wsHost)
                    })
                })
            }
        }
    }

    private fun parseShadowsocks(uriStr: String): JSONObject {
        val withoutScheme = uriStr.removePrefix("ss://").substringBefore("#")
        val atIdx = withoutScheme.lastIndexOf('@')
        val userPart = withoutScheme.substring(0, atIdx)
        val hostPort = withoutScheme.substring(atIdx + 1).substringBefore("?")

        val decodedUser = if (userPart.contains(":")) {
            userPart
        } else {
            String(Base64.decode(userPart, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)
        }
        val method = decodedUser.substringBefore(":")
        val password = decodedUser.substringAfter(":")
        val host = hostPort.substringBefore(":")
        val port = hostPort.substringAfter(":").toIntOrNull() ?: 8388

        return JSONObject().apply {
            put("type", "shadowsocks")
            put("tag", "proxy")
            put("server", host)
            put("server_port", port)
            put("method", method)
            put("password", password)
        }
    }

    private fun parseHysteria2(uriStr: String): JSONObject {
        val normalized = uriStr.replaceFirst("hy2://", "hysteria2://", ignoreCase = true)
        val uri = Uri.parse(normalized)
        val password = uri.userInfo ?: ""
        val host = uri.host ?: ""
        val port = if (uri.port > 0) uri.port else 443
        val sni = uri.getQueryParameter("sni") ?: host

        return JSONObject().apply {
            put("type", "hysteria2")
            put("tag", "proxy")
            put("server", host)
            put("server_port", port)
            put("password", password)
            put("tls", JSONObject().apply {
                put("enabled", true)
                put("server_name", sni)
                put("insecure", true)
            })
        }
    }
}
