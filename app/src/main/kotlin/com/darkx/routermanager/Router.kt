package com.darkx.routermanager

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class RouterConfig(
    val host: String = "", val port: Int = 80, val https: Boolean = false,
    val username: String = "", val password: String = "", val wifiIface: String = "wlan0"
)
enum class Status { ONLINE, OFFLINE, BLOCKED }
enum class Cap { LIST, DISCONNECT, BLOCK, UNBLOCK, REMOVE_USER, USER_PASSWORD, WIFI_PASSWORD }
data class WifiClient(val mac: String, val name: String, val ip: String?, val signal: Int?, val packets: Long?, val status: Status)
data class SysInfo(val model: String, val uptimeSec: Long, val memFreePct: Int, val load: Double)

/** Router abstraction. Add a new vendor by implementing this interface. */
interface RouterApi {
    val isDemo: Boolean
    val name: String
    val caps: Set<Cap>
    suspend fun login()
    suspend fun clients(): List<WifiClient>
    suspend fun systemInfo(): SysInfo
    suspend fun disconnect(mac: String)
    suspend fun block(mac: String)
    suspend fun unblock(mac: String)
    suspend fun setWifiPassword(pw: String)
}

private fun unsupported(what: String): Nothing = throw UnsupportedOperationException("$what is not supported by this connection")

/** Static sample data. Never performs router operations. */
class DemoRouterApi : RouterApi {
    override val isDemo = true
    override val name = "Demo (simulated)"
    override val caps = emptySet<Cap>()
    override suspend fun login() {}
    override suspend fun clients() = listOf(
        WifiClient("aa:bb:cc:00:00:01", "Living-room TV", "192.168.1.21", -48, 120345, Status.ONLINE),
        WifiClient("aa:bb:cc:00:00:02", "Pixel-8", "192.168.1.34", -57, 88211, Status.ONLINE),
        WifiClient("aa:bb:cc:00:00:03", "Laptop-Ali", "192.168.1.40", -66, 45002, Status.ONLINE),
        WifiClient("aa:bb:cc:00:00:04", "Smart-Plug", "192.168.1.77", -78, 1200, Status.OFFLINE)
    )
    override suspend fun systemInfo() = SysInfo("Demo Router", 93_784, 62, 0.21)
    override suspend fun disconnect(mac: String) = unsupported("Demo mode")
    override suspend fun block(mac: String) = unsupported("Demo mode")
    override suspend fun unblock(mac: String) = unsupported("Demo mode")
    override suspend fun setWifiPassword(pw: String) = unsupported("Demo mode")
}

/**
 * OpenWrt / LEDE via the official ubus JSON-RPC HTTP endpoint (uhttpd-mod-ubus, /ubus).
 * The router admin account needs rpcd ACLs for: session, iwinfo, hostapd.*, system, file(read dhcp.leases), uci, file(exec wifi).
 */
class OpenWrtApi(private val cfg: RouterConfig, private val http: OkHttpClient) : RouterApi {
    override val isDemo = false
    override val name = "OpenWrt (ubus)"
    override val caps = setOf(Cap.LIST, Cap.DISCONNECT, Cap.BLOCK, Cap.WIFI_PASSWORD)
    private var session = "00000000000000000000000000000000"
    private var rid = 1
    private var ifaces = listOf(cfg.wifiIface)
    private val url get() = "${if (cfg.https) "https" else "http"}://${cfg.host}:${cfg.port}/ubus"

    private suspend fun call(obj: String, method: String, params: JSONObject = JSONObject()): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("jsonrpc", "2.0").put("id", rid++).put("method", "call")
            .put("params", JSONArray().put(session).put(obj).put(method).put(params))
        val req = Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw NoApiException("HTTP ${r.code}")
            val j = try { JSONObject(r.body!!.string()) } catch (e: org.json.JSONException) { throw NoApiException("Not a ubus endpoint") }
            if (j.has("error")) error(j.getJSONObject("error").optString("message", "RPC error"))
            val res = j.getJSONArray("result")
            val code = res.getInt(0)
            if (code != 0) error(when (code) {
                2 -> "Invalid argument"; 3 -> "Method not found on router"; 4 -> "Object not found (check Wi-Fi interface name)"
                6 -> "Permission denied (check rpcd ACL for this admin)"; else -> "Router error code $code"
            })
            res.optJSONObject(1) ?: JSONObject()
        }
    }

    override suspend fun login() {
        val r = try {
            call("session", "login", JSONObject().put("username", cfg.username).put("password", cfg.password).put("timeout", 1800))
        } catch (e: IllegalStateException) {
            if (e.message?.startsWith("Permission denied") == true) error("Wrong username or password") else throw e
        }
        session = r.optString("ubus_rpc_session").ifEmpty { error("Wrong username or password") }
        ifaces = runCatching {
            val a = call("iwinfo", "devices").getJSONArray("devices"); (0 until a.length()).map { a.getString(it) }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: ifaces
    }

    override suspend fun clients(): List<WifiClient> {
        val leases = runCatching {
            call("file", "read", JSONObject().put("path", "/tmp/dhcp.leases")).optString("data").lines().mapNotNull { l ->
                val p = l.split(" "); if (p.size >= 4) p[1].lowercase() to (p[2] to p[3]) else null
            }.toMap()
        }.getOrDefault(emptyMap())
        val rs = ifaces.map { d -> runCatching { call("iwinfo", "assoclist", JSONObject().put("device", d)).optJSONArray("results") } }
        if (rs.all { it.isFailure }) throw rs.first().exceptionOrNull()!!
        val objs = rs.flatMap { r -> val a = r.getOrNull(); (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) } }
        val online = objs.map { o ->
            val mac = o.getString("mac").lowercase(); val l = leases[mac]
            WifiClient(mac, l?.second?.takeIf { it != "*" } ?: "Unknown device", l?.first, o.optInt("signal"),
                (o.optJSONObject("rx")?.optLong("packets") ?: 0) + (o.optJSONObject("tx")?.optLong("packets") ?: 0), Status.ONLINE)
        }
        val offline = leases.filterKeys { k -> online.none { it.mac == k } }.map { (mac, l) ->
            WifiClient(mac, l.second.takeIf { it != "*" } ?: "Unknown device", l.first, null, null, Status.OFFLINE)
        }
        return online + offline
    }

    override suspend fun systemInfo(): SysInfo {
        val b = call("system", "board"); val i = call("system", "info"); val m = i.optJSONObject("memory")
        val tot = m?.optLong("total") ?: 0; val free = m?.optLong("free") ?: 0
        return SysInfo(b.optString("model", "Unknown"), i.optLong("uptime"), if (tot > 0) (free * 100 / tot).toInt() else 0,
            (i.optJSONArray("load")?.optDouble(0) ?: 0.0) / 65535.0)
    }

    private suspend fun del(mac: String, banMs: Long) {
        var first: Throwable? = null
        val ok = ifaces.count { d ->
            runCatching { call("hostapd.$d", "del_client", JSONObject().put("addr", mac).put("reason", 5).put("deauth", true).put("ban_time", banMs)) }
                .onFailure { if (first == null) first = it }.isSuccess
        }
        if (ok == 0) throw first ?: IllegalStateException("No Wi-Fi interface found")
    }
    override suspend fun disconnect(mac: String) = del(mac, 0)
    override suspend fun block(mac: String) = del(mac, 86_400_000) // 24h hostapd ban
    override suspend fun unblock(mac: String) = unsupported("Unblock")

    override suspend fun setWifiPassword(pw: String) {
        val v = call("uci", "get", JSONObject().put("config", "wireless")).optJSONObject("values") ?: error("No wireless config")
        val secs = v.keys().asSequence().filter { k ->
            val o = v.getJSONObject(k)
            o.optString(".type") == "wifi-iface" && o.optString("mode", "ap") == "ap" && o.optString("encryption", "none") != "none"
        }.toList()
        if (secs.isEmpty()) error("No encrypted access-point interface found")
        secs.forEach { call("uci", "set", JSONObject().put("config", "wireless").put("section", it).put("values", JSONObject().put("key", pw))) }
        call("uci", "commit", JSONObject().put("config", "wireless"))
        call("file", "exec", JSONObject().put("command", "/sbin/wifi").put("params", JSONArray().put("reload")))
    }
}

/** Encrypted (AES-256, Android Keystore backed) storage for connection settings. */
class SecureStore(ctx: Context) {
    private val p = EncryptedSharedPreferences.create(
        ctx, "rm_secure", MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    var remember: Boolean
        get() = p.getBoolean("remember", false)
        set(v) { p.edit().putBoolean("remember", v).apply() }
    fun load() = RouterConfig(p.getString("host", "")!!, p.getInt("port", 80), p.getBoolean("https", false),
        p.getString("user", "")!!, if (remember) p.getString("pass", "")!! else "", p.getString("iface", "wlan0")!!)
    fun save(c: RouterConfig, keepPassword: Boolean) {
        p.edit().putString("host", c.host).putInt("port", c.port).putBoolean("https", c.https).putString("user", c.username)
            .putString("iface", c.wifiIface).apply { if (keepPassword) putString("pass", c.password) else remove("pass") }.apply()
    }
    fun clearAll() = p.edit().clear().apply()
}

class NoApiException(msg: String) : Exception(msg)

/** Finds the router (default gateway) of the Wi-Fi network the phone is on and routes this app's traffic through it. */
fun detectGatewayAndBind(ctx: Context): String? {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    @Suppress("DEPRECATION")
    for (n in cm.allNetworks) {
        val caps = cm.getNetworkCapabilities(n) ?: continue
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
        val gw = cm.getLinkProperties(n)?.routes?.firstNotNullOfOrNull { r ->
            (r.gateway as? Inet4Address)?.takeIf { r.isDefaultRoute && it.isSiteLocalAddress }
        } ?: continue
        cm.bindProcessToNetwork(n)
        return gw.hostAddress
    }
    return null
}

/** Accepts the self-signed certificates routers ship with. Only ever used for the auto-detected private LAN gateway. */
fun OkHttpClient.lanTrusting(): OkHttpClient {
    val tm = object : X509TrustManager {
        override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
        override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(tm), SecureRandom()) }
    return newBuilder().sslSocketFactory(ssl.socketFactory, tm).hostnameVerifier { _, _ -> true }.build()
}
