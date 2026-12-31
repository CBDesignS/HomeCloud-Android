package com.cbdesigns.homecloud

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GuidedSetupTest {
    @Test fun phoneChecksOnlyGrantedFolders() {
        val fixture = System.getenv("HC_SETUP_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val folder = destinations(server, true).single()
        assertEquals("Mobile Files", folder.label)
        assertEquals(NasAccess(true, true, true), folder.access)
        val legacy = destinations(server).single()
        assertNull(legacy.access)
        assertTrue(legacy.available)
        assertFalse(folder.copy(access = NasAccess(true, false, false)).available)
        assertFalse(folder.copy(access = NasAccess(false, true, false)).available)
    }
}
