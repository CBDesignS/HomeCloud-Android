package com.cbdesigns.homecloud

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Job
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TransferHistoryTest {
    private val rule = Rule(id = "music", name = "Songs", destination = "mobile", label = "Mobile Files")
    private fun source(name: String) = Source("private-path", name, 3, 1000)

    @Test fun retainedEntriesAndLegacySummaries() {
        val old = "Yesterday\nOne uploaded"
        val log = readActivity(JSONArray().put(old).toString())
        assertEquals(old, log.single().text)
        assertTrue(log.single().key.isEmpty())
        val data = JSONArray()
        repeat(42) { data.put(ActivityRecord("Run $it").json()) }
        assertEquals(40, readActivity(data.toString()).size)
    }

    @Test fun partialRunCanBeFilteredAndCleared() {
        val dir = Files.createTempDirectory("history").toFile()
        try {
            val report = TransferHistory("Wi-Fi")
            val first = source("one.mp3")
            report.confirm(rule, listOf(first), setOf(first.name), emptySet())
            val other = rule.copy(id = "images", name = "Photos")
            report.start(other)
            report.checking(other, source("PXL_20261229_111111111.jpg"))
            report.interrupted("Connection lost")
            val saved = report.snapshot(dir)
            val record = readActivity(JSONArray().put(saved.json()).toString()).single()
            assertEquals(saved, record)
            assertEquals("Connection lost", record.totals.last().error)
            val rows = readDetails(dir, record.key)
            assertEquals("one.mp3", matchingFiles(rows, rule.id, "Uploaded", "ONE").single().name)
            assertEquals(1, matchingFiles(rows, null, "Unconfirmed", "pxl").size)
            assertTrue(matchingFiles(rows, other.id, "Uploaded", "").isEmpty())
            assertEquals(3L, record.totals.sumOf { it.bytes })
            deleteDetails(dir, listOf(record))
            assertTrue(dir.listFiles()!!.isEmpty())
        } finally { dir.deleteRecursively() }
    }

    @Test fun mobileFilesRecordsEachConfirmedResultOnceAfterLostReply() {
        val fixture = System.getenv("HC_HISTORY_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        val dir = Files.createTempDirectory("mobile-history").toFile()
        try {
            val files = listOf("Track 01.mp3", "Track 02.mp3", "Mix.mp3", "PXL_20261229_222222222.jpg").map { source(it) }
            val history = TransferHistory("Manual")
            var retries = 0
            val counts = transfer({ "new".byteInputStream() }, server,
                listOf(Plan(rule, files, 2000, 0)), Job(), { retries++ }, history = history) { _, _, _, _ -> }
            assertEquals(1, retries)
            assertEquals(Counts(3, 1, 1), counts)
            val record = history.snapshot(dir)
            val rows = readDetails(dir, record.key)
            assertEquals(4, rows.size)
            assertEquals(9L, record.totals.single().bytes)
            assertEquals("Track 02.mp3", matchingFiles(rows, null, "Identical", "").single().name)
            assertEquals("Mix.mp3", matchingFiles(rows, null, "Conflicts", "").single().name)
            assertEquals(files.map { it.name }.toSet() - "Track 02.mp3",
                matchingFiles(rows, null, "Uploaded", "").map { it.name }.toSet())
        } finally { dir.deleteRecursively() }
    }
}
