package com.cbdesigns.homecloud

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.SharedPreferences
import android.provider.MediaStore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.work.WorkManager
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal const val MEDIA_WORK = "homecloud.lab.media"
private const val WATCH_ID = 17002318

// No media URI, path, image or network name is persisted. The job only signals a change.
class MediaJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (BuildConfig.DEBUG) {
            val paths = params.triggeredContentUris.orEmpty().flatMap { it.pathSegments }
            val type = when {
                "images" in paths && "video" in paths -> "Photos and videos"
                "images" in paths -> "Photos"
                "video" in paths -> "Videos"
                else -> "Media"
            }
            (application as CloudApp).schedule.media.changed(type)
        }
        return false
    }
    override fun onStopJob(params: JobParameters) = false
}

internal fun pendingAfterCheck(current: Long, startedWith: Long) =
    if (current == startedWith) 0L else current

internal class MediaMonitor(private val app: CloudApp, private val prefs: SharedPreferences) {
    private val jobs get() = app.getSystemService(JobScheduler::class.java)
    var enabled by mutableStateOf(prefs.getBoolean("labWatch", false))
        private set
    var live by mutableStateOf(prefs.getBoolean("labLive", false))
        private set
    var last by mutableStateOf(prefs.getString("labLast", "").orEmpty())
        private set
    var pending by mutableStateOf(prefs.getLong("labPending", 0))
        private set
    var unavailable by mutableStateOf(false)
        private set
    val eligible get() = app.schedule.active && app.schedule.options.arrival

    fun observe(value: Boolean) {
        enabled = value && BuildConfig.DEBUG
        prefs.edit().putBoolean("labWatch", enabled).apply()
        if (enabled) arm() else {
            enableLiveChecks(false)
            jobs.cancel(WATCH_ID)
            unavailable = false
        }
    }

    fun enableLiveChecks(value: Boolean) {
        live = value && enabled && eligible && BuildConfig.DEBUG
        prefs.edit().putBoolean("labLive", live).apply()
        if (!live) {
            pending = 0L
            prefs.edit().remove("labPending").apply()
            WorkManager.getInstance(app).cancelUniqueWork(MEDIA_WORK)
        }
    }

    fun restore() {
        if (enabled && jobs.getPendingJob(WATCH_ID) == null) arm()
    }

    fun reconfigure() {
        if (live && !eligible) enableLiveChecks(false)
        if (live && pending != 0L) app.schedule.enqueueMedia()
        restore()
    }

    private fun arm() {
        if (!enabled || !BuildConfig.DEBUG) return
        unavailable = runCatching {
            val job = JobInfo.Builder(WATCH_ID, ComponentName(app, MediaJob::class.java))
            val flag = JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
            for (uri in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI)) {
                job.addTriggerContentUri(JobInfo.TriggerContentUri(uri, flag))
            }
            jobs.schedule(job.setTriggerContentUpdateDelay(30_000)
                .setTriggerContentMaxDelay(120_000).build()) != JobScheduler.RESULT_SUCCESS
        }.getOrDefault(true)
    }

    fun changed(type: String) {
        if (!enabled) return
        // Android's content trigger is one-shot. Re-arm before dispatching Wi-Fi work.
        arm()
        val sequence = prefs.getLong("labSequence", 0) + 1
        val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM HH:mm:ss"))
        last = "Change group $sequence • $type • $time"
        app.manual.record("Lab • $last", showOnHome = false)
        val edit = prefs.edit().putLong("labSequence", sequence).putString("labLast", last)
        if (live && eligible) {
            pending = sequence
            edit.putLong("labPending", sequence)
        }
        edit.apply()
        if (pending != 0L) app.schedule.enqueueMedia()
    }

    fun confirm(startedWith: Long) {
        pending = pendingAfterCheck(pending, startedWith)
        prefs.edit().putLong("labPending", pending).apply()
    }
}

@Composable
internal fun LabHome(state: Pairing) {
    val lab = state.schedule.media
    Heading("HomeCloud Lab")
    Panel {
        Item(Mark.Photo, when {
            !lab.enabled -> "Watch photo and video changes"
            lab.unavailable -> "Watcher unavailable"
            lab.live -> "Media-triggered checks enabled"
            else -> "Watching • Detection only"
        }, if (lab.enabled) lab.last.ifEmpty { "Waiting for the first media change" }
        else "Try detection without pairing or uploading.") {
            Switch(lab.enabled, lab::observe, enabled = !state.manual.running)
        }
        Note("See Activity for recent change groups. Android may combine bursts or report edits and deletions. Live checks are opt-in under Settings.")
    }
}

@Composable
internal fun MediaLabPanel(state: Pairing) {
    val lab = state.schedule.media
    var ask by remember { mutableStateOf(false) }
    val idle = !state.manual.running
    Heading("Media detection lab")
    Panel {
        Item(Mark.Photo, "Watch photo and video changes", "Watch only by default. No files are sent by this switch.") {
            Switch(lab.enabled, lab::observe, enabled = idle)
        }
        if (lab.enabled) {
            Item(Mark.Cloud, "Back up on media changes", when {
                !lab.eligible -> "Pair first. Enable an automatic rule, automatic backups and When Wi-Fi connects."
                lab.pending != 0L -> "Change pending • Waiting for a successful automatic check"
                lab.live -> "Uses existing automatic rules and power limits"
                else -> "Watch only • Scheduled backups are independent"
            }) {
                Switch(lab.live, { if (it) ask = true else lab.enableLiveChecks(false) }, enabled = idle && lab.eligible)
            }
            Note(if (lab.unavailable) "Android could not register the watcher. Toggle it off and on."
                else lab.last.ifEmpty { "Waiting for the first media change" })
        }
    }
    if (ask) AlertDialog(onDismissRequest = { ask = false },
        title = { Text("Enable media-triggered backups?") },
        text = { Text("Changes anywhere in the gallery, including edits or deletions, can trigger a check. All automatic rules can upload eligible files without review on Wi-Fi when the paired NAS is reachable. No files are deleted.") },
        confirmButton = { TextButton({ lab.enableLiveChecks(true); ask = false }) { Text("Enable") } },
        dismissButton = { TextButton({ ask = false }) { Text("Cancel") } })
}
