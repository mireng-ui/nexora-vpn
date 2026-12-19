package com.nexora.vpn

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

/** Разобранная ссылка вида scheme://userinfo@host:port?query#name */
class ParsedLink(
    val scheme: String,
    val userInfo: String,
    val host: String,
    val port: Int,
    val params: Map<String, String>,
    val name: String
) {
    /** Значение параметра (ключи в нижнем регистре) или null, если пусто. */
    fun p(key: String): String? = params[key.lowercase()]?.takeIf { it.isNotBlank() }

    fun flag(vararg keys: String): Boolean = keys.any {
        val v = params[it.lowercase()]
        v == "1" || v.equals("true", ignoreCase = true)
    }
}

/** Превращает ссылки vless:// и hysteria2:// (hy2://, hysteria://) в outbound для sing-box. */
object ProxyParser {

    private val schemes = setOf("vless", "hysteria2", "hy2", "hysteria")

    fun isSupported(line: String): Boolean =
        line.substringBefore("://", "").lowercase() in schemes

    private fun decode(s: String): String = try {
        URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    } catch (e: Exception) {
        s
    }

    fun parseLink(raw: String): ParsedLink {
        val s = raw.trim()
        val scheme = s.substringBefore("://", "").lowercase()
        require(scheme.isNotEmpty()) { "Неверная ссылка" }

        var rest = s.substringAfter("://")
        val name = decode(rest.substringAfter('#', ""))
        rest = rest.substringBefore('#')
        val query = rest.substringAfter('?', "")
        rest = rest.substringBefore('?').trimEnd('/')

        val userInfo = if (rest.contains('@')) decode(rest.substringBeforeLast('@')) else ""
        val hostPort = rest.substringAfterLast('@')

        val host: String
        val portText: String
        if (hostPort.startsWith("[")) {
            val end = hostPort.indexOf(']')
            require(end > 0) { "Неверный адрес сервера" }
            host = hostPort.substring(1, end)
            portText = hostPort.substring(end + 1).removePrefix(":")
        } else {
            host = hostPort.substringBeforeLast(':')
            portText = if (hostPort.contains(':')) hostPort.substringAfterLast(':') else ""
        }

        require(host.isNotBlank()) { "Не указан адрес сервера" }
        // Для hysteria2 порт может быть списком вроде 443,20000-30000 — берём первый.
        val port = portText.takeWhile { it.isDigit() }.toIntOrNull() ?: 443
        require(port in 1..65535) { "Неверный порт" }

        val params = HashMap<String, String>()
        for (part in query.split('&')) {
            if (!part.contains('=')) continue
            params[decode(part.substringBefore('=')).lowercase()] = decode(part.substringAfter('='))
        }
        return ParsedLink(scheme, userInfo, host, port, params, name)
    }

    fun displayName(raw: String): String = try {
        val l = parseLink(raw)
        l.name.ifBlank { "${l.host}:${l.port}" }
    } catch (e: Exception) {
        "Сервер"
    }

    fun toOutbound(raw: String): JSONObject {
        val l = parseLink(raw)
        return when (l.scheme) {
            "vless" -> vless(l)
            "hysteria2", "hy2" -> hysteria2(l)
            "hysteria" -> hysteria1(l)
            else -> throw IllegalArgumentException("Протокол ${l.scheme} не поддерживается")
        }
    }

    // ---------- VLESS ----------

    private fun vless(l: ParsedLink): JSONObject {
        require(l.userInfo.isNotBlank()) { "В ссылке нет UUID" }

        val o = JSONObject()
            .put("type", "vless")
            .put("tag", "proxy")
            .put("server", l.host)
            .put("server_port", l.port)
            .put("uuid", l.userInfo)

        val flow = l.p("flow")
        if (flow != null) {
            o.put("flow", if (flow.startsWith("xtls-rprx-vision")) "xtls-rprx-vision" else flow)
        }

        val packetEncoding = l.p("packetencoding") ?: "xudp"
        if (packetEncoding != "none") o.put("packet_encoding", packetEncoding)

        val security = l.p("security") ?: "none"
        if (security == "tls" || security == "reality") {
            val tls = JSONObject()
                .put("enabled", true)
                .put("server_name", l.p("sni") ?: l.p("peer") ?: l.p("host") ?: l.host)
            if (l.flag("allowinsecure", "insecure")) tls.put("insecure", true)
            l.p("alpn")?.let { tls.put("alpn", JSONArray(it.split(',').map { a -> a.trim() })) }

            val fp = l.p("fp") ?: "chrome"
            if (security == "reality") {
                val pbk = l.p("pbk") ?: throw IllegalArgumentException("В ссылке Reality нет publicKey (pbk)")
                tls.put("utls", utls(if (fp == "none") "chrome" else fp))
                tls.put(
                    "reality",
                    JSONObject()
                        .put("enabled", true)
                        .put("public_key", pbk)
                        .put("short_id", l.p("sid") ?: "")
                )
            } else if (fp != "none") {
                tls.put("utls", utls(fp))
            }
            o.put("tls", tls)
        } else if (security != "none") {
            throw IllegalArgumentException("Безопасность $security не поддерживается")
        }

        val type = l.p("type") ?: "tcp"
        val hostHeader = l.p("host")
        var path = l.p("path") ?: "/"

        when (type) {
            "tcp", "raw" -> Unit

            "ws" -> {
                val ws = JSONObject().put("type", "ws")
                val early = Regex("\\?ed=(\\d+)$").find(path)
                if (early != null) {
                    path = path.removeSuffix(early.value)
                    ws.put("max_early_data", early.groupValues[1].toInt())
                    ws.put("early_data_header_name", "Sec-WebSocket-Protocol")
                }
                ws.put("path", path)
                if (hostHeader != null) ws.put("headers", JSONObject().put("Host", hostHeader))
                o.put("transport", ws)
            }

            "grpc" -> o.put(
                "transport",
                JSONObject().put("type", "grpc").put("service_name", l.p("servicename") ?: "")
            )

            "http", "h2" -> {
                val t = JSONObject().put("type", "http").put("path", path)
                if (hostHeader != null) t.put("host", JSONArray(hostHeader.split(',').map { it.trim() }))
                o.put("transport", t)
            }

            "httpupgrade" -> {
                val t = JSONObject().put("type", "httpupgrade").put("path", path)
                if (hostHeader != null) t.put("host", hostHeader)
                o.put("transport", t)
            }

            else -> throw IllegalArgumentException("Транспорт $type пока не поддерживается")
        }
        return o
    }

    private fun utls(fingerprint: String) =
        JSONObject().put("enabled", true).put("fingerprint", fingerprint)

    // ---------- Hysteria2 ----------

    private fun hysteria2(l: ParsedLink): JSONObject {
        require(l.userInfo.isNotBlank()) { "В ссылке нет пароля" }

        val o = JSONObject()
            .put("type", "hysteria2")
            .put("tag", "proxy")
            .put("server", l.host)
            .put("server_port", l.port)
            .put("password", l.userInfo)

        if (l.p("obfs") == "salamander") {
            o.put(
                "obfs",
                JSONObject()
                    .put("type", "salamander")
                    .put("password", l.p("obfs-password") ?: "")
            )
        }

        l.p("upmbps")?.toIntOrNull()?.let { o.put("up_mbps", it) }
        l.p("downmbps")?.toIntOrNull()?.let { o.put("down_mbps", it) }

        val tls = JSONObject()
            .put("enabled", true)
            .put("server_name", l.p("sni") ?: l.host)
            .put("alpn", JSONArray(listOf("h3")))
        if (l.flag("insecure", "allowinsecure")) tls.put("insecure", true)
        o.put("tls", tls)
        return o
    }

    // ---------- Hysteria (v1) ----------

    private fun hysteria1(l: ParsedLink): JSONObject {
        val auth = l.p("auth") ?: l.userInfo
        require(auth.isNotBlank()) { "В ссылке нет auth" }

        val protocol = l.p("protocol")
        require(protocol == null || protocol == "udp") { "Hysteria v1: поддерживается только протокол udp" }

        val o = JSONObject()
            .put("type", "hysteria")
            .put("tag", "proxy")
            .put("server", l.host)
            .put("server_port", l.port)
            .put("auth_str", auth)
            .put("up_mbps", l.p("upmbps")?.toIntOrNull() ?: 100)
            .put("down_mbps", l.p("downmbps")?.toIntOrNull() ?: 100)

        l.p("obfsparam")?.let { o.put("obfs", it) }

        val tls = JSONObject()
            .put("enabled", true)
            .put("server_name", l.p("peer") ?: l.p("sni") ?: l.host)
            .put("alpn", JSONArray(listOf(l.p("alpn") ?: "h3")))
        if (l.flag("insecure", "allowinsecure")) tls.put("insecure", true)
        o.put("tls", tls)
        return o
    }
}
