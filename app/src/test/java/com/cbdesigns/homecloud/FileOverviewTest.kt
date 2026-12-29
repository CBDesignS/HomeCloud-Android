package com.cbdesigns.homecloud

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class FileOverviewTest {
    private fun entry(name: String, size: Long = 9, date: Long = 1) =
        Entry(name, if (name.endsWith(".jpg")) "image" else "file", size, date, "", "")

    @Test fun activityKeepsNewestOrClears() {
        val log = (40 downTo 1).map { it.toString() }
        assertEquals(log.take(5), retainedActivity(log, RECENT_ACTIVITY))
        assertTrue(retainedActivity(log, 0).isEmpty())
        assertEquals(40, log.size)
    }

    @Test fun copiesAreHintsAndAudioIsSeparate() {
        val files = listOf(entry("a.jpg"), entry("a (1).jpg"), entry("a (2).jpg", 12),
            entry("a (HomeCloud 0123456789abcdef).jpg", 8), entry("z.MP3"), entry("other.txt"))
        assertEquals(setOf(files[0], files[1], files[3]),
            filterFiles(files, "", "Possible copies", "Name A–Z").toSet())
        assertEquals(listOf(files[4]), filterFiles(files, "Z.", "Audio", "Newest"))
        assertEquals(listOf(files[5]), filterFiles(files, "", "Other files", "Newest"))
        assertEquals(files[2], filterFiles(files, "", "Photos", "Largest").first())
    }

    @Test fun invalidOrMissingSpaceIsHidden() {
        assertNull(volumeOrNull(-1, -1))
        assertNull(volumeOrNull(0, 0))
        assertNull(volumeOrNull(100, 101))
        assertEquals(Volume(100, 0), volumeOrNull(100, 0))
    }

    @Test fun changedPagesFailClosed() {
        val first = Page(listOf(entry("a")), 2, 18)
        assertThrows(PairProblem::class.java) { runBlocking { loadListing(first, true) { first } } }
        assertThrows(PairProblem::class.java) { runBlocking { loadListing(first, true) { Page(emptyList(), 2, 18) } } }
    }

    @Test fun mobileFilesAcrossPages() {
        val fixture = System.getenv("HC_BROWSER_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        val first = readPage(server, "mobile", "date", 0)
        assertEquals(100, first.files.size)
        assertEquals(103, first.total)
        assertNotNull(first.volume)
        assertTrue(first.files.none { it.name == "Holiday.MP4" })
        val all = runBlocking { loadListing(first, true) { readPage(server, "mobile", "date", it) } }
        assertEquals(first.volume, all.volume)
        assertEquals(103, all.files.size)
        assertEquals(1102L, all.bytes)
        val match = filterFiles(all.files, "holiday", "Videos", "Largest").single()
        assertEquals("Holiday.MP4", match.name)
        assertEquals(match, filterFiles(all.files, "", "All files", "Oldest").first())
        assertEquals(match, filterFiles(all.files, "", "All files", "Largest").first())
    }
}
