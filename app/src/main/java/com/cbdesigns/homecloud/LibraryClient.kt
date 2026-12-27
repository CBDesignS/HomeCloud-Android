package com.cbdesigns.homecloud

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.util.LruCache
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

internal data class Entry(val name: String, val kind: String, val size: Long, val modified: Long,
    val version: String, val query: String)
internal data class Page(val files: List<Entry>, val total: Int, val bytes: Long)
private fun encoded(s: String) = URLEncoder.encode(s, "UTF-8")

internal class LibraryClient(private val server: JSONObject) {
    private val workers = Semaphore(3)
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun page(id: String, order: String, offset: Int): Page {
        val base = "destination_id=" + encoded(id)
        val data = request(server, "files?$base&sort=$order&offset=$offset")
        val rows = data.getJSONArray("files")
        val files = List(rows.length()) {
            val row = rows.getJSONObject(it)
            val name = row.getString("name")
            val version = row.getString("version")
            Entry(name, row.getString("kind"), row.getLong("size"), row.getLong("modified_ms"), version,
                "$base&name=${encoded(name)}&version=${encoded(version)}")
        }
        return Page(files, data.getInt("total"), data.getLong("bytes"))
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

    suspend fun image(file: Entry, large: Boolean): Bitmap? = workers.withPermit {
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
                http.inputStream.use { BitmapFactory.decodeStream(it) }
            }
        }
        if (bitmap != null && !large) cache.put(file.query, bitmap)
        bitmap
    }
}
