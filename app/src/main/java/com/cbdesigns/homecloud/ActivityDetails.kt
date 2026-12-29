package com.cbdesigns.homecloud

import android.text.format.Formatter
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val stamp = DateTimeFormatter.ofPattern("d MMM yyyy • HH:mm:ss")
private val mediaExtensions = setOf("jpg", "jpeg", "heic", "heif", "webp", "png", "avif", "mp4", "mkv", "mov", "webm", "3gp", "dng")

@Composable
internal fun ActivityPanel(manual: Manual, expanded: Boolean) {
    val entries = manual.log
    val rules = remember(entries) { entries.flatMap { it.totals }.distinctBy { it.id } }
    var selectedRule by remember { mutableStateOf<String?>(null) }
    val rule = rules.firstOrNull { it.id == selectedRule }
    val filtered = if (rule == null) entries else entries.filter { item -> item.totals.any { it.id == rule.id } }
    var opened by remember { mutableStateOf<ActivityRecord?>(null) }
    var days by remember { mutableIntStateOf(7) }
    if (rules.isNotEmpty()) {
        Choice("Filter backup history", rule?.title ?: "All activity", listOf("All activity") + rules.map { it.title }) {
            selectedRule = rules.getOrNull(it - 1)?.id
        }
        val totals = remember(entries, rule, days) {
            val since = System.currentTimeMillis() - days * 86_400_000L
            filtered.filter { it.at >= since }.flatMap { it.totals }.filter { rule == null || rule.id == it.id }
        }
        val bytes = Formatter.formatFileSize(LocalContext.current, totals.sumOf { it.bytes })
        Row(Modifier.fillMaxWidth()) {
            TextButton({ days = if (days == 7) 30 else 7 }) { Text("$days days ▾") }
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text("${totals.sumOf { it.uploaded }} uploaded · $bytes", fontWeight = FontWeight.SemiBold)
                Note("From retained transfer records only")
            }
        }
    }
    Note("Showing ${if (expanded) filtered.size else minOf(filtered.size, RECENT_ACTIVITY)} of ${filtered.size} • Up to $ACTIVITY_LIMIT saved on this phone")
    Panel {
        (if (expanded) filtered else filtered.take(RECENT_ACTIVITY)).forEachIndexed { i, entry ->
            if (i > 0) DividerLine()
            val summary = entry.text.substringAfter('\n')
            val scope = entry.totals.firstOrNull { it.id == rule?.id }
            val detail = if (scope == null) summary else
                "${entry.trigger} • ${scope.uploaded} uploaded • ${scope.identical} identical • ${scope.conflicts} conflicts" +
                    if (scope.error.isEmpty()) "" else "\n${scope.error}"
            Box(Modifier.fillMaxWidth().clickable(onClickLabel = "View activity details") { opened = entry }) {
                Item(Mark.Activity, entry.text.substringBefore('\n'), detail) { Glyph(Mark.Right, width = 18) }
            }
        }
    }
    opened?.takeIf { it in entries }?.let { entry ->
        ActivityDetails(manual, entry, rule?.id) { opened = null }
    }
}

@Composable
private fun ActivityDetails(manual: Manual, entry: ActivityRecord, initialRule: String?, close: () -> Unit) {
    val restoring = entry.trigger == "Download" || entry.trigger == "Restore"
    var rows by remember(entry) { mutableStateOf<List<FileResult>?>(null) }
    var unavailable by remember(entry) { mutableStateOf(entry.detailLost) }
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All files") }
    var rule by remember { mutableStateOf(initialRule) }
    val labels = remember(entry) { entry.totals.associate { it.id to it.title } }
    LaunchedEffect(entry) {
        rows = withContext(Dispatchers.IO) {
            try { readDetails(manual.directory, entry.key) } catch (_: Exception) { null }
        }
        if (rows == null) unavailable = true
    }
    val results by produceState<List<FileResult>?>(null, rows, rule, filter, search) {
        value = null
        val files = rows ?: return@produceState
        value = withContext(Dispatchers.Default) { matchingFiles(files, rule, filter, search) }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Activity details", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(close) { Text("Close") }
                }
                Note(entry.text.substringBefore('\n') + if (entry.trigger.isEmpty()) "" else " • ${entry.trigger}")
                if (!rows.isNullOrEmpty()) {
                    OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Search filenames") },
                        trailingIcon = { if (search.isNotEmpty()) TextButton({ search = "" }) { Text("Clear") } })
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val filters = if (restoring) listOf("All files", "Saved", "Skipped", "Failed", "Remaining")
                            else listOf("All files", "Uploaded", "Identical", "Conflicts", "Unconfirmed")
                        filters.forEach { kind ->
                            FilterChip(filter == kind, { filter = kind }, { Text(kind) })
                        }
                    }
                    if (entry.totals.size > 1) {
                        Choice("Rule", labels[rule] ?: "All rules", listOf("All rules") + labels.values) {
                            rule = entry.totals.getOrNull(it - 1)?.id
                        }
                    }
                }
                key(rule, filter, search) {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        item {
                            SelectionContainer { Text(entry.text.substringAfter('\n'), Modifier.padding(vertical = 10.dp)) }
                            if (entry.totals.size > 1) Note("Summary covers all rules in this run.")
                        }
                        items(entry.totals.filter { rule == null || it.id == rule }) { total ->
                            Text(total.title, fontWeight = FontWeight.SemiBold)
                            Note("${total.uploaded} uploaded • ${total.identical} identical • ${total.conflicts} conflicts")
                            if (total.error.isNotBlank()) Text(total.error, color = MaterialTheme.colorScheme.error)
                        }
                        item {
                            when {
                                unavailable -> Note("File details are unavailable. The saved summary is shown above.")
                                entry.trigger.isEmpty() -> Note("This entry has a summary only.")
                                rows == null || results == null -> CircularProgressIndicator()
                                rows.isNullOrEmpty() -> Note("No individual file results were recorded.")
                                else -> {
                                    if (entry.totals.any { it.conflicts > 0 }) Note("Conflicts are included in uploaded or identical counts.")
                                    if (restoring) Note("${results?.size} matching files • Original NAS names and modification times. Skipped names already exist.")
                                    else Note("${results?.size} matching files • Times are phone file modification times.")
                                }
                            }
                        }
                        items(results.orEmpty()) { file ->
                            DividerLine()
                            Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                                val size = Formatter.formatFileSize(LocalContext.current, file.size)
                                val date = if (file.modified > 0) Instant.ofEpochMilli(file.modified)
                                    .atZone(ZoneId.systemDefault()).format(stamp) else "Date unknown"
                                val visual = file.name.substringAfterLast('.', "").lowercase() in mediaExtensions
                                if (visual) Text("$date · $size", fontWeight = FontWeight.SemiBold)
                                SelectionContainer { Text(file.name, fontWeight = if (visual) FontWeight.Normal else FontWeight.SemiBold) }
                                if (!visual) Note("$size · $date")
                                if (entry.totals.size > 1) Note(labels[file.ruleId].orEmpty())
                                Text(file.outcome + if (file.conflict) " • Separate conflict copy" else "",
                                    color = if (file.outcome in listOf("Unconfirmed", "Failed")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}
