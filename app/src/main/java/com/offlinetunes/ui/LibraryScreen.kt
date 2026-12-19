@file:OptIn(ExperimentalMaterial3Api::class)

package com.offlinetunes.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinetunes.data.db.PlaylistEntity

@Composable
fun LibraryScreen(onOpen: (String) -> Unit, vm: LibraryViewModel = hiltViewModel()) {
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val adding by vm.adding.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val deletedCount by vm.deletedCount.collectAsStateWithLifecycle()
    var askSync by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var toRemove by remember { mutableStateOf<PlaylistEntity?>(null) }

    Scaffold(
        contentWindowInsets = noInsets,
        topBar = {
            TopAppBar(
                title = { Text("YouTube playlists") },
                actions = { IconButton(onClick = { if (deletedCount > 0) askSync = true else vm.syncNow() }) { Icon(Icons.Default.Sync, "Sync now") } }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) { Icon(Icons.Default.Add, "Add playlist") }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (adding) {
                Text("Reading playlist…", Modifier.padding(16.dp, 8.dp), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            progress?.let {
                Text(
                    "Syncing: ${it.trackTitle} (${it.done + 1}/${it.total})",
                    Modifier.padding(16.dp, 8.dp), style = MaterialTheme.typography.bodySmall
                )
                LinearProgressIndicator(progress = { it.trackPercent / 100f }, modifier = Modifier.fillMaxWidth())
            }
            error?.let {
                Card(Modifier.padding(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        IconButton(onClick = vm::clearError) { Icon(Icons.Default.Close, "Dismiss") }
                    }
                }
            }
            if (playlists.isEmpty() && !adding) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("No playlists yet.\nTap + and paste a public playlist link.", textAlign = TextAlign.Center)
                }
            } else LazyColumn {
                items(playlists, key = { it.id }) { p ->
                    ListItem(
                        modifier = Modifier.clickable { onOpen(p.id) },
                        leadingContent = { Thumb(p.thumbnailUrl, 56.dp) },
                        headlineContent = { Text(p.title, maxLines = 1) },
                        supportingContent = {
                            val synced = p.lastSyncedAt?.let {
                                "synced " + DateUtils.getRelativeTimeSpanString(it)
                            } ?: "not synced yet"
                            Text("${p.trackCount} tracks • $synced")
                        },
                        trailingContent = {
                            var menu by remember { mutableStateOf(false) }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Options") }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text("Play") }, leadingIcon = { Icon(Icons.Default.PlayArrow, null) },
                                        onClick = { menu = false; vm.play(p.id, false) })
                                    DropdownMenuItem(text = { Text("Shuffle") }, leadingIcon = { Icon(Icons.Default.Shuffle, null) },
                                        onClick = { menu = false; vm.play(p.id, true) })
                                    DropdownMenuItem(text = { Text("Play next") }, leadingIcon = { Icon(Icons.Default.QueuePlayNext, null) },
                                        onClick = { menu = false; vm.playNext(p.id) })
                                    DropdownMenuItem(text = { Text("Add to queue") }, leadingIcon = { Icon(Icons.Default.QueueMusic, null) },
                                        onClick = { menu = false; vm.addToQueue(p.id) })
                                    DropdownMenuItem(text = { Text("Remove playlist") }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                                        onClick = { menu = false; toRemove = p })
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    if (askSync) SyncChoiceDialog(deletedCount, { askSync = false }) { vm.syncNow(it) }

    if (showAdd) {
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add playlist") },
            text = {
                OutlinedTextField(
                    url, { url = it }, singleLine = true,
                    label = { Text("Public playlist URL") }, modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = { TextButton(onClick = { vm.add(url); showAdd = false }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }

    toRemove?.let { p ->
        AlertDialog(
            onDismissRequest = { toRemove = null },
            title = { Text("Remove “${p.title}”?") },
            text = { Text("Choose whether to also delete the downloaded songs from your phone.") },
            confirmButton = { TextButton(onClick = { vm.remove(p.id, true); toRemove = null }) { Text("Delete songs too") } },
            dismissButton = { TextButton(onClick = { vm.remove(p.id, false); toRemove = null }) { Text("Keep songs") } }
        )
    }
}
