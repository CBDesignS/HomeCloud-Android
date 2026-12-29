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
        val rules = automaticRules(options, app.rules.items).filter { !mediaWork || it.mediaTriggerRule() }
        if (rules.isEmpty() || !schedule.active) return@withContext Result.success()
        schedule.restoreIfNeeded()
        val arrival = inputData.getBoolean("arrival", false)
        if (arrival && !options.arrival) return@withContext Result.success()
        val network = schedule.network()
        if (network == null) {
            // Android can withdraw background network access between the
            // constraint callback and this worker. Keep the change pending.
            if (mediaWork && runAttemptCount < 2) {
                schedule.report("Waiting for Wi-Fi access • Retry queued")
                return@withContext Result.retry()
            }
            schedule.report("Waiting for Wi-Fi")
            return@withContext Result.success()
        }
        if (pending == 0L && schedule.shouldSkip(network, arrival, inputData.getBoolean("explicitRetry", false)))
            return@withContext Result.success()
        if (manual.running || app.restoring || app.testing) return@withContext Result.retry()
        val battery = app.getSystemService(BatteryManager::class.java)
        val percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (options.threshold > 0 && percent < options.threshold || options.charging && !battery.isCharging) {
            schedule.report(if (options.charging && !battery.isCharging) "Waiting for charging" else "Waiting for battery ≥ ${options.threshold}%")
            return@withContext Result.success()
        }
        manual.running = true
        manual.automatic = true
        manual.fraction = 0f
        manual.message = "Checking automatic rules…"
        val start = SystemClock.elapsedRealtime()
        var sent = 0L
        var foreground = false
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
                        job.ensureActive()
                        if (schedule.network() != network) throw IOException("Wi-Fi changed")
                        try {
                            val plan = withContext(io) {
                                context.plan(rule) { target, previous -> scan(resolver, target, previous, job) }
                            }
                            if (plan.files.isEmpty()) continue
                            remainingFiles -= plan.files.size
                            for (file in plan.files) {
                                if (remainingBytes < 0) break
                                remainingBytes -= file.size
                            }
                            if (!foreground && (remainingFiles < 0 || remainingBytes < 0)) {
                                val notification = notice("Preparing files…", active = true)
                                val info = if (Build.VERSION.SDK_INT >= 29)
                                    ForegroundInfo(PROGRESS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                                    else ForegroundInfo(PROGRESS, notification)
                                try {
                                    setForeground(info)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: IllegalStateException) {
                                    throw PairProblem("Android blocked background transfer. Open HomeCloud and run this rule manually.")
                                }
                                foreground = true
                            }
                            var updated = 0L
                            val before = sent
                            val result = withContext(io) {
                                transfer({ app.openBackupSource(it) }, server, listOf(plan), job, retry) { title, done, bytes, _ ->
                                    sent = before + bytes
                                    manual.message = "Automatic • ${rule.name}\n$title\n$done of ${plan.files.size} checked"
                                    manual.fraction = done.toFloat() / plan.files.size
                                    val now = SystemClock.elapsedRealtime()
                                    if (foreground && now - updated > 1500) {
                                        notify(PROGRESS, "$done of ${plan.files.size} files checked")
                                        updated = now
                                    }
                                }
                            }
                            uploaded += result.uploaded
                            skipped += result.skipped
                            conflicts += result.conflicts
                        } catch (e: Exception) {
                            when (e) {
                                is CancellationException -> throw e
                                is SecurityException, is FileNotFoundException -> issue = "Check folder access for ${rule.name}."
                                is PairProblem -> issue = "${rule.name} • ${e.detail}"
                                else -> throw e
                            }
                            failed++
                        }
                    }
                }
                schedule.current = task
                task.await()
            }
            if (!mediaWork) schedule.checked(network, issue == null)
            if (pending != 0L && issue == null) schedule.media.confirm(pending)
            val stats = transferStats(app, sent, SystemClock.elapsedRealtime() - start, retries)
            val summary = "$uploaded uploaded • $skipped identical • $conflicts conflicts kept separately • $stats"
            if (issue != null) {
                val text = "$failed rule(s) incomplete • $summary • $issue"
                schedule.report(text)
                manual.record("Automatic • $text")
                if (options.errors) notify(OUTCOME, "Check the Activity Log for incomplete rules.", true)
            } else if (uploaded + skipped > 0) {
                schedule.report(summary)
                manual.record(if (mediaWork) "Media change • $summary" else "Automatic • $summary", true)
                if (options.successes) notify(OUTCOME, summary)
            } else {
                schedule.report("Up to date • No new files found" + if (retries > 0) " • $retries retries" else "")
                if (retries > 0) manual.record("Automatic • Connection recovered after $retries retries", showOnHome = false)
                manual.message = ""
            }
            // KEEP may have coalesced another change while this scan was running.
            if (mediaWork && issue == null && schedule.media.pending != 0L) Result.retry() else Result.success()
        } catch (e: CancellationException) {
            if (!currentCoroutineContext().isActive) throw e
            schedule.report("Stopped")
            manual.record("Automatic backup stopped. Confirmed batches are saved.")
            Result.success()
        } catch (e: Exception) {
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
            schedule.report(if (retryLater) "$text • Retry queued" else text)
            if (!waiting) {
                manual.record("Automatic backup incomplete • $text")
                if (options.errors && !retryLater) notify(OUTCOME, text, true)
            } else manual.message = ""
            if (retryLater) Result.retry() else Result.success()
        } finally {
            schedule.current = null
            manual.automatic = false
            manual.running = false
            if (manual.message.startsWith("Checking automatic") || manual.message.startsWith("Automatic • ") && manual.message.contains('\n'))
                manual.message = ""
        }
    }
}
