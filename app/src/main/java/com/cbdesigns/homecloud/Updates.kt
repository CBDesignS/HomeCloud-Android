package com.cbdesigns.homecloud

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val REPO = "CBDesignS/HomeCloud-Android"
private const val RELEASES = "https://github.com/$REPO/releases"
private val versionPattern = Regex("""(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)""")

// Cap decoded HTTP content even when the response omits Content-Length.
internal const val RELEASE_LIMIT = 256 * 1024

internal fun releaseBody(source: java.io.InputStream): String? {
    val output = java.io.ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        val count = source.read(chunk, 0, minOf(chunk.size, RELEASE_LIMIT + 1 - output.size()))
        if (count < 0) return output.toString("UTF-8")
        if (count == 0 || output.size() + count > RELEASE_LIMIT) return null
        output.write(chunk, 0, count)
    }
}

internal data class UpdateResult(val message: String, val newer: String? = null)

internal fun releaseResult(status: Int, body: String, installed: String): UpdateResult {
    if (status == 404) return UpdateResult("Release details are private or unavailable. Open GitHub and sign in to compare versions.")
    if (status == 403 || status == 429) return UpdateResult("GitHub limited this check. Try again later.")
    val invalid = UpdateResult("Couldn’t verify the latest release. Try again later.")
    if (status != 200 || body.length > RELEASE_LIMIT) return invalid
    return try {
        val json = JSONObject(body)
        if (json.opt("draft") != false || json.opt("prerelease") != false) return invalid
        val tag = json.getString("tag_name")
        val latest = tag.removePrefix("v")
        if (!tag.startsWith("v") || !versionPattern.matches(latest)) return invalid
        val assets = json.getJSONArray("assets")
        if ((0 until assets.length()).none {
            val asset = assets.getJSONObject(it)
            asset.optString("name") == "HomeCloud-Android-$latest.apk" &&
                asset.optString("state") == "uploaded" && (asset.opt("size") as? Number)?.toLong()?.let { it > 0 } == true
        }) return invalid
        val comparison = latest.split('.').map { it.toInt() }
            .zip(installed.split('.').map { it.toInt() })
            .firstOrNull { it.first != it.second }
        when {
            comparison == null -> UpdateResult("HomeCloud is up to date.")
            comparison.first > comparison.second -> UpdateResult("HomeCloud $latest is available.", latest)
            else -> UpdateResult("This build is newer than the latest release.")
        }
    } catch (_: Exception) { invalid }
}

private fun checkRelease(): UpdateResult = try {
    val connection = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 8000
        connection.readTimeout = 8000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("User-Agent", "HomeCloud-Android")
        val code = connection.responseCode
        val body = if (code == 200) connection.inputStream.use { releaseBody(it).orEmpty() } else ""
        releaseResult(code, body, BuildConfig.VERSION_NAME)
    } finally { connection.disconnect() }
} catch (_: Exception) {
    UpdateResult("Couldn’t reach GitHub. Check your connection and try again.")
}

internal class Updates(context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    var automatic by mutableStateOf(prefs.getBoolean("automatic", false))
        private set
    var checking by mutableStateOf(false)
        private set
    var result by mutableStateOf(prefs.getString("newer-" + BuildConfig.VERSION_NAME, null)
        ?.takeIf { versionPattern.matches(it) }
        ?.let { UpdateResult("HomeCloud $it is available.", it) })
        private set

    fun toggle(enabled: Boolean) {
        automatic = enabled
        prefs.edit().putBoolean("automatic", enabled).apply()
        if (enabled) check()
    }

    fun onOpen() {
        val elapsed = System.currentTimeMillis() - prefs.getLong("checked", 0)
        if (automatic && elapsed !in 0L until 86_400_000L) check()
    }

    fun check() {
        if (checking) return
        checking = true
        scope.launch {
            try {
                result = withContext(Dispatchers.IO) { checkRelease() }
                prefs.edit().putLong("checked", System.currentTimeMillis())
                    .putString("newer-" + BuildConfig.VERSION_NAME, result?.newer).apply()
            } finally { checking = false }
        }
    }
}

@Composable
internal fun rememberUpdates(): Updates {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val updates = remember { Updates(context, scope) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, updates) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) updates.onOpen()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return updates
}

@Composable
internal fun UpdateSettings(updates: Updates) {
    val context = LocalContext.current
    val newer = updates.result?.newer
    Heading("App updates")
    Panel {
        Item(Mark.Cloud, "HomeCloud " + BuildConfig.VERSION_NAME, "Installed build " + BuildConfig.VERSION_CODE) {}
        DividerLine()
        Item(Mark.Activity, "Check automatically", "Contact GitHub once a day when you open the app") {
            Switch(updates.automatic, updates::toggle)
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Note(updates.result?.message ?: "Checking sends a request to GitHub. For private releases, sign in on GitHub to compare versions.")
            OutlinedButton(updates::check, Modifier.fillMaxWidth(), enabled = !updates.checking) {
                Text(if (updates.checking) "Checking…" else "Check for updates")
            }
            Button({
                val page = if (newer == null) "$RELEASES/latest" else "$RELEASES/tag/v$newer"
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)))
                } catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(context, "Install a browser to open GitHub.", Toast.LENGTH_LONG).show()
                }
            }, Modifier.fillMaxWidth()) { Text(if (newer == null) "Open latest release on GitHub" else "View version $newer on GitHub") }

        }
    }
}
