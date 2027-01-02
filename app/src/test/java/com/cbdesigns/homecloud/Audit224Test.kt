package com.cbdesigns.homecloud

import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

class Audit224Test {
    @Test fun compatibility() {
        val json = JSONObject().put("days", 30).put("purge", false)
        val legacy = binGrant(json)
        assertEquals("Expires 12000", legacy.dateLabel(12) { it.toString() })
        val current = binGrant(json.put("manual_only", true))
        assertEquals("Review after 12000", current.dateLabel(12) { it.toString() })
        assertFalse(current.purge)
        for (grant in listOf(legacy, current)) {
            assertEquals("Manual removal only", grant.dateLabel(253402300799L) { fail(); "" })
            assertEquals("Date unavailable", grant.dateLabel(Long.MAX_VALUE) { fail(); "" })
        }
    }

    @Test fun boundedListing() {
        val text = "a".repeat(16384)
        assertEquals(listOf(text, "b", "end"), indexLines((text + "\nb\r\nend").reader(), Job()).toList())
        assertThrows(PairProblem::class.java) { indexLines((text + "a").reader(), Job()).toList() }
        val stopped = Job().apply { cancel() }
        assertThrows(CancellationException::class.java) { indexLines("x".reader(), stopped).toList() }
    }

    @Test fun securityAndRetryBoundaries() {
        assertFalse(temporary(SSLException("untrusted")))
        assertFalse(temporary(SocketTimeoutException().apply { initCause(CertificateException()) }))
        assertFalse(temporary(IOException("storage")))
        var calls = 0
        assertThrows(SocketTimeoutException::class.java) {
            retryIo<Unit>(Job(), pause = {}) { calls++; throw SocketTimeoutException() }
        }
        assertEquals(3, calls)
        val job = Job()
        assertThrows(CancellationException::class.java) {
            retryIo<Unit>(job, pause = { job.cancel() }) { throw SocketTimeoutException() }
        }
    }
}
