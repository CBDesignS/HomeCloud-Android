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

class RestoreRecoveryTest {
    private fun entry(name: String) = Entry(name, "file", 10L, 1L, "v1", "sensitive-query")
    private fun sandbox(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("recovery").toFile()
        try { block(dir) } finally { dir.deleteRecursively() }
    }

    @Test fun ambiguousPublicationRequiresExplicitSelection() = sandbox { dir ->
        val files = listOf(entry("A.bin"), entry("B.bin"), entry("C.bin"))
        val marks = RestoreJournal(dir).begin("device", "mobile", "Downloads",
            planRestore(files, setOf("C.bin"), 20), null)
        marks.beforePublish("A.bin")
        val reopened = RestoreJournal(dir)
        val queue = reopened.read()!!
        assertEquals(2, queue.files.size)
        assertEquals(setOf("A.bin"), queue.compare(files).excluded)
        assertFalse(dir.listFiles()!!.single().readText().contains("sensitive-query"))
        assertThrows(PairProblem::class.java) { queue.verifyOwner("other", "mobile") }
        assertThrows(PairProblem::class.java) { queue.verifyOwner("device", "other") }
        assertThrows(PairProblem::class.java) {
            reopened.begin("device", "mobile", "other", planRestore(files, null, null), null)
        }
        val kept = File(dir, "kept.txt").apply { writeText("done") }
        reopened.discard()
        assertNull(reopened.read())
        assertEquals("done", kept.readText())
    }

    @Test fun multipleRestartsKeepUntickedFilesAndRecheckSpace() = sandbox { dir ->
        val files = listOf(entry("one"), entry("two"), entry("three"))
        val journal = RestoreJournal(dir)
        val marks = journal.begin("phone", "mobile", "Downloads", planRestore(files, null, 100), null)
        marks.beforePublish("one")
        marks.saved("one")
        val queue = RestoreJournal(dir).read()!!
        val pending = queue.compare(files).files
        assertEquals(files.drop(1), pending)
        assertTrue(planRestore(pending, null, 19).insufficient)
        journal.begin("phone", "mobile", "Elsewhere", planRestore(pending.take(1), setOf("two"), 0), queue)
        val remaining = RestoreJournal(dir).read()!!
        assertEquals("three", remaining.files.single().name)
        val last = journal.begin("phone", "mobile", "Elsewhere", planRestore(listOf(files.last()), null, 10), remaining)
        last.beforePublish("three")
        last.saved("three")
        assertNull(RestoreJournal(dir).read())
    }

    @Test fun mobileFilesInterruptReopenAndResume() = sandbox { dir ->
        val fixture = System.getenv("HC_RECOVERY_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        val id = "mobile"
        val owner = server.getString("sha256") + "/" + server.getString("device_id")
        fun list() = runBlocking {
            loadListing(readPage(server, id, "date", 0), true) { readPage(server, id, "date", it) }
        }.files.sortedBy { it.name }
        val before = list()
        val plan = planRestore(before, emptySet(), null)
        val marks = RestoreJournal(dir).begin(owner, id, "Mobile Files", plan, null)
        val job = Job()
        fun save(file: Entry, progress: RestoreJournal.Marks) {
            val output = ByteArrayOutputStream()
            downloadOriginal(server, file, output, job) {}
            progress.beforePublish(file.name)
            val target = File(dir, file.name)
            assertTrue(target.createNewFile())
            target.writeBytes(output.toByteArray())
            progress.saved(file.name)
        }
        assertThrows(IOException::class.java) {
            RestoreBatch(plan).run(job) { file, index, _ ->
                if (index == 2) throw IOException("Simulated shutdown")
                save(file, marks)
            }
        }
        val next = RestoreJournal(dir)
        val queue = next.read()!!
        queue.verifyOwner(owner, id)
        val after = list()
        val review = queue.compare(after)
        assertEquals(setOf("B.txt"), review.changed)
        assertEquals(listOf("C.txt"), review.missing)
        val safe = review.files.filterNot { it.name in review.excluded }
        assertEquals("D.txt", safe.single().name)
        val resumed = planRestore(safe, emptySet(), 1000)
        val progress = next.begin(owner, id, "Mobile Files", resumed, queue)
        RestoreBatch(resumed).run(job) { file, _, _ -> save(file, progress) }
        assertEquals(listOf("B.txt","C.txt"), RestoreJournal(dir).read()!!.files.map { it.name })
        next.discard()
        assertEquals("A.txt", File(dir, "A.txt").readText())
        assertEquals("D.txt", File(dir, "D.txt").readText())
    }
}
