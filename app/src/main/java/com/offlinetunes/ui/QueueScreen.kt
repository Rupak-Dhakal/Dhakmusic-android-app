@file:OptIn(ExperimentalMaterial3Api::class)

package com.offlinetunes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import java.text.DateFormat
import java.util.Date

@Composable
fun QueueScreen(onBack: () -> Unit, vm: PlayerViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var saveDialog by remember { mutableStateOf(false) }
    var clearDialog by remember { mutableStateOf(false) }
    var jumped by remember { mutableStateOf(false) }

    // Open the queue scrolled to the song that is playing.
    LaunchedEffect(queue.size) {
        if (!jumped && queue.isNotEmpty() && ui.currentIndex > 0) {
            listState.scrollToItem(ui.currentIndex.coerceAtMost(queue.size - 1))
            jumped = true
        }
    }

    Scaffold(
        contentWindowInsets = noInsets,
        topBar = {
            TopAppBar(
                title = { Text(if (queue.isEmpty()) "Queue" else "Queue · ${queue.size}") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = vm::shuffleQueue, enabled = queue.size > 2) { Icon(Icons.Default.Shuffle, "Shuffle up next") }
                    IconButton(onClick = { saveDialog = true }, enabled = queue.isNotEmpty()) { Icon(Icons.Default.PlaylistAdd, "Save queue as playlist") }
                    IconButton(onClick = { clearDialog = true }, enabled = queue.size > 1) { Icon(Icons.Default.DeleteSweep, "Clear queue") }
                }
            )
        }
    ) { pad ->
        if (queue.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "The queue is empty.\nUse “Play next” or “Add to queue” in the ⋮ menu of any song.",
                    textAlign = TextAlign.Center
                )
            }
        } else LazyColumn(
            state = listState,
            modifier = Modifier.padding(pad).fillMaxSize(),
            contentPadding = WindowInsets.navigationBars.asPaddingValues()
        ) {
            itemsIndexed(queue) { i, t ->
                val current = i == ui.currentIndex
                ListItem(
                    modifier = Modifier.clickable { vm.jumpTo(i) },
                    colors = ListItemDefaults.colors(
                        containerColor = if (current) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent
                    ),
                    leadingContent = { Thumb(t.artworkUrl, 48.dp) },
                    headlineContent = {
                        Text(
                            t.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (current) MaterialTheme.colorScheme.primary else Color.Unspecified
                        )
                    },
                    supportingContent = {
                        val sub = listOfNotNull(
                            if (current) "Playing now" else if (i == ui.currentIndex + 1) "Next" else null,
                            t.artist?.takeIf { it.isNotBlank() },
                            if (t.durationMs > 0) fmtDuration(t.durationMs) else null
                        ).joinToString(" · ")
                        Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    trailingContent = {
                        TrackMenu(
                            item = t, queueActions = false,
                            extras = listOf(
                                MenuAction("Play next", Icons.Default.QueuePlayNext, enabled = !current && i != ui.currentIndex + 1) { vm.moveToPlayNext(i) },
                                MenuAction("Move up", Icons.Default.ArrowUpward, enabled = i > 0) { vm.move(i, i - 1) },
                                MenuAction("Move down", Icons.Default.ArrowDownward, enabled = i < queue.size - 1) { vm.move(i, i + 1) },
                                MenuAction("Remove from queue", Icons.Default.Close) { vm.removeAt(i) }
                            )
                        )
                    }
                )
            }
        }
    }

    if (saveDialog) {
        val name = "Queue " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date())
        AddToPlaylistDialog(items = vm.snapshotQueue(), defaultName = name) { saveDialog = false }
    }
    if (clearDialog) {
        AlertDialog(
            onDismissRequest = { clearDialog = false },
            title = { Text("Clear queue?") },
            text = { Text("Everything except the song that's playing will be removed.") },
            confirmButton = { TextButton(onClick = { vm.clearQueue(); clearDialog = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { clearDialog = false }) { Text("Cancel") } }
        )
    }
}
