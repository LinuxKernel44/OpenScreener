package com.linuxkernel44.openscreener.core

import android.content.Context
import android.content.SharedPreferences

enum class Backend { ROOT, SHIZUKU }

class Prefs(context: Context) {
    val store: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = store.getBoolean("enabled", false)
        set(value) = put { putBoolean("enabled", value) }

    var backend: Backend
        get() = Backend.entries.firstOrNull { it.name == store.getString("backend", null) } ?: Backend.ROOT
        set(value) = put { putString("backend", value.name) }

    var silentScreenshot: Boolean
        get() = store.getBoolean("silentScreenshot", false)
        set(value) = put { putBoolean("silentScreenshot", value) }

    var windowMs: Int
        get() = store.getInt("windowMs", 300).coerceIn(MIN_WINDOW_MS, MAX_WINDOW_MS)
        set(value) = put { putInt("windowMs", value) }

    var haptic: Boolean
        get() = store.getBoolean("haptic", true)
        set(value) = put { putBoolean("haptic", value) }

    fun action(gesture: Gesture): Action =
        Action.decode(store.getString("action.${gesture.name}", null)) ?: Action.default(gesture)

    fun setAction(gesture: Gesture, action: Action) =
        put { putString("action.${gesture.name}", action.encode()) }

    fun gestureConfig(): GestureConfig = GestureConfig(
        windowMs = windowMs.toLong(),
        maxTaps = when {
            action(Gesture.TRIPLE).type != Action.Type.NONE -> 3
            action(Gesture.DOUBLE).type != Action.Type.NONE -> 2
            else -> 1
        },
        longPress = action(Gesture.LONG).type != Action.Type.NONE,
    )

    private fun put(block: SharedPreferences.Editor.() -> Unit) = store.edit().apply(block).apply()

    companion object {
        const val MIN_WINDOW_MS = 150
        const val MAX_WINDOW_MS = 600
    }
}
