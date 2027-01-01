package com.cbdesigns.homecloud

import android.text.format.Formatter
import kotlinx.coroutines.*
import org.json.JSONObject

internal data class CheckResult(val text: String, val issues: List<FindingFile>, val verifiedBytes: Long)

internal suspend fun runCheck(app: CloudApp, active: Rule, server: JSONObject, full: Boolean,
    incremental: Boolean, recent: Boolean, paused: () -> Boolean,
    progress: (String, Float) -> Unit): CheckResult {
    val job = currentCoroutineContext().job
    val plan = scan(app.contentResolver, active, 0, job, recent)
    val files = plan.files
    val memo = if (full) app.checkMemo(active) else null
    var matchedBytes = 0L
    val coverage = if (recent) "Newest ${files.size} of ${plan.eligible} eligible files\n" else ""
    val totalBytes = files.sumOf { it.size }
    var elapsed = 0L
    var bytes = 0L
    var index = 0
    var alternate = 0
    val problems = mutableListOf<FindingFile>()
    while (index < files.size) {
        while (paused()) delay(250)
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
        val message = "${coverage}$index of ${files.size} checked • ${Formatter.formatFileSize(app, totalBytes)} total\n$left"
        progress(message, index.toFloat() / files.size)
        val findings = compareBatch(server, active.destination, part, full, job, memo, incremental) {
            app.openBackupSource(it)
        }
        matchedBytes += findings.filter { it.status in setOf("verified", "alternate") }.sumOf { it.file.size }
        job.ensureActive()
        for (item in findings) when (item.status) {
            "alternate" -> alternate++
            "size", "verified" -> Unit
            else -> problems.add(item)
        }
        elapsed += System.nanoTime() - start
        bytes += part.sumOf { it.size }
        index = end
        progress(message, index.toFloat() / files.size)
    }

    val missing = problems.count { it.status == "missing" }
    val blocked = problems.count { it.status == "blocked" }
    val different = problems.size - missing - blocked
    val matches = files.size - problems.size
    val result = if (incremental) "$matches matches including cached results" else if (full) "$matches verified ($alternate separate copies)"
        else "$matches size matches • Contents unchecked"
    val summary = if (files.isEmpty()) "No eligible phone files found."
    else "$coverage$result\n$missing missing • $different different • $blocked blocked\n${files.size} files in ${elapsed / 1_000_000_000} s"
    val sizes = if (full && files.isNotEmpty()) "\n${Formatter.formatFileSize(app, matchedBytes)} matched of ${Formatter.formatFileSize(app, totalBytes)}" else ""
    val reuse = if (incremental) "\nReused hashes · ${memo?.phoneHits} phone · ${memo?.serverHits} NAS" else ""
    return CheckResult(summary + sizes + reuse, problems, matchedBytes)
}
