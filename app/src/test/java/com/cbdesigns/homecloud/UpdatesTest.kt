package com.cbdesigns.homecloud

import org.junit.Assert.*
import org.junit.Test

class UpdatesTest {
    private fun response(v: String) = """{"tag_name":"v$v","draft":false,"prerelease":false,
        "assets":[{"name":"HomeCloud-Android-$v.apk","state":"uploaded","size":100}]}"""

    @Test fun publicBetaPublishedAsStableRelease() {
        val beta = response("0.2.0")
        assertEquals("0.2.0", releaseResult(200, beta, "0.1.16").newer)
        assertNull(releaseResult(200, beta, "0.2.0").newer)
        assertNull(releaseResult(200, beta, "0.2.1").newer)
        for (incomplete in listOf(
            beta.replace("\"prerelease\":false", "\"prerelease\":true"),
            beta.replace("100", "0"), beta.replace("Android-0.2.0", "Android-0.1.16")
        )) assertNull(releaseResult(200, incomplete, "0.1.16").newer)
    }

    @Test fun limitsReleaseResponsesBeforeParsing() {
        val good = response("0.2.0")
        val exact = good.padEnd(RELEASE_LIMIT)
        assertEquals(exact, releaseBody(exact.byteInputStream()))
        val oversized = (exact + "extra").byteInputStream()
        assertNull(releaseBody(oversized))
        assertEquals(4, oversized.available())
        assertNull(releaseResult(200, exact + " ", "0.1.17").newer)
        assertNull(releaseResult(200, good.replace("false", "\"false\""), "0.1.17").newer)
        assertNull(releaseResult(200, good.replace("100", "\"100\""), "0.1.17").newer)
    }

    @Test fun numericVersions() {
        assertEquals("0.1.10", releaseResult(200, response("0.1.10"), "0.1.9").newer)
        assertNull(releaseResult(200, response("0.1.9"), "0.1.10").newer)
        assertTrue(releaseResult(200, response("0.1.10"), "0.1.10").message.contains("up to date"))
    }

    @Test fun unavailableIsNotCurrent() {
        for (code in listOf(403, 404, 429, 500)) {
            val result = releaseResult(code, "", "0.1.9")
            assertNull(result.newer)
            assertFalse(result.message.contains("up to date"))
        }
    }

    @Test fun rejectsIncompleteAndUnstableReleases() {
        val good = response("0.1.10")
        for (body in listOf("invalid", response("0.2.0-beta"), good.replace("false", "true"),
                good.replace(".apk", ".zip"), good.replace("uploaded", "new"))) {
            assertNull(releaseResult(200, body, "0.1.9").newer)
        }
    }
}
