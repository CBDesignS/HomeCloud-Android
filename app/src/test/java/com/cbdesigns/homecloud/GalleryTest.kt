package com.cbdesigns.homecloud

import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GalleryTest {
    @Test fun mediaChecks() = runBlocking {
        val fixture = System.getenv("HC_GALLERY_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val client = LibraryClient(server)
        val files = readPage(server, "mobile", "name", 0).files
        val original = files.single { it.name == "Original.jpg" }
        val candidates = mutableListOf<Entry>()
        val groups = exactCopies(files, { candidates.add(it); client.digest(it) }) { _, _ -> }
        assertEquals(3, candidates.size)
        assertEquals(setOf("Original.jpg", "Same.jpg"), groups.single().map { it.name }.toSet())
        assertEquals("51.500000, -1.250000", client.coordinates(original))
        assertTrue("Camera" to "Demo camera" in client.metadata(original))
        assertFalse(request(server, "files/details?" + original.query).has("latitude"))
        assertNotEquals(favouriteKey("one", "mobile", original), favouriteKey("two", "mobile", original))
        assertEquals(favouriteKey("one", "mobile", original), favouriteKey("one", "mobile", original.copy(query="new")))
    }

    @Test fun datesAndLocation() {
        val files = listOf("2026-12-31", "2027-01-01", "2027-01-02", "2027-02-01").map {
            Entry(it, "image", 10L, Instant.parse(it + "T12:00:00Z").toEpochMilli(), "v", "q")
        }
        assertEquals(listOf(2, 3, 4), listOf("Year", "Month", "Day").map { gallerySections(files, it, ZoneOffset.UTC).size })
        assertEquals("51.500000, -1.250000", videoCoordinates("+51.5000-001.2500/"))
        assertNull(videoCoordinates("+95.00+182.0/"))
    }

    @Test fun batchStopsAtStaleFile() = runBlocking {
        val fixture = System.getenv("HC_GALLERY_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val client = LibraryClient(server)
        val rows = readPage(server, "mobile", "name", 0).files.associateBy { it.name }
        val first = rows.getValue("Same.jpg")
        val stale = rows.getValue("Different.jpg").copy(version = "stale")
        val group = listOf(first, stale, rows.getValue("Unique.mp4"))
        val progress = mutableListOf<Int>()
        assertEquals(1, moveGalleryFiles(client, "mobile", group) { progress.add(it) })
        assertEquals(listOf(1, 2), progress)
        val after = readPage(server, "mobile", "name", 0).files
        assertEquals(rows.keys - first.name, after.map { it.name }.toSet())
        val item = client.binCall("mobile", "list").getJSONArray("items").getJSONObject(0)
        assertTrue(client.binCall("mobile", "action", JSONObject()
            .put("action","restore").put("id",item.getString("id"))).getBoolean("ok"))
    }
}
