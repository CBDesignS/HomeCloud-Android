package com.cbdesigns.homecloud

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecoveryManagementTest {
    @Test fun bulkRecovery() {
        val fixture = System.getenv("HC_RECOVERY_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val folder = destinations(server, true).single()
        assertEquals(BinGrant(30, true, manualOnly = true), folder.bin)
        val client = LibraryClient(server)
        val files = readPage(server, folder.id, "name", 0).files
        assertEquals(2, files.size)
        val ids = files.map { file ->
            client.binCall(folder.id, "move", JSONObject().put("name", file.name)
                .put("version", file.version)).getString("id")
        }
        val summary = client.binCall(folder.id, "list", JSONObject().put("view", "bin"))
        assertTrue(summary.getBoolean("management"))
        assertEquals(15L, summary.getLong("bytes"))
        val reply = client.binCall(folder.id, "manage", JSONObject().put("action", "restore")
            .put("ids", org.json.JSONArray(ids)))
        assertEquals(2, reply.getInt("completed"))
        assertEquals(0, reply.getInt("remaining"))
        val history = client.binCall(folder.id, "list", JSONObject().put("view", "history"))
        assertEquals(4, history.getInt("total"))
        assertEquals("Fixture", history.getJSONArray("items").getJSONObject(0).getString("actor"))
        assertEquals(files.map { it.name }, readPage(server, folder.id, "name", 0).files.map { it.name })
    }
}
