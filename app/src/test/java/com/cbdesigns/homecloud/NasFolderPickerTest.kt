package com.cbdesigns.homecloud

import java.io.File
import kotlinx.coroutines.Job
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NasFolderPickerTest {
    @Test fun storedDestinationAndCheckpoint() {
        val old = Rule(destination = "mobile", label = "Mobile Files")
        val json = old.json().apply { remove("nasFolder") }
        assertEquals("", Rule.read(json).nasFolder)
        val selected = old.copy(nasFolder = "Pictures/Screenshots")
        assertTrue(selected.usesPaths)
        assertFalse(selected.recursive)
        assertEquals(selected, Rule.read(selected.json()))
        assertTrue(selected.needsNewCheckpoint(old))
        assertFalse(selected.copy(automatic = true).needsNewCheckpoint(selected))
        assertEquals("Mobile Files/Pictures/Screenshots", selected.targetLabel())
    }

    @Test fun screenshotsOnMobileFiles() {
        val fixture = System.getenv("HC_SUBFOLDER_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val client = LibraryClient(server)
        val root = "mobile"
        val first = client.folders(root, "")
        assertTrue(first.allowed)
        val path = client.createFolder(root, "", "Screenshots")
        assertTrue(path in client.folders(root, "").children)
        assertTrue(client.folders(root, path).children.isEmpty())
        assertTrue(runCatching { client.createFolder(root, "", "Screenshots") }.exceptionOrNull() is PairProblem)
        val rule = Rule(id = "screens", destination = root, nasFolder = path)
        val job = Job()
        val bytes = "synthetic screenshot".toByteArray()
        val plan = backupContext(server, job) {}.plan(rule) { mapped, previous ->
            val name = relativeFile(mapped.nasFolder, "Screen 01.png")
            Plan(mapped, listOf(Source("", name, bytes.size.toLong(), 1000)), 1100, previous)
        }
        val sent = transfer({ bytes.inputStream() }, server, listOf(plan), job) { _, _, _, _ -> }
        assertEquals(Counts(1, 0), sent)
        assertTrue(readPage(server, root, "date", 0).files.none { it.name == "Screen 01.png" })
        assertEquals("Screenshots/Screen 01.png", readPage(server, root, "date", 0, path).files.single().name)
        assertEquals("verified", verifyBatch(server, root, plan.files, true, job) { bytes.inputStream() }.single().status)
        val nested = client.createFolder(root, path, "Work + Café")
        assertEquals("Screenshots/Work + Café", nested)
        assertEquals(listOf(nested), client.folders(root, path).children)
    }
}
