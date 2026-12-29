@file:Suppress("DEPRECATION")
package com.cbdesigns.homecloud

import android.content.Context
import android.net.*
import android.net.nsd.*
import android.os.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.net.Inet4Address

private const val TYPE = "_homecloud._tcp."
internal data class Nearby(val name: String, val url: String, val setup: Boolean)

internal fun nearby(name: String, host: String, port: Int, version: String?, mode: String?): Nearby? {
    if (!privateLanHost(host) || port !in 1..65535 || version != "1" ||
        mode !in listOf("setup", "pair")) return null
    val label = name.removeSuffix("-$port").filter { it.isLetterOrDigit() || it in "_- " }
        .trim().take(63).ifEmpty { "HomeCloud" }
    return Nearby(label, "https://$host:$port", mode == "setup")
}

// Serialize resolves for older Android versions. All state changes run on the main thread.
private class LanSearch(context: Context, private val failed: (String) -> Unit) :
    NsdManager.DiscoveryListener {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val multicast = context.getSystemService(android.net.wifi.WifiManager::class.java)
        ?.createMulticastLock("HomeCloud:discovery")
    private val network = cm.activeNetwork
    private val services = linkedMapOf<String, NsdServiceInfo>()
    private val queue = java.util.ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var open = false
    val results = mutableStateMapOf<String, Nearby>()

    fun start() {
        val caps = network?.let { cm.getNetworkCapabilities(it) }
        if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
            failed("Connect to the same Wi-Fi as the server and try again.")
            return
        }
        open = true
        runCatching { multicast?.acquire() }
        try {
            if (Build.VERSION.SDK_INT >= 33)
                nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, network, { main.post(it) }, this)
            else nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, this)
        } catch (_: RuntimeException) { unavailable() }
    }
    fun close() {
        if (!open) return
        open = false
        runCatching { if (multicast?.isHeld == true) multicast.release() }
        queue.clear()
        services.clear()
        runCatching { nsd.stopServiceDiscovery(this) }
    }
    private fun unavailable() {
        if (open) {
            close()
            failed("Discovery unavailable. Scan the QR directly or check local network access.")
        }
    }
    override fun onStartDiscoveryFailed(type: String, code: Int) { main.post { unavailable() } }
    override fun onDiscoveryStarted(type: String) {}
    override fun onDiscoveryStopped(type: String) {}
    override fun onStopDiscoveryFailed(type: String, code: Int) {}
    override fun onServiceLost(info: NsdServiceInfo) {
        main.post {
            if (!open) return@post
            services.remove(info.serviceName)?.let { queue.remove(it) }
            results.remove(info.serviceName)
        }
    }
    override fun onServiceFound(info: NsdServiceInfo) {
        main.post {
            if (!open || services.size >= 16 || services.containsKey(info.serviceName)) return@post
            services[info.serviceName] = info
            queue.add(info)
            resolveNext()
        }
    }
    private fun resolveNext() {
        if (!open || resolving) return
        val original = queue.poll() ?: return
        resolving = true
        fun finish(info: NsdServiceInfo?) {
            main.post {
                if (!open) return@post
                resolving = false
                if (network != cm.activeNetwork) {
                    results.clear()
                    unavailable()
                    return@post
                }
                val key = original.serviceName
                if (services[key] === original && info != null) {
                    val address = if (Build.VERSION.SDK_INT >= 34)
                        info.hostAddresses.filterIsInstance<Inet4Address>().firstOrNull()
                        else info.host as? Inet4Address
                    val host = address?.hostAddress
                    val attrs = info.attributes
                    if (host != null) nearby(key, host, info.port,
                        attrs["v"]?.decodeToString(), attrs["mode"]?.decodeToString())?.let {
                        results[key] = it
                    }
                }
                resolveNext()
            }
        }
        try {
            nsd.resolveService(original, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, error: Int) = finish(null)
                override fun onServiceResolved(info: NsdServiceInfo) = finish(info)
            })
        } catch (_: RuntimeException) { finish(null) }
    }
}

@Composable
internal fun FindServer(busy: Boolean, scan: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    Button({ visible = true }, Modifier.fillMaxWidth().heightIn(min = 54.dp), enabled = !busy) {
        Text("Find HomeCloud server")
    }
    if (!visible) return
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var round by remember { mutableIntStateOf(0) }
    var message by remember(round) { mutableStateOf<String?>(null) }
    val search = remember(round) { LanSearch(context.applicationContext) { message = it } }
    DisposableEffect(search, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { search.close(); visible = false }
        }
        owner.lifecycle.addObserver(observer)
        search.start()
        onDispose { owner.lifecycle.removeObserver(observer); search.close() }
    }
    LaunchedEffect(search) {
        delay(20_000)
        search.close()
        if (message == null) message = if (search.results.isEmpty())
            "No servers found. Enable LAN discovery and create a fresh invitation in Devices, or scan the QR directly."
            else "Search finished. Refresh if your invitation changed."
    }
    AlertDialog(onDismissRequest = { visible = false },
        title = { Text("Nearby HomeCloud servers") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(message ?: "Looking on Wi-Fi…")
                Text("Names and addresses are unverified. Compare them with your NAS before continuing.")
                for (server in search.results.values.sortedBy { it.name }) {
                    HorizontalDivider()
                    Text(server.name, style = MaterialTheme.typography.titleMedium)
                    SelectionContainerText(server.url)
                    if (server.setup) Text("Initial setup. Verify the certificate fingerprint against the NAS logs before entering the setup code in a browser.")
                    else OutlinedButton({
                        search.close()
                        visible = false
                        scan(server.url)
                    }) { Text("Scan device QR") }
                }
            }
        },
        confirmButton = { TextButton({ visible = false }) { Text("Close") } },
        dismissButton = { TextButton({ search.close(); round++ }) { Text("Search again") } })
}

@Composable
private fun SelectionContainerText(url: String) {
    androidx.compose.foundation.text.selection.SelectionContainer { Text(url) }
}
