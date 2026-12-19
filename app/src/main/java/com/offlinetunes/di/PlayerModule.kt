package com.offlinetunes.di

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ServiceComponent
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.scopes.ServiceScoped

@Module
@InstallIn(ServiceComponent::class)
object PlayerModule {
    @Provides @ServiceScoped
    fun exoPlayer(@ApplicationContext ctx: Context): ExoPlayer =
        ExoPlayer.Builder(ctx)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true          // pauses for calls / other apps
            )
            .setHandleAudioBecomingNoisy(true)          // pauses when headphones unplug (ACTION_AUDIO_BECOMING_NOISY)
            .setWakeMode(C.WAKE_MODE_LOCAL)             // keeps CPU awake for local files
            .build()
}
