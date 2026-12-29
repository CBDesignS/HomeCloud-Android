package com.cbdesigns.homecloud

import android.app.TimePickerDialog
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Locale

private val frequencies = listOf(15, 30, 60, 240, 1440)
private val labels = listOf("Every 15 minutes", "Every 30 minutes", "Hourly", "Every 4 hours", "Daily")
private val thresholds = listOf(0, 10, 20, 30, 50)
private fun Options.frequency() = if (minutes == 1440) String.format(Locale.ROOT, "Daily around %02d:%02d",
    dailyMinute / 60, dailyMinute % 60) else labels[frequencies.indexOf(minutes)]

internal fun backupHeadline(running: Boolean, wifi: Boolean, pending: Boolean,
    outcome: String, power: String?, unavailable: Boolean): String = when {
    running -> "Checking backup folders…"
    outcome == "attention" -> "Backup needs attention"
    unavailable -> "Media watcher unavailable"
    !wifi -> "Waiting for Wi-Fi"
    power != null -> power
    outcome == "nas" -> "Waiting for your NAS"
    outcome == "retry" -> "Retry queued"
    pending -> "Media changes pending"
    outcome == "conflict" -> "Review saved conflicts"
    outcome == "ok" -> "Up to date at last check"
    else -> "Waiting for next check"
}

// Refresh only when the default connection or battery changes. Never poll the NAS.
@Composable
private fun backupConditions(schedule: Schedule): Pair<Boolean, String?> {
    val context = LocalContext.current
    val options = schedule.options
    val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
    val battery = context.getSystemService(android.os.BatteryManager::class.java)
    fun snapshot(): Pair<Boolean, String?> {
        val level = battery.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val wait = when {
            options.charging && !battery.isCharging -> "Waiting for charging"
            options.threshold > 0 && level < options.threshold -> "Waiting for battery ≥ ${options.threshold}%"
            else -> null
        }
        return (schedule.network() != null) to wait
    }
    var conditions by remember(options) { mutableStateOf(snapshot()) }
    DisposableEffect(context, options) {
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onLost(network: android.net.Network) { conditions = snapshot() }
            override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                conditions = snapshot()
            }
        }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: android.content.Intent) { conditions = snapshot() }
        }
        val registered = runCatching {
            cm.registerDefaultNetworkCallback(callback, android.os.Handler(android.os.Looper.getMainLooper()))
        }.isSuccess
        context.registerReceiver(receiver, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        onDispose {
            context.unregisterReceiver(receiver)
            if (registered) cm.unregisterNetworkCallback(callback)
        }
    }
    return conditions
}

@Composable
fun AutoStatus(state: Pairing) {
    val schedule = state.schedule
    val options = schedule.options
    val count = state.rules.items.count { it.automatic }
    if (!options.enabled) {
        Panel { Item(Mark.Cloud, "Automatic backups off", "Enable in Settings") }
        return
    }
    val next by remember(schedule) { schedule.upcomingChecks() }.collectAsState(initial = null)
    val conditions = buildList {
        if (options.arrival && !schedule.callbackError) add("On Wi-Fi connection")
        add(options.frequency())
        if (options.charging) add("Charging only")
        if (options.threshold > 0) add("Battery ≥ ${options.threshold}%")
    }
    val (wifi, power) = backupConditions(schedule)
    val pending = schedule.media.pending != 0L
    val headline = backupHeadline(state.manual.running && state.manual.automatic, wifi, pending,
        schedule.outcome, power, schedule.media.unavailable)
    val details = buildList {
        if (pending && headline != "Media changes pending") add("Media changes pending")
        if (schedule.lastCheck.isNotEmpty()) add("Last successful automatic check • ${schedule.lastCheck}")
        add(if (count == 1) "1 automatic rule" else "$count automatic rules")
        add(conditions.joinToString(" • "))
        next?.let {
            val whenText = java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm"))
            add(if (it > System.currentTimeMillis()) "Next scheduled window • $whenText"
                else "Scheduled check due • Waiting for Android and backup conditions")
        }
        if (schedule.status.isNotEmpty() && schedule.outcome !in listOf("wifi", "power") &&
            (schedule.outcome != "ok" || !pending && wifi && power == null)) add(schedule.status)
    }
    Panel {
        Item(Mark.Cloud, if (count == 0) "No automatic rules" else headline, if (count == 0) "Turn on Automatic backup for a rule in Backup rules."
        else details.joinToString("\n"))
    }
}

@Composable
fun AutomationSettings(state: Pairing) {
    val context = LocalContext.current
    val schedule = state.schedule
    val o = schedule.options
    val permission = rememberLauncherForActivityResult(RequestPermission()) {}
    var ask by remember { mutableStateOf(false) }
    Heading("Backup schedule")
    Panel {
        Item(Mark.Cloud, "Automatic backups", "Wi-Fi only · Paired NAS required") {
            Switch(o.enabled, {
                if (it) ask = true else schedule.update(o.copy(enabled = false))
            }, enabled = !state.manual.running)
        }
    }
    if (ask) {
        val selected = state.rules.items.filter { it.automatic }
        AlertDialog(onDismissRequest = { ask = false }, title = { Text("Enable automatic backups?") },
            text = { Text("Rules with Automatic backup on will upload without a review prompt when your paired NAS is reachable over Wi-Fi.\n\n" +
                if (selected.isEmpty()) "No rules selected yet. Choose them in Backup rules."
                else selected.take(6).joinToString("\n") { "${it.name} → ${it.label}" } +
                    if (selected.size > 6) "\nAnd ${selected.size - 6} more" else "") },
            confirmButton = { TextButton({
                ask = false
                schedule.update(o.copy(enabled = true))
                if (Build.VERSION.SDK_INT >= 33) permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }) { Text("Enable") } },
            dismissButton = { TextButton({ ask = false }) { Text("Cancel") } })
    }
    if (!o.enabled) return
    AutoStatus(state)
    if (state.manual.running) { Note("Scheduling settings are available after backup."); return }
    Panel {
        Item(Mark.Phone, "When Wi-Fi connects", "Check for your NAS on joining Wi-Fi.") {
            Switch(o.arrival, { schedule.update(o.copy(arrival = it)) })
        }
        val media = schedule.media
        Item(Mark.Photo, "Back up on photo and video changes", when {
            !media.eligible -> "Enable When Wi-Fi connects and an automatic Photos, Videos or Photos and videos rule."
            media.unavailable -> "Watcher unavailable. Switch off and on to retry."
            media.pending != 0L -> "Change pending • Waiting for a successful check"
            else -> "Gallery changes can upload new or edited files from automatic photo and video rules on Wi-Fi. Power limits apply. Nothing is deleted."
        }) {
            Switch(media.enabled, media::observe, enabled = media.eligible || media.enabled)
        }
        Item(Mark.Phone, "Only while charging", "Wait until the phone is charging.") {
            Switch(o.charging, { schedule.update(o.copy(charging = it)) })
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Choice("Scheduled check", o.frequency(), labels) { index ->
                if (frequencies[index] == 1440) {
                    TimePickerDialog(context, { _, hour, min ->
                        schedule.update(o.copy(minutes = 1440, dailyMinute = hour * 60 + min))
                    }, o.dailyMinute / 60, o.dailyMinute % 60, true).show()
                } else schedule.update(o.copy(minutes = frequencies[index]))
            }
            Choice("Minimum battery", "${o.threshold}%", thresholds.map { "$it%" }) {
                schedule.update(o.copy(threshold = thresholds[it]))
            }
        }
    }
    Note("Android may delay checks to conserve power. Wi-Fi checks do not use your live location or network name.")
    if (schedule.callbackError) Text("Wi-Fi arrival unavailable. Scheduled checks are still active.", color = MaterialTheme.colorScheme.error)
    Heading("Notifications")
    Panel {
        Item(Mark.Check, "Backup completed", "Only when files were checked.") {
            Switch(o.successes, { schedule.update(o.copy(successes = it)) })
        }
        Item(Mark.Activity, "Backup failed", "Includes a retry action.") {
            Switch(o.errors, { schedule.update(o.copy(errors = it)) })
        }
    }
    TextButton({ context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)) }) {
        Text("Android notification settings")
    }
}
