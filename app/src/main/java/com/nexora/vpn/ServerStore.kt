package com.nexora.vpn

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class Server(val id: String, val name: String, val uri: String) {
    val protocol: String
        get() = when (uri.substringBefore("://").lowercase()) {
            "vless" -> "VLESS"
            "hysteria2", "hy2" -> "Hysteria2"
            "hysteria" -> "Hysteria"
            else -> "?"
        }
}

data class ImportResult(val added: Int, val skipped: Int)

object ServerStore {

    private lateinit var prefs: SharedPreferences

    private val _servers = MutableStateFlow<List<Server>>(emptyList())
    val servers: StateFlow<List<Server>> = _servers.asStateFlow()

    private val _selected = MutableStateFlow<String?>(null)
    val selected: StateFlow<String?> = _selected.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("nexora", Context.MODE_PRIVATE)
        load()
    }

    fun selectedServer(): Server? = _servers.value.firstOrNull { it.id == _selected.value }

    @Synchronized
    fun select(id: String) {
        _selected.value = id
        save()
    }

    @Synchronized
    fun delete(id: String) {
        val list = _servers.value.filterNot { it.id == id }
        _servers.value = list
        if (_selected.value == id) _selected.value = list.firstOrNull()?.id
        save()
    }

    /** Принимает одну ссылку, список ссылок или тело подписки (в том числе base64). */
    @Synchronized
    fun importText(text: String): ImportResult {
        var body = text.trim()
        if (!body.contains("://")) body = decodeBase64(body) ?: body

        val list = _servers.value.toMutableList()
        var added = 0
        var skipped = 0

        for (raw in body.split('\n')) {
            val line = raw.trim()
            if (!line.contains("://")) continue
            if (!ProxyParser.isSupported(line)) {
                skipped++
                continue
            }
            try {
                ProxyParser.toOutbound(line)
            } catch (e: Exception) {
                skipped++
                continue
            }
            if (list.any { it.uri == line }) continue
            list.add(Server(UUID.randomUUID().toString(), ProxyParser.displayName(line), line))
            added++
        }

        _servers.value = list
        if (_selected.value == null || list.none { it.id == _selected.value }) {
            _selected.value = list.firstOrNull()?.id
        }
        save()
        return ImportResult(added, skipped)
    }

    suspend fun fetchSubscription(url: String): String = withContext(Dispatchers.IO) {
        val address = url.trim()
        require(address.startsWith("https://") || address.startsWith("http://")) {
            "Ссылка должна начинаться с https://"
        }
        val conn = URL(address).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("User-Agent", "NEXORA/0.2 (sing-box)")
            check(conn.responseCode in 200..299) { "Сервер ответил: HTTP ${conn.responseCode}" }

            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            conn.inputStream.use { stream ->
                while (true) {
                    val n = stream.read(buffer)
                    if (n == -1) break
                    out.write(buffer, 0, n)
                    check(out.size() <= 4 * 1024 * 1024) { "Подписка слишком большая" }
                }
            }
            out.toString("UTF-8")
        } finally {
            conn.disconnect()
        }
    }

    private fun decodeBase64(s: String): String? = try {
        val clean = s.replace('-', '+').replace('_', '/').filterNot { it.isWhitespace() }
        val text = String(Base64.decode(clean, Base64.DEFAULT), Charsets.UTF_8)
        if (text.contains("://")) text else null
    } catch (e: Exception) {
        null
    }

    private fun load() {
        try {
            val arr = JSONArray(prefs.getString("servers", "[]"))
            val list = ArrayList<Server>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(Server(o.getString("id"), o.getString("name"), o.getString("uri")))
            }
            _servers.value = list
        } catch (e: Exception) {
            _servers.value = emptyList()
        }
        val saved = prefs.getString("selected", null)
        _selected.value = saved?.takeIf { id -> _servers.value.any { it.id == id } }
            ?: _servers.value.firstOrNull()?.id
    }

    private fun save() {
        val arr = JSONArray()
        for (s in _servers.value) {
            arr.put(JSONObject().put("id", s.id).put("name", s.name).put("uri", s.uri))
        }
        prefs.edit()
            .putString("servers", arr.toString())
            .putString("selected", _selected.value)
            .apply()
    }
}
