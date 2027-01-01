package com.cbdesigns.homecloud

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.*
import java.time.format.DateTimeFormatter

private fun folderName(tree: String) = if (tree.isBlank()) "Choose phone folder"
    else DocumentsContract.getTreeDocumentId(Uri.parse(tree)).substringAfter(':').ifBlank { "Storage root" }

private fun displayTime(epoch: Long) = Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm"))

private const val all = "All existing files"
private const val today = "New files from today"
private const val custom = "From a selected date"

@Composable
fun BackupRules(state: Pairing) {
    if (state.manual.running) {
        ManualPanel(state)
        return
    }
    if (!state.paired) {
        Panel { Item(Mark.Cloud, "Pair a server first", "Scan a device QR on Home to choose backup destinations.") }
        return
    }
    OriginalAccessPanel(onlyIfNeeded = true)
    val store = state.rules
    val choices = state.folders.orEmpty()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<Rule?>(null) }
    if (choices.isEmpty()) {
        Note(if (state.busy) "Fetching destinations…" else state.error ?: "No destinations available. Check permissions on the NAS.")
        OutlinedButton({ state.refresh() }, enabled = !state.busy) { Text("Refresh destinations") }
    }
    if (store.items.isEmpty()) Panel {
        Item(Mark.Folder, "Create your first rule", "Choose a phone folder, which files to include and where to back them up.")
    }
    Button({ editing = "new" }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = choices.isNotEmpty()) {
        Text("＋  Add backup rule")
    }
    Note("Backup Now runs all rules. Include subfolders separately for each rule.")
    if (!state.schedule.options.enabled) Note("Automatic backups are off in Settings.")
    if (state.manual.message.isNotEmpty()) Note(state.manual.message)
    if (store.items.isNotEmpty()) Heading("Your rules (${store.items.size})")
    store.items.forEach { rule ->
        val dest = choices.find { it.id == rule.destination }
        val readable = store.readable(rule.tree)
        val issue = when {
            !readable -> "Paused • Edit to grant folder access again"
            state.folders == null -> "Paused • Waiting for server"
            dest == null -> "Paused • Choose another destination"
            !dest.available -> "Check NAS folder access"
            else -> null
        }
        Panel {
            Item(Mark.Folder, rule.name, folderName(rule.tree) + "\n→ " + rule.targetLabel(dest?.label ?: rule.label))
            DividerLine()
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Note(rule.filter + (if (rule.recursive) " • Includes subfolders" else "") + "  •  " + if (rule.start == all) all else "From " + displayTime(rule.since))
                if (rule.automatic && rule.timing.summary().isNotBlank()) Note(rule.timing.summary())
                if (issue != null) Text(issue, color = MaterialTheme.colorScheme.error)
                val queue = state.health.queue
                val check = queue.state(rule.id)
                if (check.isNotEmpty()) Note(when {
                    check == "paused" -> "Background verification paused"
                    queue.running == rule.id -> queue.progress
                    else -> "Background verification queued"
                })
                val warning = queue.warning(rule)
                if (warning.isNotBlank()) Text(warning, color = MaterialTheme.colorScheme.error)
                val summary = queue.summary(rule.id)
                if (summary.isNotBlank()) Note(summary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Automatic backup", Modifier.weight(1f))
                    Switch(rule.automatic, { store.save(rule.copy(automatic = it)) }, enabled = rule.automatic || issue == null)
                }
                OutlinedButton({ state.backup(rule) }, Modifier.fillMaxWidth(), enabled = issue == null) {
                    Text("Run this rule")
                }
                OutlinedButton({ state.health.show(rule) }, Modifier.fillMaxWidth(), enabled = issue == null || check.isNotEmpty()) {
                    Text("Verify files")
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton({ editing = rule.id }, enabled = choices.isNotEmpty()) { Text("Edit") }
                    TextButton({ deleting = rule }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    deleting?.let { rule ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete “${rule.name}”?") },
            text = { Text("Only the rule will be removed. Files on your phone and server stay in place.") },
            confirmButton = { TextButton({ store.remove(rule.id); deleting = null }) { Text("Delete rule") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } })
    }
    editing?.let { id ->
        RuleEditor(store.items.find { it.id == id }, choices, store, state.schedule.options.enabled, state,
            { state.backup(it) }) { editing = null }
    }
}

@Composable
internal fun Choice(title: String, value: String, options: List<String>, pick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Note(title)
        OutlinedButton({ open = true }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            Text(value, Modifier.weight(1f))
            Text("▾")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(text = { Text(option) }, onClick = { open = false; pick(index) })
            }
        }
    }
}

@Composable
private fun RuleEditor(original: Rule?, choices: List<Destination>, store: RuleStore, enabled: Boolean, state: Pairing,
    run: (Rule) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    var tree by rememberSaveable { mutableStateOf(original?.tree.orEmpty()) }
    var filter by rememberSaveable { mutableStateOf(original?.filter ?: "Photos and videos") }
    var target by rememberSaveable { mutableStateOf(original?.destination.orEmpty()) }
    var nasFolder by rememberSaveable { mutableStateOf(original?.nasFolder.orEmpty()) }
    var browsing by rememberSaveable { mutableStateOf(false) }
    var mode by rememberSaveable { mutableStateOf(original?.start ?: all) }
    var since by rememberSaveable { mutableLongStateOf(original?.since ?: 0L) }
    var recursive by rememberSaveable { mutableStateOf(original?.recursive ?: false) }
    var auto by rememberSaveable { mutableStateOf(original?.automatic ?: false) }
    var timingJson by rememberSaveable { mutableStateOf((original?.timing ?: RuleTiming()).json().toString()) }
    val timing = remember(timingJson) { RuleTiming.read(org.json.JSONObject(timingJson)) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
        if (uri != null) {
            tree = uri.toString()
            if (name.isBlank()) name = folderName(tree).substringAfterLast('/').take(64)
            error = null
        }
    }
    val dest = choices.find { it.id == target }
    fun save(startNow: Boolean) {
        error = when {
            name.isBlank() -> "Enter a rule name."
            tree.isBlank() -> "Choose a phone folder."
            dest == null -> "Choose a NAS folder."
            auto && timing.custom && (timing.end - timing.start + 1440) % 1440 in 1..14 ->
                "Choose a window of at least 15 minutes."
            mode == custom && since == 0L -> "Choose a date and time."
            else -> {
                val rule = (original ?: Rule()).copy(name = name.trim(), tree = tree, filter = filter,
                    destination = dest.id, label = dest.label, start = mode, since = since, automatic = auto, recursive = recursive, nasFolder = nasFolder, timing = timing)
                val index = original?.let { store.items.indexOf(it) } ?: store.items.size
                if (store.save(rule)) {
                    close()
                    if (startNow) run(store.items[index])
                    null
                } else "Select the phone folder again to grant read access."
            }
        }
    }
    if (browsing && choices.isNotEmpty()) {
        val client = remember { state.browser() }
        NasPicker(client, choices, dest, nasFolder, { browsing = false }) { root, path ->
            target = root.id
            nasFolder = path
            browsing = false
            error = null
        }
        return
    }
    val types = listOf("Photos and videos", "Photos", "Videos", "Audio", "All accessible files")
    val modes = listOf(all, today, custom)
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(14.dp).widthIn(max = 510.dp).fillMaxWidth().imePadding(),
            shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (original == null) "New backup rule" else "Edit backup rule",
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(name, { name = it.take(64) }, Modifier.fillMaxWidth(),
                        label = { Text("Rule name") }, singleLine = true)
                    Note("Phone folder • read access")
                    OutlinedButton({ picker.launch(tree.takeIf { it.isNotBlank() }?.let(Uri::parse)) },
                        Modifier.fillMaxWidth()) { Text(folderName(tree)) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Include subfolders", Modifier.weight(1f))
                        Switch(recursive, { recursive = it })
                    }
                    if (recursive) Note("Keep paths below this folder on the NAS. Changing this setting starts a fresh scan using your date filter. Enable subfolders under Devices on the NAS (Docker v0.2.11).")
                    Choice("Include", filter, types) { filter = types[it] }
                    Note("NAS folder")
                    OutlinedButton({ browsing = true }, Modifier.fillMaxWidth()) {
                        Text(if (dest == null) "Choose folder" else destinationPath(dest.label, nasFolder),
                            Modifier.weight(1f))
                        Text("Browse")
                    }
                    if (original != null && (original.destination != target || original.nasFolder != nasFolder))
                        Note("Changing destination starts a fresh scan using your date filter. Earlier copies stay in place.")
                    Note("Identical files are skipped. If a name is taken by different content, both copies are kept.")
                    Choice("First backup", mode, modes) {
                        mode = modes[it]
                        since = if (mode == today) LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli() else 0L
                    }
                    if (mode == custom) {
                        OutlinedButton({
                            val initial = if (since == 0L) ZonedDateTime.now() else Instant.ofEpochMilli(since).atZone(zone)
                            DatePickerDialog(context, { _, y, m, d ->
                                TimePickerDialog(context, { _, h, min ->
                                    since = LocalDateTime.of(y, m + 1, d, h, min).atZone(zone).toInstant().toEpochMilli()
                                }, initial.hour, initial.minute, true).show()
                            }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
                        }) { Text(if (since == 0L) "Choose date and time" else displayTime(since)) }
                    } else if (mode == today) Note("Start: " + displayTime(since))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Automatic backup", Modifier.weight(1f))
                        Switch(auto, { auto = it })
                    }
                    Note(if (enabled) "Automatic rules can upload over Wi-Fi without asking again."
                        else "Enable automatic backups in Settings to run this rule on Wi-Fi.")
                    if (auto) RuleTimingEditor(timing, state.schedule.options) {
                        timingJson = it.json().toString()
                        error = null
                    }
                    Note("Changing the source, destination, filter or first backup date starts a fresh scan. Schedule changes keep your progress.")
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                OutlinedButton({ save(true) }, Modifier.fillMaxWidth()) { Text("Save & run this rule") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(close) { Text("Cancel") }
                    Button({ save(false) }) { Text("Save rule") }
                }
            }
        }
    }
}
