package com.darkx.routermanager.ui

import android.content.Context
import android.net.wifi.WifiManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.darkx.routermanager.*
import kotlinx.coroutines.delay

@Composable fun App(vm: AppVm) {
    val s by vm.ui.collectAsState()
    var splash by remember { mutableStateOf(true) }
    AnimatedContent(if (splash) 0 else if (!s.loggedIn) 1 else 2, label = "root",
        transitionSpec = { fadeIn(tween(500)) togetherWith fadeOut(tween(300)) }) { page ->
        when (page) { 0 -> Splash { splash = false }; 1 -> Login(s, vm); else -> Shell(s, vm) }
    }
}

@Composable fun Splash(onDone: () -> Unit) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(1200)); delay(1300); onDone() }
    val rot by rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "rot")
    Box(Modifier.fillMaxSize().background(BgBrush), contentAlignment = Alignment.Center) {
        Column(Modifier.alpha(a.value), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(72.dp)) {
                drawArc(Blue.copy(alpha = 0.2f), 0f, 360f, false, style = Stroke(6.dp.toPx()))
                drawArc(Cyan, rot, 100f, false, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
            }
            Spacer(Modifier.height(28.dp))
            Text("DARKX TECH", fontSize = 32.sp, fontWeight = FontWeight.Black, letterSpacing = 6.sp, color = Color.White)
            Text("Router Manager", color = Blue, fontSize = 14.sp, letterSpacing = 3.sp)
        }
    }
}

@Composable fun Login(s: UiState, vm: AppVm) {
    var host by remember { mutableStateOf(s.config.host) }; var port by remember { mutableStateOf(s.config.port.toString()) }
    var https by remember { mutableStateOf(s.config.https) }; var user by remember { mutableStateOf(s.config.username) }
    var pass by remember { mutableStateOf(s.config.password) }; var iface by remember { mutableStateOf(s.config.wifiIface) }
    var remember by remember { mutableStateOf(s.remember) }; var show by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(BgBrush).statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.height(24.dp))
        Text("DARKX TECH", color = Cyan, fontSize = 12.sp, letterSpacing = 4.sp)
        Text("Admin Login", fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Text("Connect to your router's management API.", color = Muted)
        GlassCard(Modifier.fillMaxWidth()) {
            val m = Modifier.fillMaxWidth()
            OutlinedTextField(host, { host = it.trim() }, m, label = { Text("Router IP / hostname") }, singleLine = true)
            Row(m, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), label = { Text("Port") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text("HTTPS"); Switch(https, { https = it; if (it && port == "80") port = "443" else if (!it && port == "443") port = "80" })
            }
            OutlinedTextField(iface, { iface = it.trim() }, m, label = { Text("Wi-Fi interface (e.g. wlan0)") }, singleLine = true)
            OutlinedTextField(user, { user = it }, m, label = { Text("Username") }, singleLine = true)
            OutlinedTextField(pass, { pass = it }, m, label = { Text("Password") }, singleLine = true,
                visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { TextButton({ show = !show }) { Text(if (show) "HIDE" else "SHOW", fontSize = 11.sp) } })
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(remember, { remember = it }); Text("Remember login (encrypted)") }
            s.error?.let { Text(it, color = Red, fontSize = 13.sp) }
            Spacer(Modifier.height(6.dp))
            Button({ vm.login(RouterConfig(host, port.toIntOrNull() ?: 0, https, user, pass, iface), remember) }, m.height(50.dp), enabled = !s.loading) {
                if (s.loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Sign in")
            }
        }
        OutlinedButton({ vm.demo() }, Modifier.fillMaxWidth().height(48.dp)) { Text("Explore in Demo Mode (simulated data)") }
        if (!https) Text("HTTP traffic is not encrypted. Prefer HTTPS where your router supports it.", color = Amber, fontSize = 12.sp)
    }
}

@Composable fun Shell(s: UiState, vm: AppVm) {
    var tab by remember { mutableIntStateOf(0) }
    val host = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.msgs.collect { host.showSnackbar(it) } }
    val tabs = listOf("Dashboard" to Icons.Default.Home, "Users" to Icons.Default.Person, "Network" to Icons.Default.Share,
        "Logs" to Icons.Default.List, "Settings" to Icons.Default.Settings)
    Scaffold(Modifier.background(BgBrush), containerColor = Color.Transparent, snackbarHost = { SnackbarHost(host) },
        bottomBar = { NavigationBar(containerColor = SurfaceC) { tabs.forEachIndexed { i, (n, ic) ->
            NavigationBarItem(tab == i, { tab = i }, { Icon(ic, n) }, label = { Text(n, fontSize = 10.sp) }) } } }) { pad ->
        Box(Modifier.padding(pad)) {
            AnimatedContent(tab, label = "tab", transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) }) { t ->
                when (t) { 0 -> Dashboard(s, vm); 1 -> UsersScreen(s, vm); 2 -> NetworkScreen(s, vm); 3 -> LogsScreen(s, vm); else -> SettingsScreen(s, vm) }
            }
        }
    }
}

@Composable fun Page(title: String, s: UiState, vm: AppVm, body: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (s.demo) Chip("DEMO DATA", Amber) else Chip("LIVE", Green)
            IconButton({ vm.refresh() }) { Icon(Icons.Default.Refresh, "Refresh") }
        }
        body()
    }

@Composable fun Dashboard(s: UiState, vm: AppVm) = Page("Dashboard", s, vm) {
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (s.demo) GlassCard(Modifier.fillMaxWidth()) { Text("Simulated data. No router is connected and no changes can be made.", color = Amber, fontSize = 13.sp) }
        val on = s.clients.count { it.status == Status.ONLINE }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Stat("Total users", "${s.clients.size}", Blue, Modifier.weight(1f)); Stat("Active", "$on", Green, Modifier.weight(1f)) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("Offline", "${s.clients.count { it.status == Status.OFFLINE }}", Muted, Modifier.weight(1f))
            Stat("Blocked", "${s.clients.count { it.status == Status.BLOCKED }}", Red, Modifier.weight(1f)) }
        Stat("Connected devices", "$on", Cyan, Modifier.fillMaxWidth())
        GlassCard(Modifier.fillMaxWidth()) {
            Row { Text("Network status", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)); Chip(if (s.sys != null) "Router reachable" else "No data", if (s.sys != null) Green else Amber) }
            Spacer(Modifier.height(8.dp))
            KV("Connection", s.routerName); KV("Router", if (s.demo) "—" else s.config.host)
            s.sys?.let { KV("Model", it.model); KV("Uptime", "${it.uptimeSec / 3600}h ${it.uptimeSec % 3600 / 60}m"); KV("Free memory", "${it.memFreePct}%"); KV("Load (1m)", "%.2f".format(it.load)) }
        }
        if (s.loading) Loading()
    }
}

@Composable fun UsersScreen(s: UiState, vm: AppVm) {
    var q by remember { mutableStateOf("") }; var f by remember { mutableStateOf<Status?>(null) }
    var pending by remember { mutableStateOf<Pair<Act, WifiClient>?>(null) }
    val list = s.clients.filter { (f == null || it.status == f) && (q.isBlank() || listOf(it.name, it.ip ?: "", it.mac).any { x -> x.contains(q, true) }) }
    Page("Users", s, vm) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Search name, IP or MAC") }, singleLine = true, trailingIcon = { Icon(Icons.Default.Search, null) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(f == null, { f = null }, { Text("All") })
            Status.values().forEach { st -> FilterChip(f == st, { f = if (f == st) null else st }, { Text(st.name.lowercase().replaceFirstChar { it.uppercase() }) }) }
        }
        when {
            s.loading && s.clients.isEmpty() -> Loading()
            list.isEmpty() -> Empty("No users found", "Try another search or filter, or refresh.")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) { items(list, key = { it.mac }) { c ->
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Chip(c.status.name, when (c.status) { Status.ONLINE -> Green; Status.OFFLINE -> Muted; Status.BLOCKED -> Red })
                    }
                    KV("IP", c.ip ?: "—"); KV("MAC", c.mac); KV("Signal", c.signal?.let { "$it dBm" } ?: "—"); KV("Traffic (packets)", c.packets?.toString() ?: "n/a")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Act.values().forEach { a -> AssistChip({
                            if (a.cap in s.caps) pending = a to c else vm.say("${a.label} isn't supported by ${s.routerName}")
                        }, { Text(a.label, fontSize = 11.sp) }, modifier = Modifier.alpha(if (a.cap in s.caps) 1f else 0.4f)) }
                    }
                }
            } }
        }
    }
    pending?.let { (a, c) -> AlertDialog({ pending = null }, title = { Text("${a.label}?") },
        text = { Text("${a.label}: ${c.name} (${c.mac})") },
        confirmButton = { TextButton({ vm.act(a, c); pending = null }) { Text("Confirm") } },
        dismissButton = { TextButton({ pending = null }) { Text("Cancel") } }) }
}

@Composable fun NetworkScreen(s: UiState, vm: AppVm) {
    var sec by remember { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    Page("Network", s, vm) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Wi-Fi info", "Devices", "Monitoring", "Signal", "Speed").forEachIndexed { i, n -> FilterChip(sec == i, { sec = i }, { Text(n) }) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val on = s.clients.filter { it.status == Status.ONLINE }
            when (sec) {
                0 -> GlassCard(Modifier.fillMaxWidth()) { KV("Source", s.routerName); KV("Router", if (s.demo) "—" else "${s.config.host}:${s.config.port}")
                    KV("Wi-Fi interface", if (s.demo) "—" else s.config.wifiIface); KV("Model", s.sys?.model ?: "—"); KV("Encrypted link", if (s.config.https) "Yes (HTTPS)" else "No") }
                1 -> if (on.isEmpty()) Empty("No connected devices", "Nobody is associated right now.") else on.forEach { GlassCard(Modifier.fillMaxWidth()) { Text(it.name, fontWeight = FontWeight.SemiBold); KV("IP", it.ip ?: "—"); KV("MAC", it.mac) } }
                2 -> GlassCard(Modifier.fillMaxWidth()) { KV("Connected clients", "${on.size}"); KV("Known clients", "${s.clients.size}")
                    KV("Avg client signal", on.mapNotNull { it.signal }.takeIf { it.isNotEmpty() }?.let { "${it.average().toInt()} dBm" } ?: "—")
                    KV("Router load", s.sys?.let { "%.2f".format(it.load) } ?: "—"); KV("Free memory", s.sys?.let { "${it.memFreePct}%" } ?: "—") }
                3 -> {
                    @Suppress("DEPRECATION") val info = (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo
                    GlassCard(Modifier.fillMaxWidth()) { Text("This phone", fontWeight = FontWeight.SemiBold); KV("Signal (RSSI)", info?.rssi?.let { "$it dBm" } ?: "—"); KV("Link speed", info?.linkSpeed?.let { "$it Mbps" } ?: "—") }
                    on.forEach { c -> GlassCard(Modifier.fillMaxWidth()) { Text(c.name); LinearProgressIndicator(progress = { (((c.signal ?: -100) + 100) / 60f).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 6.dp)); KV("Signal", "${c.signal ?: "—"} dBm") } }
                }
                else -> GlassCard(Modifier.fillMaxWidth()) {
                    Text("Internet speed test", fontWeight = FontWeight.SemiBold)
                    Text("Measures this phone's download speed over its current connection.", color = Muted, fontSize = 12.sp)
                    Text(s.speedMbps?.let { "%.1f Mbps".format(it) } ?: "—", fontSize = 34.sp, color = Cyan, fontWeight = FontWeight.Bold)
                    Button({ vm.speedTest() }, enabled = !s.speedRunning) { Text(if (s.speedRunning) "Testing…" else "Run test") }
                }
            }
        }
    }
}

@Composable fun LogsScreen(s: UiState, vm: AppVm) = Page("Activity Logs", s, vm) {
    if (s.logs.isEmpty()) Empty("No activity yet", "Admin actions in this session appear here.")
    else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) { items(s.logs) { l ->
        GlassCard(Modifier.fillMaxWidth()) { Row { Text(l.text, Modifier.weight(1f), fontSize = 13.sp); Text(l.time, color = if (l.ok) Muted else Red, fontSize = 12.sp) } } } }
}

@Composable fun SettingsScreen(s: UiState, vm: AppVm) {
    var p1 by remember { mutableStateOf("") }; var p2 by remember { mutableStateOf("") }; var forget by remember { mutableStateOf(false) }
    Page("Settings", s, vm) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassCard(Modifier.fillMaxWidth()) { Text("Router connection", fontWeight = FontWeight.SemiBold)
                KV("Host", if (s.demo) "Demo" else "${s.config.host}:${s.config.port}"); KV("User", s.config.username.ifEmpty { "—" }); KV("Mode", if (s.demo) "Simulated" else "Live") }
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Wi-Fi password", fontWeight = FontWeight.SemiBold)
                if (Cap.WIFI_PASSWORD !in s.caps) Text("Not available: ${s.routerName} does not support changing the Wi-Fi password.", color = Amber, fontSize = 12.sp)
                OutlinedTextField(p1, { p1 = it }, Modifier.fillMaxWidth(), label = { Text("New password (8–63)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(p2, { p2 = it }, Modifier.fillMaxWidth(), label = { Text("Confirm") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                Button({ vm.changeWifiPassword(p1, p2); p1 = ""; p2 = "" }, enabled = Cap.WIFI_PASSWORD in s.caps) { Text("Change Wi-Fi password") }
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Text("DARKX TECH · Router Manager 1.0.0", color = Muted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ vm.logout() }) { Text("Sign out") }
                    OutlinedButton({ forget = true }) { Text("Forget saved data") }
                }
            }
        }
    }
    if (forget) AlertDialog({ forget = false }, title = { Text("Forget saved data?") }, text = { Text("Removes stored router address and credentials and signs you out.") },
        confirmButton = { TextButton({ forget = false; vm.logout(true) }) { Text("Forget") } }, dismissButton = { TextButton({ forget = false }) { Text("Cancel") } })
}
