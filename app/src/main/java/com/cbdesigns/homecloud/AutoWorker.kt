package com.cbdesigns.homecloud

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.coroutines.*
import java.io.IOException
import java.io.FileNotFoundException
import javax.net.ssl.SSLException

internal fun ordinaryWorkBudget(elapsedMs: Long) =
    (8 * 60_000L - elapsedMs.coerceAtLeast(0L)).coerceAtLeast(0L)

private const val CHANNEL = "backup"
private const val PROGRESS = 701
private const val OUTCOME = 702

class AutoWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app = context.applicationContext as CloudApp
    private val alerts = context.getSystemService(NotificationManager::class.java)
    private val schedule get() = app.schedule
    private val manual get() = app.manual

    private fun notice(text: String, active: Boolean = false, retry: Boolean = false): Notification {
        alerts.createNotificationChannel(NotificationChannel(CHANNEL, "Automatic backups", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(app, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("HomeCloud • Automatic backup").setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open)
            .setOnlyAlertOnce(true).setAutoCancel(!active).setOngoing(active)
        if (retry) {
            val pending = PendingIntent.getBroadcast(app, 19,
                Intent(app, WifiReceiver::class.java).setAction("homecloud.retry"), PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(Notification.Action.Builder(null, "Retry", pending).build())
        }
        return builder.build()
    }

    private fun notify(id: Int, text: String, retry: Boolean = false) {
        if (id == OUTCOME && app.reminders.quiet()) return
        if (alerts.areNotificationsEnabled()) runCatching {
            alerts.notify(id, notice(text, id == PROGRESS, retry))
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.Main.immediate) {
        val options = schedule.options
        val mediaWork = inputData.getBoolean("media", false)
        val pending = schedule.media.pending
        if (mediaWork && (!schedule.media.enabled || !schedule.media.eligible || pending == 0L))
            return@withContext Result.success()
        if (!schedule.active) return@withContext Result.success()
        val arrival = inputData.getBoolean("arrival", false)
        val retryWork = inputData.getBoolean("explicitRetry", false)
        val chargeWork = inputData.getBoolean("chargingWork", false)
        val targetId = inputData.getString("target")
        if (arrival && !options.arrival) return@withContext Result.success()
        val candidates = app.rules.items.filter { eligibleTrigger(it, targetId, mediaWork, arrival, retryWork) }
        if (targetId != null) {
            val selected = candidates.singleOrNull() ?: return@withContext Result.success()
            if (chargeWork) {
                if (targetId !in schedule.waiting) return@withContext Result.success()
            } else {
                if (!selected.timing.custom) return@withContext Result.success()
                if (runAttemptCount == 0) schedule.armRule(selected)
            }
        }
        val now = java.time.ZonedDateTime.now()
        val inWindow = candidates.filter { it.timing.open(now) }
        if (inWindow.isEmpty()) return@withContext Result.success()
        schedule.restoreIfNeeded()
        val network = schedule.network()
        if (network == null) {
            // Android can withdraw background network access between the
            // constraint callback and this worker. Keep the change pending.
            if ((mediaWork || arrival) && runAttemptCount < 2) {
                schedule.report("Waiting for Wi-Fi access • Retry queued", "retry")
                return@withContext Result.retry()
            }
            schedule.report("Waiting for Wi-Fi", "wifi")
            return@withContext Result.success()
        }
        if (targetId == null && pending == 0L && schedule.shouldSkip(network, arrival, retryWork))
            return@withContext Result.success()
        if (manual.running || app.restoring || app.testing) return@withContext Result.retry()
        val battery = app.getSystemService(BatteryManager::class.java)
        val percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (options.threshold > 0 && percent < options.threshold || options.charging && !battery.isCharging) {
            schedule.report(if (options.charging && !battery.isCharging) "Waiting for charging" else "Waiting for battery ≥ ${options.threshold}%", "power")
            return@withContext Result.success()
        }
        val rules = inWindow.filter { rule ->
            val wait = rule.timing.charging && !battery.isCharging
            if (wait) schedule.waitForCharge(rule)
            !wait
        }
        if (rules.isEmpty()) {
            schedule.report("Waiting for charging • " + inWindow.joinToString { it.name }, "power")
            return@withContext Result.success()
        }
        val completed = mutableSetOf<String>()
        var deferredFiles = 0
        val trigger = when {
            chargeWork -> "Charging"
            targetId != null -> "Rule schedule"
            mediaWork -> "Media change"
            arrival -> "Wi-Fi"
            inputData.getBoolean("explicitRetry", false) -> "Retry"
            else -> "Scheduled"
        }
        val history = TransferHistory(trigger)
        val metrics = app.prefs
        metrics.edit().putLong("checksStarted", metrics.getLong("checksStarted", 0L) + 1)
            .putString("lastTrigger", trigger).apply()
        manual.running = true
        manual.automatic = true
        manual.fraction = 0f
        manual.message = "Checking automatic rules…"
        val start = SystemClock.elapsedRealtime()
        var sent = 0L
        var foreground = false
        var bounded = false
        // Keep short transfers in ordinary WorkManager jobs. Android may
        // refuse foreground service starts while the app is in the background.
        var remainingFiles = 64
        var remainingBytes = 128L * 1024 * 1024
        var uploaded = 0
        var skipped = 0
        var conflicts = 0
        var issue: String? = null
        var failed = 0
        var reached = false
        var retries = 0
        val retry: (Int) -> Unit = {
            retries++
            manual.message = "Automatic • Connection interrupted. Retry $it of 2"
        }
        val io = Dispatchers.IO + backupNetwork.asContextElement(network)
        try {
            supervisorScope {
                val task = async(start = CoroutineStart.LAZY) {
                    val job = coroutineContext.job
                    val server = withContext(io) { restoreServer(app.prefs) }
                    val context = withContext(io) { backupContext(server, job, retry) }
                    reached = true
                    val resolver = app.contentResolver
                    for (rule in rules) {
                        if (!rule.timing.open(java.time.ZonedDateTime.now())) continue
                        if (rule.timing.charging && !battery.isCharging) {
                            schedule.waitForCharge(rule)
                            continue
                        }
                        history.start(rule)
                        job.ensureActive()
                        if (schedule.network() != network) throw IOException("Wi-Fi changed")
                        try {
                            val powerPlan = withContext(io) {
                                context.plan(rule) { target, previous -> scan(resolver, target, previous, job) }
                                    .onPower(battery.isCharging)
                            }
                            val plan = powerPlan.ready
                            if (powerPlan.deferred > 0) {
                                deferredFiles += powerPlan.deferred
                                schedule.waitForCharge(rule)
                            }
                            if (plan.files.isEmpty()) {
                                if (powerPlan.deferred == 0) {
                                    schedule.charged(rule.id)
                                    completed.add(rule.id)
                                }
                                history.finishRule()
                                continue
                            }
                            remainingFiles -= plan.files.size
                            for (file in plan.files) {
                                if (remainingBytes < 0) break
                                remainingBytes -= file.size
                            }
                            if (!foreground && !bounded && (remainingFiles < 0 || remainingBytes < 0)) {
                                val notification = notice("Preparing files…", active = true)
                                val info = if (Build.VERSION.SDK_INT >= 29)
                                    ForegroundInfo(PROGRESS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                                    else ForegroundInfo(PROGRESS, notification)
                                try {
                                    setForeground(info)
                                    foreground = true
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: IllegalStateException) {
                                    // The work is already scheduled with Wi-Fi and charging
                                    // constraints. Keep it in that job when promotion is denied.
                                    bounded = true
                                    notify(PROGRESS, "Backing up within Android’s background time limit…")
                                }
                            }
                            var updated = 0L
                            val before = sent
                            suspend fun sendPlan() = withContext(io) {
                                val transferJob = currentCoroutineContext().job
                                transfer({ app.openBackupSource(it) }, server, listOf(plan), transferJob, retry, history = history) { title, done, bytes, _ ->
                                    sent = before + bytes
                                    manual.message = "Automatic • ${rule.name}\n$title\n$done of ${plan.files.size} checked"
                                    manual.fraction = done.toFloat() / plan.files.size
                                    val now = SystemClock.elapsedRealtime()
                                    if ((foreground || bounded) && now - updated > 1500) {
                                        notify(PROGRESS, "$done of ${plan.files.size} files checked")
                                        updated = now
                                    }
                                }
                            }
                            val result = if (bounded) {
                                withTimeoutOrNull(ordinaryWorkBudget(SystemClock.elapsedRealtime() - start)) {
                                    sendPlan()
                                } ?: throw PairProblem("Background time limit reached. Confirmed batches are saved. Run this rule manually to finish.")
                            } else sendPlan()
                            uploaded += result.uploaded
                            skipped += result.skipped
                            conflicts += result.conflicts
                            if (powerPlan.deferred == 0) {
                                schedule.charged(rule.id)
                                completed.add(rule.id)
                            }
                        } catch (e: Exception) {
                            when (e) {
                                is CancellationException -> throw e
                                is SecurityException, is FileNotFoundException -> issue = "Check folder access for ${rule.name}."
                                is PairProblem -> issue = "${rule.name} • ${e.detail}"
                                else -> throw e
                            }
                            history.interrupted(failureReason(e))
                            failed++
                        }
                    }
                }
                schedule.current = task
                task.await()
            }
            if (!mediaWork && targetId == null) schedule.checked(network, issue == null)
            completed.forEach { app.checks.backedUp(it) }
            if (issue == null && schedule.outcome == "attention" && targetId == null) alerts.cancel(OUTCOME)
            app.reminders.review(null)
            schedule.mediaChecked(pending, completed)
            val stats = transferStats(app, sent, SystemClock.elapsedRealtime() - start, retries)
            val waiting = schedule.waiting.isNotEmpty()
            val summary = "$uploaded uploaded • $skipped identical • $conflicts conflicts kept separately • $stats" +
                if (deferredFiles > 0) " • $deferredFiles waiting for charging" else ""
            if (issue != null) {
                val text = "$failed rule(s) incomplete • $summary • $issue"
                schedule.report(text)
                manual.recordRun(history, "Automatic • $text")
                if (options.errors) notify(OUTCOME, "$failed incomplete rule(s). Check folder access and the Activity Log.", true)
            } else if (uploaded + skipped > 0) {
                schedule.report(summary, if (conflicts > 0) "conflict" else if (waiting) "partial" else "ok")
                manual.recordRun(history, "$trigger • $summary", true)
                if (options.successes && uploaded > 0) notify(OUTCOME,
                    "$uploaded uploaded (" + android.text.format.Formatter.formatFileSize(app, sent) + ")" +
                        if (conflicts > 0) " - $conflicts conflicts kept separately" else "")
            } else if (waiting) {
                schedule.report(if (deferredFiles > 0) "$deferredFiles files waiting for charging" else "Waiting for charging", "power")
                manual.message = ""
            } else {
                schedule.report("Up to date • No new files found" + if (retries > 0) " • $retries retries" else "", "ok")
                if (retries > 0) manual.recordRun(history, "Automatic • Connection recovered after $retries retries", showOnHome = false)
                manual.message = ""
            }
            // KEEP may have coalesced another change while this scan was running.
            if (mediaWork && issue == null && schedule.media.pending != 0L && schedule.media.pending != pending) Result.retry() else Result.success()
        } catch (e: CancellationException) {
            if (!currentCoroutineContext().isActive) throw e
            history.interrupted("Stopped before confirmation.")
            schedule.report("Stopped")
            manual.recordRun(history, "Automatic backup stopped. Confirmed batches are saved.")
            Result.success()
        } catch (e: Exception) {
            if (!mediaWork) schedule.checked(network, false)
            val waiting = !reached && temporary(e) && e !is TemporaryResponse
            val retryLater = temporary(e) && runAttemptCount < 2
            val text = when {
                waiting -> "Waiting for the paired NAS on Wi-Fi"
                e is PairProblem -> e.detail
                e is SSLException -> "Could not verify the NAS certificate."
                e is TemporaryResponse -> "NAS temporarily unavailable (HTTP ${e.code})."
                e is IOException -> "Connection interrupted. Confirmed batches are saved."
                else -> "Check pairing and folder access, then retry."
            }
            schedule.report(if (retryLater) "$text • Retry queued" else text,
                when { waiting -> "nas"; retryLater -> "retry"; else -> "attention" })
            history.interrupted(text)
            if (!waiting) {
                manual.recordRun(history, "Automatic backup incomplete • $text")
                if (options.errors && !retryLater) notify(OUTCOME, text, true)
            } else manual.message = ""
            if (retryLater) Result.retry() else Result.success()
        } finally {
            metrics.edit().putLong("lastCheckMs", SystemClock.elapsedRealtime() - start)
                .putLong("lastSent", sent).apply()
            if (bounded) alerts.cancel(PROGRESS)
            schedule.current = null
            manual.automatic = false
            manual.running = false
            if (manual.message.startsWith("Checking automatic") || manual.message.startsWith("Automatic • ") && manual.message.contains('\n'))
                manual.message = ""
        }
    }
}
