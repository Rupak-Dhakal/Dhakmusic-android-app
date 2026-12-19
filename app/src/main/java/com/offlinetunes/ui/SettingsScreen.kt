@file:OptIn(ExperimentalMaterial3Api::class)

package com.offlinetunes.ui

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import com.offlinetunes.R
import com.offlinetunes.data.QualityPreset

@Composable
fun SettingsScreen(vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val version by vm.version.collectAsStateWithLifecycle()
    val updating by vm.updating.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val storage by vm.storageBytes.collectAsStateWithLifecycle()
    val cookiesAt by vm.cookiesImportedAt.collectAsStateWithLifecycle()
    val pickCookies = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importCookies(uri)
    }

    Scaffold(contentWindowInsets = noInsets, topBar = { TopAppBar(title = { Text("Settings") }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {

            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painterResource(R.drawable.dhak_logo), "Dhakmusic logo",
                    Modifier.size(64.dp).clip(CircleShape)
                )
                Column(Modifier.padding(start = 16.dp)) {
                    Text("Dhakmusic", style = MaterialTheme.typography.titleLarge)
                    Text("Your music, offline. Version 2.3", style = MaterialTheme.typography.bodySmall)
                }
            }

            Section("Automatic sync")
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("Sync every", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    listOf(3, 6, 12, 24).forEach { h ->
                        FilterChip(
                            selected = s.syncIntervalHours == h,
                            onClick = { vm.update { it.copy(syncIntervalHours = h) } },
                            label = { Text("${h}h") }
                        )
                    }
                }
            }
            SwitchRow("Wi-Fi only", "Skip background sync on mobile data", s.wifiOnly) { v -> vm.update { it.copy(wifiOnly = v) } }
            SwitchRow("Only while charging", "Background sync waits for the charger", s.chargingOnly) { v -> vm.update { it.copy(chargingOnly = v) } }

            Section("Audio quality")
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                QualityPreset.values().forEach { q ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = s.quality == q, onClick = { vm.update { it.copy(quality = q) } })
                        Text(q.label)
                    }
                }
                Text("Applies to new downloads only.", style = MaterialTheme.typography.bodySmall)
            }

            Section("yt-dlp")
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("Version: $version", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Button(onClick = vm::updateYtDlp, enabled = !updating) {
                    Icon(Icons.Default.SystemUpdate, null); Spacer(Modifier.width(8.dp))
                    Text(if (updating) "Updating…" else "Update yt-dlp")
                }
                Text("If downloads suddenly start failing, update first.", style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp))
            }

            Section("YouTube sign-in (cookies)")
            Column(Modifier.padding(horizontal = 16.dp)) {
                val at = cookiesAt
                if (at == null) {
                    Text("Not set. Only needed for songs that fail with \"sign in\" or \"age\" errors.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text("Imported " + DateUtils.getRelativeTimeSpanString(at), style = MaterialTheme.typography.bodyMedium)
                    if (System.currentTimeMillis() - at > 30L * 24 * 3600_000)
                        Text("Over a month old: it may have expired. If sign-in errors come back, import a fresh file.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { pickCookies.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Default.Key, null); Spacer(Modifier.width(8.dp))
                        Text(if (at == null) "Import cookies.txt" else "Replace cookies")
                    }
                    if (at != null) OutlinedButton(onClick = vm::removeCookies) { Text("Remove") }
                }
                Text(
                    "How: on a computer, open a private/incognito window, sign in to YouTube, open youtube.com/robots.txt, " +
                        "export with a \"cookies.txt\" extension (e.g. Get cookies.txt LOCALLY), then close the window. " +
                        "Send the file to this phone and pick it here. It stays on this phone, but it gives access to your " +
                        "Google account, so never share it.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)
                )
            }

            Section("Storage")
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("Music on this phone: %.1f MB".format(storage / 1_048_576.0), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = vm::cleanUp) {
                    Icon(Icons.Default.CleaningServices, null); Spacer(Modifier.width(8.dp))
                    Text("Clean up leftover files")
                }
            }

            message?.let {
                Text(it, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, Modifier.padding(16.dp, 20.dp, 16.dp, 8.dp), style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) }
    )
}
