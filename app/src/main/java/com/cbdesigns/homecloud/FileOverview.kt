package com.cbdesigns.homecloud

import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val ACTIVITY_LIMIT = 40
internal const val RECENT_ACTIVITY = 5

internal fun <T> retainedActivity(log: List<T>, keep: Int): List<T> {
    require(keep == 0 || keep == RECENT_ACTIVITY)
    return log.take(keep)
}

internal data class Volume(val capacity: Long, val available: Long)
internal fun volumeOrNull(capacity: Long, available: Long) =
    if (capacity > 0L && available in 0L..capacity) Volume(capacity, available) else null

internal val sorts = listOf("Newest", "Oldest", "Name A–Z", "Name Z–A", "Largest", "Smallest")
internal val types = listOf("All files", "Photos", "Videos", "Audio", "Other files", "Possible copies")
private val audio = setOf("mp3", "aac", "m4a", "ogg", "opus", "wav", "flac", "wma", "aiff")
private val alternate = Regex(""" \(HomeCloud [0-9a-f]{16}\)(?=\.[^.]+$|$)""", RegexOption.IGNORE_CASE)
private val copyNumber = Regex("""(?: \(\d+\)| - copy(?: \(\d+\))?|~\d+)(?=\.[^.]+$|$)""", RegexOption.IGNORE_CASE)

private fun possibleCopies(files: List<Entry>): Set<String> {
    val names = files.mapTo(hashSetOf()) { it.name }
    val groups = hashMapOf<Pair<String, Long>, String>()
    val matches = hashSetOf<String>()
    for (file in files) {
        val base = file.name.replace(alternate, "")
        if (base != file.name && base in names) {
            matches.add(base)
            matches.add(file.name)
        }
        val key = base.replace(copyNumber, "").lowercase(Locale.ROOT) to file.size
        val previous = groups.put(key, file.name)
        if (previous != null) {
            matches.add(previous)
            matches.add(file.name)
        }
    }
    return matches
}

internal fun filterFiles(files: List<Entry>, search: String, type: String, sort: String): List<Entry> {
    val possible = if (type == "Possible copies") possibleCopies(files) else emptySet()
    val needle = search.trim()
    val matches = files.filter {
        it.name.substringAfterLast('/').contains(needle, ignoreCase = true) && when (type) {
            "All files" -> true
            "Possible copies" -> it.name in possible
            "Photos" -> it.kind == "image"
            "Videos" -> it.kind == "video"
            "Audio" -> it.kind == "file" && it.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in audio
            else -> it.kind == "file" && it.name.substringAfterLast('.', "").lowercase(Locale.ROOT) !in audio
        }
    }
    val name = compareBy<Entry, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.name }
    return matches.sortedWith(when (sort) {
        "Largest" -> compareByDescending<Entry> { it.size }.then(name)
        "Smallest" -> compareBy<Entry> { it.size }.then(name)
        "Name A–Z" -> name
        "Name Z–A" -> name.reversed()
        "Oldest" -> compareBy<Entry> { it.modified }.then(name)
        else -> compareByDescending<Entry> { it.modified }.then(name)
    })
}

// Fetch only directory metadata. Normal browsing remains paginated.
internal suspend fun loadListing(first: Page, complete: Boolean, page: (Int) -> Page): Page {
    if (first.files.size >= first.total) return first
    val files = first.files.toMutableList()
    val names = files.mapTo(hashSetOf()) { it.name }
    do {
        currentCoroutineContext().ensureActive()
        val next = page(files.size)
        if (next.total != first.total || next.bytes != first.bytes || next.files.isEmpty() ||
            next.files.any { !names.add(it.name) } || files.size + next.files.size > first.total)
            throw PairProblem("Folder changed. Refresh to see the latest files.")
        files.addAll(next.files)
    } while (complete && files.size < first.total)
    return first.copy(files = files)
}
