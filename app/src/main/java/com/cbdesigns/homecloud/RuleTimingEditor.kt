package com.cbdesigns.homecloud

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.ZonedDateTime

private val timingChoices = listOf("Use Settings", "Every 15 minutes", "Every 30 minutes",
    "Hourly", "Every 4 hours", "Once per window")

@Composable
private fun TimeButton(title: String, minute: Int, modifier: Modifier, change: (Int) -> Unit) {
    val context = LocalContext.current
    OutlinedButton({
        TimePickerDialog(context, { _, hour, min -> change(hour * 60 + min) },
            minute / 60, minute % 60, true).show()
    }, modifier) { Text("$title ${clockLabel(minute)}") }
}

@Composable
internal fun RuleTimingEditor(value: RuleTiming, options: Options, change: (RuleTiming) -> Unit) {
    Text("Schedule & power", style = MaterialTheme.typography.titleMedium)
    Choice("Automatic checks", timingChoices[ruleIntervals.indexOf(value.interval)], timingChoices) {
        change(value.copy(interval = ruleIntervals[it]))
    }
    if (value.custom) {
        Note("Start days • Choose at least one")
        for (indices in listOf(0..3, 4..6)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (day in indices) {
                    val next = value.days xor (1 shl day)
                    FilterChip(selected = value.includes(day), onClick = {
                        if (next != 0) change(value.copy(days = next))
                    }, label = { Text(weekdayNames[day], style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.weight(1f), enabled = next != 0)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TimeButton("From", value.start, Modifier.weight(1f)) { change(value.copy(start = it)) }
            TimeButton("Until", value.end, Modifier.weight(1f)) { change(value.copy(end = it)) }
        }
        Note(when {
            value.start == value.end -> "Full day from the selected start time."
            value.end < value.start -> "Overnight • Ends the following morning."
            else -> "New checks start only inside this window."
        })
        Note("Next planned check • " + value.next(ZonedDateTime.now()).format(nextFormat) +
            ". Android may delay it. Transfers already started can finish.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Also allow Wi-Fi and media triggers", Modifier.weight(1f))
            Switch(value.events, { change(value.copy(events = it)) })
        }
        Note("Extra triggers follow Settings and must fall inside this window.")
    }
    if (options.charging) Note("Settings requires charging for all automatic rules.")
    else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Only while charging", Modifier.weight(1f))
            Switch(value.charging, { change(value.copy(charging = it)) })
        }
        if (!value.charging) {
            val limits = largeLimits.map { if (it == 0) "No size restriction" else "$it MiB or larger" }
            Choice("Wait for charging for large files", limits[largeLimits.indexOf(value.largeMiB)], limits) {
                change(value.copy(largeMiB = largeLimits[it]))
            }
            if (value.largeMiB > 0) Note("Smaller files can upload now. Larger files wait for charging and Wi-Fi inside an allowed window.")
        }
    }
    Note("Manual runs bypass these timing and power limits.")
}
