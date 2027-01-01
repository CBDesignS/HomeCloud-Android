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
internal fun details(file: Entry): String {
    val date = Instant.ofEpochMilli(file.modified).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("d MMM yyyy • HH:mm"))
    return Formatter.formatFileSize(LocalContext.current, file.size) + "  •  " + date
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Library(dest: Destination, client: LibraryClient, restore: Restore, close: () -> Unit) {
    var folder by remember(dest.id) { mutableStateOf("") }
    key(folder) {
        FolderView(dest, client, restore, folder, { folder = it }) {
            if (folder.isEmpty()) close() else folder = folder.substringBeforeLast('/', "")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderView(dest: Destination, client: LibraryClient, restore: Restore, folder: String,
    enter: (String) -> Unit, close: () -> Unit) {
    var selecting by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Set<Entry>>(emptySet()) }
    var selectingAll by remember { mutableStateOf(false) }
    var selectionError by remember { mutableStateOf<String?>(null) }
    fun clearSelection() {
        selectingAll = false
        selectionError = null
        picked = emptySet()
        selecting = false
    }
    var grid by rememberSaveable { mutableStateOf(true) }
    var order by rememberSaveable { mutableStateOf(sorts.first()) }
    var type by rememberSaveable { mutableStateOf(types.first()) }
    var search by rememberSaveable { mutableStateOf("") }
    var recursive by rememberSaveable { mutableStateOf(false) }
    var timeline by rememberSaveable { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("gallery", android.content.Context.MODE_PRIVATE) }
    var edge by remember { mutableIntStateOf(prefs.getInt("edge", 106)) }
    var period by rememberSaveable { mutableStateOf("Month") }
    var favourites by rememberSaveable { mutableStateOf(false) }
    var stars by remember { mutableStateOf(prefs.getStringSet("stars", emptySet()).orEmpty().toSet()) }
    fun star(file: Entry) = favouriteKey(client.recoveryOwner, dest.id, file)
    var duplicates by remember { mutableStateOf(false) }
    var askScan by remember { mutableStateOf(false) }
    var scanProgress by remember { mutableStateOf("") }
    var matches by remember { mutableStateOf(emptyList<List<Entry>>()) }
    var multi by remember { mutableStateOf(emptyList<Entry>()) }
    var feedback by remember { mutableStateOf("") }
    var slide by remember { mutableStateOf(false) }
    val filtered = duplicates || favourites || recursive || timeline || search.isNotEmpty() || type != types.first() || order != sorts.first()
    var raw by remember { mutableStateOf<Page?>(null) }
    var selected by remember { mutableStateOf<Entry?>(null) }
    var result by remember { mutableStateOf<Page?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var offset by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    val scroll = rememberLazyGridState()
    fun reload() { clearSelection(); raw = null; result = null; offset = 0; refresh++ }
    BackHandler { if (selected != null) { slide = false; selected = null } else if (selecting) clearSelection() else close() }
    LaunchedEffect(order, type, search, offset, refresh, recursive, timeline, favourites, duplicates) {
        scanProgress = ""
        matches = emptyList()
        loading = true
        error = null
        if (offset == 0) {
            result = null
            scroll.scrollToItem(0)
        }
        try {
            val cached = raw?.takeIf { (it.nestedCount != null) == recursive }
            val (listing, visible) = withContext(Dispatchers.IO) {
                val first = cached ?: if (recursive) client.index(dest.id, folder, coroutineContext.job)
                    else client.page(dest.id, "date", 0, folder)
                val all = if (filtered || offset > 0)
                    loadListing(first, filtered) { client.page(dest.id, "date", it, folder) }
                else first
                val view = if (filtered) {
                    var files = filterFiles(all.files, search, type, if (timeline) "Newest" else order)
                        .let { rows -> if (timeline) rows.filter { it.kind == "image" || it.kind == "video" } else rows }
                    if (favourites) files = files.filter { star(it) in stars }
                    if (duplicates) {
                        val grouped = exactCopies(files, client::digest) { i, n ->
                            scanProgress = "Checking exact copies · $i of $n"
                        }
                        currentCoroutineContext().ensureActive()
                        matches = grouped
                        files = grouped.flatten()
                    }
                    all.copy(files = files, total = files.size, bytes = files.sumOf { it.size })
                } else all
                all to view
            }
            raw = listing
            result = visible
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            raw = null
            result = null
            error = when {
                e is PairProblem && e.detail.contains("404") -> "Browsing needs the HomeCloud Docker update. Backups still work."
                e is PairProblem -> e.detail
                else -> "Could not read this destination. Check Wi-Fi and the NAS."
            }
        } finally { loading = false }
    }
    LaunchedEffect(selectingAll) {
        if (!selectingAll) return@LaunchedEffect
        try {
            val current = result ?: return@LaunchedEffect
            // Filtered views are already complete. Only an unfiltered view can have more pages.
            val complete = withContext(Dispatchers.IO) {
                loadListing(current, true) { client.page(dest.id, "date", it, folder) }
            }
            if (!filtered) raw = complete
            result = complete
            picked = complete.files.toSet()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            selectionError = (e as? PairProblem)?.detail ?: "Could not select all files. Check Wi-Fi and refresh."
        } finally { selectingAll = false }
    }
    if (askScan) AlertDialog(onDismissRequest = { askScan = false },
        title = { Text("Find exact copies?") },
        text = { Text("Check photos and videos matching the current filters in this folder" +
            (if (recursive) " and permitted subfolders" else "") +
            ". The NAS reads same-sized candidates to compare SHA-256 checksums. Large videos can take time. Nothing is removed automatically.") },
        confirmButton = { TextButton({ askScan = false; duplicates = true; offset = 0; clearSelection() }) { Text("Compare files") } },
        dismissButton = { TextButton({ askScan = false }) { Text("Cancel") } })
    if (multi.isNotEmpty()) GalleryMove(client, dest, multi, { multi = emptyList() }) { moved ->
        feedback = if (moved == multi.size) "Moved $moved files to the bin."
            else "Confirmed $moved of ${multi.size}. Stopped at the first problem. Check the bin before retrying."
        multi = emptyList()
        reload()
    }
    var binOpen by remember { mutableStateOf(false) }
    var removal by remember { mutableStateOf<Entry?>(null) }
    if (dest.bin != null) {
        if (binOpen) {
            RecycleBin(client, dest, dest.bin) { binOpen = false; reload() }
            return
        }
        removal?.let { file ->
            MoveToBin(client, dest, file, dest.bin, { removal = null }) {
                removal = null
                selected = null
                reload()
            }
        }
    }
    val open = selected
    if (open != null) {
        val media = remember(result) { result.orEmptyFiles().filter { it.kind != "file" } }
        val position = media.indexOf(open)
        val photos = remember(media) { media.filter { it.kind == "image" } }
        val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        DisposableEffect(owner) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) slide = false
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
        val screen = androidx.compose.ui.platform.LocalView.current
        val playing = slide
        DisposableEffect(playing, screen) {
            val previous = screen.keepScreenOn
            if (slide) screen.keepScreenOn = true
            onDispose { if (playing) screen.keepScreenOn = previous }
        }
        LaunchedEffect(slide, open) {
            if (slide && photos.size > 1) {
                delay(5000)
                selected = photos[(photos.indexOf(open) + 1) % photos.size]
            }
        }
        fun exitViewer() {
            slide = false
            selected = null
            if (favourites && star(open) !in stars) reload()
        }
        key(open.query) {
            Viewer(open, client, { restore.review(client, listOf(open), dest.id) }, position, media.size,
                { slide = false; selected = media[it] }, if (recursive) ({
                    slide = false
                    val parent = open.name.substringBeforeLast('/', "")
                    selected = null
                    if (parent != folder) enter(parent) else {
                        recursive = false; timeline = false; search = ""; type = types.first(); offset = 0
                    }
                }) else null, if (dest.bin != null) ({ slide = false; removal = open }) else null,
                star(open) in stars, {
                    val key = star(open)
                    stars = if (key in stars) stars - key else stars + key
                    prefs.edit().putStringSet("stars", stars).apply()
                    if (favourites) exitViewer()
                }, slide, photos.size > 1, { slide = it }) { exitViewer() }
        }
        return
    }
    if (options) FileOptions(search, type, order, recursive, timeline, { options = false }) { term, group, sort, deep, months ->
        options = false
        if (search != term || type != group || order != sort || recursive != deep || timeline != months) {
            duplicates = false
            recursive = deep
            timeline = months
            search = term
            type = group
            order = sort
            offset = 0
            clearSelection()
        }
    }
    val months = remember(result, timeline, period) {
        if (timeline && !duplicates) gallerySections(result.orEmptyFiles(), period) else emptyMap()
    }
    if (info) raw?.let { FolderInfo(dest.label, folder, it) { info = false } }
    Scaffold { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ if (selecting) clearSelection() else close() }, Modifier.semantics { contentDescription = if (selecting) "Exit selection" else "Back" }) { Glyph(Mark.Back) }
                Text(if (selecting) "${picked.size} selected" else dest.label, Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!selecting) TextButton({ info = true }, enabled = raw != null && !loading) { Text("Folder info") }
                if (selecting) TextButton({ clearSelection() }) { Text("Cancel") }
            }
            if (dest.bin != null) {
                if (!selecting) TextButton({ binOpen = true }, Modifier.fillMaxWidth()) {
                    Text("Recycle bin · " + dest.label)
                } else if (picked.size > 1 && !selectingAll && !duplicates) {
                    TextButton({ multi = picked.toList() }, Modifier.fillMaxWidth(), enabled = picked.size <= 25) {
                        Text(if (picked.size <= 25) "Move ${picked.size} NAS files to bin" else "Choose up to 25 to recycle")
                    }
                } else if (picked.size == 1 && !selectingAll) {
                    TextButton({ removal = picked.singleOrNull() }, Modifier.fillMaxWidth()) {
                        Text("Move NAS file to bin", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (feedback.isNotEmpty()) TextButton({ feedback = "" }) { Text(feedback + "  ×") }
            if (!selecting) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(favourites, { favourites = !favourites; offset = 0; duplicates = false },
                    { Text("★ Favourites") }, enabled = !loading)
                FilterChip(duplicates, { if (duplicates) duplicates = false else askScan = true },
                    { Text(if (duplicates && loading) "Stop scan" else "Exact copies") }, enabled = duplicates || !loading)
                if (grid) AssistChip({
                    edge = when (edge) { 106 -> 156; 156 -> 76; else -> 106 }
                    prefs.edit().putInt("edge", edge).apply()
                }, { Text(when (edge) { 76 -> "Small tiles"; 156 -> "Large tiles"; else -> "Medium tiles" }) })
                if (!duplicates) AssistChip({
                    if (!timeline) { timeline = true; type = types.first(); offset = 0; period = "Month" }
                    else when (period) {
                        "Month" -> period = "Day"
                        "Day" -> period = "Year"
                        else -> timeline = false
                    }
                }, { Text(if (timeline) "Timeline · $period" else "Timeline") }, enabled = !loading)
            }
            if (!selecting && folder.isNotEmpty()) Breadcrumbs(dest.label, folder, enter)
            if (!selecting) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    result?.let {
                        val size = Formatter.formatFileSize(LocalContext.current, it.bytes)
                        val count = if (filtered) "${it.total} of ${raw?.total} files" else
                            "${it.total} " + if (it.total == 1) "file" else "files"
                        Note("$count · $size")
                    }
                }
                if (!recursive && !duplicates) TextButton({ selecting = true }, enabled = !loading && !result?.files.isNullOrEmpty()) { Text("Select") }
                TextButton({ reload() }, enabled = !loading) { Text("Refresh") }
            }
            val data = result
            if (!selecting) data?.volume?.let { volume ->
                val context = LocalContext.current
                val free = Formatter.formatFileSize(context, volume.available)
                val capacity = Formatter.formatFileSize(context, volume.capacity)
                Note("NAS volume · $free free of $capacity")
                LinearProgressIndicator(progress = { 1f - volume.available.toFloat() / volume.capacity },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
            }
            if (selecting) Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val all = data != null && picked.size == data.total
                    TextButton({
                        selectionError = null
                        if (all) picked = emptySet() else selectingAll = true
                    }, Modifier.weight(1f), enabled = !loading && !selectingAll && data != null) {
                        Text(when {
                            selectingAll -> "Loading…"
                            all -> "Clear selection"
                            filtered -> "Select all matching"
                            else -> "Select all (${data?.total ?: 0})"
                        })
                    }
                    Button({ restore.review(client, picked.toList(), dest.id) },
                        enabled = picked.isNotEmpty() && !loading && !selectingAll) { Text("Review files") }
                }
                selectionError?.let { Note(it) }
            } else Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ options = true }, Modifier.weight(1f)) {
                    Text(if (timeline) "Timeline · $type" else if (filtered) "$type · $order" else "Search & sort", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (filtered) TextButton({ duplicates = false; favourites = false; search = ""; type = types.first(); order = sorts.first(); recursive = false; timeline = false; offset = 0 }) { Text("Reset") }
                TextButton({ grid = !grid }) { Text(if (grid) "List" else "Grid") }
            }
            if (!selecting && search.isNotEmpty()) Text("Matching “$search”", maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (recursive) Note("Includes accessible subfolders • Open a file to see its folder")
            if (timeline) Note("Photos and videos by month modified")
            if (type == "Possible copies") Note("Similar names or conflict copies. Contents may differ.")
            if (loading && filtered) Note(scanProgress.ifBlank { "Reading folder details…" })
            if (duplicates && !loading && error == null) Note("${matches.size} exact match groups · Review before moving any copy.")
            Spacer(Modifier.height(10.dp))
            PullToRefreshBox(loading && offset == 0, { if (!selecting && !loading) reload() }, Modifier.fillMaxSize()) {
                LazyVerticalGrid(if (grid) GridCells.Adaptive(edge.dp) else GridCells.Fixed(1),
                    state = scroll, modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 30.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!recursive && !timeline && !duplicates && !favourites && !selecting && search.isEmpty() && type == types.first()) items(data?.folders.orEmpty(), key = { "folder:$it" },
                        span = { GridItemSpan(maxLineSpan) }) { child ->
                        Row(Modifier.fillMaxWidth().clickable { enter(child) }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Glyph(Mark.Folder)
                            Text(child.substringAfterLast('/'), Modifier.weight(1f).padding(horizontal = 12.dp))
                            Text("›")
                        }
                    }
                    if (error != null || data?.total == 0 && (duplicates || favourites || recursive || timeline || search.isNotEmpty() || type != types.first() || data.folders.isEmpty())) item(span = { GridItemSpan(maxLineSpan) }) {
                        Panel { Item(Mark.Folder, when {
                            error != null -> "Folder unavailable"
                            filtered -> "No matching files"
                            else -> "No files yet"
                        },
                            error ?: if (filtered) "Change the filters or tap Reset." else "Files saved directly in this destination will appear here.") }
                    }
                    fun androidx.compose.foundation.lazy.grid.LazyGridScope.tiles(rows: List<Entry>) {
                    items(rows, key = { it.name }, contentType = { "file" }) { file ->
                        val marked = file in picked
                        val tile = Modifier.clip(RoundedCornerShape(16.dp))
                            .border(if (marked) 2.dp else 1.dp, if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .semantics { if (selecting) this.selected = marked }
                            .clickable(onClickLabel = if (!selecting) "Preview" else if (marked) "Deselect" else "Select") {
                                if (!selecting) selected = file
                                else if (!selectingAll) picked = if (marked) picked - file else picked + file
                            }
                        Box {
                        if (grid) Column(tile) {
                            Artwork(file, client, false, Modifier.fillMaxWidth().aspectRatio(1f))
                            Text(if (recursive) file.name else file.name.substringAfterLast('/'), Modifier.padding(8.dp), fontSize = 12.sp, minLines = 2, maxLines = 2,
                                lineHeight = 16.sp, overflow = TextOverflow.Ellipsis)
                        } else Row(tile.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Artwork(file, client, false, Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)))
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(if (recursive) file.name else file.name.substringAfterLast('/'), fontWeight = FontWeight.SemiBold)
                                Note(details(file))
                            }
                        }
                        if (!selecting && stars.isNotEmpty() && star(file) in stars)
                            Text("★", Modifier.align(Alignment.TopEnd).background(Color.Black.copy(alpha = .65f),
                                RoundedCornerShape(8.dp)).padding(5.dp), color = Color.White)
                        if (selecting) Checkbox(marked, null, Modifier.align(Alignment.TopEnd)
                            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp)).padding(4.dp))
                        }
                    }
                    }
                    if (duplicates) {
                        matches.forEachIndexed { index, rows ->
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text("Group ${index + 1} · ${rows.size} copies · " +
                                    Formatter.formatFileSize(context, rows.first().size) + " each",
                                    style = MaterialTheme.typography.titleMedium)
                            }
                            tiles(rows)
                        }
                    } else if (!timeline) tiles(data.orEmptyFiles())
                    else for ((month, rows) in months) {
                        item(key = "month:$month", span = { GridItemSpan(maxLineSpan) }) {
                            Text(month + "  ·  " + rows.size,
                                Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
                        }
                        tiles(rows)
                    }
                    if (data != null && data.files.size < data.total) item(span = { GridItemSpan(maxLineSpan) }) {
                        OutlinedButton({ offset = data.files.size }, enabled = !loading && !selectingAll) {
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
internal fun Artwork(file: Entry, client: LibraryClient, large: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.background(if (large) Color.Black else colors.primaryContainer), contentAlignment = Alignment.Center) {
        if (file.kind == "file") {
            Text(if (large) "Preview unavailable for this file type" else file.name.substringAfterLast('.', "File").take(8).uppercase(),
                color = if (large) Color.White else colors.onPrimaryContainer)
        } else {
            var bitmap by remember(file, large) { mutableStateOf<ImageBitmap?>(if (large) null else client.cached(file)?.asImageBitmap()) }
            var failed by remember(file, large) { mutableStateOf(false) }
            LaunchedEffect(file, large) {
                if (bitmap != null) return@LaunchedEffect
                if (!large) delay(95)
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
private fun Viewer(file: Entry, client: LibraryClient, save: () -> Unit, position: Int, count: Int, move: (Int) -> Unit, openParent: (() -> Unit)?, removeFile: (() -> Unit)?, starred: Boolean, toggle: () -> Unit,
    slide: Boolean, hasSlides: Boolean, setSlide: (Boolean) -> Unit, close: () -> Unit) {
    var showInfo by remember { mutableStateOf(false) }
    if (showInfo) MediaInfo(file, client) { showInfo = false }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().background(Color.Black)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(close, Modifier.semantics { contentDescription = "Close preview" }) { Glyph(Mark.Back, Color.White) }
            Text(file.name.substringAfterLast('/'), color = Color.White, modifier = Modifier.weight(1f).padding(10.dp),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (file.kind != "file") TextButton({ setSlide(false); toggle() }) {
                Text(if (starred) "★" else "☆", Modifier.semantics {
                    contentDescription = if (starred) "Remove favourite" else "Add favourite"
                }, color = Color.White, fontSize = 25.sp)
            }
            TextButton({ setSlide(false); showInfo = true }) { Text("Details", color = Color.White) }
        }
        if (hasSlides && file.kind == "image") TextButton({ setSlide(!slide) }, Modifier.fillMaxWidth()) {
            Text(if (slide) "Pause slideshow" else "Slideshow · loaded photos", color = Color.White)
        }
        val area = Modifier.fillMaxWidth().weight(1f)
        if (file.kind == "video") Movie(file, client, area)
        else Artwork(file, client, true, area)
        if (position >= 0 && count > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically) {
            TextButton({ move(position - 1) }, enabled = position > 0) { Text("Previous", color = if (position > 0) Color.White else Color.Gray) }
            Text("${position + 1} / $count", color = Color.White)
            TextButton({ move(position + 1) }, enabled = position + 1 < count) { Text("Next", color = if (position + 1 < count) Color.White else Color.Gray) }
        }
        if (openParent != null) TextButton(openParent) {
            Text("Open folder • " + file.name.substringBeforeLast('/', "Root"), color = Color.White,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(details(file), Modifier.padding(horizontal = 18.dp, vertical = 8.dp), color = Color.White)
        if (removeFile != null) TextButton(removeFile, Modifier.fillMaxWidth()) { Text("Move NAS file to bin", color = Color.White) }
        Button({ setSlide(false); save() }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { Text("Save or restore") }
    }
}

@Composable
private fun FileOptions(search: String, type: String, order: String, recursive: Boolean, timeline: Boolean, cancel: () -> Unit,
    apply: (String, String, String, Boolean, Boolean) -> Unit) {
    var deep by remember { mutableStateOf(recursive) }
    var months by remember { mutableStateOf(timeline) }
    var term by remember { mutableStateOf(search) }
    var group by remember { mutableStateOf(type) }
    var sort by remember { mutableStateOf(order) }
    AlertDialog(onDismissRequest = cancel, title = { Text("Search & sort") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(term, { term = it }, label = { Text("Filename") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Include subfolders", Modifier.weight(1f))
                    Switch(deep, { deep = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Media timeline", Modifier.weight(1f))
                    Switch(months, {
                        months = it
                        if (it && group !in types.take(3)) group = types.first()
                    })
                }
                val choices = if (months) listOf("Photos and videos", "Photos", "Videos") else types
                Choice("Show", choices[types.indexOf(group)], choices) { group = types[it] }
                if (months) Note("Newest first. Tap the timeline chip to change date grouping.")
                else Choice("Sort by", sort, sorts) { sort = sorts[it] }
                if (deep) Note("Reads folder listings only. Large collections can take longer. Open a result’s folder for multiple downloads.")
            }
        },
        confirmButton = { Button({ apply(term.trim(), group, sort, deep, months) }) { Text("Apply") } },
        dismissButton = { TextButton(cancel) { Text("Cancel") } })
}

@Composable
private fun Breadcrumbs(root: String, folder: String, enter: (String) -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(folder, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        for (path in crumbs(folder)) {
            if (path.isNotEmpty()) Text("›")
            if (path == folder) Text(path.substringAfterLast('/'), Modifier.padding(10.dp), fontWeight = FontWeight.Bold)
            else TextButton({ enter(path) }) { Text(if (path.isEmpty()) root else path.substringAfterLast('/')) }
        }
    }
}

@Composable
private fun FolderInfo(root: String, folder: String, page: Page, close: () -> Unit) {
    val context = LocalContext.current
    fun size(n: Long) = Formatter.formatFileSize(context, n)
    AlertDialog(onDismissRequest = close, title = { Text("Folder info") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(destinationPath(root, folder), fontWeight = FontWeight.Bold)
            Text("${page.total} files • ${size(page.bytes)}")
            if (page.nestedCount != null) Text("Includes ${page.nestedCount} accessible subfolders")
            else {
                Text("${page.folders.size} immediate subfolders")
                Note("Totals cover the open folder before filters. Turn on Include subfolders in Search & sort for combined totals.")
            }
            page.volume?.let { Text("NAS volume • ${size(it.available)} free of ${size(it.capacity)}") }
        }
    }, confirmButton = { TextButton(close) { Text("Close") } })
}

@Composable
internal fun MediaInfo(file: Entry, client: LibraryClient, close: () -> Unit) {
    var location by remember { mutableStateOf<String?>(null) }
    var locating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(file.kind != "file") }
    var fields by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(file) {
        try {
            fields = withContext(Dispatchers.IO) { client.metadata(file) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { problem = (e as? PairProblem)?.detail ?: "Additional media details unavailable." }
        finally { loading = false }
    }
    AlertDialog(onDismissRequest = close, title = { Text("File details") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(file.name, fontWeight = FontWeight.Bold)
            Note("Size and last modification")
            Text(details(file))
            Text("${file.size} bytes")
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            problem?.let { Note(it) }
            if (file.kind != "file") {
                if (location != null) Text("Coordinates · $location")
                else TextButton(enabled = !locating && !loading, onClick = {
                    locating = true
                    scope.launch {
                        try {
                            location = withContext(Dispatchers.IO) { client.coordinates(file) } ?: "Unavailable"
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { location = "Unavailable" }
                        finally { locating = false }
                    }
                }) { Text(if (locating) "Checking…" else "Show coordinates") }
            }
            for ((label, value) in fields) {
                Note(label)
                Text(value)
            }
        }
    }, confirmButton = { TextButton(close) { Text("Close") } })
}
