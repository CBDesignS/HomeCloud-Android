package com.cbdesigns.homecloud

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

private data class Removed(val id: String, val name: String, val size: Long, val expires: Long, val actor: String, val action: String)

private fun Exception.binMessage() = (this as? PairProblem)?.detail
    ?: "Could not confirm the change. Refresh the folder and bin before trying again."

@Composable
private fun BinConfirmation(title: String, action: String, text: String, permanent: Boolean,
    cancel: () -> Unit, complete: () -> Unit, phrase: String = "DELETE", operation: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) cancel() }, title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text)
                if (permanent) {
                    Text("This cannot be undone. Type $phrase to confirm.", color = MaterialTheme.colorScheme.error)
                    OutlinedTextField(typed, { typed = it }, enabled = !busy, singleLine = true,
                        label = { Text("Confirmation") })
                }
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Checking the NAS file. Large videos can take a while.")
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && error == null && (!permanent || typed == phrase),
                colors = if (permanent) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    else ButtonDefaults.buttonColors(),
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { operation() }
                            complete()
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { error = e.binMessage() }
                        finally { busy = false }
                    }
                }) { Text(action) }
        }, dismissButton = { TextButton(cancel, enabled = !busy) { Text(if (error == null) "Cancel" else "Close") } })
}

@Composable
internal fun MoveToBin(client: LibraryClient, dest: Destination, file: Entry, grant: BinGrant,
    cancel: () -> Unit, complete: () -> Unit) {
    BinConfirmation("Move NAS file to bin?", "Move to bin",
        "${dest.label} / ${file.name}\n\nYour phone copy stays in place. This NAS copy expires in ${grant.days} days. Matching backups will skip it, even after expiry.",
        false, cancel, complete) {
        client.binCall(dest.id, "move", JSONObject().put("name", file.name).put("version", file.version)).getString("id")
    }
}

@Composable
internal fun RecycleBin(client: LibraryClient, dest: Destination, grant: BinGrant, close: () -> Unit) {
    BackHandler { close() }
    var rows by remember { mutableStateOf(emptyList<Removed>()) }
    var view by remember { mutableStateOf("bin") }
    var offset by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var bytes by remember { mutableLongStateOf(0L) }
    var snapshot by remember { mutableStateOf("") }
    var advanced by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var choice by remember { mutableStateOf<Removed?>(null) }
    var action by remember { mutableStateOf("") }
    val context = LocalContext.current
    fun size(n: Long) = Formatter.formatFileSize(context, n)
    fun refresh(start: Int = 0) {
        loading = true
        offset = start
        rows = emptyList()
        picked = emptySet()
        generation++
    }
    LaunchedEffect(generation) {
        error = null
        try {
            val result = withContext(Dispatchers.IO) {
                client.binCall(dest.id, "list", JSONObject().put("view", view).put("offset", offset))
            }
            val data = result.getJSONArray("items")
            advanced = result.optBoolean("management")
            total = result.getInt("total")
            bytes = result.optLong("bytes")
            snapshot = result.optString("snapshot")
            rows = List(data.length()) { index ->
                val row = data.getJSONObject(index)
                Removed(row.getString("id"), row.getString("name"), row.getLong("size"),
                    if (view == "bin") row.getLong("expires") else row.getLong("created"),
                    row.optString("actor"), row.optString("action"))
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.binMessage() }
        finally { loading = false }
    }
    if (action.isNotEmpty()) {
        val item = choice
        val title = when (action) {
            "empty" -> "Empty this NAS bin?"
            "allow" -> "Allow matching backups?"
            "purge" -> "Permanently delete NAS file?"
            else -> "Restore to NAS?"
        }
        val label = when (action) {
            "empty" -> "Empty bin"
            "allow" -> "Allow backup"
            "purge" -> "Delete forever"
            else -> "Restore"
        }
        val detail = when (action) {
            "empty" -> "Permanently delete all $total accessible files across every page and permitted subfolder. Up to ${size(bytes)} of file data. Phone copies stay unchanged."
            "allow" -> "Remove the exclusion for this content and path across devices. A new scan or deliberate repair may be needed. This does not restore the file."
            "purge" -> "This removes the NAS copy forever. The phone stays unchanged."
            "bulk" -> "Return ${picked.size} files to their original NAS folders. Existing files will be kept.\n" +
                rows.filter { it.id in picked }.joinToString("\n") { it.name }
            else -> "Return this file to its original NAS folder. Existing files will be kept."
        }
        var result by remember(action) { mutableStateOf("") }
        BinConfirmation(title, label, dest.label + (item?.let { " / " + it.name } ?: "") + "\n\n" + detail,
            action == "purge" || action == "empty", { action = ""; choice = null },
            { notice = result; action = ""; choice = null; refresh() },
            if (action == "empty") "EMPTY" else "DELETE") {
            val payload = JSONObject().put("action", if (action == "bulk") "restore" else action)
            if (item != null) payload.put("id", item.id)
            when (action) {
                "purge" -> payload.put("confirm", "DELETE")
                "allow" -> payload.put("confirm", "ALLOW")
                "empty" -> payload.put("confirm", "EMPTY").put("snapshot", snapshot)
                "bulk" -> payload.put("ids", org.json.JSONArray(picked.toList()))
            }
            val endpoint = if (action == "purge" || action == "restore") "action" else "manage"
            val reply = client.binCall(dest.id, endpoint, payload)
            result = if (reply.has("remaining")) {
                val remaining = reply.getInt("remaining")
                "Completed ${reply.getInt("completed")} · $remaining left" +
                    if (remaining > 0) ". Check for conflicts or unavailable files before retrying." else ""
            } else {
                check(reply.getBoolean("ok"))
                "Done · $label"
            }
        }
    }
    Scaffold { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(close) { Text("Back") }
                TextButton({ notice = null; refresh() }, enabled = !loading) { Text("Refresh") }
            }
            Text("Recycle bin", style = MaterialTheme.typography.headlineMedium)
            Note(dest.label)
            if (advanced) Row(Modifier.horizontalScroll(rememberScrollState())) {
                listOf("bin" to "Files", "history" to "History", "exclusions" to "Exclusions").forEach { (key, title) ->
                    FilterChip(view == key, { view = key; notice = null; refresh() },
                        { Text(title) }, enabled = !loading, modifier = Modifier.padding(end = 6.dp))
                }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            notice?.let { Note(it) }
            key(view, offset, generation) {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)) {
                    if (!loading && error == null) item {
                        if (view == "bin" && advanced) {
                            Text("$total files · ${size(bytes)}", style = MaterialTheme.typography.titleLarge)
                            Note("File sizes across permitted folders. Actual space freed may differ. Expired files are cleaned hourly.")
                            if (grant.purge && total > 0) TextButton({ action = "empty" }) {
                                Text("Empty bin", color = MaterialTheme.colorScheme.error)
                            }
                        } else if (view == "exclusions") Note("Matching content stays excluded after permanent deletion. Restore files still in the bin from Files.")
                        else if (view == "history") Note("Recent actions since v0.2.17")
                        if (total == 0) Text("Nothing here yet.")
                    }
                    items(rows, key = { it.id }) { item ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp)) {
                                Text(item.name, style = MaterialTheme.typography.titleMedium)
                                val date = DateFormat.getDateTimeInstance().format(Date(item.expires * 1000L))
                                Note(size(item.size) + " · " + when (view) {
                                    "history" -> item.action + " · " + item.actor + " · " + date
                                    "exclusions" -> "Removed " + date
                                    else -> "Expires " + date
                                })
                                if (view == "bin") Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    if (advanced) Checkbox(item.id in picked, { on ->
                                        picked = if (on) picked + item.id else picked - item.id
                                    })
                                    TextButton({ choice = item; action = "restore" }) { Text("Restore") }
                                    if (grant.purge) TextButton({ choice = item; action = "purge" }) {
                                        Text("Delete forever", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                                if (view == "exclusions") TextButton({ choice = item; action = "allow" }) {
                                    Text("Allow backup again")
                                }
                            }
                        }
                    }
                }
            }
            if (picked.isNotEmpty()) Button({ action = "bulk" }, Modifier.fillMaxWidth()) {
                Text("Restore selected (${picked.size})")
            } else if (!loading && total > 25) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ refresh(offset - 25) }, enabled = offset > 0) { Text("Previous") }
                TextButton({ refresh(offset + 25) }, enabled = offset + rows.size < total) { Text("Next") }
            }
        }
    }
}
