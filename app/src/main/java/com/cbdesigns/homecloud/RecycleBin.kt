package com.cbdesigns.homecloud

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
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

private data class Removed(val id: String, val name: String, val size: Long, val expires: Long)

private fun Exception.binMessage() = (this as? PairProblem)?.detail
    ?: "Could not confirm the change. Refresh the folder and bin before trying again."

@Composable
private fun BinConfirmation(title: String, action: String, text: String, permanent: Boolean,
    cancel: () -> Unit, complete: () -> Unit, operation: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) cancel() }, title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text)
                if (permanent) {
                    Text("This cannot be undone. Type DELETE to confirm.", color = MaterialTheme.colorScheme.error)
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
            Button(enabled = !busy && error == null && (!permanent || typed == "DELETE"),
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
    var offset by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var generation by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var choice by remember { mutableStateOf<Removed?>(null) }
    var permanent by remember { mutableStateOf(false) }
    LaunchedEffect(generation, offset) {
        loading = true
        error = null
        rows = emptyList()
        try {
            val result = withContext(Dispatchers.IO) { client.binCall(dest.id, "list", JSONObject().put("offset", offset)) }
            val data = result.getJSONArray("items")
            total = result.getInt("total")
            rows = List(data.length()) { index ->
                val row = data.getJSONObject(index)
                Removed(row.getString("id"), row.getString("name"), row.getLong("size"), row.getLong("expires"))
            }
            if (rows.isEmpty() && offset > 0) offset = 0
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.binMessage() }
        finally { loading = false }
    }
    choice?.let { item ->
        BinConfirmation(if (permanent) "Permanently delete NAS file?" else "Restore to NAS?",
            if (permanent) "Delete forever" else "Restore",
            "${dest.label} / ${item.name}\n\n" + if (permanent) "This removes the NAS copy forever. The phone is unchanged."
                else "Return this file to its original folder. Existing files will be kept.",
            permanent, { choice = null }, { choice = null; generation++ }) {
            val data = JSONObject().put("id", item.id).put("action", if (permanent) "purge" else "restore")
            if (permanent) data.put("confirm", "DELETE")
            check(client.binCall(dest.id, "action", data).getBoolean("ok"))
        }
    }
    Scaffold { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(close) { Text("Back") }
                TextButton({ generation++ }, enabled = !loading) { Text("Refresh") }
            }
            Text("Recycle bin", style = MaterialTheme.typography.headlineMedium)
            Note("${dest.label} · All permitted folders. Restore returns a file to the NAS. Expired files are removed on bin visits.")
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!loading && error == null && rows.isEmpty()) Text("The bin is empty.", Modifier.padding(vertical = 24.dp))
            key(offset) {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)) {
                    items(rows, key = { it.id }) { item ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp)) {
                                Text(item.name, style = MaterialTheme.typography.titleMedium)
                                val date = DateFormat.getDateTimeInstance().format(Date(item.expires * 1000L))
                                Note(Formatter.formatFileSize(LocalContext.current, item.size) + " · Expires " + date)
                                Row {
                                    TextButton({ permanent = false; choice = item }) { Text("Restore") }
                                    if (grant.purge) TextButton({ permanent = true; choice = item }) {
                                        Text("Delete forever", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!loading && total > 25) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ offset -= 25 }, enabled = offset > 0) { Text("Previous") }
                TextButton({ offset += 25 }, enabled = offset + rows.size < total) { Text("Next") }
            }
        }
    }
}
