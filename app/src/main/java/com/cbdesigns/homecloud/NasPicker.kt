package com.cbdesigns.homecloud

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

@Composable
internal fun NasPicker(client: LibraryClient, choices: List<Destination>, initial: Destination?,
    initialPath: String, cancel: () -> Unit, choose: (Destination, String) -> Unit) {
    var root by remember { mutableStateOf(initial) }
    var path by remember { mutableStateOf(if (initial == null) "" else initialPath) }
    var refresh by remember { mutableIntStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun up() {
        if (saving) return
        if (creating) creating = false
        else if (path.isNotEmpty()) path = path.substringBeforeLast('/', "")
        else if (root != null) root = null
        else cancel()
    }
    Dialog(onDismissRequest = { up() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(14.dp).widthIn(max = 510.dp).fillMaxWidth().imePadding(),
            shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val current = root
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("NAS folder", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(cancel, enabled = !saving) { Text("Cancel") }
                }
                if (current == null) {
                    Note("Choose a storage location shared with this phone.")
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        items(choices, key = { it.id }) { item ->
                            FolderRow(item.label) { root = item }
                        }
                    }
                } else key(current.id, path, refresh) {
                    var page by remember { mutableStateOf<FolderPage?>(null) }
                    var offset by remember { mutableIntStateOf(0) }
                    var loading by remember { mutableStateOf(true) }
                    var error by remember { mutableStateOf<String?>(null) }
                    LaunchedEffect(offset) {
                        loading = true
                        try {
                            val next = withContext(Dispatchers.IO) { client.folders(current.id, path, offset) }
                            val children = page?.children.orEmpty() + next.children
                            if (offset > 0 && (next.total != page?.total || next.children.isEmpty() ||
                                children.distinct().size != children.size))
                                throw PairProblem("Folder list changed. Refresh to continue.")
                            page = next.copy(children = children)
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) {
                            error = (e as? PairProblem)?.detail ?: "Cannot open this folder. Check Wi-Fi and NAS access."
                        } finally { loading = false }
                    }
                    Text(destinationPath(current.label, path), style = MaterialTheme.typography.titleMedium,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ up() }, enabled = !saving) {
                            Text(if (path.isEmpty()) "All locations" else "↑ Up one level")
                        }
                        TextButton({ refresh++ }, enabled = !saving && !loading) { Text("Refresh") }
                    }
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    val data = page
                    if (data != null && !data.allowed)
                        Note("This location allows root backups only. To browse or create folders, enable subfolders for this phone under Devices on Docker v0.2.11 or later.")
                    if (data != null && data.allowed) {
                        if (data.children.isEmpty()) Note("No accessible subfolders here.")
                        LazyColumn(Modifier.weight(1f, fill = false)) {
                            items(data.children, key = { it }) { child ->
                                FolderRow(child.substringAfterLast('/')) { path = child }
                            }
                            if (data.children.size < data.total) item {
                                TextButton({ offset = data.children.size }, enabled = !loading && error == null) {
                                    Text("Load more folders")
                                }
                            }
                        }
                        if (path.isEmpty() || path.count { it == '/' } < 15)
                            OutlinedButton({ creating = true }, Modifier.fillMaxWidth(), enabled = !loading && error == null) {
                                Text("＋ New folder")
                            }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button({ choose(current, path) }, Modifier.fillMaxWidth(),
                        enabled = data != null && !loading && error == null) { Text("Use this folder") }

                    if (creating) {
                        var name by remember { mutableStateOf("") }
                        var issue by remember { mutableStateOf<String?>(null) }
                        val leaf = name.trim()
                        val valid = validRestoreName(leaf) && !leaf.endsWith('.') &&
                            leaf.none { it in "<>\"|?*" } && validFolder(relativeFile(path, leaf))
                        AlertDialog(onDismissRequest = { if (!saving) creating = false },
                            title = { Text("New folder") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Note("Creates a folder immediately on the NAS, even if you cancel the rule.")
                                    OutlinedTextField(name, { name = it; issue = null }, singleLine = true,
                                        enabled = !saving, label = { Text("Folder name") })
                                    if (leaf.isNotEmpty() && !valid) Note("Choose a shorter, visible name without slashes or reserved characters.")
                                    issue?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                }
                            },
                            confirmButton = {
                                TextButton({
                                    saving = true
                                    scope.launch {
                                        try {
                                            val created = withContext(Dispatchers.IO) {
                                                client.createFolder(current.id, path, leaf)
                                            }
                                            creating = false
                                            path = created
                                        } catch (e: CancellationException) { throw e }
                                        catch (e: Exception) {
                                            issue = (e as? PairProblem)?.detail ?: "Could not confirm creation. Refresh before retrying."
                                        } finally { saving = false }
                                    }
                                }, enabled = valid && !saving) { Text(if (saving) "Creating…" else "Create") }
                            },
                            dismissButton = { TextButton({ creating = false }, enabled = !saving) { Text("Cancel") } })
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderRow(label: String, enter: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = enter).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(Mark.Folder)
        Text(label, Modifier.weight(1f).padding(horizontal = 12.dp))
        Text("›")
    }
    DividerLine()
}
