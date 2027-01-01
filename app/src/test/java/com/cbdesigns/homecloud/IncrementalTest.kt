package com.cbdesigns.homecloud

import java.io.File
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class IncrementalTest {
    private class Memory : HashRows {
        val rows = mutableMapOf<String, Pair<Long, String>>()
        override fun read(key: String) = rows[key]
        override fun save(key: String, time: Long, hash: String) { rows[key] = time to hash }
    }

    @Test fun estimate() {
        assertEquals("", fileEstimate(100L, 100L, 0L))
        assertTrue(fileEstimate(100L, 90L, 10_000_000_000L).contains("2 min"))
        assertEquals("", fileEstimate(100L, 0L, 10_000_000_000L))
    }

    @Test fun cacheScopeAndExpiry() {
        var now = 100L
        val rows = Memory()
        val file = Source("uri", "Video.mp4", 3L, 1L)
        val memo = CheckMemo(rows, "scope") { now }
        memo.save(file, "a".repeat(64))
        assertNull(memo.lookup(file.copy(size = 5L)))
        assertNull(memo.lookup(file.copy(modified = 2L)))
        assertNull(CheckMemo(rows, "other") { now }.lookup(file))
        assertNotNull(memo.lookup(file))
        now += 86400000L
        assertNull(memo.lookup(file))
        assertTrue(dueForReview(100L, now, 1))
        assertFalse(dueForReview(100L, now, 7))
        assertFalse(dueForReview(0L, now, 1))
    }

    @Test fun cachedAndStrict() = runBlocking {
        val fixture = System.getenv("HC_INCREMENTAL_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val bytes = ByteArray(8 * 1024 * 1024) { 86 }
        val file = Source("synthetic", "Video.mp4", bytes.size.toLong(), 1L)
        val rows = Memory()
        val job = coroutineContext.job
        val first = CheckMemo(rows, "mobile")
        fun checkOne(memo: CheckMemo, incremental: Boolean, stream: () -> java.io.InputStream?) =
            compareBatch(server, "mobile", listOf(file), true, job, memo, incremental) { stream() }.single().status
        assertEquals("verified", checkOne(first, true) { bytes.inputStream() })
        assertEquals(0, first.serverHits)
        val resumed = CheckMemo(rows, "mobile")
        assertEquals("verified", checkOne(resumed, true) { ByteArray(0).inputStream() })
        assertEquals(1, resumed.phoneHits)
        assertEquals(1, resumed.serverHits)
        assertTrue(runCatching { checkOne(resumed, true) { null } }.exceptionOrNull() is PairProblem)
        bytes[0] = 1
        assertEquals("different", checkOne(resumed, false) { bytes.inputStream() })
        assertEquals(1, resumed.serverHits)
    }
}
