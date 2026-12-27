package com.cbdesigns.homecloud

import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.lifecycle.ViewModelProvider
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = getSharedPreferences("preview", MODE_PRIVATE)
        val pairing = ViewModelProvider(this)[Pairing::class.java]
        pairing.schedule.restoreIfNeeded()
        setContent {
            var theme by remember { mutableIntStateOf(prefs.getInt("theme", 0)) }
            var demo by remember { mutableStateOf(prefs.getBoolean("demo", false)) }
            HomeCloud(theme, demo, {
                theme = it
                prefs.edit().putInt("theme", it).apply()
            }, {
                demo = it
                prefs.edit().putBoolean("demo", it).apply()
            }, pairing)
        }
    }
}

private val tabs = listOf("Home" to Mark.Home, "Backups" to Mark.Folder, "Activity Log" to Mark.Activity)
private val teal = Color(0xFF006F61)
private val mint = Color(0xFFD3F5EB)
private val ink = Color(0xFF152F39)
private val paper = Color(0xFFF3F7F7)
private val palette @Composable get() = MaterialTheme.colorScheme

@Preview(showBackground = true)
@Composable
private fun DashboardPreview() = HomeCloud(1, true, {}, {})

@Composable
fun HomeCloud(theme: Int, demo: Boolean, setTheme: (Int) -> Unit, setDemo: (Boolean) -> Unit, pairing: Pairing? = null) {
    val updates = rememberUpdates()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var camera by rememberSaveable { mutableStateOf(true) }
    var screenshots by rememberSaveable { mutableStateOf(true) }
    var progress by rememberSaveable { mutableIntStateOf(0) }
    val running = progress in 1..3
    val done = progress == 4
    LaunchedEffect(progress) {
        if (running) {
            delay(1100)
            progress++
        }
    }
    BackHandler(settings || tab != 0) {
        if (settings) settings = false else tab = 0
    }
    val dark = theme == 2 || (theme == 0 && isSystemInDarkTheme())
    val colors = if (dark) darkColorScheme(primary = Color(0xFF80E1C9), onPrimary = ink,
        background = Color(0xFF101E22), surface = Color(0xFF192D31), onSurface = Color.White,
        onBackground = Color.White, onSurfaceVariant = Color(0xFFB0C6C8),
        primaryContainer = Color(0xFF164D45), onPrimaryContainer = mint)
    else lightColorScheme(primary = teal, onPrimary = Color.White, background = paper,
        surface = Color.White, onSurface = ink, onBackground = ink, primaryContainer = mint,
        onPrimaryContainer = teal, onSurfaceVariant = Color(0xFF52676E))
    MaterialTheme(colorScheme = colors) {
        if (pairing != null) {
            Review(pairing.manual)
            RestoreDialogs(pairing.restore)
            DiagnosticsDialog(pairing.diagnostics)
            val view = androidx.compose.ui.platform.LocalView.current
            DisposableEffect(pairing.manual.running, pairing.manual.automatic, view) {
                val original = view.keepScreenOn
                if (pairing.manual.running && !pairing.manual.automatic) view.keepScreenOn = true
                onDispose { view.keepScreenOn = original }
            }
        }
        val destination = pairing?.folders?.find { it.id == opened }
        if (destination != null) {
            val client = remember(destination.id) { pairing.browser() }
            Library(destination, client, pairing.restore) { opened = null }
            return@MaterialTheme
        }
        Scaffold(bottomBar = {
            if (!settings) NavigationBar(containerColor = palette.surface, tonalElevation = 0.dp) {
                tabs.forEachIndexed { i, (label, mark) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i },
                        icon = { Glyph(mark) }, label = { Text(label) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = palette.primaryContainer,
                            selectedIconColor = palette.primary, selectedTextColor = palette.primary))
                }
            }
        }) { insets ->
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                key(settings, tab) {
                    Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 30.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (settings) IconButton(onClick = { settings = false },
                                modifier = Modifier.semantics { contentDescription = "Back" }) { Glyph(Mark.Back) }
                            else if (tab == 0) Glyph(Mark.Cloud, palette.primary, 33)
                            Text(if (settings) "Settings" else if (tab == 0) "HomeCloud" else tabs[tab].first,
                                Modifier.weight(1f).padding(start = if (settings || tab == 0) 7.dp else 0.dp),
                                fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
                            if (!settings) IconButton(onClick = { settings = true },
                                modifier = Modifier.semantics { contentDescription = "Settings" }) { Glyph(Mark.Settings) }
                        }
                        if (!settings && tab == 0) updates.result?.newer?.let { version ->
                            OutlinedButton({ settings = true }, Modifier.fillMaxWidth()) {
                                Text("HomeCloud $version available · View in Settings")
                            }
                        }
                        when {
                            settings -> {
                                if (!demo && pairing != null) {
                                    OutlinedButton({ pairing.diagnostics.show() },
                                        Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !pairing.busy) {
                                        Text("Diagnostics")
                                    }
                                }
                                if (!demo && pairing?.paired == true) AutomationSettings(pairing)
                                Heading("Appearance")
                                Panel {
                                    listOf("System", "Light", "Dark").forEachIndexed { i, name ->
                                        Row(Modifier.fillMaxWidth().clickable { setTheme(i) }.padding(horizontal = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            RadioButton(theme == i, onClick = { setTheme(i) })
                                            Text(name)
                                        }
                                    }
                                }
                                UpdateSettings(updates)
                                Heading("Preview")
                                Panel {
                                    Item(Mark.Phone, "Demo mode", "Show sample folders and activity") {
                                        Switch(demo, { progress = 0; setDemo(it) }, enabled = pairing?.manual?.running != true)
                                    }
                                }

                            }
                            !demo -> {
                                if (tab == 0 && pairing != null) Connection(pairing, setDemo) { opened = it }
                                else if (tab == 1 && pairing != null) BackupRules(pairing)
                                else if (pairing != null) ActivityList(pairing.manual)
                            }
                            else -> {
                                if (tab == 0) {
                                    Hero(when { running -> "Backing up"; done -> "Up to date"; else -> "3 files pending" },
                                        when { running -> "File $progress of 3  •  Camera Roll"
                                            done -> "Last backup just now"
                                            else -> "Last backup today at 09:42" }, "DEMO   /   HOME SERVER")
                                    if (running) LinearProgressIndicator(progress = { progress / 3f },
                                        modifier = Modifier.fillMaxWidth())
                                    Button({ progress = 1 }, Modifier.fillMaxWidth().heightIn(min = 54.dp),
                                        enabled = !running) {
                                        Glyph(Mark.Upload, width = 20)
                                        Spacer(Modifier.width(9.dp))
                                        Text(if (running) "Simulating backup…" else "Backup Now  ·  Demo", fontSize = 16.sp)
                                    }
                                } else Note("DEMO MODE  •  Sample data only")
                                if (tab != 2) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Heading(if (tab == 0) "Backup folders" else "Automatic backups")
                                        Spacer(Modifier.weight(1f))
                                        if (tab == 0) TextButton({ tab = 1 }) { Text("Manage"); Glyph(Mark.Right, width = 18) }
                                    }
                                    Panel {
                                        Item(Mark.Photo, "Camera Roll", if (tab == 0)
                                            if (done) "Up to date" else "3 photos  •  12.4 MB"
                                            else "DCIM/Camera → Camera Roll") {
                                            if (tab == 1) Switch(camera, { camera = it })
                                            else if (done) Glyph(Mark.Check, palette.primary) else Text("3", color = palette.primary)
                                        }
                                        DividerLine()
                                        Item(Mark.Phone, "Screenshots", if (tab == 0) "Up to date"
                                            else "Pictures/Screenshots → Screenshots") {
                                            if (tab == 1) Switch(screenshots, { screenshots = it })
                                            else Glyph(Mark.Check, palette.primary)
                                        }
                                    }
                                    if (tab == 1) Note("Try the automatic backup switches. They only affect this demo session. Manual backups include both folders.")
                                }
                                if (tab != 1) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Heading(if (tab == 0) "Recent activity" else "Today")
                                        Spacer(Modifier.weight(1f))
                                        if (tab == 0) TextButton({ tab = 2 }) { Text("View all"); Glyph(Mark.Right, width = 18) }
                                    }
                                    Panel {
                                        if (running || done) {
                                            Item(if (running) Mark.Upload else Mark.Check,
                                                if (running) "Backup in progress" else "Backup completed",
                                                if (running) "Photo $progress of 3" else "Just now  •  3 photos  •  12.4 MB")
                                            DividerLine()
                                        }
                                        Item(Mark.Check, "Backup completed", "09:42  •  8 photos  •  31.6 MB")
                                        if (tab == 2) {
                                            DividerLine()
                                            Item(Mark.Photo, "Camera Roll", "09:41  •  8 photos uploaded")
                                            DividerLine()
                                            Item(Mark.Activity, "No new files", "08:42  •  Screenshots")
                                        }
                                    }
                                }
                                TextButton({ progress = 0; setDemo(false); tab = 0 }) { Text("Exit demo") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Connection(state: Pairing, setDemo: (Boolean) -> Unit, open: (String) -> Unit) {
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let(state::scan)
    }
    var forgetting by remember { mutableStateOf(false) }
    val folders = state.folders
    val button = Modifier.fillMaxWidth().heightIn(min = 54.dp)
    if (!state.paired) {
        Hero(if (state.busy) "Pairing…" else "Not paired", "Connect to your HomeCloud server.", "SETUP")
        Panel { Item(Mark.Phone, "Add this phone", "On your NAS, open Devices, choose the destinations and generate a pairing QR. Scan it within five minutes.") }
        Button({
            scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt("Scan your HomeCloud device QR").setBeepEnabled(false)
                .setOrientationLocked(false))
        }, button, enabled = !state.busy) { Text("Scan QR Code", fontSize = 16.sp) }
        TextButton({ setDemo(true) }, Modifier.fillMaxWidth(), enabled = !state.busy) { Text("Explore demo") }
    } else {
        Hero(state.name, state.address, when {
            state.busy -> "CONNECTING"
            folders != null -> "CONNECTED  /  HTTPS"
            else -> "PAIRED  /  OFFLINE"
        })
        if (folders != null || state.manual.running) ManualPanel(state)
        AutoStatus(state)
        if (folders != null) {
            Heading("Destinations (${folders.size})")
            Panel {
                if (folders.isEmpty()) Item(Mark.Folder, "No destinations", "Check device permissions on the NAS.")
                folders.forEachIndexed { i, folder ->
                    if (i > 0) DividerLine()
                    Box(Modifier.fillMaxWidth().clickable(enabled = !state.manual.running) { open(folder.id) }) {
                        Item(Mark.Folder, folder.label, "Browse files") { Glyph(Mark.Right) }
                    }
                }
            }
        }
        OutlinedButton({ state.refresh() }, button, enabled = !state.busy && !state.manual.running) { Text("Refresh destinations") }
        TextButton({ forgetting = true }, Modifier.fillMaxWidth(), enabled = !state.busy && !state.manual.running) { Text("Forget server") }
    }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.error?.let { Text(it, color = palette.error) }
    state.pending?.let { qr ->
        AlertDialog(onDismissRequest = { state.pending = null }, title = { Text("Pair with this server?") },
            text = { Text(qr.getString("name") + "\n" + qr.getString("url") + "\n\nConfirm this address matches your NAS dashboard.") },
            confirmButton = { TextButton({ state.refresh() }) { Text("Pair") } },
            dismissButton = { TextButton({ state.pending = null }) { Text("Cancel") } })
    }
    if (forgetting) AlertDialog(onDismissRequest = { forgetting = false },
        title = { Text("Forget this server?") },
        text = { Text("This clears the phone’s pairing, backup rules and folder permissions. Remove the device on the NAS to revoke access. Your files stay in place.") },
        confirmButton = { TextButton({ forgetting = false; state.forget() }) { Text("Forget") } },
        dismissButton = { TextButton({ forgetting = false }) { Text("Cancel") } })
}

@Composable
internal fun Heading(text: String) {
    Text(text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
}

@Composable
internal fun Note(text: String) {
    Text(text, color = palette.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(21.dp)) { Column(content = content) }
}

@Composable
private fun DividerLine() = HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.onSurface.copy(alpha = .09f))

@Composable
internal fun Item(mark: Mark, name: String, detail: String, end: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(42.dp).background(palette.primaryContainer, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center) { Glyph(mark, palette.onPrimaryContainer, 22) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(name, fontWeight = FontWeight.SemiBold)
            Note(detail)
        }
        end()
    }
}

@Composable
private fun Hero(title: String, detail: String, label: String) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF075F58), Color(0xFF008576))))) {
        Landscape(Modifier.matchParentSize())
        Column(Modifier.padding(22.dp).fillMaxWidth(.79f)) {
            Text(label, color = mint, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, fontSize = 11.sp)
            Spacer(Modifier.height(29.dp))
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 28.sp,
                lineHeight = 32.sp, letterSpacing = (-.8).sp)
            Spacer(Modifier.height(5.dp))
            Text(detail, color = Color.White, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}
