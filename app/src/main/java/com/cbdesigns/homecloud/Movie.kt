package com.cbdesigns.homecloud

import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import kotlinx.coroutines.delay

@Composable
internal fun Movie(file: Entry, client: LibraryClient, modifier: Modifier) {
    val owner = LocalLifecycleOwner.current
    val source = remember(file) { client.video(file) }
    val player = remember(file) { MediaPlayer() }
    var playing by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var position by remember { mutableFloatStateOf(0f) }
    var duration by remember { mutableIntStateOf(0) }
    var ratio by remember { mutableFloatStateOf(16f / 9f) }
    var seeking by remember { mutableStateOf(false) }
    DisposableEffect(player, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && playing && !failed) {
                player.pause()
                playing = false
            }
        }
        owner.lifecycle.addObserver(observer)
        player.setOnErrorListener { _, _, _ -> failed = true; playing = false; true }
        player.setOnCompletionListener { playing = false; position = 0f }
        player.setOnPreparedListener {
            duration = it.duration.coerceAtLeast(1)
            if (it.videoHeight > 0 && it.videoWidth > 0) ratio = it.videoWidth.toFloat() / it.videoHeight
            ready = true
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                it.start()
                playing = true
            }
        }
        try {
            player.setDataSource(source)
            player.prepareAsync()
        } catch (_: Exception) { failed = true }
        onDispose {
            owner.lifecycle.removeObserver(observer)
            source.close()
            player.release()
        }
    }
    LaunchedEffect(playing) {
        while (playing && !failed) {
            if (!seeking) position = player.currentPosition.toFloat() / duration
            delay(350)
        }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            if (failed) Text("Cannot play this video. Check the format or refresh the folder.", color = Color.White)
            else {
                AndroidView(factory = { context ->
                    SurfaceView(context).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) { player.setDisplay(holder) }
                            override fun surfaceChanged(holder: SurfaceHolder, f: Int, w: Int, h: Int) {}
                            override fun surfaceDestroyed(holder: SurfaceHolder) { runCatching { player.setDisplay(null) } }
                        })
                    }
                }, modifier = Modifier.aspectRatio(ratio))
                if (!ready) CircularProgressIndicator()
            }
        }
        if (ready && !failed) Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({
                if (playing) player.pause() else player.start()
                playing = !playing
            }) { Text(if (playing) "Pause" else "Play", color = Color.White) }
            Slider(position, { seeking = true; position = it }, modifier = Modifier.weight(1f),
                onValueChangeFinished = { player.seekTo((position * duration).toInt()); seeking = false })
        }
    }
}
