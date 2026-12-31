package com.cbdesigns.homecloud

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

internal data class RestoreRequest(val client: LibraryClient, val files: List<Entry>, val suggested: Uri?,
    val destination: String, val excluded: Set<String> = emptySet(),
    val recovery: RecoveryReview? = null, val prior: RestoreQueue? = null)
internal data class Progress(val name: String, val index: Int, val count: Int, val done: Long, val total: Long,
    val rate: TransferRate? = null)
internal data class RestoreTarget(val request: RestoreRequest, val tree: Uri?, val plan: RestorePlan, val label: String, val review: ConflictReview)

private fun mime(name: String) = MimeTypeMap.getSingleton()
    .getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

internal fun validRestoreName(name: String) = name.isNotBlank() && !name.startsWith('.') &&
    name.toByteArray().size <= 255 && name.none { it in "/\\:" || it.isISOControl() }

private fun downloadsPath(relative: String) = Environment.DIRECTORY_DOWNLOADS + "/HomeCloud/" +
    if (relative.isEmpty()) "" else "$relative/"

// Resolve exact child names under the grant. The review pass never creates directories.
private fun ContentResolver.resolveFolder(tree: Uri, relative: String, create: Boolean): Uri? {
    require(validFolder(relative))
    var current = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    if (relative.isEmpty()) return current
    for (segment in relative.split('/')) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(current))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val cursor = query(children, columns, null, null, null) ?: throw IOException("Cannot list folder")
        var next: Uri? = null
        cursor.use {
            if (it.extras.getBoolean(DocumentsContract.EXTRA_LOADING) || it.extras.containsKey(DocumentsContract.EXTRA_ERROR))
                throw PairProblem("Folder listing incomplete. Try again.")
            while (it.moveToNext()) {
                val found = it.getString(1)
                if (!segment.equals(found, true)) continue
                if (segment != found || next != null || it.getString(2) != Document.MIME_TYPE_DIR)
                    throw PairProblem("Folder conflict at $segment. Choose another location.")
                next = DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0))
            }
        }
        if (next == null && !create) return null
        current = next ?: DocumentsContract.createDocument(this, current, Document.MIME_TYPE_DIR, segment)
            ?: throw PairProblem("Cannot create subfolder $segment.")
        if (next == null) {
            query(current, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                if (!it.moveToFirst() || it.getString(0) != segment) throw PairProblem("Provider changed the folder name.")
            } ?: throw IOException("Cannot confirm new folder")
        }
    }
    return current
}

private fun ContentResolver.localFiles(tree: Uri?, relative: String): List<LocalCopy> {
    val rows = mutableListOf<LocalCopy>()
    val cursor = if (tree != null) {
        val folder = resolveFolder(tree, relative, false) ?: return emptyList()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(folder))
        query(children, arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED), null, null, null)
    } else if (Build.VERSION.SDK_INT >= 29) {
        query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED),
            "relative_path = ? AND is_pending = 0", arrayOf(downloadsPath(relative)), null)
    } else null
    if (cursor == null) throw IOException("Folder unavailable")
    cursor.use {
        if (it.extras.getBoolean(DocumentsContract.EXTRA_LOADING) || it.extras.containsKey(DocumentsContract.EXTRA_ERROR))
            throw PairProblem("Folder listing incomplete. Try again.")
        while (it.moveToNext()) {
            val uri = if (tree != null) DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(1))
                else if (Build.VERSION.SDK_INT >= 29) android.content.ContentUris.withAppendedId(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, it.getLong(1)) else error("Downloads unavailable")
            rows.add(LocalCopy(if (relative.isEmpty()) it.getString(0) else "$relative/${it.getString(0)}", uri.toString(), if (it.isNull(2)) null else it.getLong(2),
                if (it.isNull(3)) null else it.getLong(3)))
        }
    }
    return rows
}

private fun ContentResolver.writeNew(uri: Uri, write: (OutputStream) -> Unit) {
    val output = openOutputStream(uri, "w") ?: throw IOException("Cannot open new file")
    output.use(write)
}

@RequiresApi(29)
private fun ContentResolver.download(relative: String, name: String, job: Job, publishing: () -> Unit, write: (Uri) -> Unit) {
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime(name))
        put(MediaStore.MediaColumns.RELATIVE_PATH, downloadsPath(relative))
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: throw IOException("Downloads unavailable")
    var published = false
    try {
        write(uri)
        job.ensureActive()
        publishing()
        val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        if (update(uri, publish, null, null) != 1) throw IOException("Could not publish download")
        published = true
    } finally {
        if (!published) runCatching { delete(uri, null, null) }
    }
}

private fun ContentResolver.restore(folder: Uri, name: String, job: Job, publishing: () -> Unit, write: (Uri) -> Unit) {
    // Never open a destination by its final name for writing. Publish only a completed document.
    val temp = DocumentsContract.createDocument(this, folder, "application/octet-stream",
        "homecloud-${UUID.randomUUID()}.part") ?: throw IOException("Cannot create temporary file")
    var published = false
    try {
        write(temp)
        job.ensureActive()
        publishing()
        DocumentsContract.renameDocument(this, temp, name)
            ?: throw PairProblem("This folder cannot rename completed files. Choose a local phone folder.")
        published = true
    } finally {
        if (!published) runCatching { DocumentsContract.deleteDocument(this, temp) }
    }
}

internal class Restore(private val app: CloudApp, private val scope: CoroutineScope) {
    var pending by mutableStateOf<RestoreRequest?>(null)
    var progress by mutableStateOf<Progress?>(null)
    var result by mutableStateOf<String?>(null)
    private var task: Job? = null

    private val journal = RestoreJournal(app.noBackupFilesDir)
    var queue by mutableStateOf<RestoreQueue?>(null)
        private set
    var recovering by mutableStateOf(true)
        private set
    var unreadable by mutableStateOf(false)
        private set
    var recoveryError by mutableStateOf<String?>(null)
        private set

    init {
        scope.launch {
            try { loadQueue() } finally { recovering = false }
        }
    }

    private suspend fun loadQueue() {
        try {
            queue = withContext(Dispatchers.IO) { journal.read() }
            unreadable = false
            recoveryError = null
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            unreadable = true
            recoveryError = "Cannot read the saved list. Discard it to start a new restore."
        }
    }

    fun discardQueue(): Boolean {
        if (recovering || app.restoring || preparing) return false
        return try {
            journal.discard()
            queue = null
            recoveryError = null
            unreadable = false
            dismiss()
            true
        } catch (_: IOException) {
            recoveryError = "Could not clear the restore list. Check phone storage."
            false
        }
    }

    fun resumeQueue(only: Set<String>? = null) {
        val previous = queue ?: return
        if (recovering || app.restoring || preparing || unreadable) return
        recovering = true
        recoveryError = null
        scope.launch {
            try {
                val review = withContext(Dispatchers.IO) {
                    val client = LibraryClient(restoreServer(app.prefs))
                    val id = previous.destination
                    previous.verifyOwner(client.recoveryOwner, id)
                    val relative = previous.files.first().name.substringBeforeLast('/', "")
                    val listing = loadListing(client.page(id, "date", 0, relative), true) {
                        client.page(id, "date", it, relative)
                    }
                    val check = previous.compare(listing.files)
                    val exclusions = check.excluded + check.files.filter { only != null && it.name !in only }.map { it.name }
                    RestoreRequest(client, check.files, null, id, exclusions, check, previous)
                }
                pending = review
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                recoveryError = if (e is PairProblem) e.detail else "Cannot check the originals. Check Wi-Fi and try again."
                result = recoveryError
            } finally { recovering = false }
        }
    }

    fun review(client: LibraryClient, files: List<Entry>, destination: String) {
        if (files.isEmpty() || progress != null) return
        if (recovering || queue != null || unreadable) {
            result = if (recovering) "Checking the saved restore. Please wait."
                else "An unfinished transfer is saved. Review or discard it on Home before starting another."
            return
        }
        val source = app.rules.items.filter { it.destination == destination }.map { it.tree }.distinct().singleOrNull()
        pending = RestoreRequest(client, files, source?.let(Uri::parse), destination)
    }

    var target by mutableStateOf<RestoreTarget?>(null)
        private set
    var preparing by mutableStateOf(false)
        private set
    var warning by mutableStateOf<String?>(null)
        private set
    var retry by mutableStateOf<RestoreRequest?>(null)
        private set

    fun stop() { task?.cancel() }

    private var comparison: Job? = null

    fun dismiss() {
        comparison?.cancel()
        result = null
        retry = null
        target = null
        pending = null
        warning = null
    }

    fun retryRemaining() {
        val next = retry ?: return
        dismiss()
        if (queue != null) resumeQueue(next.files.mapTo(hashSetOf()) { it.name }) else pending = next
    }

    fun backToSelection() { target = null; warning = null }

    fun toggle(file: Entry) {
        val request = pending ?: return
        if (preparing) return
        val names = request.excluded
        pending = request.copy(excluded = if (file.name in names) names - file.name else names + file.name)
        warning = null
    }

    private fun freeSpace(tree: Uri?): Long? = runCatching {
        // Only map Android's primary external storage provider to the phone volume.
        // Cloud, SD and third-party document providers need not expose a real path.
        if (tree != null && (tree.authority != "com.android.externalstorage.documents" ||
                !DocumentsContract.getTreeDocumentId(tree).startsWith("primary:"))) return@runCatching null
        @Suppress("DEPRECATION")
        android.os.StatFs(Environment.getExternalStorageDirectory().absolutePath).availableBytes
    }.getOrNull()

    fun keepBoth(name: String) {
        val current = target ?: return
        val kept = current.plan.renamed.keys
        val next = if (name in kept) kept - name else kept + name
        target = current.copy(plan = current.review.plan(current.plan.files, current.plan.free, next))
    }

    fun prepare(tree: Uri?) {
        val request = pending ?: return
        if (preparing || progress != null || tree == null && Build.VERSION.SDK_INT < 29) return
        val selected = request.files.filterNot { it.name in request.excluded }
        if (selected.isEmpty()) return
        preparing = true
        warning = null
        comparison = scope.launch {
            try {
                val checked = withContext(Dispatchers.IO) {
                    val relative = restoreFolder(selected)
                    val rootLabel = if (tree == null) "Downloads/HomeCloud" else
                        DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifBlank { "chosen folder" }
                    val label = if (relative.isEmpty()) rootLabel else "$rootLabel/$relative"
                    val job = coroutineContext.job
                    val resolver = app.contentResolver
                    val review = reviewConflicts(selected, resolver.localFiles(tree, relative)) { file, local ->
                        job.ensureActive()
                        request.client.compare(request.destination, file, local, job) {
                            resolver.openInputStream(Uri.parse(local.uri))
                        }
                    }
                    val plan = review.plan(selected, freeSpace(tree), emptySet())
                    RestoreTarget(request, tree, plan, label, review)
                }
                if (pending === request) target = checked
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                warning = if (e is PairProblem) e.detail else "Cannot check this folder. Choose another writable folder."
            } finally { preparing = false }
        }
    }

    fun start() {
        val checked = target ?: return
        if (checked.plan.insufficient || progress != null) return
        if (app.manual.running || app.restoring || app.testing) {
            warning = "Another transfer is in progress. Wait for it to finish."
            return
        }
        val request = checked.request
        val tree = checked.tree
        val plan = checked.plan
        val total = plan.required
        val count = plan.files.size - plan.skips.size
        val action = if (tree == null) "Download" else "Restore"
        val batch = RestoreBatch(plan)
        app.restoring = true
        dismiss()
        progress = Progress("Preparing…", 1, count.coerceAtLeast(1), 0, total)
        task = scope.launch {
            val job = coroutineContext.job
            val resolver = app.contentResolver
            var outcome = "Complete"
            var retries = 0
            var recheck = false
            try {
                withContext(Dispatchers.IO) {
                    val relative = restoreFolder(plan.files)
                    val local = resolver.localFiles(tree, relative).groupBy { it.name.lowercase() }
                    val changed = checked.review.snapshot.any { (key, prior) -> local[key].orEmpty() != prior } ||
                        plan.files.any { it.name !in plan.skips && (plan.renamed[it.name] ?: it.name).lowercase() in local }
                    if (changed || plan.copy(free = freeSpace(tree)).insufficient) {
                        recheck = true
                        pending = request
                        warning = "The destination changed. Choose it again to refresh the checks."
                        return@withContext
                    }
                    val marks = try {
                        journal.begin(request.client.recoveryOwner, request.destination, checked.label, plan, request.prior)
                    } catch (e: IOException) {
                        throw PairProblem("Cannot save restore progress. Check free storage on the phone.")
                    }
                    val started = android.os.SystemClock.elapsedRealtime()
                    val parent = if (tree != null && count > 0)
                        checkNotNull(resolver.resolveFolder(tree, relative, true)) else null
                    batch.run(job) { file, index, done ->
                        progress = Progress(file.name, index, count, done, total)
                        var received = 0L
                        val copy: (OutputStream) -> Unit = { output ->
                            request.client.original(file, output, job, { attempt ->
                                retries++
                                progress = Progress("Retry $attempt of 2 • ${file.name}", index, count, done + received, total)
                            }) { n ->
                                received = n
                                val elapsed = android.os.SystemClock.elapsedRealtime() - started
                                progress = Progress(file.name, index, count, done + n, total, restoreRate(done + n, total, elapsed))
                            }
                        }
                        val publishing = { marks.beforePublish(file.name) }
                        val name = (plan.renamed[file.name] ?: file.name).substringAfterLast('/')
                        val save: (Uri) -> Unit = { uri ->
                            checkedCopy(file, job, { writer -> resolver.writeNew(uri, writer) },
                                { resolver.openInputStream(uri) }, copy) {
                                progress = Progress("Verifying • ${file.name}", index, count, done + received, total)
                            }
                        }
                        if (tree != null) resolver.restore(checkNotNull(parent), name, job, publishing, save)
                        else if (Build.VERSION.SDK_INT >= 29) resolver.download(relative, name, job, publishing, save)
                        else throw IOException("Choose a phone folder.")
                        marks.saved(file.name)
                    }
                }
                batch.firstProblem?.let { outcome = it }
            } catch (e: Exception) {
                outcome = when {
                    !job.isActive || e is CancellationException -> "Stopped"
                    e is PairProblem -> e.detail
                    e is SecurityException -> "Folder access denied. Choose a writable folder."
                    e is javax.net.ssl.SSLException -> "NAS certificate verification failed."
                    else -> "Transfer interrupted. Check Wi-Fi, free space and folder access."
                }
            } finally {
                try {
                    if (!recheck) {
                        withContext(NonCancellable) { loadQueue() }
                        val left = batch.retry
                        val text = "$action • $outcome\n${batch.saved} verified and saved • ${plan.identical.size} identical skipped\n${plan.skips.size - plan.identical.size} conflicts skipped • ${batch.failed} failed • ${left.size - batch.failed} remaining\n${checked.label}" +
                            if (retries > 0) "\n$retries automatic retries" else ""
                        val history = TransferHistory(action)
                        history.restoreResults(batch.details())
                        app.manual.recordRun(history, text, showOnHome = false)
                        retry = if (left.isEmpty() || unreadable) null else request.copy(files = left, excluded = emptySet(), suggested = tree ?: request.suggested)
                        result = text + when {
                            unreadable -> "\nCould not read recovery information. Check Home."
                            queue != null -> "\nUnfinished files are available on Home."
                            else -> ""
                        }
                    }
                } finally {
                    progress = null
                    app.restoring = false
                    task = null
                }
            }
        }
    }
}
