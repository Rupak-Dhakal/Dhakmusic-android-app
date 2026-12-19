@file:OptIn(ExperimentalMaterial3Api::class)

package com.offlinetunes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinetunes.playback.exists
import com.offlinetunes.playback.toPlayable

@Composable
fun MyPlaylistScreen(onBack: () -> Unit, vm: MyPlaylistViewModel = hiltViewModel(), player: PlayerViewModel = hiltViewModel()) {
    val playlist by vm.playlist.collectAsStateWithLifecycle()
    val items by vm.items.collectAsStateWithLifecycle()
    val ui by player.ui.collectAsStateWithLifecycle()
    var rename by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = noInsets,
        topBar = {
            TopAppBar(
                title = { Text(playlist?.name ?: "Playlist", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { rename = true }) { Icon(Icons.Default.Edit, "Rename") }
                    IconButton(onClick = { delete = true }) { Icon(Icons.Default.Delete, "Delete playlist") }
                }
            )
        }
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            item {
                Column(Modifier.padding(16.dp)) {
                    Text("${items.size} songs", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { vm.playAll(false) }, enabled = items.isNotEmpty()) {
                            Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Play all")
                        }
                        OutlinedButton(onClick = { vm.playAll(true) }, enabled = items.isNotEmpty()) {
                            Icon(Icons.Default.Shuffle, null); Spacer(Modifier.width(4.dp)); Text("Shuffle")
                        }
                        IconButton(onClick = vm::playNextAll, enabled = items.isNotEmpty()) { Icon(Icons.Default.QueuePlayNext, "Play next") }
                        IconButton(onClick = vm::addAllToQueue, enabled = items.isNotEmpty()) { Icon(Icons.Default.QueueMusic, "Add all to queue") }
                    }
                }
            }
            if (items.isEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("Empty. Add songs from the ⋮ menu of any song, or save your queue here.", textAlign = TextAlign.Center)
                }
            }
            itemsIndexed(items, key = { _, it -> it.id }) { i, t ->
                val playable = remember(t.uri) { t.toPlayable() }
                val ok = remember(t.uri) { playable.exists() }
                val playing = ui.mediaId == t.trackKey
                ListItem(
                    modifier = Modifier.clickable(enabled = ok) { vm.play(t) },
                    leadingContent = { Thumb(t.artworkUrl, 48.dp) },
                    headlineContent = {
                        Text(
                            t.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = when {
                                !ok -> MaterialTheme.colorScheme.outline
                                playing -> MaterialTheme.colorScheme.primary
                                else -> Color.Unspecified
                            }
                        )
                    },
                    supportingContent = {
                        val sub = listOfNotNull(
                            if (!ok) "File missing" else null,
                            t.artist?.takeIf { it.isNotBlank() },
                            if (t.durationMs > 0) fmtDuration(t.durationMs) else null
                        ).joinToString(" · ")
                        if (sub.isNotEmpty()) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    trailingContent = {
                        TrackMenu(
                            item = if (ok) playable else null,
                            extras = listOf(
                                MenuAction("Move up", Icons.Default.ArrowUpward, enabled = i > 0) { vm.move(i, i - 1) },
                                MenuAction("Move down", Icons.Default.ArrowDownward, enabled = i < items.size - 1) { vm.move(i, i + 1) },
                                MenuAction("Remove from playlist", Icons.Default.Close) { vm.remove(t) }
                            )
                        )
                    }
                )
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (rename) NameDialog("Rename playlist", playlist?.name.orEmpty(), "Save", { rename = false }) { vm.rename(it) }
    if (delete) {
        AlertDialog(
            onDismissRequest = { delete = false },
            title = { Text("Delete this playlist?") },
            text = { Text("The songs themselves are not deleted.") },
            confirmButton = { TextButton(onClick = { vm.delete(); delete = false; onBack() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { delete = false }) { Text("Cancel") } }
        )
    }
}
