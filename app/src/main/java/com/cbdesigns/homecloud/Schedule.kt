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
    val schedule by lazy { Schedule(this, prefs) }
    val rules by lazy { RuleStore(this, prefs) { schedule.configure() } }
    val manual by lazy { Manual(this, prefs) }
}

private const val JOIN = "homecloud.wifi"
private const val WATCH = "homecloud.watch"
private const val TIMER = "homecloud.periodic"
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
        if (!active || !options.arrival || listening) return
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
        if (result == "ok" || result == "conflict") {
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

    fun nextCheck(): Long? = manager.getWorkInfosForUniqueWork(TIMER)
        .get(4, TimeUnit.SECONDS).firstOrNull { !it.state.isFinished }?.nextScheduleTimeMillis
        ?.takeIf { it > 0 && it != Long.MAX_VALUE }

    fun upcomingChecks() = manager.getWorkInfosForUniqueWorkFlow(TIMER).map { work ->
        work.firstOrNull { !it.state.isFinished }?.nextScheduleTimeMillis
            ?.takeIf { it > 0 && it != Long.MAX_VALUE }
    }

    private fun constraints(): Constraints {
        val builder = Constraints.Builder().setRequiresCharging(options.charging)
        if (Build.VERSION.SDK_INT >= 28) builder.setRequiredNetworkRequest(wifi, NetworkType.CONNECTED)
        else builder.setRequiredNetworkType(NetworkType.CONNECTED)
        return builder.build()
    }

    fun configure() {
        status = ""
        outcome = ""
        prefs.edit().remove("autoStatus").remove("autoOutcome").apply()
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
        val delay = if (options.minutes == 1440) dailyDelay(LocalDateTime.now(), options.dailyMinute)
            else TimeUnit.MINUTES.toMillis(options.minutes.toLong())
        val timer = PeriodicWorkRequestBuilder<AutoWorker>(options.minutes.toLong(), TimeUnit.MINUTES)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS).setConstraints(constraints()).build()
        manager.enqueueUniquePeriodicWork(TIMER, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, timer)
        if (options.arrival) {
            restoreIfNeeded()
            // If Android has reclaimed the process, the next Wi-Fi job compares
            // connection handles locally. No SSID lookup or repeated folder scan.
            if (options.needsWatcher()) {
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
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> schedule.configure()
            RETRY -> schedule.enqueue(true)
        }
    }
}
