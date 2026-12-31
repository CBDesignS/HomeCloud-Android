package com.cbdesigns.homecloud

import java.io.File
import java.time.ZoneOffset
import java.time.YearMonth
import java.time.Instant
import kotlinx.coroutines.Job
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MediaBrowserTest {
    @Test fun monthsAndBreadcrumbs() {
        assertEquals(listOf("", "A", "A/B", "A/B/C"), crumbs("A/B/C"))
        val at = Instant.parse("2025-01-01T00:00:00Z").toEpochMilli()
        val photo = Entry("A/photo.jpg", "image", 3, at, "v", "")
        val clip = photo.copy(name = "B/clip.mp4", kind = "video", modified = at - 1)
        val other = photo.copy(name = "a.txt", kind = "file")
        val groups = timelineGroups(listOf(clip, other, photo), ZoneOffset.UTC)
        assertEquals(listOf(YearMonth.of(2025, 1), YearMonth.of(2024, 12)), groups.keys.toList())
        assertEquals(listOf(photo, clip), groups.values.flatten())
        assertEquals(1, timelineGroups(listOf(photo, clip), ZoneOffset.ofHours(-1)).size)
    }

    @Test fun videoDimensionsAndDuration() {
        val info = videoDetails { key -> mapOf(18 to "1920", 19 to "1080", 24 to "90", 9 to "3700000")[key] }.toMap()
        assertEquals("1080 × 1920 px", info["Resolution"])
        assertEquals("1:01:40", info["Duration"])
    }

    @Test fun mobileFilesSearch() {
        val fixture = System.getenv("HC_MEDIA_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val client = LibraryClient(server)
        val root = client.index("mobile", "", Job())
        assertEquals(353, root.total)
        assertEquals(2, root.nestedCount)
        assertEquals(root.files.sumOf { it.size }, root.bytes)
        val matches = filterFiles(root.files, "SAMPLE", "Photos", "Newest")
        assertEquals(setOf("Family/Sample.jpg", "Trip + Café/Sample.jpg"), matches.map { it.name }.toSet())
        val child = client.index("mobile", "Trip + Café", Job())
        assertEquals(1, child.total)
        val details = client.metadata(child.files.single()).toMap()
        assertEquals("640 × 480 px", details["Resolution"])
        assertEquals("Demo camera", details["Camera"])
        assertTrue(details.containsKey("Date taken"))
        assertFalse(details.values.contains("PRIVATE-SERIAL"))
        assertEquals(3, timelineGroups(root.files).values.flatten().size)
    }
}
