package com.cbdesigns.homecloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive

internal class SourceUnavailable(val reason: String) : Exception(reason)

internal data class RestorePlan(val files: List<Entry>, val skips: Set<String>, val free: Long?,
    val identical: Set<String> = emptySet(), val renamed: Map<String, String> = emptyMap()) {
    val required = files.fold(0L) { sum, entry ->
        require(entry.size >= 0)
        if (entry.name in skips) sum else Math.addExact(sum, entry.size)
    }
    val insufficient get() = free != null && required > free
}

internal fun planRestore(files: List<Entry>, existing: Set<String>?, free: Long?): RestorePlan {
    require(files.isNotEmpty() && files.distinctBy { it.name }.size == files.size)
    val names = existing?.mapTo(hashSetOf()) { it.lowercase() }
    val skips = hashSetOf<String>()
    for (file in files) {
        if (!validRestoreName(file.name)) throw PairProblem("Invalid filename. Refresh the folder.")
        if (names != null && !names.add(file.name.lowercase())) skips.add(file.name)
    }
    return RestorePlan(files, skips, free?.takeIf { it >= 0 })
}

internal data class TransferRate(val bytesPerSecond: Long, val secondsLeft: Long)
internal fun restoreRate(done: Long, total: Long, elapsed: Long): TransferRate? {
    if (done <= 0 || elapsed < 1000 || total <= done) return null
    val rate = done.toDouble() * 1000 / elapsed
    return TransferRate(rate.toLong().coerceAtLeast(1), kotlin.math.ceil((total - done) / rate).toLong())
}

// Only publish success after the destination has closed and made the file visible.
internal class RestoreBatch(private val plan: RestorePlan) {
    private val outcomes = plan.files.associate { it.name to
        if (it.name in plan.skips) "Skipped" else "Remaining" }.toMutableMap()
    var firstProblem: String? = null
        private set
    val saved get() = outcomes.values.count { it == "Saved" }
    val failed get() = outcomes.values.count { it == "Failed" }
    val retry get() = plan.files.filter { outcomes[it.name] in listOf("Failed", "Remaining") }
    fun details() = plan.files.map { FileResult("", it.name, it.size, it.modified, outcomes.getValue(it.name), false) }

    fun run(job: Job, copy: (Entry, Int, Long) -> Unit) {
        check(!plan.insufficient)
        var bytes = 0L
        var index = 0
        for (file in plan.files) {
            if (outcomes[file.name] != "Remaining") continue
            job.ensureActive()
            try {
                copy(file, ++index, bytes)
                outcomes[file.name] = "Saved"
                bytes += file.size
            } catch (e: CancellationException) {
                throw e
            } catch (e: SourceUnavailable) {
                outcomes[file.name] = "Failed"
                if (firstProblem == null) firstProblem = file.name + " • " + e.reason
                // A missing or changed NAS file does not prevent copying the others.
            } catch (e: Exception) {
                job.ensureActive()
                outcomes[file.name] = "Failed"
                throw e
            }
        }
    }
}
