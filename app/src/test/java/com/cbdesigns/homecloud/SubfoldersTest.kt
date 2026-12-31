package com.cbdesigns.homecloud

import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Job
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SubfoldersTest {
    @Test fun optInAndPaths() {
        val old = Rule().json()
        old.remove("recursive")
        assertFalse(Rule.read(old).recursive)
        assertTrue(Rule.read(Rule(recursive = true).json()).recursive)
        for (bad in listOf("../a", "/file", "a//b", ".hidden/file", "x/./file", "a/b/", "x/../file",
            "a/".repeat(17) + "b", "a/" + "x".repeat(256))) assertFalse(bad, validRelative(bad))
        assertTrue(validRelative("a/".repeat(16) + "b"))
        assertTrue(runCatching { relativeFile("artist", "album/song") }.isFailure)
    }

    @Test fun nestedConflictsPreserveDottedFolder() {
        val file = Entry("Artist/Vol.1/track", "file", 4, 1, "v", "")
        val review = reviewConflicts(listOf(file), listOf(LocalCopy(file.name, "uri", 3, 2))) { _, _ -> Match.DIFFERENT }
        assertEquals("Artist/Vol.1/track (HomeCloud 1)", review.alternatives[file.name])
        assertEquals("Artist/Vol.1", restoreFolder(listOf(file)))
        assertTrue(runCatching { restoreFolder(listOf(file, file.copy(name = "Other/track"))) }.isFailure)
    }

    @Test fun grantRequiredBeforeScanning() {
        val rule = Rule(id = "nested", destination = "mobile", recursive = true)
        val server = JSONObject(File(System.getenv("HC_SUBFOLDER_FIXTURE") ?: run {
            org.junit.Assume.assumeTrue(false)
            return
        }).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val context = backupContext(server, Job()) {}
        assertEquals("Mobile Files", context.plan(rule) { mapped, previous ->
            Plan(mapped, emptyList(), 1000, previous)
        }.rule.label)
        val allowed = destinations(server).associateBy { it.id }
        for (supports in listOf(false, true)) {
            val missing = BackupContext(JSONObject(), allowed, supports)
            assertTrue(runCatching { missing.plan(rule) { _, _ -> error("Should not scan") } }.exceptionOrNull() is PairProblem)
        }
    }

    @Test fun nestedMobileFiles() {
        val fixture = System.getenv("HC_SUBFOLDER_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val job = Job()
        val rule = Rule(id = "nested", destination = "mobile", recursive = true)
        val artist = "Artist + Café"
        val albums = listOf("Live", "Studio")
        val files = albums.map { Source(it, "$artist/$it/01.mp3", it.length.toLong(), 1000) }
        fun send(previous: Long) = transfer({ it.uri.byteInputStream() }, server,
            listOf(Plan(rule, files, previous + 1200, previous)), job) { _, _, _, _ -> }
        assertTrue(request(server, "device").getBoolean("paths"))
        assertEquals(Counts(2, 0), send(0))
        assertEquals(Counts(0, 2), send(1200))
        assertEquals(listOf(artist), readPage(server, "mobile", "date", 0).folders)
        assertEquals(albums.map { "$artist/$it" }, readPage(server, "mobile", "date", 0, artist).folders)
        assertTrue(verifyBatch(server, "mobile", files, true, job) { it.uri.byteInputStream() }.all { it.status == "verified" })
        for (source in files) {
            val folder = source.name.substringBeforeLast('/')
            val file = readPage(server, "mobile", "date", 0, folder).files.single()
            assertEquals(source.name, file.name)
            val out = ByteArrayOutputStream()
            checkedCopy(file, job, { it(out) }, { out.toByteArray().inputStream() }, {
                downloadOriginal(server, file, it, job, {}, {})
            })
            assertEquals(source.uri, out.toString("UTF-8"))
        }
    }
}
