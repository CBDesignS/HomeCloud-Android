package com.cbdesigns.homecloud

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.semantics.*
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

@Composable
private fun details(file: Entry): String {
    val date = Instant.ofEpochMilli(file.modified).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("d MMM yyyy • HH:mm"))
    return Formatter.formatFileSize(LocalContext.current, file.size) + "  •  " + date
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Library(dest: Destination, client: LibraryClient, restore: Restore, close: () -> Unit) {
    var selecting by remember { mutableStateOf(false) }
    val picked = remember { mutableStateListOf<Entry>() }
    fun clearSelection() { picked.clear(); selecting = false }
    var grid by rememberSaveable { mutableStateOf(true) }
    var order by rememberSaveable { mutableStateOf("date") }
    var selected by remember { mutableStateOf<Entry?>(null) }
    var result by remember { mutableStateOf<Page?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var offset by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    val scroll = rememberLazyGridState()
    fun reload() { clearSelection(); offset = 0; refresh++ }
    BackHandler { if (selected != null) selected = null else if (selecting) clearSelection() else close() }
    LaunchedEffect(order, offset, refresh) {
        loading = true
        error = null
        if (offset == 0) {
            result = null
            scroll.scrollToItem(0)
        }
        try {
            val next = withContext(Dispatchers.IO) { client.page(dest.id, order, offset) }
            result = if (offset == 0) next else {
                val merged = result.orEmptyFiles() + next.files
                if (next.total != result?.total || merged.distinctBy { it.name }.size != merged.size)
                    throw PairProblem("Folder changed. Refresh to see the latest files.")
                next.copy(files = merged)
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            result = null
            error = when {
                e is PairProblem && e.detail.contains("404") -> "Browsing needs the HomeCloud Docker update. Backups still work."
                e is PairProblem -> e.detail
                else -> "Could not read this destination. Check Wi-Fi and the NAS."
            }
        } finally { loading = false }
    }
    val open = selected
    if (open != null) {
        Viewer(open, client, { restore.review(client, listOf(open), dest.id) }) { selected = null }
        return
    }
    Scaffold { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ if (selecting) clearSelection() else close() }, Modifier.semantics { contentDescription = if (selecting) "Exit selection" else "Back" }) { Glyph(Mark.Back) }
                Text(if (selecting) "${picked.size} selected" else dest.label, Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (selecting) TextButton({ clearSelection() }) { Text("Cancel") }
            }
            if (!selecting) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    result?.let { Note("${it.total} ${if (it.total.toLong() == 1L) "file" else "files"} · " + Formatter.formatFileSize(LocalContext.current, it.bytes)) }
                }
                TextButton({ selecting = true }, enabled = !result?.files.isNullOrEmpty()) { Text("Select") }
                TextButton({ reload() }, enabled = !loading) { Text("Refresh") }
            }
            val data = result
            if (selecting) Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({
                    if (picked.size == data?.files?.size) picked.clear()
                    else { picked.clear(); picked.addAll(data.orEmptyFiles()) }
                }, Modifier.weight(1f)) { Text(if (picked.size == data?.files?.size) "Clear" else "Select loaded") }
                Button({ restore.review(client, picked.toList(), dest.id) }, enabled = picked.isNotEmpty()) {
                    Text("Save or restore")
                }
            } else Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ order = if (order == "date") "name" else "date"; offset = 0 }) {
                    Text(if (order == "date") "Date ↓" else "Name ↑")
                }
                TextButton({ grid = !grid }) { Text(if (grid) "List" else "Grid") }
            }
            Spacer(Modifier.height(10.dp))
            PullToRefreshBox(loading && offset == 0, { if (!selecting) reload() }, Modifier.fillMaxSize()) {
                LazyVerticalGrid(if (grid) GridCells.Adaptive(106.dp) else GridCells.Fixed(1),
                    state = scroll, modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 30.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (error != null || data?.total == 0) item(span = { GridItemSpan(maxLineSpan) }) {
                        Panel { Item(Mark.Folder, if (error == null) "No files yet" else "Folder unavailable",
                            error ?: "Files saved directly in this destination will appear here.") }
                    }
                    items(data.orEmptyFiles(), key = { it.name }) { file ->
                        val marked = file in picked
                        val tile = Modifier.clip(RoundedCornerShape(16.dp))
                            .border(if (marked) 2.dp else 1.dp, if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .semantics { if (selecting) this.selected = marked }
                            .clickable(onClickLabel = if (!selecting) "Preview" else if (marked) "Deselect" else "Select") {
                                if (!selecting) selected = file
                                else if (marked) picked.remove(file) else picked.add(file)
                            }
                        Box {
                        if (grid) Column(tile) {
                            Artwork(file, client, false, Modifier.fillMaxWidth().aspectRatio(1f))
                            Text(file.name, Modifier.padding(8.dp), fontSize = 12.sp, minLines = 2, maxLines = 2,
                                lineHeight = 16.sp, overflow = TextOverflow.Ellipsis)
                        } else Row(tile.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Artwork(file, client, false, Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)))
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(file.name, fontWeight = FontWeight.SemiBold)
                                Note(details(file))
                            }
                        }
                        if (selecting) Checkbox(marked, null, Modifier.align(Alignment.TopEnd)
                            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp)).padding(4.dp))
                        }
                    }
                    if (data != null && data.files.size < data.total) item(span = { GridItemSpan(maxLineSpan) }) {
                        OutlinedButton({ offset = data.files.size }, enabled = !loading) {
                            Text(if (loading) "Loading…" else "Load more")
                        }
                    }
                }
            }
        }
    }
}

private fun Page?.orEmptyFiles() = this?.files.orEmpty()

@Composable
private fun Artwork(file: Entry, client: LibraryClient, large: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.background(if (large) Color.Black else colors.primaryContainer), contentAlignment = Alignment.Center) {
        if (file.kind == "file") {
            Text(if (large) "Preview unavailable for this file type" else file.name.substringAfterLast('.', "File").take(8).uppercase(),
                color = if (large) Color.White else colors.onPrimaryContainer)
        } else {
            var bitmap by remember(file, large) { mutableStateOf<ImageBitmap?>(null) }
            var failed by remember(file, large) { mutableStateOf(false) }
            LaunchedEffect(file, large) {
                try {
                    bitmap = withContext(Dispatchers.IO) { client.image(file, large)?.asImageBitmap() }
                    failed = bitmap == null
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { failed = true }
            }
            val image = bitmap
            if (image != null) Image(image, file.name, Modifier.fillMaxSize(),
                contentScale = if (large) ContentScale.Fit else ContentScale.Crop)
            else if (!failed) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            else if (large) Text("Preview unavailable. Refresh the folder.", color = Color.White)
            else Glyph(Mark.Photo, colors.onPrimaryContainer)
            if (file.kind == "video") Text("▶", Modifier.background(Color.Black.copy(alpha = .6f),
                RoundedCornerShape(30.dp)).padding(10.dp), color = Color.White)
        }
    }
}

@Composable
private fun Viewer(file: Entry, client: LibraryClient, save: () -> Unit, close: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().background(Color.Black)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(close, Modifier.semantics { contentDescription = "Close preview" }) { Glyph(Mark.Back, Color.White) }
            Text(file.name, color = Color.White, modifier = Modifier.weight(1f).padding(10.dp))
        }
        val area = Modifier.fillMaxWidth().weight(1f)
        if (file.kind == "video") Movie(file, client, area)
        else Artwork(file, client, true, area)
        Text(details(file), Modifier.padding(horizontal = 18.dp, vertical = 8.dp), color = Color.White)
        Button(save, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { Text("Save or restore") }
    }
}
