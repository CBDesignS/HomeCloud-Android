package com.cbdesigns.homecloud

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.InputStream

private val mediaExtensions = setOf("jpg", "jpeg", "jpe", "heif", "heic", "avif", "png", "webp",
    "gif", "dng", "tif", "tiff", "mp4", "m4v", "mov", "3gp", "3gpp", "mkv", "webm", "avi")

internal fun Source.isVisualMedia() = mime.startsWith("image/", true) || mime.startsWith("video/", true) ||
    name.substringAfterLast('.', "").lowercase() in mediaExtensions

internal fun Context.hasMediaLocation() = Build.VERSION.SDK_INT < 29 ||
    checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

// A SAF folder grant may cover the base MediaStore URI but not its
// requireOriginal variant. Request only media kinds covered by the rules.
internal fun originalPermissions(api: Int, filters: List<String>): List<String> = buildList {
    if (api < 29) return@buildList
    val photos = filters.isEmpty() || filters.any { it != "Videos" && it != "Audio" }
    val videos = filters.isEmpty() || filters.any { it != "Photos" && it != "Audio" }
    if (!photos && !videos) return@buildList
    if (api >= 33) {
        if (photos) add(Manifest.permission.READ_MEDIA_IMAGES)
        if (videos) add(Manifest.permission.READ_MEDIA_VIDEO)
        if (api >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    } else add(Manifest.permission.READ_EXTERNAL_STORAGE)
    add(Manifest.permission.ACCESS_MEDIA_LOCATION)
}

internal fun Context.fullOriginalAccess(permissions: List<String>) =
    permissions.all { it == Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED ||
        checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

// Use one source policy for hashing, uploading, full checks and repairs. A
// provider refusing the original must never trigger a filtered-stream retry.
internal fun Context.openBackupSource(file: Source): InputStream? {
    val document = Uri.parse(file.uri)
    if (Build.VERSION.SDK_INT < 29 || !file.isVisualMedia()) return contentResolver.openInputStream(document)
    if (!hasMediaLocation()) throw PairProblem("Allow original media in HomeCloud Settings before backing up photos or videos.")
    val unavailable = "Android could not provide the original for ${file.name}. Check media permissions and select a local, indexed folder."
    try {
        val media = MediaStore.getMediaUri(this, document) ?: throw PairProblem(unavailable)
        val original = MediaStore.setRequireOriginal(media)
        val options = if (Build.VERSION.SDK_INT >= 31) Bundle().apply {
            putBoolean(MediaStore.EXTRA_ACCEPT_ORIGINAL_MEDIA_FORMAT, true)
        } else null
        val source = contentResolver.openTypedAssetFileDescriptor(original, "*/*", options)
            ?: throw PairProblem(unavailable)
        try {
            val size = source.length
            if (size >= 0 && size != file.size)
                throw PairProblem("Original size changed for ${file.name}. Refresh the folder and retry.")
            return source.createInputStream()
        } catch (e: Exception) {
            source.close()
            throw e
        }
    } catch (e: SecurityException) {
        throw PairProblem("Android denied the original for ${file.name}. Open HomeCloud Settings → Allow original media and check Photos and videos access. Then retry.")
    } catch (e: PairProblem) {
        throw e
    } catch (e: Exception) {
        throw PairProblem(if (BuildConfig.DEBUG) "$unavailable (${e.javaClass.simpleName})" else unavailable)
    }
}

@Composable
internal fun OriginalAccessPanel(onlyIfNeeded: Boolean = false) {
    if (Build.VERSION.SDK_INT < 29) return
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val rules = (context.applicationContext as CloudApp).rules.items
    val permissions = originalPermissions(Build.VERSION.SDK_INT, rules.map { it.filter })
    if (permissions.isEmpty()) return
    var granted by remember(permissions) { mutableStateOf(context.fullOriginalAccess(permissions)) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = context.fullOriginalAccess(permissions)
        denied = !granted
    }
    DisposableEffect(owner, context, permissions) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = context.fullOriginalAccess(permissions)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    if (onlyIfNeeded && granted) return
    Panel {
        Item(Mark.Photo, "Original media", if (granted) "Original media permissions granted"
            else "Folder access alone may not let Android provide unmodified photos and videos.")
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Note("People with access to the NAS copies can see where photos and videos were taken. HomeCloud does not track your location.")
            if (!granted) Note(if (Build.VERSION.SDK_INT >= 33)
                "Full access lets Android share the requested media types across your library. HomeCloud backs up only your selected folders. Limited access may exclude new files."
                else "Android may require storage permission to read originals. HomeCloud backs up only the folders you choose.")
            if (!granted) Button({ permission.launch(permissions.toTypedArray()) },
                Modifier.fillMaxWidth()) { Text("Allow original media") }
            if (granted || denied) TextButton({
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
            }) { Text("Manage Android permissions") }
        }
    }
}
