package com.cbdesigns.homecloud

import android.app.*
import android.content.*
import android.net.*
import android.os.*
import androidx.compose.runtime.*
import androidx.work.*
import kotlinx.coroutines.flow.map
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

class CloudApp : Application() {
    var testing by mutableStateOf(false)
    var restoring by mutableStateOf(false)
    val prefs by lazy { getSharedPreferences("connection", MODE_PRIVATE) }
    internal val checksDb by lazy { CheckDatabase(this) }
    internal val reminders by lazy { Reminders(this) }
    internal val checks by lazy { CheckQueue(this) }
    val schedule by lazy { Schedule(this, prefs) }
    val rules by lazy { RuleStore(this, prefs) { schedule.configure() } }
    val manual by lazy { Manual(this, prefs) }
}

private const val JOIN = "homecloud.wifi"
private const val WATCH = "homecloud.watch"
private const val TIMER = "homecloud.periodic"
private const val CHECKS = "homecloud.checks"
private const val SPECIAL = "homecloud.perRule"
private const val RETRY = "homecloud.retry"

data class Options(
    val enabled: Boolean = false,
    val arrival: Boolean = true,
    val minutes: Int = 60,
    val dailyMinute: Int = 1200,
    val threshold: Int = 20,
    val charging: Boolean = false,
    val successes: Boolean = true,
    val errors: Boolean = true
)

internal fun automaticRules(settings: Options, rules: List<Rule>) =
    if (settings.enabled) rules.filter { it.automatic } else emptyList()

internal fun Options.needsWatcher() = enabled && arrival && minutes > 15

// Coalesce a timer and a successful Wi-Fi check. Never delay explicit retries.
internal fun skipAutomaticCheck(arrival: Boolean, retry: Boolean, sameNetwork: Boolean, ageMs: Long) =
    !retry && sameNetwork && (arrival || ageMs in 0L until 120_000L)

internal fun dailyDelay(now: LocalDateTime, minute: Int): Long {
    val target = now.toLocalDate().atStartOfDay().plusMinutes(minute.toLong())
    return java.time.Duration.between(now, if (target.isBefore(now)) target.plusDays(1) else target).toMillis()
}

class Schedule(private val app: CloudApp, private val prefs: SharedPreferences) {
    var options by mutableStateOf(Options(prefs.getBoolean("auto", false), prefs.getBoolean("join", true),
        prefs.getInt("minutes", 60), prefs.getInt("daily", 1200), prefs.getInt("threshold", 20),
        prefs.getBoolean("charging", false), prefs.getBoolean("successes", true), prefs.getBoolean("errors", true)))
        private set
    var status by mutableStateOf(prefs.getString("autoStatus", "").orEmpty())
        private set
    internal var outcome by mutableStateOf(prefs.getString("autoOutcome", "").orEmpty())
        private set
    internal var lastCheck by mutableStateOf(prefs.getString("autoChecked", "").orEmpty())
        private set
    var callbackError by mutableStateOf(false)
        private set
    internal val media by lazy { MediaMonitor(app, prefs) }
    var current: kotlinx.coroutines.Job? = null
    private val manager get() = WorkManager.getInstance(app)
    private val cm get() = app.getSystemService(ConnectivityManager::class.java)
    private var listening = false
    private val auto get() = automaticRules(options, app.rules.items)
    private val eventChecks get() = options.arrival && auto.any { it.timing.allowsEvents }
    internal var waiting by mutableStateOf(prefs.getStringSet("chargeQueue", emptySet()).orEmpty().toSet())
        private set
    private fun saveWaiting(ids: Set<String>) {
        waiting = ids
        prefs.edit().putStringSet("chargeQueue", ids).apply()
    }
    internal fun charged(id: String) {
        if (id in waiting) saveWaiting(waiting - id)
    }
    internal fun waitForCharge(rule: Rule) {
        if (rule !in auto || !active) return
        if (rule.id !in waiting) saveWaiting(waiting + rule.id)
        val work = OneTimeWorkRequestBuilder<AutoWorker>().addTag(SPECIAL)
            .setConstraints(constraints(true))
            .setInputData(workDataOf("target" to rule.id, "chargingWork" to true)).build()
        manager.enqueueUniqueWork("homecloud.charge." + rule.id, ExistingWorkPolicy.KEEP, work)
    }
    internal fun armRule(rule: Rule) {
        if (!active || !rule.timing.custom || rule !in auto) return
        val now = java.time.ZonedDateTime.now()
        val next = rule.timing.next(now)
        val delay = java.time.Duration.between(now, next).toMillis().coerceAtLeast(1L)
        val work = OneTimeWorkRequestBuilder<AutoWorker>().addTag(SPECIAL).addTag(CHECKS)
            .addTag("rule:" + rule.id)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(constraints(rule.timing.charging))
            .setInputData(workDataOf("target" to rule.id)).build()
        // The following slot has its own identity, so completing this job cannot cancel it.
        manager.enqueueUniqueWork("homecloud.slot." + rule.id + "." + next.toEpochSecond(),
            ExistingWorkPolicy.KEEP, work)
    }

    internal fun mediaChecked(sequence: Long, completed: Set<String>) {
        if (sequence == 0L || sequence != media.pending) return
        val all = auto.filter { it.mediaTriggerRule() }.map { it.id }
        val done = if (prefs.getLong("mediaCheckedSeq", 0) == sequence)
            prefs.getStringSet("mediaCheckedIds", emptySet()).orEmpty() + completed else completed
        if (done.containsAll(all)) {
            media.confirm(sequence)
            prefs.edit().remove("mediaCheckedIds").remove("mediaCheckedSeq").apply()
        } else prefs.edit().putLong("mediaCheckedSeq", sequence).putStringSet("mediaCheckedIds", done).apply()
    }

    private val listener = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (needsCheck(network)) enqueue(false)
        }
    }
    fun needsCheck(network: Network) = prefs.getLong("lastWifi", -1L) != network.networkHandle
    private var lastSuccessMs = -1L
    fun shouldSkip(network: Network, arrival: Boolean, retry: Boolean): Boolean {
        val age = if (lastSuccessMs < 0) -1 else android.os.SystemClock.elapsedRealtime() - lastSuccessMs
        return skipAutomaticCheck(arrival, retry, !needsCheck(network), age)
    }
    fun checked(network: Network, succeeded: Boolean) {
        lastSuccessMs = if (succeeded) android.os.SystemClock.elapsedRealtime() else -1L
        if (succeeded) prefs.edit().putLong("lastWifi", network.networkHandle).apply()
        else prefs.edit().remove("lastWifi").apply()
    }
    fun restoreIfNeeded() {
        media.restore()
        if (!active || !eventChecks || listening) return
        try {
            cm.registerNetworkCallback(wifi, listener, Handler(Looper.getMainLooper()))
            listening = true
            callbackError = false
        } catch (_: RuntimeException) { callbackError = true }
    }
    private val wifi get() = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()
    val active get() = prefs.contains("server") && automaticRules(options, app.rules.items).isNotEmpty()

    fun report(text: String, result: String = "attention") {
        outcome = result
        if (result == "ok" || result == "conflict" || result == "partial") {
            lastCheck = LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM HH:mm"))
            prefs.edit().putString("autoChecked", lastCheck).apply()
        }
        prefs.edit().putString("autoOutcome", result).apply()
        status = LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM HH:mm")) + " • " + text
        prefs.edit().putString("autoStatus", status).apply()
    }

    fun update(o: Options) {
        val prior = options
        options = o
        prefs.edit().putBoolean("auto", o.enabled).putBoolean("join", o.arrival)
            .putInt("minutes", o.minutes).putInt("daily", o.dailyMinute).putInt("threshold", o.threshold)
            .putBoolean("charging", o.charging).putBoolean("successes", o.successes).putBoolean("errors", o.errors).apply()
        if (prior.copy(successes = o.successes, errors = o.errors) != o) configure()
    }

    fun reset() {
        media.observe(false)
        options = Options()
        lastCheck = ""
        prefs.edit().remove("autoChecked").apply()
        status = ""
        configure()
        app.getSystemService(NotificationManager::class.java).cancelAll()
    }

    private fun nextTime(work: List<WorkInfo>) = work.asSequence()
        .filter { !it.state.isFinished && it.state != WorkInfo.State.RUNNING }
        .map { it.nextScheduleTimeMillis }.filter { it > 0 && it != Long.MAX_VALUE }.minOrNull()

    fun nextCheck(): Long? = nextTime(manager.getWorkInfosByTag(CHECKS).get(4, TimeUnit.SECONDS))

    fun upcomingChecks() = manager.getWorkInfosByTagFlow(CHECKS).map { nextTime(it) }

    internal fun ruleChecks() = manager.getWorkInfosByTagFlow(CHECKS).map { jobs ->
        jobs.filter { !it.state.isFinished }.groupBy { job ->
            job.tags.firstOrNull { it.startsWith("rule:") }?.removePrefix("rule:") ?: ""
        }.mapValues { nextTime(it.value) }
    }

    private fun constraints(requireCharge: Boolean = false): Constraints {
        val builder = Constraints.Builder().setRequiresCharging(options.charging || requireCharge)
        if (Build.VERSION.SDK_INT >= 28) builder.setRequiredNetworkRequest(wifi, NetworkType.CONNECTED)
        else builder.setRequiredNetworkType(NetworkType.CONNECTED)
        return builder.build()
    }

    fun configure() {
        status = ""
        outcome = ""
        prefs.edit().remove("autoStatus").remove("autoOutcome").apply()
        manager.cancelAllWorkByTag(SPECIAL)
        saveWaiting(waiting.intersect(auto.filter { it.timing.largeMiB > 0 || it.timing.charging }.map { it.id }.toSet()))
        media.reconfigure()
        manager.cancelUniqueWork(JOIN)
        manager.cancelUniqueWork(RETRY)
        callbackError = false
        manager.cancelUniqueWork(WATCH)
        if (listening) {
            cm.unregisterNetworkCallback(listener)
            listening = false
        }
        lastSuccessMs = -1L
        prefs.edit().remove("lastWifi").apply()
        if (!active) {
            manager.cancelUniqueWork(TIMER)
            return
        }
        for (rule in auto) {
            if (rule.timing.custom) armRule(rule)
            if (rule.id in waiting) waitForCharge(rule)
        }
        val defaults = auto.any { !it.timing.custom }
        if (defaults) {
            val delay = if (options.minutes == 1440) dailyDelay(LocalDateTime.now(), options.dailyMinute)
                else TimeUnit.MINUTES.toMillis(options.minutes.toLong())
            val timer = PeriodicWorkRequestBuilder<AutoWorker>(options.minutes.toLong(), TimeUnit.MINUTES)
                .addTag(CHECKS).setInitialDelay(delay, TimeUnit.MILLISECONDS).setConstraints(constraints()).build()
            manager.enqueueUniquePeriodicWork(TIMER, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, timer)
        } else manager.cancelUniqueWork(TIMER)
        if (eventChecks) {
            restoreIfNeeded()
            // If Android has reclaimed the process, the next Wi-Fi job compares
            // connection handles locally. No SSID lookup or repeated folder scan.
            if (!defaults || options.needsWatcher()) {
                val watch = PeriodicWorkRequestBuilder<AutoWorker>(15, TimeUnit.MINUTES)
                    .setInputData(workDataOf("arrival" to true))
                    .setInitialDelay(15, TimeUnit.MINUTES).setConstraints(constraints()).build()
                manager.enqueueUniquePeriodicWork(WATCH, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, watch)
            }
            enqueue(false)
        }
    }

    internal fun enqueueMedia() {
        if (!media.enabled || !active || !options.arrival) return
        val work = OneTimeWorkRequestBuilder<AutoWorker>().setConstraints(constraints())
            .setInputData(workDataOf("media" to true))
            // The content job already debounces changes for 30 seconds. Start now
            // while Android still grants the job background network access.
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES).build()
        manager.enqueueUniqueWork(MEDIA_WORK, ExistingWorkPolicy.KEEP, work)
    }

    fun enqueue(retry: Boolean) {
        if (!active || !retry && !options.arrival) return
        val work = OneTimeWorkRequestBuilder<AutoWorker>().setConstraints(constraints())
            .setInputData(workDataOf("arrival" to !retry, "explicitRetry" to retry))
            .setInitialDelay(if (retry || media.pending != 0L) 0L else 12L, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES).build()
        manager.enqueueUniqueWork(if (retry) RETRY else JOIN, ExistingWorkPolicy.KEEP, work)
    }

    fun stopCurrent() {
        current?.cancel()
    }

    fun network(): Network? {
        val n = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(n) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return null
        return n
    }
}

class WifiReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val schedule = (context.applicationContext as CloudApp).schedule
        if (!schedule.options.enabled) return
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> schedule.configure()
            RETRY -> schedule.enqueue(true)
        }
    }
}
