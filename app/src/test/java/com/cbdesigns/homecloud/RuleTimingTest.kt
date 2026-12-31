package com.cbdesigns.homecloud

import java.io.File
import java.io.RandomAccessFile
import java.time.ZonedDateTime
import kotlinx.coroutines.Job
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RuleTimingTest {
    private val monday = ZonedDateTime.parse("2026-12-28T22:00:00Z")
    private val overnight = RuleTiming(60, 1, 22 * 60, 2 * 60)

    @Test fun overnightUsesStartDay() {
        assertFalse(overnight.open(monday.minusSeconds(1)))
        assertTrue(overnight.open(monday))
        assertTrue(overnight.open(monday.plusHours(3)))
        assertFalse(overnight.open(monday.plusHours(4)))
        assertFalse(overnight.open(monday.plusDays(1)))
        assertEquals(monday.plusHours(3), overnight.next(monday.plusHours(2)))
        assertEquals(monday.plusWeeks(1), overnight.next(monday.plusHours(3)))
        assertEquals(monday.plusWeeks(1), overnight.copy(interval = 1440).next(monday))
    }

    @Test fun weekdaysAndClockChanges() {
        val daily = RuleTiming(1440, 31, 480, 480)
        assertEquals(monday.plusWeeks(1).minusHours(14), daily.next(monday.plusDays(4)))
        val london = ZonedDateTime.parse("2026-03-28T12:00:00Z[Europe/London]")
        val next = daily.copy(days = 127).next(london)
        assertEquals(8, next.hour)
        assertEquals(3600, next.offset.totalSeconds)
        assertTrue(daily.open(monday))
        assertFalse(daily.open(monday.plusDays(5)))
    }

    @Test fun migrationAndTriggerRouting() {
        val original = Rule(automatic = true)
        val data = original.json().apply { remove("timing") }
        assertEquals(original, Rule.read(data))
        val timed = original.copy(timing = overnight.copy(charging = true))
        assertEquals(timed, Rule.read(timed.json()))
        assertFalse(timed.needsNewCheckpoint(original))
        assertFalse(eligibleTrigger(timed, null, false, false, false))
        assertFalse(eligibleTrigger(timed, null, false, true, false))
        assertFalse(eligibleTrigger(timed, null, true, false, false))
        assertTrue(eligibleTrigger(timed, timed.id, false, false, false))
        assertFalse(eligibleTrigger(timed, "different", false, false, false))
        assertTrue(eligibleTrigger(timed.copy(timing = overnight.copy(events = true)), null, true, false, false))
        assertTrue(eligibleTrigger(original, null, false, true, false))
        assertTrue(eligibleTrigger(original, null, false, false, false))
    }

    @Test fun deferredOnlyAndSizeBoundary() {
        val rule = Rule(timing = RuleTiming(largeMiB = 100))
        val video = Source("", "video", 100L shl 20, 500)
        val plan = Plan(rule, listOf(video), 700, 400)
        assertTrue(plan.onPower(false).ready.files.isEmpty())
        assertEquals(plan, plan.onPower(true).ready)
        assertEquals(0, plan.copy(files = listOf(video.copy(size = video.size - 1))).onPower(false).deferred)
        assertEquals(0, plan.copy(rule = Rule()).onPower(false).deferred)
    }

    @Test fun mobileFilesPowerTransition() {
        val fixture = System.getenv("HC_TIMING_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val rule = Rule(id = "timed", automatic = true, destination = "mobile", timing = RuleTiming(largeMiB = 100))
        val files = listOf(Source("", "before.jpg", 3, 1000), Source("", "clip.mp4", 100L shl 20, 2000),
            Source("", "tie.jpg", 3, 2000), Source("", "after.jpg", 3, 3000))
        val video = File(File(fixture).parentFile, "synthetic.bin")
        fun checkpoint() = request(server, "device").getJSONObject("rules").getLong(rule.id)
        fun send(plan: Plan) = transfer({ file ->
            if (file.name == "clip.mp4") video.inputStream() else "pic".byteInputStream()
        }, server, listOf(plan), Job()) { _, _, _, _ -> }
        val onBattery = Plan(rule, files, 4000, 0).onPower(false)
        assertEquals(1, onBattery.deferred)
        assertEquals(Counts(3, 0), send(onBattery.ready))
        val previous = checkpoint()
        assertEquals(1999L, previous)
        assertFalse(readPage(server, "mobile", "date", 0).files.any { it.name == "clip.mp4" })
        RandomAccessFile(video, "rw").use { it.setLength(100L shl 20) }
        val remaining = files.filter { eligibleTimestamp(it.modified, previous, 0, 5000) }
        assertEquals(Counts(1, 2), send(Plan(rule, remaining, 5000, previous).onPower(true).ready))
        assertEquals(5000L, checkpoint())
    }
}
