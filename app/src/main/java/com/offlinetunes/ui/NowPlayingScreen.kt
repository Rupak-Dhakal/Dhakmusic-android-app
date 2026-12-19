@file:OptIn(ExperimentalMaterial3Api::class)

package com.offlinetunes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import coil.compose.AsyncImage

@Composable
fun NowPlayingScreen(onBack: () -> Unit, onQueue: () -> Unit, vm: PlayerViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    var drag by remember { mutableStateOf<Float?>(null) }
    var speedMenu by remember { mutableStateOf(false) }
    var addDialog by remember { mutableStateOf(false) }
    val active = MaterialTheme.colorScheme.primary
    val idle = MaterialTheme.colorScheme.onSurfaceVariant
    val current = queue.getOrNull(ui.currentIndex)
    val upNext = queue.getOrNull(ui.currentIndex + 1)

    Scaffold(
        contentWindowInsets = noInsets,
        topBar = {
            TopAppBar(
                title = { Text("Now playing") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.KeyboardArrowDown, "Close") } },
                actions = { IconButton(onClick = onQueue) { Icon(Icons.Default.QueueMusic, "Queue") } }
            )
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier.fillMaxWidth(0.85f).aspectRatio(1f).clip(RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Thumb(null, 120.dp, Modifier.fillMaxSize())
                if (ui.artworkUrl != null)
                    AsyncImage(ui.artworkUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Spacer(Modifier.height(20.dp))
            Text(ui.title, style = MaterialTheme.typography.titleLarge, maxLines = 2,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text(ui.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1, color = idle)

            Spacer(Modifier.height(12.dp))
            val dur = ui.durationMs.coerceAtLeast(1L).toFloat()
            Slider(
                value = (drag ?: ui.positionMs.toFloat()).coerceIn(0f, dur),
                onValueChange = { drag = it },
                onValueChangeFinished = { drag?.let { vm.seekTo(it.toLong()) }; drag = null },
                valueRange = 0f..dur
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(fmtDuration((drag ?: ui.positionMs.toFloat()).toLong()), style = MaterialTheme.typography.labelMedium)
                Text(fmtDuration(ui.durationMs), style = MaterialTheme.typography.labelMedium)
            }

            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = vm::shuffleQueue) { Icon(Icons.Default.Shuffle, "Shuffle up next", tint = idle) }
                IconButton(onClick = vm::previous) { Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(36.dp)) }
                FilledIconButton(onClick = vm::toggle, modifier = Modifier.size(72.dp)) {
                    Icon(if (ui.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play/Pause", Modifier.size(40.dp))
                }
                IconButton(onClick = vm::next) { Icon(Icons.Default.SkipNext, "Next", Modifier.size(36.dp)) }
                IconButton(onClick = vm::cycleRepeat) {
                    Icon(
                        if (ui.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        "Repeat", tint = if (ui.repeatMode == Player.REPEAT_MODE_OFF) idle else active
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Box {
                    TextButton(onClick = { speedMenu = true }) {
                        Icon(Icons.Default.Speed, null); Spacer(Modifier.width(6.dp)); Text("${ui.speed}x")
                    }
                    DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                        listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                            DropdownMenuItem(text = { Text("${s}x") }, onClick = { vm.setSpeed(s); speedMenu = false })
                        }
                    }
                }
                TextButton(onClick = { addDialog = true }, enabled = current != null) {
                    Icon(Icons.Default.PlaylistAdd, null); Spacer(Modifier.width(6.dp)); Text("Save")
                }
                TextButton(onClick = onQueue) {
                    Icon(Icons.Default.QueueMusic, null); Spacer(Modifier.width(6.dp)); Text("Queue")
                }
            }

            Spacer(Modifier.height(4.dp))
            if (upNext != null) {
                Card(
                    onClick = onQueue,
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Thumb(upNext.artworkUrl, 40.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text("Up next", style = MaterialTheme.typography.labelSmall, color = active)
                            Text(upNext.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        }
                        Icon(Icons.Default.QueueMusic, null, tint = idle)
                    }
                }
            }
        }
    }

    if (addDialog && current != null) AddToPlaylistDialog(listOf(current)) { addDialog = false }
}
