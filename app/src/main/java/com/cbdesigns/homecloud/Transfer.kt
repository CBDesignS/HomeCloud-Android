package com.cbdesigns.homecloud

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

internal data class Source(val uri: String, val name: String, val size: Long, val modified: Long)
internal data class Plan(val rule: Rule, val files: List<Source>, val cutoff: Long, val previous: Long)
internal data class Counts(val uploaded: Int = 0, val skipped: Int = 0)

internal fun accepts(filter: String, mime: String): Boolean = when (filter) {
    "Photos" -> mime.startsWith("image/")
    "Videos" -> mime.startsWith("video/")
    "Photos and videos" -> mime.startsWith("image/") || mime.startsWith("video/")
    "Audio" -> mime.startsWith("audio/")
    "All accessible files" -> true
    else -> throw PairProblem("Unknown file filter. Edit this rule.")
}

private fun scan(resolver: ContentResolver, rule: Rule, previous: Long, job: Job): Plan {
    // Exclude the current partial second for providers with whole-second timestamps.
    val cutoff = System.currentTimeMillis() / 1000 * 1000 - 1
    if (previous > cutoff) throw PairProblem("Check the phone clock or wait a second and retry.")
    val tree = Uri.parse(rule.tree)
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
    val files = mutableListOf<Source>()
    val names = mutableSetOf<String>()
    val cursor = resolver.query(children, columns, null, null, null)
        ?: throw PairProblem("Cannot read the folder for ${rule.name}. Select it again.")
    cursor.use { c ->
        if (c.extras.getBoolean(DocumentsContract.EXTRA_LOADING) || c.extras.containsKey(DocumentsContract.EXTRA_ERROR))
            throw PairProblem("Folder listing incomplete. Retry when the folder is available.")
        val (id, display, type, bytes, date) = columns.map { c.getColumnIndexOrThrow(it) }
        while (c.moveToNext()) {
            job.ensureActive()
            val name = c.getString(display) ?: throw PairProblem("A file has no name.")
            if (name.startsWith("homecloud-") && name.endsWith(".part") && name.length == 51) continue
            val mime = c.getString(type).orEmpty()
            if (name.startsWith(".") || mime == Document.MIME_TYPE_DIR || !accepts(rule.filter, mime)) continue
            val modified = c.getLong(date)
            if (modified <= 0) throw PairProblem("Cannot determine the modification time of $name.")
            if (modified <= previous || modified < rule.since || modified > cutoff) continue
            val size = c.getLong(bytes)
            if (size !in 1L..(64L shl 30)) throw PairProblem("Check $name. Files must be 1 byte to 64 GiB.")
            if (name.toByteArray().size > 255 || name.any { it in "/\\:" || it.isISOControl() } || !names.add(name))
                throw PairProblem("Unsupported or duplicate filename: $name")
            files.add(Source(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(id)).toString(), name, size, modified))
        }
    }
    return Plan(rule, files.sortedWith(compareBy({ it.modified }, { it.name })), cutoff, previous)
}

internal fun prepare(resolver: ContentResolver, server: JSONObject, rules: List<Rule>, job: Job,
    onRetry: (Int) -> Unit = {}): List<Plan> {
    val device = retryIo(job, onRetry) { request(server, "device") }
    check(device.getString("device_id") == server.getString("device_id"))
    val history = device.getJSONObject("rules")
    val allowed = retryIo(job, onRetry) { destinations(server) }.associateBy { it.id }
    return rules.map { rule ->
        val dest = allowed[rule.destination] ?: throw PairProblem("Refresh destinations and edit ${rule.name}.")
        scan(resolver, rule.copy(label = dest.label), history.optLong(rule.id, 0), job)
    }
}

private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

internal fun transfer(open: (Source) -> java.io.InputStream?, server: JSONObject, plans: List<Plan>, job: Job,
    onRetry: (Int) -> Unit = {},
    progress: (String, Int, Long, Counts) -> Unit): Counts {
    var totals = Counts()
    var done = 0
    var sent = 0L
    val buffer = ByteArray(128 * 1024)
    for (plan in plans) {
        var offset = 0
        var checkpoint = plan.previous
        do {
            job.ensureActive()
            val end = minOf(offset + 500, plan.files.size)
            val part = plan.files.subList(offset, end)
            // Never confirm a timestamp whose remaining files are in a later batch.
            val through = if (end == plan.files.size) plan.cutoff
                else maxOf(checkpoint, plan.files[end].modified - 1)
            val rows = JSONArray()
            part.forEach { rows.put(JSONObject().put("name", it.name).put("size", it.size)
                .put("modified_ms", it.modified)) }
            val batchStart = done
            val uploadedNames = mutableSetOf<String>()
            var confirming = false
            val counts = retryIo(job, onRetry) {
                // A lost completion reply is ambiguous. Only a strictly newer checkpoint
                // proves that this batch was committed, especially for tied timestamps.
                if (confirming && through > checkpoint) {
                    val device = request(server, "device")
                    check(device.getString("device_id") == server.getString("device_id"))
                    val saved = device.getJSONObject("rules").optLong(plan.rule.id, 0)
                    if (saved == through) return@retryIo Counts(uploadedNames.size, part.size - uploadedNames.size)
                    if (saved > through) throw PairProblem("Backup history changed. Review this rule again.")
                }
                confirming = false
                done = batchStart
                progress("Checking ${plan.rule.name}", done, sent, totals)
                val batch = request(server, "files/check", JSONObject().put("rule_id", plan.rule.id)
                    .put("destination_id", plan.rule.destination).put("through_ms", through).put("files", rows))
                val key = batch.getString("batch_id")
                val statuses = batch.getJSONObject("files")
                for (file in part) {
                    job.ensureActive()
                    when (statuses.getString(file.name)) {
                        "exists" -> Unit
                        "upload" -> {
                            val endpoint = "files/upload?batch_id=${encode(key)}&name=${encode(file.name)}"
                            progress(file.name, done, sent, totals)
                            val result = open(file)?.use { input ->
                                request(server, endpoint, size = file.size) { out ->
                                    var remaining = file.size
                                    var last = System.nanoTime()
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
                                            progress(file.name, done, sent, totals)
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
                progress("Confirming ${plan.rule.name}", done, sent, totals)
                confirming = true
                val confirmation = request(server, "backup/complete", JSONObject().put("batch_id", key))
                val uploaded = confirmation.getInt("uploaded")
                val skipped = confirmation.getInt("skipped")
                check(confirmation.getLong("through_ms") == through && uploaded + skipped == part.size)
                check(uploaded in 0..part.size && skipped in 0..part.size && uploaded <= uploadedNames.size)
                Counts(uploadedNames.size, part.size - uploadedNames.size)
            }
            totals = Counts(totals.uploaded + counts.uploaded, totals.skipped + counts.skipped)
            checkpoint = through
            offset = end
        } while (offset < plan.files.size)
    }
    return totals
}
