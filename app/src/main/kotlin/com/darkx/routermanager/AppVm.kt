package com.darkx.routermanager

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class Act(val label: String, val cap: Cap) {
    BLOCK("Block", Cap.BLOCK), UNBLOCK("Unblock", Cap.UNBLOCK), DISCONNECT("Disconnect", Cap.DISCONNECT),
    REMOVE("Remove user", Cap.REMOVE_USER), PASSWORD("Change password", Cap.USER_PASSWORD)
}
data class LogEntry(val time: String, val text: String, val ok: Boolean)
data class UiState(
    val loggedIn: Boolean = false, val demo: Boolean = false, val loading: Boolean = false, val error: String? = null,
    val config: RouterConfig = RouterConfig(), val remember: Boolean = false, val routerName: String = "",
    val caps: Set<Cap> = emptySet(), val clients: List<WifiClient> = emptyList(), val sys: SysInfo? = null,
    val logs: List<LogEntry> = emptyList(), val speedMbps: Double? = null, val speedRunning: Boolean = false
)

class AppVm(app: Application) : AndroidViewModel(app) {
    private val store = SecureStore(app)
    private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private var api: RouterApi? = null
    private val blocked = mutableSetOf<String>() // bans issued from this app session
    val ui = MutableStateFlow(UiState(config = store.load(), remember = store.remember))
    val msgs = MutableSharedFlow<String>(extraBufferCapacity = 8)
    fun say(m: String) { msgs.tryEmit(m) }

    private fun validate(c: RouterConfig): String? = when {
        !Regex("^[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?$").matches(c.host) -> "Enter a valid router IP address or hostname"
        c.port !in 1..65535 -> "Port must be between 1 and 65535"
        c.username.isBlank() -> "Username is required"
        c.password.isEmpty() -> "Password is required"
        !Regex("^[A-Za-z0-9._-]{1,15}$").matches(c.wifiIface) -> "Invalid Wi-Fi interface name"
        else -> null
    }
    private fun friendly(t: Throwable) = when (t) {
        is java.net.SocketTimeoutException -> "Router did not respond (timeout)"
        is java.io.IOException -> "Cannot reach router: ${t.message ?: "network error"}"
        else -> t.message ?: "Unknown error"
    }
    private fun log(text: String, ok: Boolean = true) = ui.update {
        it.copy(logs = listOf(LogEntry(SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()), text, ok)) + it.logs)
    }

    private val lan by lazy { http.lanTrusting() }

    private suspend fun identify(gw: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            lan.newCall(Request.Builder().url("http://$gw/").build()).execute().use { r ->
                Regex("<title>(.*?)</title>", RegexOption.IGNORE_CASE).find(r.body!!.string().take(20000))?.groupValues?.get(1)?.trim()?.take(60)
            }
        }.getOrNull()
    }

    fun login(user: String, pass: String, remember: Boolean) {
        if (user.isBlank() || pass.isEmpty()) { ui.update { it.copy(error = "Enter username and password") }; return }
        viewModelScope.launch {
            ui.update { it.copy(loading = true, error = null) }
            val gw = detectGatewayAndBind(getApplication())
            if (gw == null) { ui.update { it.copy(loading = false, error = "Connect your phone to the router's Wi-Fi first") }; return@launch }
            var noApi = false; var lastErr: Throwable? = null; var found: OpenWrtApi? = null; var foundCfg: RouterConfig? = null
            for ((https, port) in listOf(false to 80, true to 443)) {
                val cfg = RouterConfig(gw, port, https, user.trim(), pass, "wlan0")
                val a = OpenWrtApi(cfg, lan)
                try { a.login(); found = a; foundCfg = cfg; break }
                catch (e: NoApiException) { noApi = true }
                catch (e: Exception) { lastErr = e; if (e.message == "Wrong username or password") break }
            }
            val ok = found; val okCfg = foundCfg
            if (ok != null && okCfg != null) {
                api = ok; store.remember = remember; store.save(okCfg, remember)
                ui.update { it.copy(loggedIn = true, demo = false, loading = false, error = null, config = okCfg.copy(password = ""), routerName = ok.name, caps = ok.caps) }
                log("Signed in to ${okCfg.host}"); refresh()
            } else {
                val msg = when {
                    lastErr?.message == "Wrong username or password" -> "Wrong username or password"
                    noApi -> "Router found at $gw${identify(gw)?.let { " ($it)" } ?: ""}, but its firmware has no supported management API yet. Router Manager currently supports OpenWrt routers."
                    else -> lastErr?.let { friendly(it) } ?: "Could not connect to router"
                }
                ui.update { it.copy(loading = false, error = msg) }
            }
        }
    }

    fun demo() {
        val a = DemoRouterApi(); api = a
        ui.update { it.copy(loggedIn = true, demo = true, routerName = a.name, caps = a.caps, error = null) }
        log("Demo mode started (simulated data)"); refresh()
    }

    fun refresh() {
        val a = api ?: return
        viewModelScope.launch {
            ui.update { it.copy(loading = true) }
            runCatching { a.clients() to a.systemInfo() }.onSuccess { (c, s) ->
                ui.update { it.copy(loading = false, sys = s, clients = c.map { x -> if (x.mac in blocked && x.status != Status.ONLINE) x.copy(status = Status.BLOCKED) else x }) }
            }.onFailure { t -> ui.update { it.copy(loading = false) }; say("Refresh failed: ${friendly(t)}") }
        }
    }

    fun act(kind: Act, c: WifiClient) {
        val a = api ?: return
        viewModelScope.launch {
            runCatching {
                when (kind) {
                    Act.BLOCK -> a.block(c.mac); Act.UNBLOCK -> a.unblock(c.mac); Act.DISCONNECT -> a.disconnect(c.mac)
                    else -> throw UnsupportedOperationException("${kind.label} is not supported")
                }
            }.onSuccess {
                if (kind == Act.BLOCK) blocked += c.mac
                if (kind == Act.UNBLOCK) blocked -= c.mac
                say("${kind.label} succeeded for ${c.name}"); log("${kind.label}: ${c.name} (${c.mac})"); refresh()
            }.onFailure { t -> say("${kind.label} failed: ${friendly(t)}"); log("${kind.label} failed: ${c.mac} - ${friendly(t)}", false) }
        }
    }

    fun changeWifiPassword(pw: String, confirm: String) {
        val a = api ?: return
        if (pw.length !in 8..63) { say("Wi-Fi password must be 8–63 characters"); return }
        if (pw != confirm) { say("Passwords do not match"); return }
        viewModelScope.launch {
            runCatching { a.setWifiPassword(pw) }
                .onSuccess { say("Wi-Fi password changed on router"); log("Wi-Fi password changed") }
                .onFailure { t -> say("Password change failed: ${friendly(t)}"); log("Wi-Fi password change failed: ${friendly(t)}", false) }
        }
    }

    /** Measures this phone's internet download speed (not the router's LAN). */
    fun speedTest() {
        viewModelScope.launch {
            ui.update { it.copy(speedRunning = true, speedMbps = null) }
            runCatching {
                withContext(Dispatchers.IO) {
                    val t = System.nanoTime(); var n = 0L
                    http.newCall(Request.Builder().url("https://speed.cloudflare.com/__down?bytes=25000000").build()).execute().use { r ->
                        val s = r.body!!.byteStream(); val buf = ByteArray(65536)
                        while (true) { val k = s.read(buf); if (k < 0) break; n += k }
                    }
                    n * 8 / 1e6 / ((System.nanoTime() - t) / 1e9)
                }
            }.onSuccess { m -> ui.update { it.copy(speedRunning = false, speedMbps = m) }; log("Speed test: %.1f Mbps".format(m)) }
                .onFailure { t -> ui.update { it.copy(speedRunning = false) }; say("Speed test failed: ${friendly(t)}") }
        }
    }

    fun logout(forget: Boolean = false) {
        if (forget) { store.clearAll() }
        api = null; blocked.clear()
        ui.value = UiState(config = if (forget) RouterConfig() else store.load(), remember = store.remember)
    }
}
