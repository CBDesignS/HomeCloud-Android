package com.cbdesigns.homecloud

import android.app.*
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import java.util.Locale

internal fun muted(minute: Int, start: Int, end: Int) =
    if (start <= end) minute in start until end else minute >= start || minute < end

internal fun overdue(last: Long, checked: Long, auto: Boolean, now: Long) =
    (auto && dueForReview(last, now, 7)) || dueForReview(checked, now, 30)

internal fun usedFraction(free: Long?, total: Long?): Float? =
    if (free == null || total == null || total <= 0 || free !in 0..total) null
    else (1.0 - free.toDouble() / total).toFloat()

internal class Reminders(private val app: CloudApp) {
    private val prefs get() = app.prefs
    private var revision by mutableIntStateOf(0)
    fun option(name: String, default: Int = 0): Int {
        revision
        return prefs.getInt("notice.$name", default)
    }
    fun set(name: String, value: Int) {
        prefs.edit().putInt("notice.$name", value).apply()
        revision++
    }
    fun quiet() = option("quiet") == 1 &&
        muted(LocalTime.now().toSecondOfDay() / 60, option("start", 1320), option("end", 420))

    private fun post(id: Int, title: String, text: String): Boolean = runCatching {
        val manager = app.getSystemService(NotificationManager::class.java)
        if (quiet() || !manager.areNotificationsEnabled()) return false
        val channel = "homecloud.$id"
        manager.createNotificationChannel(NotificationChannel(channel, title, NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(app, id, Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(id, Notification.Builder(app, channel).setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open).setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build())
        true
    }.getOrDefault(false)

    fun verification(issues: Int?) {
        if (option("verification") == 1) post(705, "Background verification", when (issues) {
            null -> "Check incomplete. Open HomeCloud to review the rule."
            0 -> "Check finished. No issues found."
            else -> "$issues file(s) need attention. Review Verify Files."
        })
    }

    private fun reminder(name: String, id: Int, count: Int, title: String, text: String) {
        val key = "notice.last.$name"
        val now = System.currentTimeMillis()
        val last = prefs.getLong(key, 0)
        if (count == 0 || option(name) == 0) {
            if (last != 0L) {
                app.getSystemService(NotificationManager::class.java).cancel(id)
                prefs.edit().remove(key).apply()
            }
        } else if ((last == 0L || dueForReview(last, now, 1)) && post(id, title, text))
            prefs.edit().putLong(key, now).apply()
    }

    fun review(folders: List<Destination>?) {
        if (folders != null && folders.isNotEmpty()) {
            val low = folders.count { it.usage?.low == true }
            if (low > 0 || folders.all { it.usage?.total != null })
                reminder("storage", 703, low, "Low NAS storage", "10% or less free. Review storage on Home.")
        }
        val now = System.currentTimeMillis()
        val count = app.rules.items.count {
            overdue(prefs.getLong("lastRun." + it.id, 0), prefs.getLong("checked." + it.id, 0),
                app.schedule.options.enabled && it.automatic, now)
        }
        reminder("overdue", 704, count, "Overdue checks", "$count rule(s) due for review. Open HomeCloud for details.")
    }
}

@Composable
internal fun ReminderSettings(settings: Reminders, permission: () -> Unit) {
    val context = LocalContext.current
    Panel {
        @Composable fun toggle(key: String, label: String, detail: String) {
            Item(Mark.Activity, label, detail) {
                Switch(settings.option(key) == 1, {
                    settings.set(key, if (it) 1 else 0)
                    if (it && key != "quiet") permission()
                })
            }
        }
        toggle("storage", "Low NAS storage", "10% or less free on refresh")
        toggle("overdue", "Overdue checks", "7 days since an automatic rule ran or 30 days since verification")
        toggle("verification", "Background verification", "Results and incomplete checks")
        toggle("quiet", "Quiet hours", "Skip alerts during this time. Transfers continue to show progress.")
        if (settings.option("quiet") == 1) {
            val start = settings.option("start", 1320)
            val end = settings.option("end", 420)
            Row {
                for ((key, value) in listOf("start" to start, "end" to end)) {
                    TextButton({
                        TimePickerDialog(context, { _, hour, minute -> settings.set(key, hour * 60 + minute) },
                            value / 60, value % 60, true).show()
                    }) {
                        Text((if (key == "start") "From " else "Until ") +
                            String.format(Locale.ROOT, "%02d:%02d", value / 60, value % 60))
                    }
                }
            }
            if (start == end) Note("Choose different times to silence alerts.")
        }
    }
}

@Composable
internal fun StorageMeter(folder: Destination) {
    val context = LocalContext.current
    val usage = folder.usage
    val fraction = usedFraction(usage?.free, usage?.total)
    if (fraction == null && folder.totals == null) return
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
        if (fraction != null) {
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(),
                color = if (usage?.low == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            Text(String.format(Locale.getDefault(), "%.0f%% of volume used", fraction * 100), style = MaterialTheme.typography.bodySmall)
        }
        folder.totals?.let {
            Text("Recycle bin  " + it.files + (if (it.files == 1L) " file (" else " files (") + Formatter.formatFileSize(context, it.bytes) + ")",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal enum class Health { ATTENTION, REVIEW, CURRENT }

internal fun health(failed: Boolean, pending: Boolean, complete: Boolean) = when {
    failed -> Health.ATTENTION
    pending || !complete -> Health.REVIEW
    else -> Health.CURRENT
}

@Composable
internal fun Dashboard(state: Pairing, activity: () -> Unit, rulesPage: () -> Unit) {
    val app = state.cloud
    val rules = state.rules.items
    val folders = state.folders
    val schedule = state.schedule
    val retry = state.manual.retryIds
    val warnings = rules.mapNotNull { rule ->
        val warning = app.checks.warning(rule)
        val reason = when {
            rule.id in retry -> "Transfer incomplete"
            folders != null && folders.none { it.id == rule.destination && it.available } -> "Check NAS folder access"
            warning.isNotBlank() -> warning
            else -> null
        }
        reason?.let { rule.name + " - " + it }
    }
    val runs = rules.map { app.prefs.getLong("lastRun." + it.id, 0) }
    val checks = rules.map { app.prefs.getLong("checked." + it.id, 0) }
    fun time(value: Long) = if (value == 0L) "No record" else
        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(value))
    val low = folders?.any { it.usage?.low == true } == true
    val auto = schedule.options.enabled && rules.any { it.automatic }
    val outcome = if (auto) schedule.outcome else ""
    val pending = auto && (schedule.media.pending != 0L || schedule.waiting.isNotEmpty() ||
        outcome in listOf("wifi", "power", "retry", "nas", "partial"))
    val failed = rules.any { rule ->
        rule.id in retry || app.prefs.getInt("issues." + rule.id, 0) > 0 ||
            (folders != null && folders.none { it.id == rule.destination && it.available })
    } || outcome == "attention"
    val complete = runs.all { it > 0 }
    val status = health(failed, pending || warnings.isNotEmpty() || low || folders == null ||
        outcome == "conflict" || state.manual.running, complete)
    val title = when (status) {
        Health.ATTENTION -> "Needs attention"
        Health.CURRENT -> "Last backup checks succeeded"
        Health.REVIEW -> when {
            low -> "Low NAS storage"
            warnings.isNotEmpty() || outcome == "conflict" -> "Review backups"
            state.manual.running -> "Backup in progress"
            folders == null -> "Waiting for NAS"
            pending -> "Backup pending"
            else -> "Awaiting first backup checks"
        }
    }
    val recent = state.manual.log.firstOrNull { entry -> entry.totals.any { it.uploaded > 0 } }
    Panel {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = when (status) {
                Health.ATTENTION -> MaterialTheme.colorScheme.error
                Health.REVIEW -> if (androidx.compose.foundation.isSystemInDarkTheme()) Color(0xFFFFCC80) else Color(0xFF905500)
                Health.CURRENT -> if (androidx.compose.foundation.isSystemInDarkTheme()) Color(0xFF81DCA8) else Color(0xFF126743)
            })
            warnings.take(2).forEach { Text(it) }
            if (auto && schedule.waiting.isNotEmpty())
                Text("Rules waiting for charging  " + schedule.waiting.size)
            if (warnings.size > 2) Text("Plus " + (warnings.size - 2) + " more rules to review")
            if (outcome == "attention") Text("Automatic backup incomplete. See Activity for details.")
            if (outcome == "conflict") Text("Conflicting files were kept separately.")
            Text("Latest successful backup check  " + time(runs.maxOrNull() ?: 0L))
            Text("Latest verification  " + time(checks.maxOrNull() ?: 0L))
            if (!complete) Text("Rules without a recorded backup check  " + runs.count { it == 0L })
            if (recent != null) {
                val count = recent.totals.sumOf { it.uploaded }
                Text("Last upload  $count " + (if (count == 1) "file" else "files") +
                    " (" + Formatter.formatFileSize(app, recent.totals.sumOf { it.bytes }) + ")")
            }
            Row {
                TextButton(activity) { Text("View activity") }
                TextButton(rulesPage) { Text("Review rules") }
            }
        }
    }
}
