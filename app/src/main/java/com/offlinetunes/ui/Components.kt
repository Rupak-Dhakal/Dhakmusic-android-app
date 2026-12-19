@file:OptIn(ExperimentalMaterial3Api::class)

package com.offlinetunes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinetunes.playback.PlayableItem

/** One extra entry in a ⋮ menu. */
data class MenuAction(
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

/**
 * The ⋮ button used on every song row.
 * [item] = the song (null disables the standard entries). [queueActions] = Play next / Add to queue.
 */
@Composable
fun TrackMenu(
    item: PlayableItem?,
    extras: List<MenuAction> = emptyList(),
    queueActions: Boolean = true
) {
    val actions: ActionsViewModel = hiltViewModel()
    var expanded by remember { mutableStateOf(false) }
    var addDialog by remember { mutableStateOf(false) }

    Box {
        IconButton(onClick = { expanded = true }) { Icon(Icons.Default.MoreVert, "More options") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (item != null && queueActions) {
                DropdownMenuItem(
                    text = { Text("Play next") },
                    leadingIcon = { Icon(Icons.Default.QueuePlayNext, null) },
                    onClick = { actions.playNext(listOf(item)); expanded = false }
                )
                DropdownMenuItem(
                    text = { Text("Add to queue") },
                    leadingIcon = { Icon(Icons.Default.QueueMusic, null) },
                    onClick = { actions.addToQueue(listOf(item)); expanded = false }
                )
            }
            if (item != null) {
                DropdownMenuItem(
                    text = { Text("Add to playlist") },
                    leadingIcon = { Icon(Icons.Default.PlaylistAdd, null) },
                    onClick = { addDialog = true; expanded = false }
                )
            }
            extras.forEach { a ->
                DropdownMenuItem(
                    text = { Text(a.label) },
                    leadingIcon = { Icon(a.icon, null) },
                    enabled = a.enabled,
                    onClick = { expanded = false; a.onClick() }
                )
            }
        }
    }
    if (addDialog && item != null) AddToPlaylistDialog(listOf(item)) { addDialog = false }
}

/** Pick an existing playlist or create a new one. Also used to "Save queue as playlist". */
@Composable
fun AddToPlaylistDialog(items: List<PlayableItem>, defaultName: String = "", onDismiss: () -> Unit) {
    val actions: ActionsViewModel = hiltViewModel()
    val playlists by actions.playlists.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf(defaultName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (items.size == 1) "Add to playlist" else "Save ${items.size} songs to playlist") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    name, { name = it }, singleLine = true,
                    label = { Text("New playlist name") }, modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = { actions.createAndAdd(name, items); onDismiss() },
                    enabled = name.isNotBlank()
                ) {
                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Create and add")
                }
                if (playlists.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("Or add to an existing playlist", style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(vertical = 8.dp))
                    playlists.forEach { p ->
                        ListItem(
                            modifier = Modifier.clickable {
                                actions.addTo(p.playlist.id, p.playlist.name, items); onDismiss()
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = { Icon(Icons.Default.QueueMusic, null) },
                            headlineContent = { Text(p.playlist.name, maxLines = 1) },
                            supportingContent = { Text("${p.itemCount} songs") }
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Small text-input dialog (new playlist, rename). */
@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Name") },
                modifier = Modifier.fillMaxWidth())
        },
        confirmButton = {
            TextButton(onClick = { onOk(text.trim()); onDismiss() }, enabled = text.isNotBlank()) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Shown on a MANUAL sync when you have deleted songs: bring them back, or keep them deleted.
 * (Automatic background syncs never bring deleted songs back.)
 */
@Composable
fun SyncChoiceDialog(deletedCount: Int, onDismiss: () -> Unit, onSync: (restoreDeleted: Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sync now") },
        text = {
            Text("You deleted $deletedCount song${if (deletedCount == 1) "" else "s"}. Bring ${if (deletedCount == 1) "it" else "them"} back if still in the YouTube playlist?")
        },
        confirmButton = { TextButton(onClick = { onSync(true); onDismiss() }) { Text("Bring them back") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(onClick = { onSync(false); onDismiss() }) { Text("Keep deleted") }
            }
        }
    )
}
