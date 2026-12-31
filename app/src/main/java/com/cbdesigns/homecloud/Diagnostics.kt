package com.cbdesigns.homecloud

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import android.provider.DocumentsContract
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File
import java.time.*
import java.time.format.DateTimeFormatter
import javax.net.ssl.SSLException

private val format = DateTimeFormatter.ofPattern("d MMM HH:mm")
private fun stamp(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(format)
internal data class Finding(val title: String, val detail: String, val warning: Boolean = false)

internal class Diagnostics(private val app: CloudApp, private val scope: CoroutineScope) {
    var visible by mutableStateOf(false)
    var findings by mutableStateOf<List<Finding>>(emptyList())
    var destinations by mutableStateOf<List<Destination>>(emptyList())
    var running by mutableStateOf(false)
    var testing by mutableStateOf(false)
    var status by mutableStateOf("")
    var passed by mutableStateOf(false)
    private var task: Job? = null

    fun clear() {
        task?.cancel()
        visible = false
        findings = emptyList()
        destinations = emptyList()
        status = ""
        passed = false
    }

    // Whitelist fields. Never include actual rule names, files, server addresses or log text.
    fun report() = buildString {
        appendLine("HomeCloud ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) • Android API ${Build.VERSION.SDK_INT}")
        findings.forEach { appendLine("${it.title} — ${it.detail}") }
        if (passed) appendLine("Transfer check passed")
    }

    private fun canList(rule: Rule): Boolean = runCatching {
        if (!app.rules.readable(rule.tree)) return false
        val tree = android.net.Uri.parse(rule.tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        app.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
            null, null, null)?.use {
            !it.extras.containsKey(DocumentsContract.EXTRA_ERROR) && !it.extras.getBoolean(DocumentsContract.EXTRA_LOADING)
        } == true
    }.getOrDefault(false)

    fun show() {
        if (running) return
        clear()
        visible = true
        running = true
        val schedule = app.schedule
        val rules = app.rules.items
        task = scope.launch {
            try {
                val rows = mutableListOf<Finding>()
                fun add(label: String, detail: String, warn: Boolean = false) {
                    rows.add(Finding(label, detail, warn))
                    findings = rows.toList()
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    val granted = app.fullOriginalAccess(originalPermissions(Build.VERSION.SDK_INT, app.rules.items.map { it.filter }))
                    add("Original media", if (granted) "No missing original media permissions" else "Allow original media in Settings", !granted)
                }
                add("Checked", LocalDateTime.now().format(format))
                val wifi = schedule.network() != null
                add("Wi-Fi", if (wifi) "Available for backups" else "Check Wi-Fi or VPN", !wifi)
                val battery = app.getSystemService(BatteryManager::class.java)
                val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                val limited = level < schedule.options.threshold || (schedule.options.charging && !battery.isCharging)
                add("Battery", "$level% • " + if (limited) "Waiting for power" else "Ready", limited)
                val free = StatFs(app.filesDir.path).availableBytes / 1048576
                add("Phone storage", "$free MiB free", free < 512)
                val alerts = app.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
                add("Notifications", if (alerts) "Allowed" else "Disabled", !alerts)
                val next = withContext(Dispatchers.IO) { runCatching { schedule.nextCheck() }.getOrNull() }
                val active = schedule.active
                add("Scheduled backup", when {
                    !active -> "Off or no automatic rules"
                    next == null -> "No scheduled time available"
                    else -> "Eligible from ${stamp(next)}"
                }, active && next == null)
                if (active && schedule.options.arrival) add("Wi-Fi arrival",
                    if (schedule.callbackError) "Periodic check only" else "Enabled", schedule.callbackError)
                if (active) {
                    val metrics = app.prefs
                    add("Automatic checks", "${metrics.getLong("checksStarted", 0)} started since v0.2.5")
                    metrics.getString("lastTrigger", null)?.let { trigger ->
                        add("Last automatic run", "$trigger • ${metrics.getLong("lastCheckMs", 0)} ms • ${metrics.getLong("lastSent", 0)} bytes sent")
                    }
                    add("Media changes", when {
                        !schedule.media.enabled -> "Off"
                        schedule.media.unavailable -> "Watcher unavailable"
                        schedule.media.pending != 0L -> "Check pending"
                        else -> "Watching"
                    }, schedule.media.unavailable)
                }
                val unreadable = withContext(Dispatchers.IO) { rules.filterNot { canList(it) } }
                add("Phone folders", "${rules.size - unreadable.size} of ${rules.size} rules readable", unreadable.isNotEmpty())
                if (!app.prefs.contains("server")) {
                    add("NAS", "Pair this phone first", true)
                    return@launch
                }
                val server = withContext(Dispatchers.IO) { restoreServer(app.prefs) }
                val device = withContext(Dispatchers.IO) { request(server, "device") }
                check(device.getString("device_id") == server.getString("device_id"))
                add("NAS", "Certificate and device verified")
                val allowed = withContext(Dispatchers.IO) { destinations(server, checkAccess = true) }
                val history = device.getJSONObject("rules")
                allowed.forEach {
                    val low = it.usage?.low == true
                    add(it.label, it.accessSummary + if (low) " · Low drive space" else "", !it.available || low)
                }
                val ids = allowed.filter { it.available }.map { it.id }.toSet()
                val denied = rules.count { it.destination !in ids }
                add("Destinations", "${allowed.size} allowed • $denied unavailable rules", denied > 0)
                rules.forEachIndexed { i, rule ->
                    val last = history.optLong(rule.id, 0)
                    val detail = when {
                        rule in unreadable -> "Reselect the phone folder"
                        rule.destination !in ids -> "Choose an allowed destination"
                        last > System.currentTimeMillis() -> "Check the phone clock"
                        last == 0L -> "No confirmed backup yet"
                        else -> "Confirmed through ${stamp(last)}"
                    }
                    add("Rule ${i + 1}", detail, rule in unreadable || rule.destination !in ids || last > System.currentTimeMillis())
                }
                destinations = allowed
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = when (e) {
                    is SSLException -> "Check certificate and phone time"
                    is PairProblem -> "Check pairing and permissions"
                    is java.io.IOException -> "Check Wi-Fi and NAS availability"
                    else -> "Check pairing and server version"
                }
                findings = findings + Finding("Check incomplete", reason, true)
            } finally { running = false }
        }
    }

    fun stop() { task?.cancel() }

    fun test(destination: Destination) {
        if (running || app.testing || app.manual.running || app.restoring) {
            status = "Wait for the active transfer to finish."
            return
        }
        val wifi = app.schedule.network()
        if (wifi == null) { status = "Connect to Wi-Fi first."; return }
        running = true
        testing = true
        passed = false
        app.testing = true
        status = "Preparing test…"
        task = scope.launch {
            val job = coroutineContext.job
            try {
                val name = withContext(Dispatchers.IO + backupNetwork.asContextElement(wifi)) {
                    val server = restoreServer(app.prefs)
                    val temp = File.createTempFile("homecloud-check-", ".txt", app.cacheDir)
                    try { verifyTransfer(server, destination, temp, job) { status = it } }
                    finally { temp.delete() }
                }
                passed = true
                status = "Passed • Verified health checks, repair and both conflict copies\n${destination.label} / $name"
                app.manual.record("Transfer check passed • ${destination.label}", showOnHome = false)
            } catch (e: Exception) {
                status = if (e is CancellationException) "Check stopped. Test files may remain."
                    else "Check incomplete • ${failureReason(e)}"
                app.manual.record(status, showOnHome = false)
            } finally {
                app.testing = false
                running = false
                testing = false
            }
        }
    }
}

@Composable
internal fun DiagnosticsDialog(d: Diagnostics) {
    if (!d.visible) return
    val context = LocalContext.current
    var selected by remember { mutableStateOf<Destination?>(null) }
    var copied by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!d.testing) d.clear() }, title = { Text("Diagnostics") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                d.findings.forEach { item ->
                    Column {
                        Text(item.title, fontWeight = FontWeight.SemiBold)
                        Text(item.detail, color = if (item.warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (!d.running && d.destinations.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Optional transfer test", fontWeight = FontWeight.SemiBold)
                    Note("Leaves three 4 KB text files. Tests quick and full checks, missing-file repair, duplicate handling, conflict copies and all three downloads. No personal files are uploaded.")
                    Choice("Test destination", selected?.label ?: "Choose destination", d.destinations.map { it.label }) {
                        selected = d.destinations[it]
                    }
                    OutlinedButton({ selected?.let { d.test(it) }; copied = false },
                        Modifier.fillMaxWidth(), enabled = selected != null) { Text("Test transfer") }
                }
                if (d.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (d.status.isNotEmpty()) Text(d.status)
                if (!d.running) {
                    TextButton({
                        val clip = ClipData.newPlainText("HomeCloud diagnostics", d.report())
                        clip.description.extras = android.os.PersistableBundle().apply {
                            putBoolean("android.content.extra.IS_SENSITIVE", true)
                        }
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                        copied = true
                    }) { Text(if (copied) "Report copied" else "Copy private report") }
                    Note("Report excludes addresses, credentials, filenames, folder names and log entries.")
                }
            }
        },
        confirmButton = {
            if (d.testing) TextButton({ d.stop() }) { Text("Stop") }
            else TextButton({ d.clear() }) { Text("Done") }
        },
        dismissButton = {
            if (!d.running) TextButton({ selected = null; copied = false; d.show() }) { Text("Run checks again") }
        })
}
