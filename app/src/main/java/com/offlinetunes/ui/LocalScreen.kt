@file:OptIn(ExperimentalMaterial3Api::class)

package com.offlinetunes.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinetunes.data.db.LocalSourceEntity
import com.offlinetunes.playback.PlayerUi
import com.offlinetunes.playback.toPlayable

@Composable
fun LocalScreen(vm: LocalViewModel = hiltViewModel(), player: PlayerViewModel = hiltViewModel()) {
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val sources by vm.sources.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val ui: PlayerUi by player.ui.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var toRemove by remember { mutableStateOf<LocalSourceEntity?>(null) }

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.addFiles(uris)
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.addFolder(uri)
    }

    val shown = remember(tracks, query) {
        if (query.isBlank()) tracks
        else tracks.filter { it.title.contains(query, true) || (it.artist?.contains(query, true) == true) }
    }

    Scaffold(
        contentWindowInsets = noInsets,
        topBar = {
            TopAppBar(
                title = { Text("Local files") },
                actions = {
                    IconButton(onClick = vm::rescanAll, enabled = sources.isNotEmpty() && busy == null) {
                        Icon(Icons.Default.Refresh, "Rescan folders")
                    }
                }
            )
        }
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { pickFolder.launch(null) }) {
                        Icon(Icons.Default.CreateNewFolder, null); Spacer(Modifier.width(6.dp)); Text("Add folder")
                    }
                    OutlinedButton(onClick = { pickFiles.launch(arrayOf("audio/*", "application/ogg")) }) {
                        Icon(Icons.Default.MusicNote, null); Spacer(Modifier.width(6.dp)); Text("Add files")
                    }
                }
            }
            busy?.let { msg ->
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text(msg, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }

            if (sources.isNotEmpty()) {
                item { SectionTitle("Folders") }
                items(sources, key = { it.treeUri }) { s ->
                    val count = tracks.count { it.sourceUri == s.treeUri }
                    ListItem(
                        leadingContent = { Icon(Icons.Default.Folder, null) },
                        headlineContent = { Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text("$count songs") },
                        trailingContent = {
                            Row {
                                IconButton(onClick = { vm.rescan(s.treeUri) }, enabled = busy == null) {
                                    Icon(Icons.Default.Refresh, "Rescan")
                                }
                                IconButton(onClick = { toRemove = s }) { Icon(Icons.Default.Delete, "Remove folder") }
                            }
                        }
                    )
                }
            }

            if (tracks.isEmpty() && busy == null) {
                item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "No local songs yet.\nAdd a folder to import everything in it (new songs are picked up when you rescan), or pick individual files.",
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else if (tracks.isNotEmpty()) {
                item { SectionTitle("Songs · ${tracks.size}") }
                item {
                    OutlinedTextField(
                        query, { query = it }, singleLine = true,
                        placeholder = { Text("Search songs") },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Clear") } },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    )
                }
                item {
                    Row(Modifier.padding(16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { vm.play(shown, null, false) }, enabled = shown.isNotEmpty()) {
                            Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Play all")
                        }
                        OutlinedButton(onClick = { vm.play(shown, null, true) }, enabled = shown.isNotEmpty()) {
                            Icon(Icons.Default.Shuffle, null); Spacer(Modifier.width(4.dp)); Text("Shuffle")
                        }
                        IconButton(onClick = { vm.playNext(shown) }, enabled = shown.isNotEmpty()) { Icon(Icons.Default.QueuePlayNext, "Play next") }
                        IconButton(onClick = { vm.addToQueue(shown) }, enabled = shown.isNotEmpty()) { Icon(Icons.Default.QueueMusic, "Add all to queue") }
                    }
                }
                items(shown, key = { it.uri }) { t ->
                    val playing = ui.mediaId == "local:${t.uri}"
                    ListItem(
                        modifier = Modifier.clickable { vm.play(shown, t, false) },
                        leadingContent = { Thumb(t.artUri, 48.dp) },
                        headlineContent = {
                            Text(
                                t.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (playing) MaterialTheme.colorScheme.primary else Color.Unspecified
                            )
                        },
                        supportingContent = {
                            val sub = listOfNotNull(
                                t.artist,
                                if (t.durationMs > 0) fmtDuration(t.durationMs) else null
                            ).joinToString(" · ")
                            if (sub.isNotEmpty()) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        trailingContent = {
                            TrackMenu(
                                item = t.toPlayable(),
                                extras = listOf(MenuAction("Remove from library", Icons.Default.Delete) { vm.removeTrack(t.uri) })
                            )
                        }
                    )
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    toRemove?.let { s ->
        AlertDialog(
            onDismissRequest = { toRemove = null },
            title = { Text("Remove “${s.name}”?") },
            text = { Text("Its songs leave Dhakmusic. Your files stay untouched on the phone.") },
            confirmButton = { TextButton(onClick = { vm.removeFolder(s.treeUri); toRemove = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { toRemove = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp), style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary)
}
