package com.cbdesigns.homecloud

import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject

internal val ruleIntervals = listOf(0, 15, 30, 60, 240, 1440)
internal val largeLimits = listOf(0, 100, 250, 500, 1024)
internal val weekdayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
internal fun clockLabel(minute: Int) = String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)
internal val nextFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM HH:mm")

// A day selects the start of a window. Equal endpoints mean a full local day.
data class RuleTiming(
    val interval: Int = 0,
    val days: Int = 127,
    val start: Int = 0,
    val end: Int = 0,
    val charging: Boolean = false,
    val largeMiB: Int = 0,
    val events: Boolean = false
) {
    init {
        require(interval in ruleIntervals && days in 1..127 && start in 0..1439 &&
            end in 0..1439 && largeMiB in largeLimits)
    }
    val custom get() = interval != 0
    val allowsEvents get() = !custom || events
    fun json() = JSONObject().put("interval", interval).put("days", days).put("start", start)
        .put("end", end).put("charging", charging).put("largeMiB", largeMiB).put("events", events)

    companion object {
        fun read(data: JSONObject?) = if (data == null) RuleTiming() else RuleTiming(
            data.getInt("interval"), data.getInt("days"), data.getInt("start"), data.getInt("end"),
            data.getBoolean("charging"), data.getInt("largeMiB"), data.optBoolean("events"))
    }
    fun includes(index: Int) = days and (1 shl index) != 0

    private fun window(date: LocalDate, now: ZonedDateTime): Pair<ZonedDateTime, ZonedDateTime> {
        val begin = date.atTime(start / 60, start % 60).atZone(now.zone)
        val last = if (end <= start) date.plusDays(1) else date
        return begin to last.atTime(end / 60, end % 60).atZone(now.zone)
    }

    fun open(now: ZonedDateTime): Boolean {
        if (!custom) return true
        for (date in listOf(now.toLocalDate().minusDays(1), now.toLocalDate())) {
            if (!includes(date.dayOfWeek.value - 1)) continue
            val (begin, until) = window(date, now)
            if (!now.isBefore(begin) && now.isBefore(until)) return true
        }
        return false
    }

    fun next(now: ZonedDateTime): ZonedDateTime {
        require(custom)
        for (day in -1L..15L) {
            val date = now.toLocalDate().plusDays(day)
            if (!includes(date.dayOfWeek.value - 1)) continue
            val (begin, until) = window(date, now)
            var slot = begin
            while (slot.isBefore(until)) {
                if (slot.isAfter(now)) return slot
                if (interval == 1440) break
                slot = slot.plusMinutes(interval.toLong())
            }
        }
        error("No available schedule window")
    }

    fun summary() = buildList {
        if (custom) {
            add(if (days == 127) "Every day" else weekdayNames.filterIndexed { i, _ -> includes(i) }.joinToString(", "))
            add(clockLabel(start) + "–" + clockLabel(end) + if (end <= start) " next day" else "")
            add(if (interval == 1440) "Once" else "Every $interval min")
            if (events) add("Wi-Fi/media triggers allowed")
        }
        if (charging) add("Charging only")
        else if (largeMiB > 0) add("Charge for files ≥ $largeMiB MiB")
    }.joinToString(" • ")
}

internal fun eligibleTrigger(rule: Rule, target: String?, media: Boolean, arrival: Boolean, retry: Boolean) = when {
    !rule.automatic -> false
    target != null -> rule.id == target
    media -> rule.mediaTriggerRule()
    arrival -> rule.timing.allowsEvents
    retry -> true
    else -> !rule.timing.custom
}

internal data class PowerPlan(val ready: Plan, val deferred: Int)
internal fun Plan.onPower(plugged: Boolean): PowerPlan {
    val limit = rule.timing.largeMiB * 1048576L
    if (plugged || limit == 0L) return PowerPlan(this, 0)
    val waiting = files.filter { it.size >= limit }
    if (waiting.isEmpty()) return PowerPlan(this, 0)
    // Later small files may upload now, but every batch must leave the oldest deferred
    // timestamp (including ties) eligible for the next scan.
    val safe = waiting.minOf { it.modified } - 1L
    val send = if (safe <= 0L) emptyList() else files.filter { it.size < limit }
    return PowerPlan(copy(files = send, cutoff = minOf(cutoff, safe)), waiting.size)
}
