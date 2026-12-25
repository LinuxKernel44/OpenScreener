package com.linuxkernel44.openscreener.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActionTest {
    @Test
    fun survivesBeingStored() {
        listOf(
            Action.NONE,
            Action(Action.Type.TORCH),
            Action(Action.Type.OPEN_APP, "a.b/a.b.Main"),
            Action(Action.Type.SHELL, "echo one\necho two"),
        ).forEach { assertEquals(it, Action.decode(it.encode())) }
    }

    @Test
    fun ignoresWhatItDoesNotKnow() {
        assertNull(Action.decode(null))
        assertNull(Action.decode("LAUNCH_ROCKET\nnow"))
    }
}
