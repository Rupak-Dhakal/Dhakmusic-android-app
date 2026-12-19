package com.offlinetunes.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class QualityPreset(val isVideo: Boolean, val format: String, val label: String) {
    AUDIO_M4A(false, "bestaudio[ext=m4a]/bestaudio", "Audio - m4a (most compatible)"),
    AUDIO_BEST(false, "bestaudio/best", "Audio - best quality (opus)")
}

data class AppSettings(
    val syncIntervalHours: Int = 12,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val quality: QualityPreset = QualityPreset.AUDIO_M4A
)

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext ctx: Context) {
    private val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _flow = MutableStateFlow(load())
    val flow: StateFlow<AppSettings> = _flow.asStateFlow()

    private fun load() = AppSettings(
        syncIntervalHours = prefs.getInt("interval", 12),
        wifiOnly = prefs.getBoolean("wifi", true),
        chargingOnly = prefs.getBoolean("charging", false),
        quality = runCatching { QualityPreset.valueOf(prefs.getString("quality", null)!!) }
            .getOrDefault(QualityPreset.AUDIO_M4A)
    )

    fun update(block: (AppSettings) -> AppSettings) {
        val n = block(_flow.value)
        prefs.edit()
            .putInt("interval", n.syncIntervalHours.coerceAtLeast(1))
            .putBoolean("wifi", n.wifiOnly)
            .putBoolean("charging", n.chargingOnly)
            .putString("quality", n.quality.name)
            .apply()
        _flow.value = n
    }
}
