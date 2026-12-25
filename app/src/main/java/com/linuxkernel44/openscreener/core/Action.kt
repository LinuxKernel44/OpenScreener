package com.linuxkernel44.openscreener.core

/** What a gesture does. [argument] is the app component or the shell command. */
data class Action(val type: Type, val argument: String = "") {
    enum class Type { NONE, SCREENSHOT, RECORD_PANEL, RECORD_NOW, TORCH, OPEN_APP, SHELL }

    fun encode(): String = if (argument.isEmpty()) type.name else "${type.name}\n$argument"

    companion object {
        val NONE = Action(Type.NONE)

        fun decode(value: String?): Action? {
            if (value == null) return null
            val type = Type.entries.firstOrNull { it.name == value.substringBefore('\n') } ?: return null
            return Action(type, value.substringAfter('\n', ""))
        }

        fun default(gesture: Gesture): Action = when (gesture) {
            Gesture.SINGLE -> Action(Type.SCREENSHOT)
            Gesture.DOUBLE -> Action(Type.RECORD_PANEL)
            Gesture.TRIPLE -> Action(Type.RECORD_NOW)
            Gesture.LONG -> NONE
        }
    }
}
