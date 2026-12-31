package com.cbdesigns.homecloud

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal class BackupHealth(private val app: CloudApp, private val scope: CoroutineScope) {
    var rule by mutableStateOf<Rule?>(null)
        private set
    var status by mutableStateOf("")
        private set
    var running by mutableStateOf(false)
        private set
    var paused by mutableStateOf(false)
        private set
    var repairing by mutableStateOf(false)
        private set
    var completed by mutableStateOf(false)
        private set
    var fraction by mutableStateOf(0f)
        private set
    var issues by mutableStateOf<List<FindingFile>>(emptyList())
        private set
    private var task: Job? = null

    fun show(selection: Rule?) {
        if (running) return
        rule = selection
        issues = emptyList()
        completed = false
        status = ""
    }

    fun pause() { paused = !paused }
    fun stop() { task?.cancel() }
    private fun open(file: Source) = app.openBackupSource(file)

    fun run(full: Boolean, repair: Boolean = false, recent: Boolean = false) {
        val active = rule ?: return
        if (running) return
        if (app.testing || app.restoring || app.manual.running) {
            status = "Wait for the current transfer to finish."
            return
        }
        val wifi = app.schedule.network()
        if (wifi == null) { status = "Connect to Wi-Fi first."; return }
        val fixes = issues.filter { it.repairable }
        if (repair && (!completed || fixes.isEmpty())) return
        completed = false
        issues = emptyList()
        paused = false
        fraction = 0f
        repairing = repair
        running = true
        app.testing = true
        status = if (repair) "Preparing repairs…" else "Listing eligible phone files…"
        task = scope.launch {
            val history = TransferHistory("Repair")
            try {
                val job = coroutineContext.job
                val summary = withContext(Dispatchers.IO + backupNetwork.asContextElement(wifi)) {
                    val server = restoreServer(app.prefs)
                    if (repair) {
                        val result = repairFiles(server, active, fixes, job, ::open, history) { done ->
                            fraction = done.toFloat() / fixes.size
                            status = "Repairing • $done of ${fixes.size} checked"
                        }
                        "Repair complete • ${result.uploaded} uploaded • ${result.skipped} identical • ${result.conflicts} separate copies. Run a full check again to confirm coverage."
                    } else {
                        val plan = scan(app.contentResolver, active, 0, job, recent)
                        val files = plan.files
                        val coverage = if (recent) "Newest ${files.size} of ${plan.eligible} eligible files\n" else ""
                        val totalBytes = files.sumOf { it.size }
                        var elapsed = 0L
                        var bytes = 0L
                        var index = 0
                        var alternate = 0
                        val problems = mutableListOf<FindingFile>()
                        while (index < files.size) {
                            while (paused) delay(250)
                            job.ensureActive()
                            val start = System.nanoTime()
                            val end = batchEnd(files, index, full)
                            val part = files.subList(index, end)
                            val left = if (index > 0 && bytes > 0) {
                                val remaining = if (full) (totalBytes - bytes).toDouble() / bytes
                                    else (files.size - index).toDouble() / index
                                val seconds = (elapsed / 1e9 * remaining).toLong()
                                if (seconds < 60) "Under a minute left" else "About ${(seconds + 30) / 60} min left"
                            } else "Estimating time…"
                            status = "${coverage}$index of ${files.size} checked • ${Formatter.formatFileSize(app, totalBytes)} total\n$left"
                            val findings = verifyBatch(server, active.destination, part, full, job, ::open)
                            job.ensureActive()
                            for (item in findings) when (item.status) {
                                "alternate" -> alternate++
                                "size", "verified" -> Unit
                                else -> problems.add(item)
                            }
                            elapsed += System.nanoTime() - start
                            bytes += part.sumOf { it.size }
                            index = end
                            fraction = index.toFloat() / files.size
                        }
                        issues = problems.toList()
                        val missing = problems.count { it.status == "missing" }
                        val blocked = problems.count { it.status == "blocked" }
                        val different = problems.size - missing - blocked
                        val matches = files.size - problems.size
                        val result = if (full) "$matches verified ($alternate separate copies)"
                            else "$matches size matches • Contents unchecked"
                        if (files.isEmpty()) "No eligible phone files found."
                        else "$coverage$result\n$missing missing • $different different • $blocked blocked\n${files.size} files in ${elapsed / 1_000_000_000} s"
                    }
                }
                completed = !repair
                status = summary
                val label = if (repair) "Repair" else if (recent) "Recent check" else if (full) "Full verification" else "Quick check"
                if (repair) app.manual.recordRun(history, "$label • ${active.name}\n$summary", showOnHome = false)
                else app.manual.record("$label • ${active.name}\n$summary", showOnHome = false)
            } catch (e: Exception) {
                status = if (e is CancellationException) "Stopped. Completed copies stay in place."
                    else "Incomplete • ${failureReason(e)}"
                if (repair) {
                    history.interrupted(status)
                    app.manual.recordRun(history, "Repair • ${active.name}\n$status", showOnHome = false)
                }
            } finally {
                app.testing = false
                running = false
                paused = false
            }
        }
    }
}

@Composable
internal fun HealthDialog(health: BackupHealth) {
    val rule = health.rule ?: return
    var confirm by remember { mutableStateOf(false) }
    val view = LocalView.current
    DisposableEffect(view, health.running, health.paused) {
        val prior = view.keepScreenOn
        if (health.running && !health.paused) view.keepScreenOn = true
        onDispose { view.keepScreenOn = prior }
    }
    val fixes = remember(health.issues) { health.issues.count { it.repairable } }
    AlertDialog(onDismissRequest = { if (!health.running) health.show(null) },
        title = { Text("Verify files") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${rule.name} → ${rule.targetLabel()}", style = MaterialTheme.typography.titleMedium)
                if (health.running) LinearProgressIndicator(progress = { health.fraction }, modifier = Modifier.fillMaxWidth())
                if (health.status.isNotBlank()) Text(health.status)
                if (health.running) {
                    Note("Keep HomeCloud open. Pause takes effect between batches. Closing the app loses this session.")
                    if (!health.repairing) OutlinedButton(health::pause, Modifier.fillMaxWidth()) {
                        Text(if (health.paused) "Resume" else "Pause after batch")
                    }
                } else if (confirm) {
                    Text("Upload $fixes missing or different files from this phone? Conflicts keep both copies. Check blocked names and the NAS recycle bin before repair. Backup history stays unchanged.")
                    Button({ confirm = false; health.run(true, repair = true) }, Modifier.fillMaxWidth()) { Text("Confirm repair") }
                    TextButton({ confirm = false }) { Text("Cancel") }
                } else {
                    if (health.completed && fixes > 0) {
                        OutlinedButton({ confirm = true }, Modifier.fillMaxWidth()) { Text("Review repairs ($fixes)") }
                    }
                    if (health.completed && health.issues.isNotEmpty()) {
                        health.issues.take(20).forEach { Note("${it.status} • ${it.file.name}") }
                        if (health.issues.size > 20) Note("Showing the first 20. Repairs include all eligible results.")
                    }
                    Note("Checks files currently on this phone within the rule’s dates and filters, including new files. No changes during checks.")
                    OutlinedButton({ health.run(false) }, Modifier.fillMaxWidth()) { Text("Quick check") }
                    Note("Names and sizes only. Separate conflict copies may appear missing or different.")
                    OutlinedButton({ health.run(true, recent = true) }, Modifier.fillMaxWidth()) { Text("Recent check") }
                    Note("Verifies up to 500 most recently modified files by SHA-256.")
                    Button({ health.run(true) }, Modifier.fillMaxWidth()) { Text("Full verification") }
                    Note("Compares SHA-256 on both devices and recognises conflict copies. Large libraries can take hours. Plug in and stay on Wi-Fi.")
                }
            }
        },
        confirmButton = {
            if (health.running) TextButton(health::stop) { Text("Stop") }
            else TextButton({ health.show(null) }) { Text("Done") }
        })
}
