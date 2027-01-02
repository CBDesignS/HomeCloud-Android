package com.cbdesigns.homecloud

import android.media.MediaMetadataRetriever as Meta
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

internal fun crumbs(folder: String): List<String> {
    val parts = mutableListOf("")
    if (folder.isNotEmpty()) for (leaf in folder.split('/')) parts.add(relativeFile(parts.last(), leaf))
    return parts
}

internal fun timelineGroups(files: List<Entry>, zone: ZoneId = ZoneId.systemDefault()): Map<YearMonth, List<Entry>> =
    files.filter { it.kind == "image" || it.kind == "video" }.sortedByDescending { it.modified }
        .groupBy { YearMonth.from(Instant.ofEpochMilli(it.modified).atZone(zone)) }

// Read bounded blocks so a malformed or incomplete response cannot build an
// arbitrarily long line before the listing limits are checked.
internal fun indexLines(input: java.io.Reader, job: Job): Sequence<String> = sequence {
    val block = CharArray(8192)
    val line = StringBuilder()
    var units = 0L
    while (true) {
        job.ensureActive()
        val length = input.read(block)
        if (length < 0) break
        units += length
        if (length == 0 || units > 24L * 1024 * 1024)
            throw PairProblem("Large listing. Choose a smaller folder.")
        for (i in 0 until length) {
            val c = block[i]
            if (c == '\n') {
                yield(line.toString().removeSuffix("\r"))
                line.setLength(0)
            } else {
                if (line.length >= 16384) throw PairProblem("Large listing. Choose a smaller folder.")
                line.append(c)
            }
        }
    }
    if (line.isNotEmpty()) yield(line.toString())
}

internal fun readMediaIndex(server: JSONObject, id: String, folder: String, job: Job): Page {
    require(validFolder(folder))
    val base = "destination_id=" + encoded(id)
    return connected(server, "files/index?$base&folder=" + encoded(folder)) { http ->
        http.readTimeout = 30000
        when (http.responseCode) {
            404 -> throw PairProblem("Update HomeCloud Docker to v0.2.12 to search subfolders.")
            403 -> throw PairProblem("Check folder access under Devices on the NAS.")
            200 -> check(http.contentType?.startsWith("application/x-ndjson") == true)
            else -> throw PairProblem("Cannot scan this folder. Refresh and check the NAS.")
        }
        val files = ArrayList<Entry>()
        val seen = HashSet<String>()
        var folderCount: Int? = null
        var bytes = 0L
        http.inputStream.reader(Charsets.UTF_8).use { input ->
            for (line in indexLines(input, job)) {
                job.ensureActive()
                val row = JSONObject(line)
                check(folderCount == null)
                if (row.has("error")) throw PairProblem(if (row.optString("error") == "limit")
                    "Too many entries. Choose a smaller folder." else "Some folders were unavailable. Refresh and try again.")
                if (row.has("total")) {
                    check(row.getInt("total") == files.size)
                    folderCount = row.getInt("folders")
                    continue
                }
                val parent = row.getString("folder")
                check(folder.isEmpty() || parent == folder || parent.startsWith("$folder/"))
                val leaf = row.getString("name")
                val name = relativeFile(parent, leaf)
                val version = row.getString("version")
                val size = row.getLong("size")
                check(files.size < 25000 && seen.add(name) && size >= 0)
                bytes = Math.addExact(bytes, size)
                val query = "$base&folder=" + encoded(parent) + "&name=" + encoded(leaf) + "&version=" + encoded(version)
                files.add(Entry(name, row.getString("kind"), size, row.getLong("modified_ms"), version, query))
            }
        }
        Page(files, files.size, bytes, nestedCount = checkNotNull(folderCount))
    }
}

internal fun photoDetails(row: JSONObject): List<Pair<String, String>> = buildList {
    add("Resolution" to ("${row.getInt("width")} × ${row.getInt("height")} px"))
    add("Format" to row.getString("format"))
    for ((field, title) in listOf("taken" to "Date taken", "make" to "Manufacturer", "model" to "Camera",
        "lens" to "Lens", "iso" to "ISO", "aperture" to "Aperture", "exposure" to "Exposure", "focal" to "Focal length")) {
        val value = row.optString(field)
        if (value.isBlank()) continue
        add(title to when (field) {
            "taken" -> runCatching {
                java.time.LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss"))
                    .format(DateTimeFormatter.ofPattern("d MMM yyyy • HH:mm:ss"))
            }.getOrDefault(value)
            "aperture" -> "f/$value"
            "exposure" -> "$value s"
            "focal" -> "$value mm"
            else -> value
        })
    }
}

internal fun videoDetails(get: (Int) -> String?): List<Pair<String, String>> = buildList {
    val width = get(Meta.METADATA_KEY_VIDEO_WIDTH)
    val height = get(Meta.METADATA_KEY_VIDEO_HEIGHT)
    val rotated = get(Meta.METADATA_KEY_VIDEO_ROTATION) in listOf("90", "270")
    if (width != null && height != null)
        add("Resolution" to if (rotated) "$height × $width px" else "$width × $height px")
    get(Meta.METADATA_KEY_DURATION)?.toLongOrNull()?.let {
        val seconds = it / 1000
        add("Duration" to String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60))
    }
    get(Meta.METADATA_KEY_DATE)?.let { add("Recorded" to it) }
    get(Meta.METADATA_KEY_MIMETYPE)?.let { add("Format" to it) }
}
