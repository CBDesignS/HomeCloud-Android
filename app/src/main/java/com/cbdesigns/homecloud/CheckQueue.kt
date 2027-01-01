package com.cbdesigns.homecloud

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.work.*
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit

internal fun dueForReview(last: Long, now: Long, days: Int): Boolean =
    last > 0 && now >= last && now - last >= TimeUnit.DAYS.toMillis(days.toLong())

internal class CheckQueue(private val app: CloudApp) {
    private val prefs get() = app.prefs
    private val manager get() = WorkManager.getInstance(app)
    private var revision by mutableIntStateOf(0)
    var running by mutableStateOf("")
    var progress by mutableStateOf("")
    private fun key(id: String) = "health.$id"
    fun state(id: String): String {
        revision
        return prefs.getString(key(id), "").orEmpty()
    }
    fun charging(id: String) = prefs.getBoolean("power.$id", true)
    fun schedule(rule: Rule, charging: Boolean) {
        val job = OneTimeWorkRequestBuilder<HealthWorker>()
            .setInputData(workDataOf("rule" to rule.id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true).setRequiresCharging(charging).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1L, TimeUnit.MINUTES)
            .addTag("healthChecks").build()
        prefs.edit().putBoolean("power.${rule.id}", charging).putString(key(rule.id), job.id.toString())
            .remove("problem.${rule.id}").apply()
        revision++
        manager.enqueueUniqueWork(key(rule.id), ExistingWorkPolicy.REPLACE, job)
    }
    fun stop(id: String, pause: Boolean) {
        prefs.edit().putString(key(id), if (pause) "paused" else "").apply()
        revision++
        manager.cancelUniqueWork(key(id))
    }
    fun finish(id: String, problem: String? = null) {
        prefs.edit().remove(key(id)).putString("problem.$id", problem).apply()
        revision++
    }
    fun backedUp(id: String) {
        prefs.edit().putLong("lastRun.$id", System.currentTimeMillis()).apply()
        revision++
    }
    fun record(rule: Rule, result: CheckResult, incremental: Boolean) {
        val id = rule.id
        val mode = if (incremental) "Incremental" else "Full"
        prefs.edit().putLong("checked.$id", System.currentTimeMillis())
            .putString("summary.$id", "$mode · " + result.text)
            .putInt("issues.$id", result.issues.size).remove("problem.$id").apply()
        revision++
    }
    fun summary(id: String): String {
        revision
        return prefs.getString("summary.$id", "").orEmpty()
    }
    fun warning(rule: Rule): String {
        revision
        val now = System.currentTimeMillis()
        val id = rule.id
        return listOfNotNull(
            prefs.getString("problem.$id", null),
            if (prefs.getInt("issues.$id", 0) > 0) "Last check found files needing attention." else null,
            if (dueForReview(prefs.getLong("checked.$id", 0), now, 30)) "Verification is over 30 days old." else null,
            if (app.schedule.options.enabled && rule.automatic &&
                dueForReview(prefs.getLong("lastRun.$id", 0), now, 7)) "No successful backup check in seven days." else null
        ).joinToString(" ")
    }
    fun reset() {
        manager.cancelAllWorkByTag("healthChecks")
        app.checksDb.close()
        app.deleteDatabase("verification.db")
        revision++
    }
}

class HealthWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.Main.immediate) {
        val app = applicationContext as CloudApp
        val queue = app.checks
        val ruleId = inputData.getString("rule") ?: return@withContext Result.failure()
        fun current() = queue.state(ruleId) == id.toString()
        if (!current()) return@withContext Result.success()
        val rule = app.rules.items.find { it.id == ruleId }
        if (rule == null || !app.prefs.contains("server")) {
            queue.finish(ruleId)
            return@withContext Result.success()
        }
        if (app.manual.running || app.testing || app.restoring) return@withContext Result.retry()
        val wifi = app.schedule.network() ?: return@withContext Result.retry()
        app.testing = true
        queue.running = ruleId
        queue.progress = "Listing files…"
        try {
            val report = withContext(Dispatchers.IO + backupNetwork.asContextElement(wifi)) {
                val server = restoreServer(app.prefs)
                runCheck(app, rule, server, true, true, false, { false }) { message, _ ->
                    if (app.schedule.network() != wifi) throw java.io.IOException("Wi-Fi changed")
                    queue.progress = message
                }
            }
            if (current()) {
                queue.record(rule, report, true)
                queue.finish(ruleId)
                app.reminders.verification(report.issues.size)
                app.manual.record("Background verification · ${rule.name}\n${report.text}", showOnHome = false)
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (current() && e is java.io.IOException && runAttemptCount < 4) Result.retry()
            else {
                if (current()) app.reminders.verification(null)
                if (current()) queue.finish(ruleId, "Verification incomplete · ${failureReason(e)}")
                Result.failure()
            }
        } finally {
            app.testing = false
            queue.running = ""
            queue.progress = ""
        }
    }
}

@Composable
internal fun BackgroundCheck(queue: CheckQueue, rule: Rule) {
    val state = queue.state(rule.id)
    var charging by remember(rule.id) { mutableStateOf(queue.charging(rule.id)) }
    if (state.isEmpty() || state == "paused") {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Require charging", Modifier.weight(1f))
            Switch(charging, { charging = it })
        }
        OutlinedButton({ queue.schedule(rule, charging) }, Modifier.fillMaxWidth()) {
            Text(if (state == "paused") "Resume background check" else "Queue background check")
        }
        Note("One incremental check on Wi-Fi with battery above low. Resume rechecks the listing and reuses completed hashes. No uploads or repairs.")
    } else {
        Note(if (queue.running == rule.id) queue.progress else
            "Queued · waiting for Wi-Fi, NAS and battery" + if (queue.charging(rule.id)) " plus charging" else "")
        TextButton({ queue.stop(rule.id, true) }) { Text("Pause background check") }
    }
    if (state.isNotEmpty()) TextButton({ queue.stop(rule.id, false) }) { Text("Cancel background check") }
}
