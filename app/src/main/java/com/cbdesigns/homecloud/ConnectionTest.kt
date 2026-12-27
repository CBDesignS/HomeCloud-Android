package com.cbdesigns.homecloud

import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

internal const val TEST_RULE = "homecloud-transfer-test-v1"

internal fun verifyTransfer(server: JSONObject, destination: Destination, temp: File, job: Job,
    progress: (String) -> Unit): String {
    val token = UUID.randomUUID().toString()
    val name = "HomeCloud-check-$token.txt"
    val bytes = ("HomeCloud transfer check\n$token\n" + "0123456789abcdef".repeat(240)).toByteArray()
    temp.writeBytes(bytes)
    val rule = Rule(id = TEST_RULE, name = "Transfer check", destination = destination.id)
    val before = request(server, "device")
    check(before.getString("device_id") == server.getString("device_id"))
    val previous = before.getJSONObject("rules").optLong(TEST_RULE, 0)
    val cutoff = maxOf(System.currentTimeMillis(), previous + 1)
    val source = Source("", name, bytes.size.toLong(), cutoff)
    fun send(last: Long, first: Boolean): Counts {
        val plan = Plan(rule, listOf(source), cutoff, last)
        return transfer({
            if (!first) throw PairProblem("Duplicate check failed. No second upload was made.")
            temp.inputStream()
        }, server, listOf(plan), job) { _, _, _, _ -> }
    }
    progress("Uploading test file…")
    send(previous, true)
    progress("Checking duplicate prevention…")
    check(send(cutoff, false) == Counts(0, 1))
    val after = request(server, "device").getJSONObject("rules")
    check(after.getLong(TEST_RULE) == cutoff)
    val prior = before.getJSONObject("rules")
    for (key in prior.keys()) if (key != TEST_RULE) check(after.getLong(key) == prior.getLong(key))
    progress("Verifying original bytes…")
    val library = LibraryClient(server)
    var offset = 0
    while (true) {
        job.ensureActive()
        val page = library.page(destination.id, "date", offset)
        val entry = page.files.find { it.name == name }
        if (entry != null) {
            check(entry.size == bytes.size.toLong())
            val output = ByteArrayOutputStream()
            library.original(entry, output, job) {}
            check(bytes.contentEquals(output.toByteArray()))
            return name
        }
        offset += page.files.size
        if (page.files.isEmpty() || offset >= page.total) throw PairProblem("The test file could not be listed.")
    }
}
