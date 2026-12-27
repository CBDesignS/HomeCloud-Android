package com.cbdesigns.homecloud

import kotlinx.coroutines.Job
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class TransferTest {
    @Test fun retriesAreBounded() {
        val events = mutableListOf<Int>()
        var attempts = 0
        assertThrows(TemporaryResponse::class.java) {
            retryIo(Job(), { events.add(it) }, {}) { attempts++; throw TemporaryResponse(503) }
        }
        assertEquals(3, attempts)
        assertEquals(listOf(1, 2), events)
        assertTrue(temporary(java.net.SocketTimeoutException()))
        assertFalse(temporary(javax.net.ssl.SSLHandshakeException("untrusted")))
        assertFalse(temporary(java.io.FileNotFoundException()))
        assertFalse(temporary(PairProblem("not authorised")))
        for (status in listOf(401, 403, 409, 507)) checkTemporary(status)
    }

    @Test fun stopDuringBackoff() {
        val job = Job()
        var attempts = 0
        assertThrows(kotlinx.coroutines.CancellationException::class.java) {
            retryIo(job, {}, { job.cancel() }) { attempts++; throw java.net.SocketTimeoutException() }
        }
        assertEquals(1, attempts)
    }

    @Test fun restoreNames() {
        listOf(".hidden", "../bad", "a/b", "a:b", "A".repeat(256)).forEach { assertFalse(validRestoreName(it)) }
        assertTrue(validRestoreName("Café + beach.png"))
    }
    @Test fun scheduleOnlyIncludesOptedInRules() {
        val selected = Rule(name = "Photos", automatic = true)
        val others = listOf(Rule(name = "Private"), selected, Rule(name = "Music"))
        assertTrue(automaticRules(Options(), others).isEmpty())
        assertEquals(listOf(selected), automaticRules(Options(enabled = true), others))
        assertTrue(automaticRules(Options(enabled = true), emptyList()).isEmpty())
    }

    @Test fun dailyCheckRollsOverAfterTarget() {
        val now = java.time.LocalDateTime.of(2026, 12, 31, 19, 30)
        assertEquals(30 * 60000L, dailyDelay(now, 1200))
        assertEquals(23 * 3600000L, dailyDelay(now, 1110))
        assertEquals(0L, dailyDelay(now, 1170))
    }
    @Test fun filters() {
        assertTrue(accepts("Photos", "image/jpeg"))
        assertFalse(accepts("Photos", "video/mp4"))
        assertTrue(accepts("Videos", "video/mp4"))
        assertFalse(accepts("Videos", "image/png"))
        assertTrue(accepts("Audio", "audio/wav"))
        assertTrue(accepts("All accessible files", "application/pdf"))
        assertFalse(accepts("Photos and videos", "audio/mpeg"))
    }

    // The optional loopback fixture owns both ends. Never use real phone credentials.
    @Test fun loopback() {
        val fixture = System.getenv("HOMECLOUD_TEST_FIXTURE")
        assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").matches(Regex("https://127[.]0[.]0[.]1:[0-9]+")))
        val rule = Rule(id = "sample", destination = "camera")
        val bytes = ByteArray(4194321) { (it % 251).toByte() }
        val file = Source("", "Camera + 01 & café.jpg", bytes.size.toLong(), 1000)
        fun checkpoint() = request(server, "device").getJSONObject("rules").optLong("sample", 0)
        fun send(files: List<Source>, cutoff: Long, open: (Source) -> java.io.InputStream?) =
            transfer(open, server, listOf(Plan(rule, files, cutoff, checkpoint())), Job()) { _, _, _, _ -> }
        assertEquals(Counts(1, 0), send(listOf(file), 1100) { bytes.inputStream() })
        assertEquals(Counts(0, 1), send(listOf(file), 1200) { error("Duplicate opened") })
        val other = file.copy(name = "Retry.bin", modified = 1300)
        assertTrue(runCatching { send(listOf(other), 1400) { null } }.isFailure)
        assertEquals(1200L, checkpoint())
        var opened = 0
        assertEquals(Counts(0, 1), send(listOf(other), 1400) { opened++; bytes.inputStream() })
        assertEquals(1, opened)
        val tied = List(501) { Source("", "equal-$it.jpg", 1, 2000) }
        assertEquals(Counts(0, 501), send(tied, 2100) {
            error("Expected pre-existing files")
        })
        assertEquals(2100L, checkpoint())
        assertEquals(Counts(), send(emptyList(), 2200) { error("Empty scan") })
        assertEquals(2200L, checkpoint())
        val library = LibraryClient(server)
        val first = library.page("camera", "name", 0)
        assertEquals(503, first.total)
        assertEquals(100, first.files.size)
        assertEquals(3, library.page("camera", "name", 500).files.size)
        assertEquals(file.name, first.files.first().name)
        val restored = java.io.ByteArrayOutputStream()
        library.original(first.files.first(), restored, Job()) {}
        assertArrayEquals(bytes, restored.toByteArray())
        val partial = java.io.ByteArrayOutputStream()
        val stop = Job()
        assertThrows(kotlinx.coroutines.CancellationException::class.java) {
            library.original(first.files.first(), partial, stop) { stop.cancel() }
        }
        assertTrue(partial.size() in 1 until bytes.size)
        assertEquals(2200L, checkpoint())
        assertTrue(runCatching { library.page("unauthorized", "name", 0) }.isFailure)
        val wrongPin = JSONObject(server.toString()).put("sha256", "0".repeat(64))
        assertThrows(javax.net.ssl.SSLException::class.java) { request(wrongPin, "device") }
        val test = File.createTempFile("hc-test", ".txt")
        try {
            val name = verifyTransfer(server, Destination("camera", "Fixture"), test, Job()) {}
            assertTrue(name.startsWith("HomeCloud-check-"))
            assertEquals(2200L, checkpoint())
        } finally { test.delete() }
    }
}
