package com.cbdesigns.homecloud

import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun RestoreDialogs(state: Restore) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatFileSize(context, bytes)
    val picker = rememberLauncherForActivityResult(OpenDocumentTree()) { tree ->
        if (tree != null) state.start(tree)
    }
    state.pending?.let { request ->
        val files = request.files
        AlertDialog(onDismissRequest = { state.pending = null },
            title = { Text("Save or restore") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (files.size == 1) files.first().name else "${files.size} originals")
                    Note(size(files.sumOf { it.size }) + " • NAS files stay unchanged.")
                    if (Build.VERSION.SDK_INT >= 29) {
                        Button({ state.start(null) }, Modifier.fillMaxWidth()) { Text("Save a copy") }
                        Note("Save in Downloads/HomeCloud. Android can number additional copies.")
                    }
                    OutlinedButton({ picker.launch(request.suggested) }, Modifier.fillMaxWidth()) {
                        Text("Restore to phone")
                    }
                    Note("Choose a phone folder. Existing names are skipped. If a rule backs up this folder, restored files may be included in the next check.")
                    if (request.suggested != null) Note("The picker will suggest your matching backup folder when available.")
                }
            }, confirmButton = { TextButton({ state.pending = null }) { Text("Cancel") } })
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
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(step.name)
                    LinearProgressIndicator(progress = { step.done.toFloat() / step.total.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth())
                    Note("${size(step.done)} of ${size(step.total)} processed. Keep HomeCloud open.")
                }
            }, confirmButton = { TextButton({ state.stop() }) { Text("Stop") } })
    }
    state.result?.let { summary ->
        AlertDialog(onDismissRequest = { state.result = null }, title = { Text("Transfer summary") },
            text = { Text(summary) }, confirmButton = { TextButton({ state.result = null }) { Text("Done") } })
    }
}
