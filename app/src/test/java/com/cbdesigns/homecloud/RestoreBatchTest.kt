package com.cbdesigns.homecloud

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RestoreBatchTest {
    private fun entry(name: String, size: Long = 100) = Entry(name, "file", size, 1L, "v", "")

    @Test fun checkSpaceAfterConflictsAndExclusions() {
        val files = listOf(entry("one.mp3"), entry("Two.mp3"), entry("two.mp3"), entry("blank", 0))
        val folder = planRestore(files, setOf("ONE.mp3"), 100)
        assertEquals(setOf("one.mp3", "two.mp3"), folder.skips)
        assertEquals(100L, folder.required)
        assertFalse(folder.insufficient)
        val download = planRestore(files, null, 299)
        assertTrue(download.insufficient)
        assertThrows(IllegalStateException::class.java) {
            RestoreBatch(download).run(Job()) { _, _, _ -> fail("Insufficient space") }
        }
        assertNull(planRestore(files, emptySet(), null).free)
        assertThrows(ArithmeticException::class.java) {
            planRestore(listOf(entry("a", Long.MAX_VALUE), entry("b")), null, null)
        }
    }

    @Test fun retryAfterWriteFailureRetainsOnlyUnfinished() {
        val files = listOf("a","b","c","d").map { entry(it) }
        val batch = RestoreBatch(planRestore(files, setOf("b"), null))
        assertThrows(IOException::class.java) {
            batch.run(Job()) { file, _, _ -> if (file.name == "c") throw IOException() }
        }
        assertEquals(listOf("Saved","Skipped","Failed","Remaining"), batch.details().map { it.outcome })
        assertEquals(files.takeLast(2), batch.retry)
        val job = Job()
        val stopped = RestoreBatch(planRestore(files, null, null))
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            stopped.run(job) { _, _, _ -> job.cancel() }
        }
        assertEquals(files.drop(1), stopped.retry)
    }

    @Test fun rateUsesTransferredBytesAndElapsedTime() {
        assertNull(restoreRate(1, 2, 900))
        assertNull(restoreRate(0, 0, 2000))
        assertEquals(TransferRate(500, 3), restoreRate(1000, 2200, 2000))
    }

    @Test fun mobileFilesRestoreAcrossPagesAndRetryOnlyOne() {
        val fixture = System.getenv("HC_RESTORE_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        val listing = runBlocking {
            loadListing(readPage(server, "mobile", "date", 0), true) { readPage(server, "mobile", "date", it) }
        }
        val selected = filterFiles(listing.files, "Track", "Audio", "Name A–Z")
            .filterNot { it.name == "Track 05.mp3" }
        assertEquals(4, selected.size)
        val batch = RestoreBatch(planRestore(selected, setOf("Track 02.mp3"), Long.MAX_VALUE))
        val saved = mutableMapOf<String, Int>()
        val job = Job()
        fun copy(file: Entry, index: Int, before: Long) {
            assertTrue(index > 0 && before >= 0L)
            val output = ByteArrayOutputStream()
            downloadOriginal(server, file, output, job) {}
            assertTrue(file.name !in saved)
            saved[file.name] = output.size()
            assertEquals(file.size, output.size().toLong())
            assertTrue(output.toByteArray().all { it == file.name[7].code.toByte() })
        }
        batch.run(job, ::copy)
        assertEquals(listOf("Saved","Skipped","Failed","Saved"), batch.details().map { it.outcome })
        assertEquals("Track 03.mp3", batch.retry.single().name)
        val dir = Files.createTempDirectory("restore-log").toFile()
        try {
            val history = TransferHistory("Restore")
            history.restoreResults(batch.details())
            val record = history.snapshot(dir)
            val details = readDetails(dir, record.key)
            assertEquals("Track 03.mp3", matchingFiles(details, null, "Failed", "03").single().name)
            assertTrue(record.totals.isEmpty())
        } finally { dir.deleteRecursively() }
        val retry = RestoreBatch(planRestore(batch.retry, null, null))
        retry.run(job, ::copy)
        assertTrue(retry.retry.isEmpty())
        assertEquals(3, saved.size)
    }
}
