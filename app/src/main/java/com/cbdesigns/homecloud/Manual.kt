package com.cbdesigns.homecloud

import android.app.Application
import android.content.SharedPreferences
import android.text.format.Formatter
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal fun transferStats(app: Application, sent: Long, elapsedMs: Long, retries: Int): String {
    val seconds = elapsedMs.coerceAtLeast(0L) / 1000
    val duration = when {
        seconds == 0L -> "<1s"
        seconds < 60 -> "${seconds}s"
        else -> "${seconds / 60}m ${seconds % 60}s"
    }
    val speed = if (sent > 0 && elapsedMs >= 1000) " • " + Formatter.formatFileSize(app, (sent * 1000.0 / elapsedMs).toLong()) + "/s average" else ""
    return "${Formatter.formatFileSize(app, sent)} sent • $duration$speed" +
        if (retries > 0) " • $retries retries" else ""
}

class Manual(private val app: Application, private val prefs: SharedPreferences) {
    private var task: Job? = null
    private var approval: CompletableDeferred<Boolean>? = null
    var running by mutableStateOf(false)
    var review by mutableStateOf<String?>(null)
    var message by mutableStateOf("")
    var fraction by mutableFloatStateOf(0f)
    var last by mutableStateOf(prefs.getString("lastSuccess", null))
    var retryIds by mutableStateOf(prefs.getStringSet("retryRules", emptySet()).orEmpty().toSet())
        private set
    private fun rememberRetry(ids: Set<String>) {
        retryIds = ids
        prefs.edit().putStringSet("retryRules", ids).apply()
    }
    internal val directory = java.io.File(app.noBackupFilesDir, "transfer-history")
    internal var log by mutableStateOf(readActivity(prefs.getString("activity", "[]")!!))
        private set

    fun reset() {
        rememberRetry(emptySet())
        last = null
        deleteDetails(directory, log)
        log = emptyList()
        message = ""
    }

    private fun persist(entries: List<ActivityRecord>): SharedPreferences.Editor {
        deleteDetails(directory, log.filterNot { it in entries })
        log = entries
        return prefs.edit().putString("activity", JSONArray(entries.map { it.json() }).toString())
    }

    internal fun trimActivity(keep: Int) {
        persist(retainedActivity(log, keep)).apply()
    }

    internal suspend fun recordRun(history: TransferHistory, text: String, success: Boolean = false,
        showOnHome: Boolean = true) = withContext(NonCancellable) {
        val detail = withContext(Dispatchers.IO) { history.snapshot(directory) }
        record(text, success, showOnHome, detail)
    }

    internal fun record(text: String, success: Boolean = false, showOnHome: Boolean = true,
        detail: ActivityRecord = ActivityRecord("")) {
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM yyyy • HH:mm"))
        val entry = detail.copy(text = "$time\n$text", at = System.currentTimeMillis())
        val edit = persist((listOf(entry) + log).take(ACTIVITY_LIMIT))
        if (success) {
            last = time
            edit.putString("lastSuccess", time)
        }
        edit.apply()
        if (showOnHome) message = text
    }

    fun confirm() { approval?.complete(true) }
    fun cancel() {
        message = "Stopping…"
        task?.cancel()
        if (automatic) (app as CloudApp).schedule.stopCurrent()
    }

    var automatic by mutableStateOf(false)
    fun begin(scope: CoroutineScope, server: JSONObject, rules: List<Rule>, isRetry: Boolean = false) {
        if (running || rules.isEmpty()) return
        running = true
        fraction = 0f
        message = "Checking folders and server history…"
        task = scope.launch {
            val job = coroutineContext.job
            val resolver = app.contentResolver
            val history = TransferHistory(if (isRetry) "Manual retry" else "Manual")
            var started = false
            val requested = rules.map { it.id }.toSet()
            var retries = 0
            val retry: (Int) -> Unit = {
                retries++
                message = "Connection interrupted • Retry $it of 2"
            }
            try {
                val plans = withContext(Dispatchers.IO) { prepare(resolver, server, rules, job, retry) }
                val count = plans.sumOf { it.files.size }
                val label = rules.singleOrNull()?.name ?: "All rules"
                if (count == 0) {
                    rememberRetry(retryIds - requested)
                    plans.forEach { history.start(it.rule); (app as CloudApp).checks.backedUp(it.rule.id) }
                    recordRun(history, "$label • Up to date • No new files found", true)
                    return@launch
                }
                val bytes = plans.sumOf { p -> p.files.sumOf { it.size } }
                approval = CompletableDeferred()
                review = plans.joinToString("\n\n") {
                    "${it.rule.name} → ${it.rule.targetLabel()}\n${it.files.size} files • ${it.rule.filter}"
                } + "\n\nUp to ${Formatter.formatFileSize(app, bytes)}. Identical files are skipped. Different contents under the same name are saved as a separate HomeCloud copy. Phone subfolders are included only for rules with that option enabled. Keep HomeCloud open."
                if (approval?.await() != true) return@launch
                started = true
                rememberRetry(requested)
                review = null
                var bytesSent = 0L
                val start = System.nanoTime()
                val results = withContext(Dispatchers.IO) {
                    transfer({ app.openBackupSource(it) }, server, plans, job, retry, history = history) { title, done, sent, confirmed ->
                        bytesSent = sent
                        val speed = (sent * 1e9 / (System.nanoTime() - start).coerceAtLeast(1)).toLong()
                        fraction = done.toFloat() / count.coerceAtLeast(1)
                        message = "$title\n$done of $count checked • ${Formatter.formatFileSize(app, speed)}/s\n" +
                            "${confirmed.uploaded} uploads confirmed • ${confirmed.skipped} identical"
                    }
                }
                plans.forEach { (app as CloudApp).checks.backedUp(it.rule.id) }
                val stats = transferStats(app, bytesSent, (System.nanoTime() - start) / 1_000_000, retries)
                rememberRetry(emptySet())
                recordRun(history, "$label • ${results.uploaded} uploaded • ${results.skipped} identical • ${results.conflicts} conflicts kept separately • $stats", true)
            } catch (e: Exception) {
                if (!job.isActive || e is CancellationException) {
                    if (started) {
                        history.interrupted("Stopped before confirmation.")
                        recordRun(history, "Backup stopped. Confirmed batches are saved. Run again to resume.")
                    }
                    else message = ""
                } else {
                    rememberRetry(requested)
                    val reason = failureReason(e)
                    history.interrupted(reason)
                    recordRun(history, "Backup incomplete • $reason")
                }
            } finally {
                approval = null
                review = null
                running = false
                task = null
            }
        }
    }
}

@Composable
fun ManualPanel(state: Pairing) {
    val manual = state.manual
    val count = state.rules.items.size
    if (manual.running) {
        if (manual.fraction == 0f) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator(progress = { manual.fraction }, modifier = Modifier.fillMaxWidth())
        OutlinedButton({ manual.cancel() }, Modifier.fillMaxWidth()) { Text("Stop backup") }
    } else {
        Button({ state.backup() }, Modifier.fillMaxWidth().heightIn(min = 54.dp), enabled = count > 0) {
            Glyph(Mark.Upload, width = 20)
            Spacer(Modifier.width(9.dp))
            Text("Backup Now")
        }
        if (manual.retryIds.isNotEmpty() && manual.retryIds.all { id -> state.rules.items.any { it.id == id } }) {
            OutlinedButton({ state.retryManual() }, Modifier.fillMaxWidth()) { Text("Review interrupted backup") }
        }
    }
    if (manual.message.isNotEmpty()) Text(manual.message)
    manual.last?.let { Panel { Item(Mark.Check, "Last successful backup", it) } }
    Note(when (count) {
        0 -> "Add a rule in Backup rules to get started."
        1 -> "Review your rule before uploading."
        else -> "Review all $count rules or run one from Backup rules."
    })
}

@Composable
fun Review(manual: Manual) {
    manual.review?.let { summary ->
        AlertDialog(onDismissRequest = { manual.cancel() }, title = { Text("Review backup") },
            text = { Text(summary, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { Button({ manual.confirm() }) { Text("Start backup") } },
            dismissButton = { TextButton({ manual.cancel() }) { Text("Cancel") } })
    }
}

@Composable
fun ActivityList(manual: Manual) {
    var expanded by remember { mutableStateOf(false) }
    var keep by remember { mutableIntStateOf(-1) }
    val entries = manual.log
    val recent = RECENT_ACTIVITY
    if (entries.isEmpty()) {
        Panel { Item(Mark.Activity, "No activity yet", "Backup results will appear here.") }
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        if (entries.size > recent) TextButton({ expanded = !expanded }) {
            Text(if (expanded) "Show latest $recent" else "Show all")
        }
        TextButton({ keep = recent }, enabled = entries.size > recent) { Text("Clear older") }
        TextButton({ keep = 0 }) { Text("Clear all") }
    }
    ActivityPanel(manual, expanded)
    if (keep >= 0) AlertDialog(
        onDismissRequest = { keep = -1 },
        title = { Text(if (keep == 0) "Clear all activity?" else "Keep only the latest $recent entries?") },
        text = { Text("This clears entries and filename details across all rules on this phone, including entries hidden by filters. Files, rules, backup progress and the last successful backup stay in place.") },
        confirmButton = { TextButton({
            manual.trimActivity(keep)
            keep = -1
            expanded = false
        }) { Text(if (keep == 0) "Clear all" else "Clear older") } },
        dismissButton = { TextButton({ keep = -1 }) { Text("Cancel") } })
}
