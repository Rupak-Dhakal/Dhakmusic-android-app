package com.offlinetunes.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Tiny app-wide channel for short messages ("Will play next"). AppRoot shows them as toasts. */
@Singleton
class Messenger @Inject constructor() {
    private val _flow = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val flow: SharedFlow<String> = _flow.asSharedFlow()
    fun show(text: String) { _flow.tryEmit(text) }
}
