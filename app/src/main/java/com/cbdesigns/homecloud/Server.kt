package com.cbdesigns.homecloud

import java.net.Proxy
import java.net.URI
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.*
import org.json.JSONObject

class PairProblem(val detail: String) : Exception()
data class NasAccess(val readable: Boolean, val writable: Boolean, val subfolders: Boolean)

data class FolderUsage(val free: Long?, val total: Long?, val low: Boolean,
                       val files: Long, val uploaded: Long) {
    fun description(format: (Long) -> String): String = listOfNotNull(
        if (free != null && total != null && total > 0)
            "${format(free)} free of ${format(total)}" else null,
        if (files > 0) "This phone · $files ${if (files == 1L) "file" else "files"} uploaded (${format(uploaded)}) since v0.2.15" else null
    ).joinToString("\n")
}

data class BinTotal(val files: Long, val bytes: Long)
data class BinGrant(val days: Int, val purge: Boolean, val manualOnly: Boolean = false) {
    val policy: String get() = if (manualOnly)
        "Items stay in the bin until restored or permanently deleted."
    else "Bin items expire after $days days."

    fun dateLabel(seconds: Long, format: (Long) -> String): String = when {
        seconds == 253402300799L -> "Manual removal only"
        seconds !in 0L..253402300798L -> "Date unavailable"
        manualOnly -> "Review after " + format(seconds * 1000L)
        else -> "Expires " + format(seconds * 1000L)
    }
}

internal fun binGrant(row: JSONObject) =
    BinGrant(row.getInt("days"), row.getBoolean("purge"), row.opt("manual_only") == true)

data class Destination(val id: String, val label: String, val access: NasAccess? = null,
                       val usage: FolderUsage? = null, val bin: BinGrant? = null, val totals: BinTotal? = null) {
    val available get() = access == null || (access.readable && access.writable)
    val accessSummary get() = when {
        access == null -> "Browse files · permissions unknown"
        !access.readable -> "Unavailable · check NAS mount and permissions"
        !access.writable -> "Read only · check NAS write permissions"
        access.subfolders -> "Read and write · includes permitted subfolders"
        else -> "Read and write · this folder only"
    }
}

private val secret = Regex("[A-Za-z0-9_-]{43}")

private fun JSONObject.requiredText(key: String): String {
    val text = opt(key)
    require(text is String && text.isNotBlank() && text.none { it.isISOControl() })
    return text
}

internal fun privateLanHost(host: String): Boolean {
    val ip = host.split('.').map { it.toIntOrNull() ?: return false }
    return ip.size == 4 && ip.all { it in 0..255 } && ip.joinToString(".") == host &&
        (ip[0] == 10 || ip[0] == 192 && ip[1] == 168 || ip[0] == 172 && ip[1] in 16..31)
}

fun invitation(raw: String): JSONObject {
    require(raw.length <= 4096)
    val qr = JSONObject(raw)
    require(qr.opt("v") == 1)
    require(qr.requiredText("server").length <= 128)
    val name = qr.requiredText("name")
    require(name.codePointCount(0, name.length) <= 64)
    require(secret.matches(qr.requiredText("code")))
    require(qr.requiredText("sha256").matches(Regex("[a-f0-9]{64}")))
    val address = qr.requiredText("url")
    val uri = URI(address)
    require(uri.port in 1..65535 && address == "https://${uri.host}:${uri.port}")
    require(privateLanHost(uri.host))
    return qr
}

// The admin's QR is the trust anchor for the NAS's self-signed certificate.
private class PinnedTrust(val pin: String) : X509TrustManager {
    fun verify(cert: X509Certificate) {
        cert.checkValidity()
        val hash = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        if (hash.joinToString("") { "%02x".format(it) } != pin)
            throw CertificateException("Unexpected HomeCloud certificate")
    }
    override fun checkServerTrusted(chain: Array<X509Certificate>, auth: String) =
        verify(chain.firstOrNull() ?: throw CertificateException())
    override fun checkClientTrusted(chain: Array<X509Certificate>, auth: String): Unit =
        throw CertificateException()
    override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
}

// Scoped by the automatic worker's coroutine. Never fall back to another network.
internal val backupNetwork = ThreadLocal<android.net.Network>()

internal fun <T> connected(server: JSONObject, endpoint: String, action: (HttpsURLConnection) -> T): T {
    val origin = server.getString("url")
    val pairing = endpoint == "pair"
    val url = URI("$origin/api/v1/$endpoint").toURL()
    val trust = PinnedTrust(server.getString("sha256"))
    val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
    val network = backupNetwork.get()
    val http = (if (network == null) url.openConnection(Proxy.NO_PROXY)
        else network.openConnection(url, Proxy.NO_PROXY)) as HttpsURLConnection
    try {
        http.sslSocketFactory = tls.socketFactory
        http.hostnameVerifier = HostnameVerifier { host, session ->
            host == url.host && runCatching {
                trust.verify(session.peerCertificates.first() as X509Certificate)
            }.isSuccess
        }
        http.instanceFollowRedirects = false
        http.useCaches = false
        http.connectTimeout = 8000
        http.readTimeout = if (endpoint.startsWith("bin/") || endpoint.startsWith("files/digest?")) 1_800_000 else 15000
        if (!pairing) http.setRequestProperty("Authorization", "Bearer " + server.getString("token"))
        return action(http)
    } finally { http.disconnect() }
}

internal fun request(server: JSONObject, endpoint: String, payload: JSONObject? = null,
    size: Long = 0, stream: ((java.io.OutputStream) -> Unit)? = null): JSONObject =
    connected(server, endpoint) { http ->
        val pairing = endpoint == "pair"
        if (stream != null) {
            http.readTimeout = 60000
            http.requestMethod = "PUT"
            http.doOutput = true
            http.setFixedLengthStreamingMode(size)
            http.setRequestProperty("Content-Type", "application/octet-stream")
            http.outputStream.use(stream)
        } else if (payload != null) {
            if (endpoint in setOf("files/check", "files/repair", "files/verify", "files/copies")) {
                // Allow a NAS read for large duplicates without delaying ordinary retries.
                val rows = payload.getJSONArray("files")
                val bytes = (0 until rows.length()).sumOf { rows.getJSONObject(it).getLong("size") }
                http.readTimeout = (15_000L + bytes / 16_384L).coerceAtMost(1_800_000L).toInt()
            }
            val body = payload.toString().toByteArray()
            http.requestMethod = "POST"
            http.doOutput = true
            http.setFixedLengthStreamingMode(body.size)
            http.setRequestProperty("Content-Type", "application/json")
            http.outputStream.use { it.write(body) }
        }
        val status = http.responseCode
        if (!pairing) checkTemporary(status)
        if (endpoint == "files/copies" || endpoint == "bin/duplicate") when (status) {
            404 -> throw PairProblem("Update HomeCloud Docker to v0.2.21 to compare files.")
            409 -> throw PairProblem("Files changed or no longer match. Scan again before recycling.")
        }
        if (endpoint.startsWith("bin/") && status == 409)
            throw PairProblem("The file changed, its name is occupied or the bin is unavailable. Refresh and check the NAS.")
        if (endpoint == "folders" && status == 409)
            throw PairProblem("Name already taken or parent folder unavailable. Refresh and choose again.")
        if (endpoint == "folders" && status == 400)
            throw PairProblem("Choose a shorter folder name without special characters.")
        when (status) {
            200, 201 -> JSONObject(http.inputStream.bufferedReader().use {
                val result = StringBuilder()
                val buf = CharArray(4096)
                while (true) {
                    val n = it.read(buf)
                    if (n < 0) break
                    result.append(buf, 0, n)
                    require(result.length <= 262144)
                }
                result.toString()
            })
            404 -> if (endpoint.startsWith("folders?") && endpoint.contains("&folder=&"))
                JSONObject().put("folder", "").put("allowed", false).put("total", 0).put("children", org.json.JSONArray())
            else throw PairProblem("This feature needs a newer HomeCloud Docker server.")
            422 -> throw PairProblem("File changed or checksum mismatch. Retry after the file stops changing.")
            507 -> throw PairProblem("NAS storage unavailable. Check free space and write access.")
            401, 403, 409 -> throw PairProblem(if (pairing)
                "Code expired, already used or permissions changed. Generate a new device QR."
                else if (status == 409) "Batch or destination changed. Refresh destinations and retry."
                else if (status == 403) "Access denied. Check destination permissions and refresh."
                else "Access denied. Forget this server and pair again.")
            else -> throw PairProblem("HomeCloud returned HTTP $status. Check the NAS and try again.")
        }
    }

fun exchange(qr: JSONObject): JSONObject {
    val result = request(qr, "pair", JSONObject().put("code", qr.getString("code")))
    require(secret.matches(result.requiredText("token")))
    return JSONObject().apply {
        for (field in listOf("url", "sha256", "name", "server")) put(field, qr.getString(field))
        put("device_id", result.requiredText("device_id"))
        put("token", result.getString("token"))
    }
}

fun destinations(server: JSONObject, checkAccess: Boolean = false): List<Destination> {
    val rows = request(server, if (checkAccess) "destinations?access=1&storage=1&overview=1" else "destinations").getJSONArray("destinations")
    return List(rows.length()) {
        val row = rows.getJSONObject(it)
        Destination(row.getString("id"), row.getString("label"), row.optJSONObject("access")?.let {
            NasAccess(it.getBoolean("readable"), it.getBoolean("writable"), it.getBoolean("subfolders"))
        }, row.optJSONObject("storage")?.let { storage ->
            val uploads = storage.optJSONObject("uploads")
            FolderUsage(storage.optLong("free", -1L).takeIf { it >= 0 },
                storage.optLong("total", -1L).takeIf { it > 0 }, storage.optBoolean("low"),
                uploads?.optLong("files") ?: 0L, uploads?.optLong("size") ?: 0L)
        }, row.optJSONObject("bin")?.let(::binGrant),
            row.optJSONObject("bin")?.let {
                val count = it.optLong("files", -1)
                val size = it.optLong("bytes", -1)
                if (count >= 0 && size >= 0) BinTotal(count, size) else null
            })
    }
}
