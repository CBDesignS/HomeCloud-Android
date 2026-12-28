package com.cbdesigns.homecloud

import kotlinx.coroutines.Job
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class MobileFilesTest {
    @Test fun twoAutomaticRulesShareOneSnapshot() {
        val config = System.getenv("HC_MOBILE_FIXTURE")
        org.junit.Assume.assumeTrue(config != null)
        val server = JSONObject(File(config!!).readText())
        val job = Job()
        val snapshot = backupContext(server, job) { fail("unexpected connection retry") }
        val rules = listOf("photos", "videos").map { Rule(id=it, destination="mobile", automatic=true) }
        var sent = 0L
        for (rule in automaticRules(Options(enabled=true), rules)) {
            val bytes = ByteArray(if (rule.id == "photos") 4096 else 131073) { (it % 251).toByte() }
            val source = Source("", rule.id + ".bin", bytes.size.toLong(), 1000)
            val plan = snapshot.plan(rule) { target, previous ->
                assertEquals("Mobile Files", target.label)
                assertEquals(0L, previous)
                Plan(target, listOf(source), 1100, previous)
            }
            var count = 0L
            val total = transfer({ bytes.inputStream() }, server, listOf(plan), job) { _, _, n, _ -> count = n }
            sent += count
            assertEquals(Counts(1, 0), total)
        }
        assertEquals(135169L, sent)
    }
}
