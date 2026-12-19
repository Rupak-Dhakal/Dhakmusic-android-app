package com.offlinetunes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.offlinetunes.data.db.DownloadStatus

val noInsets = WindowInsets(0, 0, 0, 0)

private val DhakDark = darkColorScheme(
    primary = Color(0xFFFF8A4C), onPrimary = Color(0xFF3B1300),
    primaryContainer = Color(0xFF7A2E0A), onPrimaryContainer = Color(0xFFFFDBC8),
    secondary = Color(0xFFE6BEA9), onSecondary = Color(0xFF442A1C),
    secondaryContainer = Color(0xFF5D4031), onSecondaryContainer = Color(0xFFFFDBC8),
    tertiary = Color(0xFFD9C58B), onTertiary = Color(0xFF3A2F04),
    tertiaryContainer = Color(0xFF53461A), onTertiaryContainer = Color(0xFFF6E1A4),
    background = Color(0xFF14100E), onBackground = Color(0xFFEDE0DA),
    surface = Color(0xFF14100E), onSurface = Color(0xFFEDE0DA),
    surfaceVariant = Color(0xFF52443C), onSurfaceVariant = Color(0xFFD7C2B8)
)

private val DhakLight = lightColorScheme(
    primary = Color(0xFFB4440F), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBC8), onPrimaryContainer = Color(0xFF380D00),
    secondary = Color(0xFF765848), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDBC8), onSecondaryContainer = Color(0xFF2B160A),
    tertiary = Color(0xFF6C5D2F), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF6E1A4), onTertiaryContainer = Color(0xFF231B00),
    background = Color(0xFFFFFBFF), onBackground = Color(0xFF201A17),
    surface = Color(0xFFFFFBFF), onSurface = Color(0xFF201A17),
    surfaceVariant = Color(0xFFF4DED4), onSurfaceVariant = Color(0xFF52443C)
)

@Composable
fun DhakmusicTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DhakDark else DhakLight, content = content)
}

fun fmtDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

@Composable
fun Thumb(url: String?, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Default.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (url != null) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
fun StatusBadge(status: DownloadStatus) {
    val (label, color) = when (status) {
        DownloadStatus.DOWNLOADED -> "Downloaded" to MaterialTheme.colorScheme.primaryContainer
        DownloadStatus.DOWNLOADING -> "Downloading" to MaterialTheme.colorScheme.tertiaryContainer
        DownloadStatus.PENDING -> "Queued" to MaterialTheme.colorScheme.surfaceVariant
        DownloadStatus.FAILED -> "Failed" to MaterialTheme.colorScheme.errorContainer
        DownloadStatus.UNAVAILABLE -> "Unavailable" to MaterialTheme.colorScheme.secondaryContainer
    }
    Surface(color = color, shape = RoundedCornerShape(8.dp)) {
        Text(label, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall,
            color = contentColorFor(color))
    }
}
