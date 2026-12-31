package com.cbdesigns.homecloud

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DeviceUsageTest {
    @Test fun storageFromPairedNas() {
        val fixture = System.getenv("HC_USAGE_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val usage = requireNotNull(destinations(server, true).single().usage)
        assertEquals(2L, usage.files)
        assertEquals(42L, usage.uploaded)
        assertTrue(requireNotNull(usage.free) in 0L..requireNotNull(usage.total))
        assertTrue(usage.description { "$it B" }.contains("42 B"))
        assertNull(destinations(server).single().usage)
    }

    @Test fun pausedPhoneKeepsPairing() {
        val error = runCatching { checkTemporary(423) }.exceptionOrNull()
        assertTrue(error is PairProblem && error.detail.contains("Resume"))
    }
}
