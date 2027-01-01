package com.cbdesigns.homecloud

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.util.LruCache
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

internal data class Entry(val name: String, val kind: String, val size: Long, val modified: Long,
    val version: String, val query: String)
internal data class Page(val files: List<Entry>, val total: Int, val bytes: Long, val volume: Volume? = null, val folders: List<String> = emptyList(),
    val nestedCount: Int? = null)
internal fun encoded(s: String) = URLEncoder.encode(s, "UTF-8")

internal class LibraryClient(private val server: JSONObject) {
    val recoveryOwner: String get() = server.getString("sha256") + "/" + server.getString("device_id")
    private val workers = Semaphore(3)
    private val cache by lazy { object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 10).coerceIn(8L shl 20, 32L shl 20).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    } }

    fun compare(id: String, file: Entry, local: LocalCopy, job: kotlinx.coroutines.Job, open: () -> java.io.InputStream?) =
        compareLocal(server, id, file, local, job, open)

    fun binCall(id: String, operation: String, data: JSONObject = JSONObject()): JSONObject =
        request(server, "bin/$operation", data.put("destination_id", id))

    fun folders(id: String, path: String, offset: Int = 0): FolderPage {
        require(validFolder(path) && offset >= 0)
        val data = request(server, "folders?destination_id=" + encoded(id) + "&folder=" + encoded(path) + "&offset=$offset")
        require(data.getString("folder") == path)
        val items = data.getJSONArray("children")
        val children = List(items.length()) {
            relativeFile(path, items.getString(it)).also { child -> require(validFolder(child)) }
        }
        return FolderPage(data.getBoolean("allowed"), children, data.getInt("total"))
    }

    fun createFolder(id: String, path: String, name: String): String {
        val expected = relativeFile(path, name)
        require(validFolder(expected))
        val result = request(server, "folders", JSONObject().put("destination_id", id)
            .put("folder", path).put("name", name))
        check(result.getString("folder") == expected)
        return expected
    }

    fun page(id: String, order: String, offset: Int, folder: String = "") = readPage(server, id, order, offset, folder)

    fun index(id: String, folder: String, job: kotlinx.coroutines.Job): Page =
        readMediaIndex(server, id, folder, job)

    fun compareCopies(rows: List<CopyFile>): List<CopyHash> {
        val files = org.json.JSONArray()
        rows.forEach { files.put(it.reference()) }
        val results = request(server, "files/copies", JSONObject().put("files", files)).getJSONArray("files")
        check(results.length() == rows.size)
        return rows.mapIndexed { index, row ->
            val reply = results.getJSONObject(index)
            check(reply.getString("version") == row.file.version)
            val hash = reply.getString("sha256")
            check(hash.length == 64 && hash.all { it in "0123456789abcdef" })
            CopyHash(hash, reply.getBoolean("cached"))
        }
    }

    fun recycleCopy(row: CopyFile, keep: CopyFile) {
        require(row != keep && row.dest.bin != null)
        binCall(row.dest.id, "duplicate", row.reference().put("keep", keep.reference())).getString("id")
    }

    fun digest(file: Entry): String {
        val result = request(server, "files/digest?" + file.query)
        check(result.getString("version") == file.version)
        return result.getString("sha256").also { check(it.matches(Regex("[0-9a-f]{64}"))) }
    }

    fun coordinates(file: Entry): String? {
        if (file.kind == "image") {
            val row = request(server, "files/details?" + file.query + "&location=1")
            if (!row.has("latitude") || !row.has("longitude")) return null
            return coordinateText(row.getDouble("latitude"), row.getDouble("longitude"))
        }
        val reader = MediaMetadataRetriever()
        try {
            video(file).use { source ->
                reader.setDataSource(source)
                return videoCoordinates(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION))
            }
        } finally { reader.release() }
    }

    fun metadata(file: Entry): List<Pair<String, String>> = when (file.kind) {
        "image" -> photoDetails(request(server, "files/details?" + file.query))
        "video" -> {
            val reader = MediaMetadataRetriever()
            try {
                video(file).use { source ->
                    reader.setDataSource(source)
                    videoDetails { reader.extractMetadata(it) }
                }
            } finally { reader.release() }
        }
        else -> emptyList()
    }

    fun video(file: Entry): MediaDataSource = object : MediaDataSource() {
        private var start = -1L
        private var bytes = ByteArray(0)
        @Volatile private var closed = false
        override fun close() { closed = true }
        override fun getSize() = file.size
        @Synchronized override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (closed || position < 0 || position >= file.size) return -1
            if (size == 0) return 0
            if (position < start || position >= start + bytes.size) {
                val end = minOf(position + 524288, file.size) - 1
                val block = connected(server, "files/video?${file.query}") { http ->
                    http.setRequestProperty("Range", "bytes=$position-$end")
                    http.setRequestProperty("Accept-Encoding", "identity")
                    if (http.responseCode != 206 ||
                        http.getHeaderField("Content-Range") != "bytes $position-$end/${file.size}")
                        throw IOException("Video unavailable")
                    ByteArray((end - position + 1).toInt()).also { result ->
                        java.io.DataInputStream(http.inputStream).use { it.readFully(result) }
                    }
                }
                start = position
                bytes = block
            }
            val index = (position - start).toInt()
            val length = minOf(size, bytes.size - index)
            bytes.copyInto(buffer, offset, index, index + length)
            return length
        }
    }

    fun original(file: Entry, output: java.io.OutputStream, job: kotlinx.coroutines.Job,
        onRetry: (Int) -> Unit = {}, progress: (Long) -> Unit) =
        downloadOriginal(server, file, output, job, onRetry, progress)

    fun cached(file: Entry): Bitmap? = cache.get(file.query)

    suspend fun image(file: Entry, large: Boolean): Bitmap? = workers.withPermit {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (!large) cache.get(file.query)?.let { return@withPermit it }
        val bitmap = if (file.kind == "video") {
            val reader = MediaMetadataRetriever()
            try {
                video(file).use {
                    reader.setDataSource(it)
                    if (android.os.Build.VERSION.SDK_INT >= 27)
                        reader.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 320)
                    else null
                }
            } finally { reader.release() }
        } else {
            val mode = if (large) "large" else "thumb"
            connected(server, "files/preview?${file.query}&size=$mode") { http ->
                if (http.responseCode != 200 || http.contentType != "image/jpeg") throw IOException()
                http.inputStream.use {
                    val options = BitmapFactory.Options()
                    if (!large) options.inPreferredConfig = Bitmap.Config.RGB_565
                    BitmapFactory.decodeStream(it, null, options)
                }
            }
        }
        if (bitmap != null && !large) cache.put(file.query, bitmap)
        bitmap
    }
}

internal fun readPage(server: JSONObject, id: String, order: String, offset: Int, folder: String = ""): Page {
    require(validFolder(folder))
    val base = "destination_id=" + encoded(id) + "&paths=1&folder=" + encoded(folder)
    val data = request(server, "files?$base&sort=$order&offset=$offset")
    if (data.optString("folder") != folder) throw PairProblem("Refresh the folder or update HomeCloud Docker.")
    val children = data.optJSONArray("folders")
    val folders = List(children?.length() ?: 0) {
        relativeFile(folder, children!!.getString(it)).also { path -> require(validFolder(path)) }
    }.distinct()
    val rows = data.getJSONArray("files")
    val files = List(rows.length()) {
        val row = rows.getJSONObject(it)
        val name = row.getString("name")
        val version = row.getString("version")
        Entry(relativeFile(folder, name), row.getString("kind"), row.getLong("size"), row.getLong("modified_ms"), version,
            "$base&name=${encoded(name)}&version=${encoded(version)}")
    }
    return Page(files, data.getInt("total"), data.getLong("bytes"),
        volumeOrNull(data.optLong("capacity_bytes", -1), data.optLong("available_bytes", -1)), folders)
}

internal fun downloadOriginal(server: JSONObject, file: Entry, output: java.io.OutputStream, job: kotlinx.coroutines.Job,
    onRetry: (Int) -> Unit = {}, progress: (Long) -> Unit) {
    require(file.size >= 0)
    val buffer = ByteArray(minOf(file.size, 4L * 1024 * 1024).toInt())
    var start = 0L
    do {
        job.ensureActive()
        val end = start + minOf(file.size - start, 4L * 1024 * 1024) - 1
        val length = (end - start + 1).toInt()
        retryIo(job, onRetry) {
            connected(server, "files/original?${file.query}") { http ->
                if (file.size > 0) http.setRequestProperty("Range", "bytes=$start-$end")
                http.setRequestProperty("Accept-Encoding", "identity")
                http.readTimeout = 30000
                checkTemporary(http.responseCode)
                when (http.responseCode) {
                    401, 403 -> throw PairProblem("Access denied. Refresh the server destinations.")
                    404 -> throw SourceUnavailable("Original unavailable. Refresh the folder or check the NAS version.")
                    409 -> throw SourceUnavailable("This file changed. Refresh the folder before trying again.")
                    200 -> if (file.size != 0L) throw IOException("Expected partial content")
                    206 -> if (file.size == 0L || http.getHeaderField("Content-Range") != "bytes $start-$end/${file.size}")
                        throw IOException("Unexpected range")
                    else -> throw PairProblem("NAS returned HTTP ${http.responseCode}. Try again.")
                }
                if (http.contentLengthLong != end - start + 1) throw IOException("Unexpected length")
                http.inputStream.use { input ->
                    var received = 0
                    while (received < length) {
                        job.ensureActive()
                        val n = input.read(buffer, received, minOf(128 * 1024, length - received))
                        if (n < 1) throw java.io.EOFException("Incomplete download")
                        received += n
                    }
                    if (input.read() != -1) throw IOException("Unexpected trailing data")
                }
            }
        }
        // A failed range can be replayed without writing partial or duplicate bytes.
        job.ensureActive()
        output.write(buffer, 0, length)
        start += length
        progress(start)
    } while (start < file.size)
    job.ensureActive()
}
