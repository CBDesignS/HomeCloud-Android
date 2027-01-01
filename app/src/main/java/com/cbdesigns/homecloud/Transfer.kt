package com.cbdesigns.homecloud

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

internal data class Source(val uri: String, val name: String, val size: Long, val modified: Long,
    val mime: String = "")
internal data class Plan(val rule: Rule, val files: List<Source>, val cutoff: Long, val previous: Long,
    val eligible: Int = files.size)
internal data class Counts(val uploaded: Int = 0, val skipped: Int = 0, val conflicts: Int = 0)

internal fun checksum(file: Source, input: java.io.InputStream, job: Job, buffer: ByteArray): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    var size = 0L
    while (true) {
        job.ensureActive()
        val count = input.read(buffer)
        if (count < 0) break
        size += count
        if (count == 0 || size > file.size) throw PairProblem("File changed while checking: ${file.name}")
        digest.update(buffer, 0, count)
    }
    if (size != file.size) throw PairProblem("File changed while checking: ${file.name}")
    val hex = "0123456789abcdef"
    return buildString {
        for (byte in digest.digest()) {
            append(hex[(byte.toInt() ushr 4) and 15])
            append(hex[byte.toInt() and 15])
        }
    }
}

internal fun accepts(filter: String, mime: String): Boolean = when (filter) {
    "Photos" -> mime.startsWith("image/")
    "Videos" -> mime.startsWith("video/")
    "Photos and videos" -> mime.startsWith("image/") || mime.startsWith("video/")
    "Audio" -> mime.startsWith("audio/")
    "All accessible files" -> true
    else -> throw PairProblem("Unknown file filter. Edit this rule.")
}

private val sourceOrder = compareBy<Source>({ it.modified }, { it.name })

internal class RecentFiles {
    private val newest = java.util.PriorityQueue(501, sourceOrder)
    fun add(file: Source) {
        newest.add(file)
        if (newest.size > 500) newest.poll()
    }
    fun ordered() = newest.sortedWith(sourceOrder)
}

internal fun eligibleTimestamp(modified: Long, previous: Long, since: Long, cutoff: Long) =
    modified > previous && modified >= since && modified <= cutoff

internal fun scan(resolver: ContentResolver, rule: Rule, previous: Long, job: Job, recent: Boolean = false): Plan {
    // Exclude the current partial second for providers with whole-second timestamps.
    val cutoff = System.currentTimeMillis() / 1000 * 1000 - 1
    if (previous > cutoff) throw PairProblem("Check the phone clock or wait a second and retry.")
    val tree = Uri.parse(rule.tree)
    val pending = java.util.ArrayDeque<Pair<String, String>>()
    pending.add(DocumentsContract.getTreeDocumentId(tree) to rule.nasFolder)
    val visited = hashSetOf<String>()
    val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
    val files = mutableListOf<Source>()
    val newest = if (recent) RecentFiles() else null
    val names = mutableSetOf<String>()
    while (pending.isNotEmpty()) {
        job.ensureActive()
        val (folderId, prefix) = pending.removeFirst()
        if (!visited.add(folderId)) throw PairProblem("Repeated subfolder: $prefix")
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId)
        val cursor = resolver.query(children, columns, null, null, null)
            ?: throw PairProblem("Cannot read the folder for ${rule.name}. Select it again.")
        cursor.use { c ->
            if (c.extras.getBoolean(DocumentsContract.EXTRA_LOADING) || c.extras.containsKey(DocumentsContract.EXTRA_ERROR))
                throw PairProblem("Folder listing incomplete. Retry when the folder is available.")
            val (id, display, type, bytes, date) = columns.map { c.getColumnIndexOrThrow(it) }
            while (c.moveToNext()) {
                job.ensureActive()
                val modified = c.getLong(date)
                val outside = modified > 0 && !eligibleTimestamp(modified, previous, rule.since, cutoff)
                if (!rule.recursive && outside) continue
                val leaf = c.getString(display) ?: throw PairProblem("A file has no name.")
                if (leaf.startsWith(".")) continue
                val mime = c.getString(type).orEmpty()
                if (mime == Document.MIME_TYPE_DIR) {
                    if (rule.recursive) {
                        val child = relativeFile(prefix, leaf)
                        if (!validFolder(child)) throw PairProblem("Subfolder path too long or too deep: $child")
                        pending.add(c.getString(id) to child)
                    }
                    continue
                }
                if (outside) continue
                if (leaf.startsWith("homecloud-") && leaf.endsWith(".part") && leaf.length == 51) continue
                if (!accepts(rule.filter, mime)) continue
                val name = relativeFile(prefix, leaf)
                if (modified <= 0) throw PairProblem("Cannot determine the modification time of $name.")
                val size = c.getLong(bytes)
                if (size !in 1L..(64L shl 30)) throw PairProblem("Check $name. Files must be 1 byte to 64 GiB.")
                if (!names.add(name))
                    throw PairProblem("Unsupported or duplicate filename: $name")
                val source = Source(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(id)).toString(), name, size, modified, mime)
                if (newest == null) files.add(source) else newest.add(source)
            }
        }
    }
    return Plan(rule, newest?.ordered() ?: files.sortedWith(sourceOrder), cutoff, previous, names.size)
}

internal class BackupContext(private val history: JSONObject, private val allowed: Map<String, Destination>, private val paths: Boolean = false, private val nested: Set<String> = emptySet()) {
    fun plan(rule: Rule, read: (Rule, Long) -> Plan): Plan {
        if (rule.usesPaths && !paths) throw PairProblem("Update HomeCloud Docker to v0.2.11 to include subfolders.")
        if (rule.usesPaths && rule.destination !in nested)
            throw PairProblem("Allow subfolders for this destination under Devices on the NAS.")
        val dest = allowed[rule.destination] ?: throw PairProblem("Refresh destinations and edit ${rule.name}.")
        return read(rule.copy(label = dest.label), history.optLong(rule.id, 0))
    }
}

// Fetch once per run. Each rule still scans and transfers separately.
internal fun backupContext(server: JSONObject, job: Job, onRetry: (Int) -> Unit): BackupContext {
    val device = retryIo(job, onRetry) { request(server, "device") }
    check(device.getString("device_id") == server.getString("device_id"))
    val allowed = retryIo(job, onRetry) { destinations(server) }.associateBy { it.id }
    val grants = device.optJSONArray("subfolders")
    val nested = List(grants?.length() ?: 0) { grants!!.getString(it) }.toSet()
    return BackupContext(device.getJSONObject("rules"), allowed, device.optBoolean("paths"), nested)
}

internal fun prepare(resolver: ContentResolver, server: JSONObject, rules: List<Rule>, job: Job,
    onRetry: (Int) -> Unit = {}): List<Plan> {
    val context = backupContext(server, job, onRetry)
    return rules.map { context.plan(it) { rule, previous -> scan(resolver, rule, previous, job) } }
}

private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

internal fun transfer(open: (Source) -> java.io.InputStream?, server: JSONObject, plans: List<Plan>, job: Job,
    onRetry: (Int) -> Unit = {},
    repairs: Map<String, String>? = null,
    history: TransferHistory? = null,
    progress: (String, Int, Long, Counts) -> Unit): Counts {
    var totals = Counts()
    var done = 0
    var sent = 0L
    val buffer = ByteArray(128 * 1024)
    for (plan in plans) {
        history?.start(plan.rule)
        var offset = 0
        var checkpoint = plan.previous
        do {
            job.ensureActive()
            var end = offset
            var batchBytes = 0L
            while (end < plan.files.size && end - offset < 500 && batchBytes < (256L shl 20)) {
                batchBytes += plan.files[end++].size
            }
            val part = plan.files.subList(offset, end)
            // Never confirm a timestamp whose remaining files are in a later batch.
            val through = if (end == plan.files.size) plan.cutoff
                else minOf(plan.cutoff, maxOf(checkpoint, plan.files[end].modified - 1))
            val rows = JSONArray()
            for (file in part) {
                job.ensureActive()
                history?.checking(plan.rule, file)
                progress("Verifying ${file.name}", done, sent, totals)
                val hash = open(file)?.use { checksum(file, it, job, buffer) }
                    ?: throw PairProblem("Cannot open ${file.name}.")
                if (repairs != null && repairs[file.name] != hash)
                    throw PairProblem("Source changed since verification. Run a new full check.")
                rows.put(JSONObject().put("name", file.name).put("size", file.size)
                    .put("modified_ms", file.modified).put("sha256", hash))
            }
            history?.checking(plan.rule, null)
            var conflictNames = emptySet<String>()
            val batchStart = done
            val uploadedNames = mutableSetOf<String>()
            var confirming = false
            val counts = retryIo(job, onRetry) {
                // A lost completion reply is ambiguous. Only a strictly newer checkpoint
                // proves that this batch was committed, especially for tied timestamps.
                if (repairs == null && confirming && through > checkpoint) {
                    val device = request(server, "device")
                    check(device.getString("device_id") == server.getString("device_id"))
                    val saved = device.getJSONObject("rules").optLong(plan.rule.id, 0)
                    if (saved == through) return@retryIo Counts(uploadedNames.size, part.size - uploadedNames.size, conflictNames.size)
                    if (saved > through) throw PairProblem("Backup history changed. Review this rule again.")
                }
                confirming = false
                done = batchStart
                history?.checking(plan.rule, null)
                progress("Checking ${plan.rule.name}", done, sent, totals)
                val batch = request(server, if (repairs == null) "files/check" else "files/repair", JSONObject().put("rule_id", plan.rule.id)
                    .put("destination_id", plan.rule.destination).put("through_ms", through).put("files", rows)
                    .put("paths", plan.rule.usesPaths).put("bin_aware", true).put("integrity", "sha256"))
                if (batch.optString("integrity") != "sha256")
                    throw PairProblem("Update HomeCloud Docker for verified backups. No files in this batch were confirmed.")
                val conflicts = batch.getJSONArray("conflicts")
                check(conflicts.length() <= part.size)
                conflictNames = List(conflicts.length()) { conflicts.getString(it) }.toSet()
                check(conflictNames.size == conflicts.length() && part.count { it.name in conflictNames } == conflictNames.size)
                val key = batch.getString("batch_id")
                val statuses = batch.getJSONObject("files")
                for (file in part) {
                    job.ensureActive()
                    history?.checking(plan.rule, file)
                    when (statuses.getString(file.name)) {
                        "exists", "excluded" -> Unit
                        "upload" -> {
                            val endpoint = "files/upload?batch_id=${encode(key)}&name=${encode(file.name)}"
                            progress(file.name, done, sent, totals)
                            val result = open(file)?.use { input ->
                                request(server, endpoint, size = file.size) { out ->
                                    var remaining = file.size
                                    val uploadStart = System.nanoTime()
                                    var last = uploadStart
                                    while (remaining > 0) {
                                        job.ensureActive()
                                        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                        if (count <= 0) throw PairProblem("File changed during backup: ${file.name}")
                                        if (count.toLong() == remaining && input.read() != -1)
                                            throw PairProblem("File changed during backup: ${file.name}")
                                        out.write(buffer, 0, count)
                                        remaining -= count
                                        sent += count
                                        if (System.nanoTime() - last >= 200_000_000L) {
                                            val timing = fileEstimate(file.size, remaining, System.nanoTime() - uploadStart)
                                            progress(file.name + timing, done, sent, totals)
                                            last = System.nanoTime()
                                        }
                                    }
                                }
                            } ?: throw PairProblem("Cannot open ${file.name}.")
                            check(result.getString("status") in setOf("uploaded", "exists"))
                            if (result.getString("status") == "uploaded") uploadedNames.add(file.name)
                        }
                        else -> throw PairProblem("Unexpected file status from NAS.")
                    }
                    done++
                }
                job.ensureActive()
                history?.checking(plan.rule, null)
                progress("Confirming ${plan.rule.name}", done, sent, totals)
                confirming = true
                val confirmation = request(server, "backup/complete", JSONObject().put("batch_id", key))
                check(confirmation.getString("integrity") == "sha256")
                val uploaded = confirmation.getInt("uploaded")
                val skipped = confirmation.getInt("skipped")
                check(confirmation.getLong("through_ms") == through && uploaded + skipped == part.size)
                check(uploaded in 0..part.size && skipped in 0..part.size && uploaded <= uploadedNames.size)
                Counts(uploadedNames.size, part.size - uploadedNames.size, conflictNames.size)
            }
            history?.confirm(plan.rule, part, uploadedNames, conflictNames)
            totals = Counts(totals.uploaded + counts.uploaded, totals.skipped + counts.skipped, totals.conflicts + counts.conflicts)
            checkpoint = through
            offset = end
        } while (offset < plan.files.size)
        history?.finishRule()
    }
    return totals
}

internal fun fileEstimate(size: Long, remaining: Long, nanos: Long): String {
    if (remaining <= 0 || remaining >= size || nanos < 1_000_000_000L) return ""
    val seconds = (nanos / 1e9 * remaining / (size - remaining)).toLong()
    return when {
        seconds < 5 -> ""
        seconds < 60 -> " · about $seconds s left for this file"
        else -> " · about ${(seconds + 30) / 60} min left for this file"
    }
}
