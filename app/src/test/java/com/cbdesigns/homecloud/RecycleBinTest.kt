package com.cbdesigns.homecloud

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecycleBinTest {
    @Test fun recycleAndRestore() {
        val fixture = System.getenv("HC_BIN_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val folder = destinations(server, true).single()
        assertEquals(BinGrant(30, true, manualOnly = true), folder.bin)
        val client = LibraryClient(server)
        val file = readPage(server, folder.id, "name", 0).files.single()
        val id = client.binCall(folder.id, "move", JSONObject().put("name", file.name)
            .put("version", file.version)).getString("id")
        assertEquals(0, readPage(server, folder.id, "name", 0).total)
        val item = client.binCall(folder.id, "list").getJSONArray("items").getJSONObject(0)
        assertEquals(id, item.getString("id"))
        assertTrue(client.binCall(folder.id, "action", JSONObject().put("action", "restore")
            .put("id", id)).getBoolean("ok"))
        assertEquals(file.name, readPage(server, folder.id, "name", 0).files.single().name)
    }
}
