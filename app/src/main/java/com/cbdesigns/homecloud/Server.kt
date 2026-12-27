package com.cbdesigns.homecloud

import java.net.Proxy
import java.net.URI
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.*
import org.json.JSONObject

class PairProblem(val detail: String) : Exception()
data class Destination(val id: String, val label: String)

private val secret = Regex("[A-Za-z0-9_-]{43}")

fun invitation(raw: String): JSONObject {
    require(raw.length <= 4096)
    val qr = JSONObject(raw)
    require(qr.getInt("v") == 1 && qr.getString("server").isNotBlank())
    require(qr.getString("name").isNotBlank() && secret.matches(qr.getString("code")))
    require(qr.getString("sha256").matches(Regex("[a-f0-9]{64}")))
    val address = qr.getString("url")
    val uri = URI(address)
    require(uri.port in 1..65535 && address == "https://${uri.host}:${uri.port}")
    val ip = uri.host.split('.').map { it.toInt().also { n -> require(n in 0..255) } }
    require(ip.size == 4 && ip.joinToString(".") == uri.host)
    require(ip[0] == 10 || ip[0] == 192 && ip[1] == 168 || ip[0] == 172 && ip[1] in 16..31)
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

private fun request(server: JSONObject, pairing: Boolean): JSONObject {
    val origin = server.getString("url")
    val endpoint = if (pairing) "pair" else "destinations"
    val url = URI("$origin/api/v1/$endpoint").toURL()
    val trust = PinnedTrust(server.getString("sha256"))
    val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
    val http = url.openConnection(Proxy.NO_PROXY) as HttpsURLConnection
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
        http.readTimeout = 10000
        if (pairing) {
            val body = JSONObject().put("code", server.getString("code")).toString().toByteArray()
            http.requestMethod = "POST"
            http.doOutput = true
            http.setFixedLengthStreamingMode(body.size)
            http.setRequestProperty("Content-Type", "application/json")
            http.outputStream.use { it.write(body) }
        } else http.setRequestProperty("Authorization", "Bearer " + server.getString("token"))
        when (val status = http.responseCode) {
            (if (pairing) 201 else 200) -> return JSONObject(http.inputStream.bufferedReader().use {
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
            401, 403, 409 -> throw PairProblem(if (pairing)
                "Code expired, already used or permissions changed. Generate a new device QR."
                else "Access denied. Forget this server and pair again.")
            else -> throw PairProblem("HomeCloud returned HTTP $status. Check the NAS and try again.")
        }
    } finally { http.disconnect() }
}

fun exchange(qr: JSONObject): JSONObject {
    val result = request(qr, true)
    require(secret.matches(result.getString("token")))
    return JSONObject().apply {
        for (field in listOf("url", "sha256", "name", "server")) put(field, qr.getString(field))
        put("device_id", result.getString("device_id"))
        put("token", result.getString("token"))
    }
}

fun destinations(server: JSONObject): List<Destination> {
    val rows = request(server, false).getJSONArray("destinations")
    return List(rows.length()) {
        val row = rows.getJSONObject(it)
        Destination(row.getString("id"), row.getString("label"))
    }
}
