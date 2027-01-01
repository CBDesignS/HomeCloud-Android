package com.cbdesigns.homecloud

import kotlinx.coroutines.*
import org.json.JSONObject

internal data class CopyFile(val dest: Destination, val file: Entry) {
    fun reference() = JSONObject().put("destination_id", dest.id).put("name", file.name)
        .put("version", file.version).put("size", file.size)
    val path get() = dest.label + " / " + file.name
}

internal data class CopyHash(val digest: String, val cached: Boolean)
internal data class CopyGroup(val rows: List<CopyFile>) {
    val savings = rows.first().file.size * minOf(rows.size - 1, rows.count { it.dest.bin != null })
}
internal data class CopyReport(val count: Int, val compared: Int, val cached: Int,
    val exact: List<CopyGroup>, val variants: List<List<CopyFile>>)

private val suffix = Regex(""" \(HomeCloud [0-9a-f]{16}\)(?=\.|$)""", RegexOption.IGNORE_CASE)
private fun baseName(row: CopyFile) = row.file.name.substringAfterLast('/')
internal fun suggested(rows: List<CopyFile>) = rows.sortedWith(compareBy<CopyFile>(
    { it.dest.bin != null }, { suffix.containsMatchIn(baseName(it)) }, { it.file.modified }, { it.path }))

internal suspend fun compareFiles(rows: List<CopyFile>, fetch: (List<CopyFile>) -> List<CopyHash>,
    progress: (Int, Int) -> Unit): CopyReport {
    val candidates = rows.filter { it.file.size > 0 }.groupBy { it.file.size }
        .values.filter { it.size > 1 }.flatten()
    val keys = HashMap<CopyFile, String>()
    var cached = 0
    var i = 0
    while (i < candidates.size) {
        currentCoroutineContext().ensureActive()
        var bytes = 0L
        var end = i
        while (end < candidates.size && end - i < 64) {
            val size = candidates[end].file.size
            if (end > i && size > 64L * 1024 * 1024 - bytes) break
            bytes += size
            end++
        }
        progress(i, candidates.size)
        val batch = candidates.subList(i, end)
        val hashes = fetch(batch)
        check(batch.size == hashes.size)
        hashes.forEachIndexed { index, hash ->
            keys[batch[index]] = hash.digest
            if (hash.cached) cached++
        }
        i = end
    }
    currentCoroutineContext().ensureActive()
    val exact = candidates.groupBy { it.file.size to keys.getValue(it) }.values
        .filter { it.size > 1 }.map { CopyGroup(suggested(it)) }.sortedByDescending { it.savings }
    // A related filename is a review hint only. Never include variants in cleanup.
    val variants = rows.filter { it.file.size > 0 && it.file.kind in setOf("image", "video") }
        .groupBy { baseName(it).replace(suffix, "").lowercase() }.values
        .filter { group -> group.size > 1 && group.distinctBy { it.file.size to keys[it] }.size > 1 }
    return CopyReport(rows.size, candidates.size, cached, exact, variants)
}

internal fun cleanupPlan(groups: List<CopyGroup>, chosen: Set<CopyFile>): List<Pair<CopyFile, CopyFile>> {
    require(chosen.size in 1..25 && chosen.all { it.dest.bin != null })
    val plan = groups.flatMap { group ->
        val keep = group.rows.first { it !in chosen }
        group.rows.filter { it in chosen }.map { it to keep }
    }
    require(plan.map { it.first }.toSet() == chosen && plan.size == chosen.size)
    return plan
}
