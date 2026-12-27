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

internal data class RestoreRequest(val client: LibraryClient, val files: List<Entry>, val suggested: Uri?)
internal data class Progress(val name: String, val index: Int, val count: Int, val done: Long, val total: Long)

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
private fun ContentResolver.download(name: String, job: Job, write: (OutputStream) -> Unit) {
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
        val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        if (update(uri, publish, null, null) != 1) throw IOException("Could not publish download")
        published = true
    } finally {
        if (!published) runCatching { delete(uri, null, null) }
    }
}

private fun ContentResolver.restore(tree: Uri, name: String, job: Job, write: (OutputStream) -> Unit) {
    val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    // Never open a destination by its final name for writing. Publish only a completed document.
    val temp = DocumentsContract.createDocument(this, folder, "application/octet-stream",
        "homecloud-${UUID.randomUUID()}.part") ?: throw IOException("Cannot create temporary file")
    var published = false
    try {
        writeNew(temp, write)
        job.ensureActive()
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

    fun review(client: LibraryClient, files: List<Entry>, destination: String) {
        if (files.isEmpty() || progress != null) return
        val source = app.rules.items.filter { it.destination == destination }.map { it.tree }.distinct().singleOrNull()
        pending = RestoreRequest(client, files, source?.let(Uri::parse))
    }

    fun stop() { task?.cancel() }

    fun start(tree: Uri?) {
        val request = pending ?: return
        pending = null
        if (app.manual.running || app.restoring) {
            result = "Another transfer is in progress. Try again when it finishes."
            return
        }
        if (tree == null && Build.VERSION.SDK_INT < 29) return
        val total = request.files.sumOf { it.size }
        val count = request.files.size
        val target = if (tree == null) "Downloads/HomeCloud" else
            DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifBlank { "chosen folder" }
        var saved = 0
        var skipped = 0
        var done = 0L
        app.restoring = true
        progress = Progress("Preparing…", 1, count, 0, total)
        task = scope.launch {
            val job = coroutineContext.job
            val resolver = app.contentResolver
            var outcome = "Complete"
            var retries = 0
            try {
                withContext(Dispatchers.IO) {
                    val existing = tree?.let { resolver.names(it) }
                    request.files.forEachIndexed { i, file ->
                        job.ensureActive()
                        if (!validRestoreName(file.name)) throw PairProblem("Invalid filename. Refresh the folder.")
                        if (existing != null && !existing.add(file.name.lowercase())) {
                            skipped++
                        } else {
                            progress = Progress(file.name, i + 1, count, done, total)
                            val copy: (OutputStream) -> Unit = { output ->
                                request.client.original(file, output, job, { attempt ->
                                    retries++
                                    progress = Progress("Retry $attempt of 2 • ${file.name}", i + 1, count, done, total)
                                }) { n ->
                                    progress = Progress(file.name, i + 1, count, done + n, total)
                                }
                            }
                            if (tree != null) resolver.restore(tree, file.name, job, copy)
                            else if (Build.VERSION.SDK_INT >= 29) resolver.download(file.name, job, copy)
                            saved++
                        }
                        done += file.size
                    }
                }
            } catch (e: Exception) {
                outcome = when {
                    !job.isActive || e is CancellationException -> "Stopped"
                    e is PairProblem -> e.detail
                    e is SecurityException -> "Folder access denied. Choose a writable folder."
                    e is javax.net.ssl.SSLException -> "NAS certificate verification failed."
                    else -> "Transfer interrupted. Check Wi-Fi, free space and folder access."
                }
            } finally {
                val action = if (tree == null) "Download" else "Restore"
                val text = "$action • $outcome\n$saved saved • $skipped skipped • ${count - saved - skipped} remaining\n$target" +
                    if (retries > 0) "\nRetries: $retries" else ""
                app.manual.record(text, showOnHome = false)
                result = text
                progress = null
                app.restoring = false
                task = null
            }
        }
    }
}
