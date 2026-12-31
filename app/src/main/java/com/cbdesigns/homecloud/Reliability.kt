package com.cbdesigns.homecloud

import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import java.io.EOFException
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal class TemporaryResponse(val code: Int) : IOException("HTTP $code")

internal fun temporary(e: Throwable): Boolean {
    if (generateSequence(e) { it.cause }.any {
        it is SSLException || it is java.security.cert.CertificateException
    }) return false
    return e is TemporaryResponse || e is SocketException || e is SocketTimeoutException ||
        e is EOFException || e is UnknownHostException || e is java.net.NoRouteToHostException
}

internal fun checkTemporary(status: Int) {
    if (status == 423) throw PairProblem("Access paused. Resume this phone under Devices on the NAS, then refresh. Your pairing is saved.")
    if (status in setOf(408, 500, 502, 503, 504)) throw TemporaryResponse(status)
}

// Called only in blocking IO code. The caller defines a safe restart boundary.
internal fun <T> retryIo(job: Job, notice: (Int) -> Unit = {},
    pause: (Long) -> Unit = { Thread.sleep(it) }, action: () -> T): T {
    var retries = 0
    while (true) {
        job.ensureActive()
        try {
            return action()
        } catch (e: IOException) {
            job.ensureActive()
            if (!temporary(e) || retries >= 2) throw e
            notice(++retries)
            repeat(if (retries == 1) 10 else 30) {
                job.ensureActive()
                pause(100L)
            }
        }
    }
}

internal fun failureReason(e: Exception) = when (e) {
    is PairProblem -> e.detail
    is SecurityException, is java.io.FileNotFoundException -> "Check folder access and select the folder again."
    is SSLException -> "Secure connection failed. Check the NAS certificate and phone clock."
    is TemporaryResponse -> "NAS temporarily unavailable (HTTP ${e.code}). Try again later."
    is SocketTimeoutException -> "NAS timed out. Check Wi-Fi and try again."
    is IOException -> "Check Wi-Fi, the NAS and phone storage, then retry."
    else -> "Unexpected response or folder data. Refresh destinations and retry."
}
