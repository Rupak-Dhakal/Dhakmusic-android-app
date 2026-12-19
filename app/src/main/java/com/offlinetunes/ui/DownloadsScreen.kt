@file:OptIn(ExperimentalMaterial3Api::class)

package com.offlinetunes.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinetunes.data.db.DownloadStatus

@Composable
fun DownloadsScreen(vm: DownloadsViewModel = hiltViewModel()) {
    val queue by vm.queue.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val failed = queue.count { it.status == DownloadStatus.FAILED }
    val errors by vm.errors.collectAsStateWithLifecycle()
    val deletedCount by vm.deletedCount.collectAsStateWithLifecycle()
    var askSync by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = noInsets,
        topBar = {
            TopAppBar(
                title = { Text("Downloads") },
                actions = {
                    IconButton(onClick = { if (deletedCount > 0) askSync = true else vm.syncNow() }) { Icon(Icons.Default.Sync, "Start sync") }
                    IconButton(onClick = vm::cancel) { Icon(Icons.Default.Cancel, "Cancel sync") }
                }
            )
        }
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            progress?.let { p ->
                item {
                    Column(Modifier.padding(16.dp)) {
                        Text("Syncing ${p.playlist}", style = MaterialTheme.typography.labelLarge)
                        Text("${p.done + 1} of ${p.total}: ${p.trackTitle}", maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(progress = { p.trackPercent / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            if (failed > 0) item {
                TextButton(onClick = vm::retryFailed, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(6.dp)); Text("Retry $failed failed")
                }
            }
            if (queue.isEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("Nothing in the queue.")
                }
            }
            items(queue, key = { it.id + it.playlistId }) { t ->
                ListItem(
                    leadingContent = { Thumb(t.thumbnailUrl, 44.dp) },
                    headlineContent = { Text(t.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatusBadge(t.status)
                                val p = progress
                                if (t.status == DownloadStatus.DOWNLOADING && p != null && p.trackTitle == t.title)
                                    Text("${p.trackPercent}%", style = MaterialTheme.typography.bodySmall)
                            }
                            errors[t.id]?.let {
                                if (t.status != DownloadStatus.DOWNLOADING)
                                    Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                )
            }
        }
    }
    if (askSync) SyncChoiceDialog(deletedCount, { askSync = false }) { vm.syncNow(it) }
}
