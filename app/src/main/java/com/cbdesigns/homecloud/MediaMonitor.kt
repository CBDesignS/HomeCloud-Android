package com.cbdesigns.homecloud

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.SharedPreferences
import android.provider.MediaStore

import androidx.compose.runtime.*
import androidx.work.WorkManager
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal const val MEDIA_WORK = "homecloud.media"
private const val WATCH_ID = 17002318

// No media URI, path, image or network name is persisted. The job only signals a change.
class MediaJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        (application as CloudApp).schedule.media.changed()
        return false
    }
    override fun onStopJob(params: JobParameters) = false
}

internal fun pendingAfterCheck(current: Long, startedWith: Long) =
    if (current == startedWith) 0L else current

internal class MediaMonitor(private val app: CloudApp, private val prefs: SharedPreferences) {
    private val jobs get() = app.getSystemService(JobScheduler::class.java)
    var enabled by mutableStateOf(prefs.getBoolean("mediaWatch", false))
        private set
    var pending by mutableStateOf(prefs.getLong("mediaPending", 0))
        private set
    var unavailable by mutableStateOf(false)
        private set
    val eligible get() = app.schedule.active && app.schedule.options.arrival &&
        app.rules.items.any { it.mediaTriggerRule() }

    fun observe(value: Boolean) {
        enabled = value && eligible
        prefs.edit().putBoolean("mediaWatch", enabled).apply()
        if (enabled) arm() else {
            jobs.cancel(WATCH_ID)
            unavailable = false
            pending = 0L
            prefs.edit().remove("mediaPending").apply()
            WorkManager.getInstance(app).cancelUniqueWork(MEDIA_WORK)
        }
    }

    fun restore() {
        if (enabled && jobs.getPendingJob(WATCH_ID) == null) arm()
    }

    fun reconfigure() {
        if (enabled && !eligible) observe(false)
        if (enabled && pending != 0L) app.schedule.enqueueMedia()
        restore()
    }

    private fun arm() {
        if (!enabled) return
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

    fun changed() {
        if (!enabled || !eligible) return
        arm()
        pending = prefs.getLong("mediaSequence", 0) + 1
        prefs.edit().putLong("mediaSequence", pending).putLong("mediaPending", pending).apply()
        app.schedule.enqueueMedia()
    }

    fun confirm(startedWith: Long) {
        pending = pendingAfterCheck(pending, startedWith)
        prefs.edit().putLong("mediaPending", pending).apply()
    }
}

internal fun Rule.mediaTriggerRule() = automatic && timing.allowsEvents &&
    (filter == "Photos" || filter == "Videos" || filter == "Photos and videos")
