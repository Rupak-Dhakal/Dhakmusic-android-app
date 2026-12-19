@file:OptIn(ExperimentalMaterial3Api::class)

package com.offlinetunes.ui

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
import com.offlinetunes.data.db.UserPlaylistEntity

@Composable
fun MyPlaylistsScreen(onOpen: (Long) -> Unit, vm: MyPlaylistsViewModel = hiltViewModel()) {
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    var showNew by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<UserPlaylistEntity?>(null) }
    var delete by remember { mutableStateOf<UserPlaylistEntity?>(null) }

    Scaffold(
        contentWindowInsets = noInsets,
        topBar = { TopAppBar(title = { Text("My playlists") }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showNew = true }) { Icon(Icons.Default.Add, "New playlist") }
        }
    ) { pad ->
        if (playlists.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "No playlists yet.\nTap + to create one, then add songs from any ⋮ menu — YouTube downloads and local files can be mixed. " +
                        "You can also save the current queue as a playlist from the Queue screen.",
                    textAlign = TextAlign.Center
                )
            }
        } else LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            items(playlists, key = { it.playlist.id }) { row ->
                val p = row.playlist
                ListItem(
                    modifier = Modifier.clickable { onOpen(p.id) },
                    leadingContent = { Thumb(row.cover, 56.dp) },
                    headlineContent = { Text(p.name, maxLines = 1) },
                    supportingContent = { Text("${row.itemCount} songs") },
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
                                DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                                    onClick = { menu = false; rename = p })
                                DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                                    onClick = { menu = false; delete = p })
                            }
                        }
                    }
                )
            }
        }
    }

    if (showNew) NameDialog("New playlist", "", "Create", { showNew = false }) { vm.create(it) }
    rename?.let { p -> NameDialog("Rename playlist", p.name, "Save", { rename = null }) { vm.rename(p.id, it) } }
    delete?.let { p ->
        AlertDialog(
            onDismissRequest = { delete = null },
            title = { Text("Delete “${p.name}”?") },
            text = { Text("The songs themselves are not deleted.") },
            confirmButton = { TextButton(onClick = { vm.delete(p.id); delete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { delete = null }) { Text("Cancel") } }
        )
    }
}
