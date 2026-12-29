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
internal data class RestoreTarget(val request: RestoreRequest, val tree: Uri?, val plan: RestorePlan, val label: String)

private fun mime(name: String) = MimeTypeMap.getSingleton()
    .getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

internal fun validRestoreName(name: String) = name.isNotBlank() && !name.startsWith('.') &&
    name.toByteArray().size <= 255 && name.none { it in "/\\:" || it.isISOControl() }

private fun ContentResolver.names(parent: Uri): MutableSet<String> {
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getTreeDocumentId(parent))
    val names = mutableSetOf<String>()
    val cursor = query(children, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
        ?: throw IOException("Folder unavailable")
    cursor.use {
        if (it.extras.getBoolean(DocumentsContract.EXTRA_LOADING) || it.extras.containsKey(DocumentsContract.EXTRA_ERROR))
            throw PairProblem("Folder listing incomplete. Try again.")
        while (it.moveToNext()) names.add(it.getString(0).lowercase())
    }
    return names
}

private fun ContentResolver.writeNew(uri: Uri, write: (OutputStream) -> Unit) {
    val output = openOutputStream(uri, "w") ?: throw IOException("Cannot open new file")
    output.use(write)
}

@RequiresApi(29)
private fun ContentResolver.download(name: String, job: Job, publishing: () -> Unit, write: (OutputStream) -> Unit) {
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime(name))
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/HomeCloud/")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: throw IOException("Downloads unavailable")
    var published = false
    try {
        writeNew(uri, write)
        job.ensureActive()
        publishing()
        val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        if (update(uri, publish, null, null) != 1) throw IOException("Could not publish download")
        published = true
    } finally {
        if (!published) runCatching { delete(uri, null, null) }
    }
}

private fun ContentResolver.restore(tree: Uri, name: String, job: Job, publishing: () -> Unit, write: (OutputStream) -> Unit) {
    val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    // Never open a destination by its final name for writing. Publish only a completed document.
    val temp = DocumentsContract.createDocument(this, folder, "application/octet-stream",
        "homecloud-${UUID.randomUUID()}.part") ?: throw IOException("Cannot create temporary file")
    var published = false
    try {
        writeNew(temp, write)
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
                    val listing = loadListing(client.page(id, "date", 0), true) {
                        client.page(id, "date", it)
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

    fun dismiss() {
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

    fun prepare(tree: Uri?) {
        val request = pending ?: return
        if (preparing || progress != null || tree == null && Build.VERSION.SDK_INT < 29) return
        val selected = request.files.filterNot { it.name in request.excluded }
        if (selected.isEmpty()) return
        preparing = true
        warning = null
        scope.launch {
            try {
                val checked = withContext(Dispatchers.IO) {
                    val label = if (tree == null) "Downloads/HomeCloud" else
                        DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifBlank { "chosen folder" }
                    val plan = planRestore(selected, tree?.let { app.contentResolver.names(it) }, freeSpace(tree))
                    RestoreTarget(request, tree, plan, label)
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
                    val fresh = planRestore(plan.files, tree?.let { resolver.names(it) }, freeSpace(tree))
                    if (fresh.skips != plan.skips || fresh.insufficient) {
                        recheck = true
                        pending = request
                        target = checked.copy(plan = fresh)
                        warning = "The destination changed. Review the updated selection."
                        return@withContext
                    }
                    val marks = try {
                        journal.begin(request.client.recoveryOwner, request.destination, checked.label, plan, request.prior)
                    } catch (e: IOException) {
                        throw PairProblem("Cannot save restore progress. Check free storage on the phone.")
                    }
                    val started = android.os.SystemClock.elapsedRealtime()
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
                        if (tree != null) resolver.restore(tree, file.name, job, publishing, copy)
                        else if (Build.VERSION.SDK_INT >= 29) resolver.download(file.name, job, publishing, copy)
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
                        val text = "$action • $outcome\n${batch.saved} saved • ${plan.skips.size} skipped • ${batch.failed} failed • ${left.size - batch.failed} remaining\n${checked.label}" +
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
