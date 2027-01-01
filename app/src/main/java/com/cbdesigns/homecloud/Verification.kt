package com.cbdesigns.homecloud

import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject

internal data class FindingFile(val file: Source, val status: String, val hash: String?) {
    val repairable get() = hash != null && status in setOf("missing", "different")
}

internal fun batchEnd(files: List<Source>, start: Int, full: Boolean): Int {
    if (!full) return minOf(files.size, start + 500)
    var end = start
    var bytes = 0L
    while (end < files.size && end - start < 100) {
        if (end > start && bytes + files[end].size > (64L shl 20)) break
        bytes += files[end++].size
    }
    return end
}

internal fun verifyBatch(server: JSONObject, destination: String, files: List<Source>, full: Boolean,
    job: Job, open: (Source) -> java.io.InputStream?): List<FindingFile> {
    return compareBatch(server, destination, files, full, job, null, false, open)
}

internal fun compareBatch(server: JSONObject, destination: String, files: List<Source>, full: Boolean,
    job: Job, memo: CheckMemo?, incremental: Boolean, open: (Source) -> java.io.InputStream?): List<FindingFile> {
    val mode = if (full) "sha256" else "size"
    val buffer = ByteArray(128 * 1024)
    val rows = JSONArray()
    val hashes = files.map { file ->
        job.ensureActive()
        val row = JSONObject().put("name", file.name).put("size", file.size)
        rows.put(row)
        if (full) {
            // Reopen even on a hit so revoked access cannot become a positive result.
            val hash = open(file)?.use { input ->
                val prior = if (incremental) memo?.lookup(file) else null
                prior ?: checksum(file, input, job, buffer).also { memo?.save(file, it) }
            }
                ?: throw PairProblem("Could not read ${file.name}. Check folder access.")
            row.put("sha256", hash)
            hash
        } else null
    }
    val result = retryIo(job, {}) {
        request(server, "files/verify", JSONObject().put("mode", mode).put("incremental", incremental)
            .put("destination_id", destination).put("paths", files.any { "/" in it.name }).put("files", rows))
    }
    if (memo != null) memo.serverHits += result.optInt("cached")
    val statuses = result.getJSONArray("results")
    check(result.getString("mode") == mode && statuses.length() == files.size)
    val allowed = if (full) setOf("verified", "alternate", "missing", "different", "blocked")
        else setOf("size", "missing", "different")
    return files.mapIndexed { i, file ->
        val status = statuses.getString(i)
        check(status in allowed)
        FindingFile(file, status, hashes[i])
    }
}

internal fun repairFiles(server: JSONObject, rule: Rule, issues: List<FindingFile>, job: Job,
    open: (Source) -> java.io.InputStream?, history: TransferHistory? = null, update: (Int) -> Unit): Counts {
    require(issues.isNotEmpty() && issues.all { it.repairable })
    val expected = issues.associate { it.file.name to checkNotNull(it.hash) }
    require(expected.size == issues.size)
    val plan = Plan(rule, issues.map { it.file }, 1, 0)
    return transfer(open, server, listOf(plan), job, repairs = expected, history = history) { _, done, _, _ -> update(done) }
}
