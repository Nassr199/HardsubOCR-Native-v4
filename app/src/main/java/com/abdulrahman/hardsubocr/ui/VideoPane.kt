package com.abdulrahman.hardsubocr.ui

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.abdulrahman.hardsubocr.core.Timestamps

/**
 * 3.0.28: the video in the editor (Subtitle Edit's video player, on mpv): the subtitle as edited on
 * the picture, play / pause, a frame back or forward, the speed, a seek bar; with a line open,
 * «set start» and «set end» at the video's place and «play line» (its span, then a pause). Opening a
 * line takes the video to its start.
 */
@Composable
fun VideoPane(vm: MainViewModel, modifier: Modifier = Modifier) {
    val ed = vm.editor
    val ctx = LocalContext.current
    val uri = ed.video ?: return
    val created = remember { MpvPlayer.create(ctx) }
    val player = created.first
    DisposableEffect(player) { onDispose { player?.release() } }
    LaunchedEffect(player, uri) { player?.load(uri) }
    // the subtitle on the video follows every change of the lines
    LaunchedEffect(player, ed.cues.toList(), player?.loaded) { player?.showSubtitle(ed.cues.map { it.e }) }
    // a line opened: the video goes to its start
    LaunchedEffect(player, ed.selected, player?.loaded) {
        val i = ed.selected ?: return@LaunchedEffect
        val p = player ?: return@LaunchedEffect
        if (p.loaded) ed.cues.getOrNull(i)?.let { p.seek(it.e.startMs / 1000.0) }
    }

    val scheme = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            if (player != null) {
                AndroidView(
                    factory = { c ->
                        TextureView(c).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                var surface: Surface? = null
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                    surface = Surface(st).also { player.attach(it) }
                                    player.resize(w, h)
                                }
                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = player.resize(w, h)
                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    runCatching { player.detach() }
                                    surface?.release(); surface = null
                                    return true
                                }
                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
            val note = created.second ?: player?.error
            if (note != null) Text(note, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
        }
        if (player != null) Controls(vm, player)
        Text(
            "⁨${ed.videoName ?: ""}⁩",
            style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
    }
}

@Composable
private fun Controls(vm: MainViewModel, player: MpvPlayer) {
    val ed = vm.editor
    val scheme = MaterialTheme.colorScheme
    var dragging by remember { mutableStateOf<Float?>(null) }
    var speedMenu by remember { mutableStateOf(false) }
    val dur = player.duration.coerceAtLeast(0.001)
    // the seek bar and the transport run left to right, as time does on a video (not mirrored)
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
    Slider(
        value = dragging ?: (player.position / dur).toFloat().coerceIn(0f, 1f),
        onValueChange = { dragging = it },
        onValueChangeFinished = { dragging?.let { player.seek(it * dur) }; dragging = null },
        enabled = player.loaded,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
    )
    // times read left to right
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "⁦${Timestamps.srt((player.position * 1000).toLong())} / ${Timestamps.srt((player.duration * 1000).toLong())}⁩",
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f)
        )
        Box {
            TextButton(onClick = { speedMenu = true }) { Text("${fmt(player.speed)}×") }
            DropdownMenu(speedMenu, onDismissRequest = { speedMenu = false }) {
                listOf(0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 2.0).forEach { s ->
                    DropdownMenuItem(text = { Text("${fmt(s)}×") }, onClick = { speedMenu = false; player.changeSpeed(s) })
                }
            }
        }
        IconButton(onClick = { player.frameStep(false) }, enabled = player.loaded) { Icon(Icons.Filled.KeyboardArrowLeft, "إطار للخلف") }
        IconButton(onClick = { player.togglePause() }, enabled = player.loaded) {
            Icon(if (player.paused) Icons.Filled.PlayArrow else AppIcons.Pause, if (player.paused) "تشغيل" else "إيقاف مؤقت")
        }
        IconButton(onClick = { player.frameStep(true) }, enabled = player.loaded) { Icon(Icons.Filled.KeyboardArrowRight, "إطار للأمام") }
    }
    }
    val i = ed.selected
    val cue = i?.let { ed.cues.getOrNull(it) }
    if (i != null && cue != null) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { ed.setStartAt(i, (player.position * 1000).toLong()) }, enabled = player.loaded, modifier = Modifier.weight(1f)) {
                Text("ضبط البداية", fontSize = 13.sp, maxLines = 1)
            }
            OutlinedButton(onClick = { ed.setEndAt(i, (player.position * 1000).toLong()) }, enabled = player.loaded, modifier = Modifier.weight(1f)) {
                Text("ضبط النهاية", fontSize = 13.sp, maxLines = 1)
            }
            OutlinedButton(onClick = { player.playSpan(cue.e.startMs, cue.e.endMs) }, enabled = player.loaded, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                Text("السطر", fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

private fun fmt(s: Double): String = if (s == s.toLong().toDouble()) s.toLong().toString() else s.toString()
