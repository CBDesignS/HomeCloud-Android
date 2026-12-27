package com.cbdesigns.homecloud

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InvitationTest {
    private fun qr(url: String) = JSONObject()
        .put("v", 1).put("name", "Home").put("server", "fixture")
        .put("code", "a".repeat(43)).put("sha256", "b".repeat(64))
        .put("url", url)

    @Test fun acceptsLanAddresses() {
        for (url in listOf("https://192.168.5.2:8443", "https://10.0.0.1:443", "https://172.31.5.9:1234"))
            assertEquals(url, invitation(qr(url).toString()).getString("url"))
    }

    @Test fun rejectsUnsupportedInvitations() {
        val valid = "https://192.168.5.2:8443"
        val invalid = listOf(qr("http://192.168.5.2:8443"), qr("https://example.org:443"),
            qr("https://203.0.113.7:443"), qr(valid).put("v", 2), qr(valid).put("code", ""),
            qr(valid).put("sha256", "short"), qr(valid).put("name", ""))
        for (input in invalid) assertThrows(IllegalArgumentException::class.java) {
            invitation(input.toString())
        }
    }
}
