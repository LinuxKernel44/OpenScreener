package com.linuxkernel44.openscreener.engine

import com.linuxkernel44.openscreener.core.Backend
import com.linuxkernel44.openscreener.core.Gesture
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface Status {
    data object Off : Status
    data object Connecting : Status
    data class Listening(val backend: Backend, val root: Boolean, val fallback: Boolean) : Status
    /** Neither root nor Shizuku answered. */
    data object NoBackend : Status
    /** A privileged shell, but no input device reports the Snap Key. */
    data object NoKey : Status
}

data class LastPress(val gesture: Gesture, val time: Long, val failed: Boolean)

/** What the service is doing, for the UI. */
object EngineState {
    val status = MutableStateFlow<Status>(Status.Off)
    val lastPress = MutableStateFlow<LastPress?>(null)
}
