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
    fun send(last: Long, data: ByteArray): Counts {
        temp.writeBytes(data)
        val plan = Plan(rule, listOf(source.copy(size = data.size.toLong())), cutoff, last)
        return transfer({ temp.inputStream() }, server, listOf(plan), job) { _, _, _, _ -> }
    }
    progress("Uploading test file…")
    check(send(previous, bytes) == Counts(1, 0))
    progress("Checking duplicates and conflicts…")
    check(send(cutoff, bytes) == Counts(0, 1))
    val changed = bytes.clone().also { it[0] = 'X'.code.toByte() }
    val longer = bytes + 'Y'.code.toByte()
    for (version in listOf(changed, longer)) {
        check(send(cutoff, version) == Counts(1, 0, 1))
        check(send(cutoff, version) == Counts(0, 1, 1))
    }
    val after = request(server, "device").getJSONObject("rules")
    check(after.getLong(TEST_RULE) == cutoff)
    val prior = before.getJSONObject("rules")
    for (key in prior.keys()) if (key != TEST_RULE) check(after.getLong(key) == prior.getLong(key))
    progress("Verifying original bytes…")
    val library = LibraryClient(server)
    var offset = 0
    val expected = mutableListOf(bytes, changed, longer)
    while (true) {
        job.ensureActive()
        val page = library.page(destination.id, "date", offset)
        for (entry in page.files.filter { it.name.startsWith("HomeCloud-check-$token") }) {
            check(entry.size in bytes.size.toLong()..longer.size.toLong())
            val output = ByteArrayOutputStream()
            library.original(entry, output, job) {}
            val index = expected.indexOfFirst { it.contentEquals(output.toByteArray()) }
            check(index >= 0 && (entry.name == name) == (expected[index] === bytes))
            expected.removeAt(index)
        }
        offset += page.files.size
        if (page.files.isEmpty() || offset >= page.total) break
    }
    check(expected.isEmpty())
    return name
}
