package com.nexora.vpn

import org.json.JSONArray
import org.json.JSONObject

/** Собирает полный конфиг sing-box (TUN + выбранный сервер). */
object ConfigBuilder {

    fun build(proxy: JSONObject): String {
        val root = JSONObject()

        root.put("log", JSONObject().put("level", "warn").put("timestamp", true))

        root.put(
            "dns",
            JSONObject()
                .put(
                    "servers",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("tag", "dns-remote")
                                .put("address", "https://1.1.1.1/dns-query")
                                .put("detour", "proxy")
                        )
                        .put(
                            JSONObject()
                                .put("tag", "dns-direct")
                                .put("address", "local")
                        )
                )
                .put(
                    "rules",
                    JSONArray().put(
                        JSONObject().put("outbound", "any").put("server", "dns-direct")
                    )
                )
                .put("final", "dns-remote")
                .put("strategy", "prefer_ipv4")
        )

        root.put(
            "inbounds",
            JSONArray().put(
                JSONObject()
                    .put("type", "tun")
                    .put("tag", "tun-in")
                    .put("address", JSONArray(listOf("172.19.0.1/30", "fdfe:dcba:9876::1/126")))
                    .put("mtu", 9000)
                    .put("auto_route", true)
                    .put("strict_route", true)
                    .put("stack", "mixed")
                    .put("sniff", true)
            )
        )

        root.put(
            "outbounds",
            JSONArray()
                .put(proxy)
                .put(JSONObject().put("type", "direct").put("tag", "direct"))
                .put(JSONObject().put("type", "dns").put("tag", "dns-out"))
        )

        root.put(
            "route",
            JSONObject()
                .put("auto_detect_interface", true)
                .put(
                    "rules",
                    JSONArray()
                        .put(JSONObject().put("protocol", "dns").put("outbound", "dns-out"))
                        .put(JSONObject().put("ip_is_private", true).put("outbound", "direct"))
                )
                .put("final", "proxy")
        )

        return root.toString()
    }
}
