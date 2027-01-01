package com.cbdesigns.homecloud

import java.util.Base64
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.*
import org.json.JSONObject

internal fun coordinateText(lat: Double, lon: Double): String? =
    if (lat in -90.0..90.0 && lon in -180.0..180.0) String.format(Locale.ROOT, "%.6f, %.6f", lat, lon) else null

internal fun videoCoordinates(value: String?): String? {
    val match = Regex("""([+-][0-9]{2}(?:[.][0-9]+)?)([+-][0-9]{3}(?:[.][0-9]+)?)(?:[+-][0-9.]+)?/?""")
        .matchEntire(value?.trim() ?: return null) ?: return null
    return coordinateText(match.groupValues[1].toDouble(), match.groupValues[2].toDouble())
}

internal fun favouriteKey(owner: String, id: String, file: Entry): String {
    val key = listOf(owner, id, file.name, file.size, file.modified).joinToString("\u0000")
    return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(key.toByteArray()))
}

internal fun gallerySections(files: List<Entry>, period: String, zone: ZoneId = ZoneId.systemDefault()): Map<String, List<Entry>> {
    val formatter = DateTimeFormatter.ofPattern(when (period) {
        "Year" -> "yyyy"
        "Day" -> "EEE d MMM yyyy"
        else -> "MMMM yyyy"
    }).withZone(zone)
    return files.groupBy { formatter.format(Instant.ofEpochMilli(it.modified)) }
}

internal suspend fun exactCopies(files: List<Entry>, digest: (Entry) -> String,
    progress: (Int, Int) -> Unit): List<List<Entry>> {
    val candidates = files.filter { it.kind in setOf("image", "video") && it.size > 0 }
        .groupBy { it.size }.values.filter { it.size > 1 }.flatten()
    val groups = linkedMapOf<String, MutableList<Entry>>()
    for ((index, file) in candidates.withIndex()) {
        currentCoroutineContext().ensureActive()
        progress(index + 1, candidates.size)
        groups.getOrPut(digest(file)) { mutableListOf() }.add(file)
    }
    return groups.values.filter { it.size > 1 }
}

@Composable
internal fun GalleryMove(client: LibraryClient, dest: Destination, files: List<Entry>,
    cancel: () -> Unit, finish: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    var current by remember { mutableIntStateOf(0) }
    val busy = current > 0
    AlertDialog(onDismissRequest = { if (!busy) cancel() },
        title = { Text("Move ${files.size} NAS files to bin?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${dest.label} · Phone copies stay in place. Bin copies expire in ${dest.bin?.days} days. Matching uploads will be skipped.")
                if (busy) Text("Checking file $current of ${files.size}")
                files.forEach { Text(it.name) }
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                current = 1
                scope.launch {
                    val moved = moveGalleryFiles(client, dest.id, files) { current = it }
                    finish(moved)
                }
            }) { Text("Move to bin") }
        },
        dismissButton = { TextButton(cancel, enabled = !busy) { Text("Cancel") } })
}

internal suspend fun moveGalleryFiles(client: LibraryClient, id: String, files: List<Entry>,
    progress: (Int) -> Unit): Int {
    require(files.size in 2..25 && files.map { it.name }.distinct().size == files.size)
    var moved = 0
    for (file in files) {
        currentCoroutineContext().ensureActive()
        progress(moved + 1)
        try {
            withContext(Dispatchers.IO) {
                client.binCall(id, "move", JSONObject().put("name", file.name)
                    .put("version", file.version)).getString("id")
            }
            moved++
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { break }
    }
    return moved
}
