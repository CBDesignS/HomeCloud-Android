package com.cbdesigns.homecloud

import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private fun timeLeft(seconds: Long): String = when {
    seconds < 60 -> "$seconds s"
    seconds < 3600 -> "${seconds / 60} min ${seconds % 60} s"
    else -> "${seconds / 3600} h ${seconds / 60 % 60} min"
}

@Composable
internal fun RestoreDialogs(state: Restore) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatFileSize(context, bytes)
    val picker = rememberLauncherForActivityResult(OpenDocumentTree()) { tree ->
        if (tree != null) state.prepare(tree)
    }
    state.pending?.let { request ->
        val target = state.target
        val plan = target?.plan
        val files = plan?.files ?: request.files
        val selected = request.files.size - request.excluded.size
        val bytes = remember(request) { request.files.sumOf { if (it.name in request.excluded) 0L else it.size } }
        fun back() { if (target != null) state.backToSelection() else state.dismiss() }
        Dialog(onDismissRequest = { back() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (target == null) "Review files" else "Confirm transfer",
                            Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        TextButton({ back() }) { Text(if (target == null) "Cancel" else "Back") }
                    }
                    if (target == null) {
                        Text("$selected of ${files.size} selected • ${size(bytes)}", style = MaterialTheme.typography.titleMedium)
                        Note("Untick any files you want to leave out. NAS originals stay unchanged.")
                    } else {
                        Text(target.label, style = MaterialTheme.typography.titleMedium)
                        val checked = target.plan
                        val free = checked.free?.let { size(it) + " free" } ?: "Free space unavailable"
                        Note("${size(checked.required)} to save • $free")
                        if (checked.insufficient) Text("Not enough space. Go back and select fewer files or choose another folder.",
                            color = MaterialTheme.colorScheme.error)
                        if (target.tree == null) Note("Android can number extra copies when a name already exists.")
                        else Note("${checked.skips.size} names already present or repeated will be skipped. Contents are not compared. Restored files may be backed up again by your rules.")
                    }
                    state.warning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    key(target) {
                        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                            items(files, key = { it.name }) { file ->
                                val included = file.name !in request.excluded
                                val skip = plan?.skips?.contains(file.name) == true
                                val row = Modifier.fillMaxWidth()
                                Row((if (target == null) row.toggleable(included, enabled = !state.preparing, role = Role.Checkbox) {
                                    state.toggle(file)
                                } else row).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (target == null) Checkbox(included, null, enabled = !state.preparing)
                                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                        Text(file.name)
                                        Note(size(file.size) + when {
                                            skip -> " • Skip existing name"
                                            target != null -> " • Save"
                                            else -> ""
                                        })
                                    }
                                }
                                DividerLine()
                            }
                        }
                    }
                    if (state.preparing) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Note("Checking destination and available space…")
                    } else if (target == null) {
                        if (Build.VERSION.SDK_INT >= 29) {
                            Button({ state.prepare(null) }, Modifier.fillMaxWidth(), enabled = selected > 0) {
                                Text("Save in Downloads/HomeCloud")
                            }
                        }
                        OutlinedButton({ picker.launch(request.suggested) }, Modifier.fillMaxWidth(), enabled = selected > 0) {
                            Text("Restore to phone folder")
                        }
                    } else {
                        val count = files.size - target.plan.skips.size
                        Button({ state.start() }, Modifier.fillMaxWidth(), enabled = !target.plan.insufficient) {
                            Text(when (count) {
                                0 -> "Finish • Skip all"
                                1 -> "Save 1 file"
                                else -> "Save $count files"
                            })
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
    state.progress?.let { step ->
        AlertDialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false,
            dismissOnClickOutside = false), title = { Text("Saving ${step.index} of ${step.count}") },
            text = {
                val view = LocalView.current
                DisposableEffect(view) {
                    val original = view.keepScreenOn
                    view.keepScreenOn = true
                    onDispose { view.keepScreenOn = original }
                }
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(step.name)
                    val fraction = (step.done.toDouble() / step.total.coerceAtLeast(1)).coerceIn(0.0, 1.0)
                    LinearProgressIndicator(progress = { fraction.toFloat() }, modifier = Modifier.fillMaxWidth())
                    Note("${(100 * fraction).toInt()}% • ${size(step.done)} of ${size(step.total)}")
                    step.rate?.let { Note("${size(it.bytesPerSecond)}/s • About ${timeLeft(it.secondsLeft)} left") }
                    Note("Keep HomeCloud open. Stopping keeps completed files.")
                }
            }, confirmButton = { TextButton({ state.stop() }) { Text("Stop") } })
    }
    state.result?.let { summary ->
        AlertDialog(onDismissRequest = { state.dismiss() }, title = { Text("Transfer summary") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(summary)
                Note("Open Activity for individual file results.")
            } }, confirmButton = {
                if (state.retry != null) Button({ state.retryRemaining() }) { Text("Retry unfinished") }
                else TextButton({ state.dismiss() }) { Text("Done") }
            }, dismissButton = { if (state.retry != null) TextButton({ state.dismiss() }) { Text("Done") } })
    }
}
