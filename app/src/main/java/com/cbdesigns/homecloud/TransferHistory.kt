package com.cbdesigns.homecloud

import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

internal data class RuleTotal(val id: String, val title: String, val uploaded: Int = 0,
    val identical: Int = 0, val conflicts: Int = 0, val bytes: Long = 0, val error: String = "")

internal data class FileResult(val ruleId: String, val name: String, val size: Long,
    val modified: Long, val outcome: String, val conflict: Boolean)

internal data class ActivityRecord(val text: String, val at: Long = 0, val trigger: String = "",
    val totals: List<RuleTotal> = emptyList(), val key: String = "", val detailLost: Boolean = false) {
    fun json(): JSONObject = JSONObject().put("text", text).put("at", at).put("trigger", trigger)
        .put("key", key).put("lost", detailLost).put("rules", JSONArray().also { rows ->
            totals.forEach { r ->
                rows.put(JSONArray().put(r.id).put(r.title).put(r.uploaded).put(r.identical)
                    .put(r.conflicts).put(r.bytes).put(r.error))
            }
        })
}

internal fun readActivity(encoded: String): List<ActivityRecord> {
    val entries = JSONArray(encoded)
    return List(minOf(entries.length(), ACTIVITY_LIMIT)) { index ->
        val item = entries.optJSONObject(index) ?: return@List ActivityRecord(entries.getString(index))
        val rows = item.getJSONArray("rules")
        val totals = List(rows.length()) { i ->
            val r = rows.getJSONArray(i)
            RuleTotal(r.getString(0), r.getString(1), r.getInt(2), r.getInt(3), r.getInt(4),
                r.getLong(5), r.getString(6))
        }
        ActivityRecord(item.getString("text"), item.getLong("at"), item.getString("trigger"),
            totals, item.optString("key"), item.optBoolean("lost"))
    }
}

// Each transfer has one writer. A retry only contributes results after batch confirmation.
internal class TransferHistory(val trigger: String) {
    private val rules = linkedMapOf<String, RuleTotal>()
    private val rows = mutableListOf<FileResult>()
    private var current: FileResult? = null
    private var active: String? = null

    fun start(rule: Rule) {
        active = rule.id
        rules.getOrPut(rule.id) { RuleTotal(rule.id, rule.name + " → " + rule.targetLabel()) }
    }

    fun checking(rule: Rule, file: Source?) {
        current = file?.let { FileResult(rule.id, it.name, it.size, it.modified, "Unconfirmed", false) }
    }

    fun confirm(rule: Rule, files: List<Source>, uploaded: Set<String>, conflicts: Set<String>) {
        start(rule)
        val total = rules.getValue(rule.id)
        var bytes = 0L
        for (file in files) {
            val sent = file.name in uploaded
            if (sent) bytes += file.size
            rows.add(FileResult(rule.id, file.name, file.size, file.modified,
                if (sent) "Uploaded" else "Identical", file.name in conflicts))
        }
        rules[rule.id] = total.copy(uploaded = total.uploaded + uploaded.size,
            identical = total.identical + files.size - uploaded.size,
            conflicts = total.conflicts + conflicts.size, bytes = total.bytes + bytes)
        current = null
    }

    fun finishRule() { active = null; current = null }

    fun interrupted(reason: String) {
        current?.let { rows.add(it) }
        active?.let { id -> rules[id]?.let { rules[id] = it.copy(error = reason) } }
        finishRule()
    }

    fun restoreResults(results: List<FileResult>) {
        rows.addAll(results)
    }

    fun snapshot(directory: File): ActivityRecord {
        val key = if (rows.isEmpty()) "" else runCatching { writeDetails(directory, rows) }.getOrDefault("")
        return ActivityRecord("", System.currentTimeMillis(), trigger, rules.values.toList(), key,
            rows.isNotEmpty() && key.isEmpty())
    }
}

private fun detailFile(directory: File, key: String): File {
    require(UUID.fromString(key).toString() == key)
    return File(directory, "$key.gz")
}

// Store compressed file metadata separately so opening Home never loads a large file list.
private fun writeDetails(directory: File, rows: List<FileResult>): String {
    directory.mkdirs()
    val key = UUID.randomUUID().toString()
    val path = detailFile(directory, key)
    try {
        DataOutputStream(GZIPOutputStream(path.outputStream().buffered()).buffered()).use { out ->
            out.writeInt(rows.size)
            for (file in rows) {
                out.writeUTF(file.ruleId)
                out.writeUTF(file.name)
                out.writeLong(file.size)
                out.writeLong(file.modified)
                out.writeUTF(file.outcome)
                out.writeBoolean(file.conflict)
            }
        }
    } catch (e: Exception) {
        path.delete()
        throw e
    }
    return key
}

internal fun readDetails(directory: File, key: String): List<FileResult> {
    if (key.isEmpty()) return emptyList()
    return DataInputStream(GZIPInputStream(detailFile(directory, key).inputStream().buffered()).buffered()).use { input ->
        val count = input.readInt()
        val rows = mutableListOf<FileResult>()
        repeat(count) {
            rows.add(FileResult(input.readUTF(), input.readUTF(), input.readLong(), input.readLong(),
                input.readUTF(), input.readBoolean()))
        }
        rows
    }
}

internal fun deleteDetails(directory: File, entries: List<ActivityRecord>) {
    for (entry in entries) if (entry.key.isNotEmpty()) runCatching { detailFile(directory, entry.key).delete() }
}

internal fun matchingFiles(rows: List<FileResult>, rule: String?, filter: String, query: String) =
    rows.filter { (rule == null || it.ruleId == rule) && it.name.contains(query.trim(), ignoreCase = true) &&
        when (filter) {
            "All files" -> true
            "Conflicts" -> it.conflict
            else -> it.outcome == filter
        }
    }
