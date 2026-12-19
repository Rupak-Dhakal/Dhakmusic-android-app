@file:OptIn(ExperimentalMaterial3Api::class)

package com.offlinetunes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinetunes.data.db.DownloadStatus
import com.offlinetunes.playback.toPlayableOrNull

@Composable
fun PlaylistScreen(onBack: () -> Unit, vm: PlaylistViewModel = hiltViewModel()) {
    val playlist by vm.playlist.collectAsStateWithLifecycle()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val playingId by vm.playingId.collectAsStateWithLifecycle()
    val downloaded = tracks.count { it.status == DownloadStatus.DOWNLOADED }
    val unavailable = tracks.count { it.status == DownloadStatus.UNAVAILABLE }
    val deletedCount by vm.deletedCount.collectAsStateWithLifecycle()
    val errors by vm.errors.collectAsStateWithLifecycle()
    var askSync by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = noInsets,
        topBar = {
            TopAppBar(
                title = { Text(playlist?.title ?: "Playlist", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { IconButton(onClick = { if (deletedCount > 0) askSync = true else vm.syncNow() }) { Icon(Icons.Default.Sync, "Sync this playlist") } }
            )
        }
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            item {
                Column(Modifier.padding(16.dp)) {
                    Text("$downloaded of ${tracks.size} downloaded", style = MaterialTheme.typography.bodyMedium)
                    if (unavailable > 0) {
                        TextButton(onClick = vm::removeUnavailable) {
                            Icon(Icons.Default.Delete, null); Spacer(Modifier.width(6.dp))
                            Text("Remove $unavailable unavailable (deleted/private on YouTube)")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { vm.playAll(false) }, enabled = downloaded > 0) {
                            Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Play all")
                        }
                        OutlinedButton(onClick = { vm.playAll(true) }, enabled = downloaded > 0) {
                            Icon(Icons.Default.Shuffle, null); Spacer(Modifier.width(4.dp)); Text("Shuffle")
                        }
                        IconButton(onClick = vm::playNextAll, enabled = downloaded > 0) { Icon(Icons.Default.QueuePlayNext, "Play next") }
                        IconButton(onClick = vm::addAllToQueue, enabled = downloaded > 0) { Icon(Icons.Default.QueueMusic, "Add all to queue") }
                    }
                }
            }
            items(tracks, key = { it.id }) { t ->
                val playing = t.id == playingId
                ListItem(
                    modifier = Modifier.clickable(enabled = t.status == DownloadStatus.DOWNLOADED) { vm.play(t) },
                    leadingContent = { Thumb(t.thumbnailUrl, 48.dp) },
                    headlineContent = {
                        Text(
                            t.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = if (playing) MaterialTheme.colorScheme.primary else Color.Unspecified
                        )
                    },
                    supportingContent = {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatusBadge(t.status)
                                if (t.durationMs > 0) Text(fmtDuration(t.durationMs), style = MaterialTheme.typography.bodySmall)
                            }
                            if (t.status == DownloadStatus.UNAVAILABLE || t.status == DownloadStatus.FAILED)
                                errors[t.id]?.let {
                                    Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                        }
                    },
                    trailingContent = {
                        TrackMenu(
                            item = t.toPlayableOrNull(),
                            extras = buildList {
                                if (t.status == DownloadStatus.FAILED || t.status == DownloadStatus.UNAVAILABLE)
                                    add(MenuAction("Retry download", Icons.Default.Refresh) { vm.retry(t) })
                                add(MenuAction("Delete", Icons.Default.Delete) { vm.delete(t) })
                            }
                        )
                    }
                )
            }
        }
    }
    if (askSync) SyncChoiceDialog(deletedCount, { askSync = false }) { vm.syncNow(it) }
}
