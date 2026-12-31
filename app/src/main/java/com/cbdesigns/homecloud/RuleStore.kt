package com.cbdesigns.homecloud

import android.content.Context
import android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Rule(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val tree: String = "",
    val filter: String = "Photos and videos",
    val destination: String = "",
    val label: String = "",
    val start: String = "All existing files",
    val since: Long = 0,
    val automatic: Boolean = false,
    val recursive: Boolean = false,
    val nasFolder: String = "",
    val timing: RuleTiming = RuleTiming()
) {
    fun needsNewCheckpoint(old: Rule) = old.nasFolder != nasFolder || old.recursive != recursive ||
        old.tree != tree || old.filter != filter || old.destination != destination || old.since != since

    val usesPaths get() = recursive || nasFolder.isNotEmpty()
    fun targetLabel(root: String = label) = destinationPath(root, nasFolder)
    fun json() = JSONObject().put("id", id).put("name", name).put("tree", tree)
        .put("filter", filter).put("destination", destination).put("label", label)
        .put("start", start).put("since", since).put("automatic", automatic).put("recursive", recursive).put("nasFolder", nasFolder).put("timing", timing.json())

    companion object {
        fun read(o: JSONObject) = Rule(o.getString("id"), o.getString("name"),
            o.getString("tree"), o.getString("filter"), o.getString("destination"),
            o.getString("label"), o.getString("start"), o.getLong("since"), o.getBoolean("automatic"), o.optBoolean("recursive", false),
            o.optString("nasFolder", "").also { require(validFolder(it)) }, RuleTiming.read(o.optJSONObject("timing")))
    }
}

class RuleStore(context: Context, private val prefs: SharedPreferences, private val changed: () -> Unit = {}) {
    private val resolver = context.contentResolver
    var items by mutableStateOf(JSONArray(prefs.getString("rules", "[]")!!).let { array ->
        List(array.length()) { Rule.read(array.getJSONObject(it)) }
    })
        private set

    fun readable(tree: String) = resolver.persistedUriPermissions.any {
        it.uri.toString() == tree && it.isReadPermission
    }

    private fun replace(next: List<Rule>) {
        val previous = items
        items = next
        prefs.edit().putString("rules", JSONArray(next.map { it.json() }).toString()).apply()
        if (previous.filter { it.automatic } != next.filter { it.automatic }) changed()
        // A camera folder can feed multiple destinations with different filters.
        for (tree in previous.map { it.tree }.distinct()) {
            if (next.none { it.tree == tree }) runCatching {
                resolver.releasePersistableUriPermission(Uri.parse(tree), FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    fun save(rule: Rule): Boolean {
        if (!readable(rule.tree)) {
            try {
                resolver.takePersistableUriPermission(Uri.parse(rule.tree), FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) { return false }
            if (!readable(rule.tree)) return false
        }
        val index = items.indexOfFirst { it.id == rule.id }
        // A changed selection needs a fresh server checkpoint. A rename or switch does not.
        replace(if (index < 0) items + rule else items.toMutableList().apply {
            val old = get(index)
            val reset = rule.needsNewCheckpoint(old)
            set(index, if (reset) rule.copy(id = UUID.randomUUID().toString()) else rule)
        })
        return true
    }

    fun remove(id: String) = replace(items.filterNot { it.id == id })
    fun clear() = replace(emptyList())
}
