package com.cbdesigns.homecloud

import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

// The version-pinned TLS download is the reference. Check the closed document, not the write buffer.
internal fun checkedCopy(file: Entry, job: Job, write: ((OutputStream) -> Unit) -> Unit,
    open: () -> InputStream?, copy: (OutputStream) -> Unit, checking: () -> Unit = {}) {
    val expected = MessageDigest.getInstance("SHA-256")
    write { out -> copy(DigestOutputStream(out, expected)) }
    job.ensureActive()
    checking()
    val actual = MessageDigest.getInstance("SHA-256")
    var size = 0L
    val buffer = ByteArray(128 * 1024)
    val input = open() ?: throw SourceUnavailable("Cannot read back the new file. Choose a local phone folder.")
    input.use {
        while (true) {
            job.ensureActive()
            val n = it.read(buffer)
            if (n < 0) break
            size += n
            if (n == 0 || size > file.size) throw SourceUnavailable("Saved file has the wrong size.")
            actual.update(buffer, 0, n)
        }
    }
    if (size != file.size || !MessageDigest.isEqual(expected.digest(), actual.digest()))
        throw SourceUnavailable("Integrity check failed. The new copy was not published.")
}

internal data class LocalCopy(val name: String, val uri: String, val size: Long?, val modified: Long?)
internal enum class Match { IDENTICAL, DIFFERENT, UNKNOWN }

internal fun compareLocal(server: JSONObject, id: String, file: Entry, local: LocalCopy, job: Job,
    open: () -> InputStream?): Match {
    if (local.size != null && local.size != file.size) return Match.DIFFERENT
    if (file.size > (64L shl 30)) return Match.UNKNOWN
    return try {
        if (file.size == 0L) return open()?.use { if (it.read() == -1) Match.IDENTICAL else Match.DIFFERENT } ?: Match.UNKNOWN
        val source = Source(local.uri, file.name, file.size, file.modified)
        when (verifyBatch(server, id, listOf(source), true, job) { open() }.single().status) {
            "verified" -> Match.IDENTICAL
            "different" -> Match.DIFFERENT
            else -> Match.UNKNOWN // A matching NAS alternate does not prove the selected original matches.
        }
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { job.ensureActive(); Match.UNKNOWN }
}

internal data class ConflictReview(val matches: Map<String, Match>, val alternatives: Map<String, String>,
    val snapshot: Map<String, List<LocalCopy>>) {
    fun plan(files: List<Entry>, free: Long?, keep: Set<String>): RestorePlan {
        val renamed = alternatives.filterKeys { it in keep }
        return RestorePlan(files, matches.keys - renamed.keys, free,
            matches.filterValues { it == Match.IDENTICAL }.keys, renamed)
    }
}

internal fun reviewConflicts(files: List<Entry>, local: List<LocalCopy>,
    compare: (Entry, LocalCopy) -> Match): ConflictReview {
    val byName = local.groupBy { it.name.lowercase() }
    val used = byName.keys.toMutableSet()
    val matches = mutableMapOf<String, Match>()
    val alternatives = mutableMapOf<String, String>()
    val snapshot = mutableMapOf<String, List<LocalCopy>>()
    files.forEach { used.add(it.name.lowercase()) }
    val seen = mutableSetOf<String>()
    for (file in files) {
        val name = file.name
        if (!validRelative(name)) throw PairProblem("Invalid filename. Refresh the folder.")
        val key = name.lowercase()
        val copies = byName[key].orEmpty()
        if (seen.add(key) && copies.isEmpty()) continue
        val first = copies.singleOrNull()
        var match = if (first == null) Match.UNKNOWN else compare(file, first)
        snapshot[key] = copies
        if (match != Match.IDENTICAL) {
            val dot = name.lastIndexOf('.').takeIf { it > name.lastIndexOf('/') } ?: name.length
            var i = 1
            while (true) {
                val candidate = name.take(dot) + " (HomeCloud ${i++})" + name.drop(dot)
                if (!validRelative(candidate)) break
                val next = candidate.lowercase()
                if (used.add(next)) {
                    alternatives[name] = candidate
                    break
                }
                val prior = byName[next]?.singleOrNull() ?: continue
                snapshot[next] = listOf(prior)
                if (compare(file, prior) == Match.IDENTICAL) {
                    match = Match.IDENTICAL
                    break
                }
            }
        }
        matches[name] = match
    }
    return ConflictReview(matches, alternatives, snapshot)
}
