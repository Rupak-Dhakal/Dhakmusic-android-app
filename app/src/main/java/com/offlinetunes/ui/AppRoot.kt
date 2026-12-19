@file:OptIn(ExperimentalMaterial3Api::class)

package com.offlinetunes.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.offlinetunes.playback.PlayerUi

private data class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@Composable
fun AppRoot(vm: PlayerViewModel = hiltViewModel()) {
    val nav = rememberNavController()
    val ctx = LocalContext.current
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    val ui by vm.ui.collectAsStateWithLifecycle()
    val tabs = listOf(
        Tab("library", "YouTube", Icons.Default.LibraryMusic),
        Tab("mine", "Playlists", Icons.Default.QueueMusic),
        Tab("local", "Local", Icons.Default.PhoneAndroid),
        Tab("downloads", "Downloads", Icons.Default.Download),
        Tab("settings", "Settings", Icons.Default.Settings)
    )
    val topLevel = tabs.any { it.route == route }
    val fullScreen = route == "now" || route == "queue"

    // Short messages from anywhere in the app ("Will play next", "Added to queue"...)
    LaunchedEffect(Unit) {
        vm.messages.collect { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show() }
    }

    Scaffold(
        contentWindowInsets = noInsets,
        bottomBar = {
            if (!fullScreen) Column {
                if (ui.hasMedia) MiniPlayer(ui, vm, !topLevel) { nav.navigate("now") }
                if (topLevel) NavigationBar {
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = route == t.route,
                            onClick = {
                                nav.navigate(t.route) {
                                    popUpTo("library") { saveState = true }
                                    launchSingleTop = true; restoreState = true
                                }
                            },
                            icon = { Icon(t.icon, t.label) },
                            label = { Text(t.label, maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        }
    ) { pad ->
        NavHost(nav, startDestination = "library", modifier = Modifier.padding(pad)) {
            composable("library") { LibraryScreen(onOpen = { nav.navigate("playlist/$it") }) }
            composable("playlist/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                PlaylistScreen(onBack = { nav.popBackStack() })
            }
            composable("mine") { MyPlaylistsScreen(onOpen = { nav.navigate("mine/$it") }) }
            composable("mine/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) {
                MyPlaylistScreen(onBack = { nav.popBackStack() })
            }
            composable("local") { LocalScreen() }
            composable("downloads") { DownloadsScreen() }
            composable("settings") { SettingsScreen() }
            composable("now") {
                NowPlayingScreen(onBack = { nav.popBackStack() }, onQueue = { nav.navigate("queue") })
            }
            composable("queue") { QueueScreen(onBack = { nav.popBackStack() }) }
        }
    }
}

@Composable
private fun MiniPlayer(ui: PlayerUi, vm: PlayerViewModel, padNavBar: Boolean, onOpen: () -> Unit) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(if (padNavBar) Modifier.navigationBarsPadding() else Modifier) {
            val frac = if (ui.durationMs > 0) (ui.positionMs.toFloat() / ui.durationMs).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
            Row(
                Modifier.clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Thumb(ui.artworkUrl, 44.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(ui.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(ui.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = vm::toggle) {
                    Icon(if (ui.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play/Pause")
                }
                IconButton(onClick = vm::next) { Icon(Icons.Default.SkipNext, "Next") }
            }
        }
    }
}
