package com.cbdesigns.homecloud

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
internal fun CopyReview(folders: List<Destination>, client: LibraryClient, close: (Boolean) -> Unit) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatFileSize(context, bytes)
    val scope = rememberCoroutineScope()
    val scroll = rememberLazyListState()
    var roots by remember { mutableStateOf(emptySet<String>()) }
    var scan by remember { mutableStateOf<Job?>(null) }
    var status by remember { mutableStateOf("") }
    var report by remember { mutableStateOf<CopyReport?>(null) }
    var chosen by remember { mutableStateOf(emptySet<CopyFile>()) }
    var info by remember { mutableStateOf<Entry?>(null) }
    var comparison by remember { mutableStateOf<Pair<CopyFile, CopyFile>?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var changed by remember { mutableStateOf(false) }
    var variants by remember { mutableStateOf(false) }
    val result = report
    val busy = moving || scan != null
    fun back() {
        if (moving) return
        if (scan != null) { scan?.cancel(); status = "Stopping after the current request"; return }
        if (result == null) { close(changed); return }
        report = null
        chosen = emptySet()
        status = ""
        variants = false
        scope.launch { scroll.scrollToItem(0) }
    }
    BackHandler { back() }
    fun start() {
        val selected = folders.filter { it.id in roots }
        scan = scope.launch {
            try {
                status = "Reading folder listings"
                val answer = withContext(Dispatchers.IO) {
                    val rows = ArrayList<CopyFile>()
                    for (dest in selected) {
                        ensureActive()
                        status = "Reading " + dest.label
                        val page = client.index(dest.id, "", currentCoroutineContext().job)
                        if (rows.size + page.files.size > 25000)
                            throw PairProblem("Choose fewer folders. A scan supports up to 25,000 files.")
                        rows.addAll(page.files.map { CopyFile(dest, it) })
                    }
                    compareFiles(rows, client::compareCopies) { done, total ->
                        status = "Checking matching sizes  $done of $total"
                    }
                }
                status = ""
                report = answer
                scroll.scrollToItem(0)
            } catch (e: CancellationException) {
                status = "Scan stopped"
                throw e
            } catch (e: Exception) {
                status = (e as? PairProblem)?.detail ?: "Scan incomplete. Check Wi-Fi and folder access, then try again."
            } finally { scan = null }
        }
    }
    val bytes = chosen.sumOf { it.file.size }
    Scaffold { insets ->
        Column(Modifier.padding(insets).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ back() }, enabled = !moving) {
                    Text(if (scan != null) "Stop" else if (result == null) "Back" else "Folders")
                }
                Text("Duplicate files", style = MaterialTheme.typography.titleLarge)
            }
            if (status.isNotEmpty()) Note(status)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(Modifier.weight(1f), state = scroll, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (result == null) {
                    item {
                        Text("Choose NAS folders", style = MaterialTheme.typography.titleMedium)
                        Note("Include permitted subfolders. The NAS checks matching sizes with SHA-256. Empty files are skipped. Nothing moves during a scan.")
                    }
                    items(folders) { dest ->
                        Panel {
                            Item(Mark.Folder, dest.label, when {
                                dest.access?.readable == false -> "Unavailable"
                                dest.bin == null -> "Compare only"
                                else -> "Recycle bin available"
                            }) {
                                Checkbox(dest.id in roots, {
                                    roots = if (it) roots + dest.id else roots - dest.id
                                }, enabled = !busy && dest.access?.readable != false)
                            }
                        }
                    }
                } else {
                    item {
                        Text(size(result.exact.sumOf { it.savings }) + " potential savings",
                            style = MaterialTheme.typography.headlineSmall)
                        Note("Files listed " + result.count + "  ·  Compared " + result.compared +
                            "  ·  Cached hashes " + result.cached)
                        Note("Estimates use file sizes. Space is released only after bin contents expire or are permanently removed.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!variants, { variants = false }, { Text("Exact (" + result.exact.size + ")") })
                            FilterChip(variants, { variants = true }, { Text("Review (" + result.variants.size + ")") })
                        }
                        if (variants) Note("Similar media names with different content. Compare details for possible edits or metadata differences. Review only.")
                        else Note("Keep at least one copy in each group. Suggestions favour protected folders, original names and earlier modification dates. Tap a file for details.")
                    }
                    if (variants) {
                        if (result.variants.isEmpty()) item { Text("No matching names with different contents.") }
                        result.variants.forEachIndexed { index, rows ->
                            item { Heading("Review group " + (index + 1)) }
                            itemsIndexed(rows) { pos, row ->
                                CopyRow(row, client, if (pos == 0) "Reference" else "Review only", { info = row.file })
                                if (pos > 0) TextButton({ comparison = rows.first() to row }) { Text("Compare with reference") }
                            }
                        }
                    } else {
                        if (result.exact.isEmpty()) item { Text("No exact duplicates found.") }
                        result.exact.forEachIndexed { index, group ->
                            val keep = group.rows.first { it !in chosen }
                            val last = group.rows.size <= chosen.size + 1 && group.rows.count { it !in chosen } == 1
                            item { Heading("Group " + (index + 1) + "  ·  " + group.rows.size + " copies  ·  " + size(group.savings)) }
                            items(group.rows) { row ->
                                val selected = row in chosen
                                val label = when {
                                    selected -> "Selected for recycling"
                                    row.dest.bin == null -> "Keep · compare only"
                                    row == keep && row == group.rows.first() -> "Suggested keep"
                                    row == keep -> "Keep"
                                    else -> "Identical copy"
                                }
                                CopyRow(row, client, label, { info = row.file }) {
                                    if (row.dest.bin != null) Checkbox(selected, {
                                        chosen = if (it) chosen + row else chosen - row
                                    }, enabled = !moving && (selected || (!last && chosen.size < 25)))
                                }
                            }
                        }
                    }
                }
            }
            if (result == null) Button({ start() }, Modifier.fillMaxWidth(), enabled = roots.isNotEmpty() && !busy) {
                Text("Scan selected folders")
            } else if (!variants) {
                Note("Select up to 25 files. Nothing is preselected.")
                Button({ confirm = true }, Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty() && !busy) {
                    Text("Review selection (" + chosen.size + ")  ·  " + size(bytes))
                }
            }
        }
    }
    comparison?.let { CompareDetails(client, it.first, it.second) { comparison = null } }
    info?.let { MediaInfo(it, client) { info = null } }
    if (confirm && result != null) {
        val plan = cleanupPlan(result.exact, chosen)
        AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Move selected copies to the bin?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("The NAS rechecks each pair. Recycled files are excluded from future backups until restored or allowed again.")
                    for ((row, keep) in plan) {
                        Text("Recycle  " + row.path, fontWeight = FontWeight.Bold)
                        Text("Keep  " + keep.path)
                        Note("Retention  " + row.dest.bin!!.days + " days")
                    }
                }
            }, dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
            confirmButton = { TextButton({
                confirm = false
                moving = true
                changed = true
                scope.launch {
                    var moved = 0
                    try {
                        for ((row, keep) in plan) {
                            ensureActive()
                            status = "Rechecking pair " + (moved + 1) + " of " + plan.size
                            withContext(Dispatchers.IO) { client.recycleCopy(row, keep) }
                            moved++
                        }
                        status = "Moved $moved to the recycle bin. Scan again for updated totals."
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        status = "Confirmed $moved of " + plan.size + ". " +
                            ((e as? PairProblem)?.detail ?: "Check the recycle bin and scan again.")
                    } finally {
                        moving = false
                        report = null
                        chosen = emptySet()
                        variants = false
                    }
                }
            }) { Text("Move to bin") } })
    }
}

@Composable
private fun CopyRow(row: CopyFile, client: LibraryClient, label: String, open: () -> Unit,
    action: @Composable () -> Unit = {}) {
    Panel {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(onClick = open), verticalAlignment = Alignment.CenterVertically) {
                Artwork(row.file, client, false, Modifier.size(64.dp))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(label, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text(row.path)
                    Text(details(row.file), style = MaterialTheme.typography.bodySmall)
                }
            }
            action()
        }
    }
}

@Composable
private fun CompareDetails(client: LibraryClient, left: CopyFile, right: CopyFile, close: () -> Unit) {
    val pair = listOf(left, right)
    var fields by remember(left, right) { mutableStateOf<List<Map<String, String>>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var locations by remember { mutableStateOf(false) }
    LaunchedEffect(left, right, locations) {
        fields = null
        failed = false
        try {
            fields = withContext(Dispatchers.IO) {
                pair.map { row ->
                    val result = client.metadata(row.file).toMap().toMutableMap()
                    if (locations) result["Coordinates"] = client.coordinates(row.file) ?: "Unavailable"
                    result
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    AlertDialog(onDismissRequest = close, title = { Text("Compare media") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in pair) Column(Modifier.weight(1f)) {
                    Artwork(row.file, client, false, Modifier.fillMaxWidth().height(110.dp))
                    Text(row.path, fontWeight = FontWeight.Bold)
                    Text(details(row.file))
                    Text(row.file.size.toString() + " bytes")
                }
            }
            if (failed) Note("Some details could not be read. Check the individual files.")
            else if (fields == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            fields?.let { data ->
                val keys = (data[0].keys + data[1].keys).filter { data[0][it] != data[1][it] }
                if (keys.isEmpty()) Note("No differences in the displayed metadata. The file contents still differ.")
                for (key in keys) {
                    Text(key, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (map in data) Text(map[key] ?: "Unavailable", Modifier.weight(1f))
                    }
                }
                if (!locations) TextButton({ locations = true }) { Text("Include location comparison") }
            }
        }
    }, confirmButton = { TextButton(close) { Text("Close") } })
}
