package com.cbdesigns.homecloud

import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Job
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RestoreIntegrityTest {
    private fun entry(name: String = "song.mp3", size: Long = 4) = Entry(name, "file", size, 0, "v", "")
    private fun local(name: String) = LocalCopy(name, name, 4, 1)

    @Test fun rejectDamagedOrTruncatedReadback() {
        for (stored in listOf("s0ng", "son", "songs")) {
            val output = ByteArrayOutputStream()
            val error = runCatching {
                checkedCopy(entry(), Job(), { it(output) }, { stored.byteInputStream() }, { it.write("song".toByteArray()) })
            }.exceptionOrNull()
            assertTrue(error is SourceUnavailable)
        }
    }

    @Test fun protectConflictsAndRecalculateSpace() {
        val files = listOf(entry(), entry("notes.txt"))
        val review = reviewConflicts(files, listOf(local("SONG.mp3"), local("song (HomeCloud 1).mp3"),
            local("notes.txt"))) { file, _ -> if (file.name == "song.mp3") Match.UNKNOWN else Match.IDENTICAL }
        val default = review.plan(files, 3, emptySet())
        assertEquals(0L, default.required)
        assertEquals(setOf("notes.txt"), default.identical)
        val both = review.plan(files, 3, setOf("song.mp3", "notes.txt"))
        assertEquals(mapOf("song.mp3" to "song (HomeCloud 2).mp3"), both.renamed)
        assertTrue(both.insufficient)
        assertEquals(setOf("notes.txt"), both.skips)
    }

    @Test fun mobileFilesCompareAndRestore() {
        val fixture = System.getenv("HC_INTEGRITY_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        val files = readPage(server, "mobile", "date", 0).files
        val job = Job()
        val phone = mutableMapOf("A.txt" to "A.txt", "B.txt" to "other", "C.txt" to "other",
            "C (HomeCloud 1).txt" to "C.txt")
        fun check() = reviewConflicts(files, phone.map { LocalCopy(it.key, it.key, it.value.length.toLong(), 1) }) { file, copy ->
            compareLocal(server, "mobile", file, copy, job) { phone.getValue(copy.name).byteInputStream() }
        }
        val review = check()
        assertEquals(Match.DIFFERENT, review.matches["B.txt"])
        val plan = review.plan(files, null, setOf("B.txt"))
        assertEquals(setOf("A.txt","C.txt"), plan.identical)
        val batch = RestoreBatch(plan)
        batch.run(job) { file, _, _ ->
            val output = ByteArrayOutputStream()
            checkedCopy(file, job, { it(output) }, { output.toByteArray().inputStream() }, {
                downloadOriginal(server, file, it, job, {}, {})
            })
            phone[plan.renamed[file.name] ?: file.name] = output.toString("UTF-8")
        }
        assertEquals(2, batch.saved)
        assertEquals("other", phone["B.txt"])
        assertEquals("B.txt", phone["B (HomeCloud 1).txt"])
        assertEquals(4, check().plan(files, null, emptySet()).identical.size)
    }
}
