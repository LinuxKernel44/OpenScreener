package com.linuxkernel44.openscreener.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParsersTest {
    // As printed by a OnePlus 15: two devices are called gpio-keys.
    private val devices = """
        add device 9: /dev/input/event3
          name:     "gpio-keys"
          events:
            KEY (0001): KEY_VOLUMEDOWN
          input props:
            <none>
        add device 12: /dev/input/event0
          name:     "gpio-keys"
          events:
            KEY (0001): BTN_TRIGGER_HAPPY32
          input props:
            <none>
    """.trimIndent()

    @Test
    fun findsTheDeviceThatReportsTheKey() {
        assertEquals("/dev/input/event0", Parsers.snapKeyDevice(devices))
        assertNull(Parsers.snapKeyDevice("add device 1: /dev/input/event1\n KEY (0001): KEY_POWER"))
    }

    @Test
    fun readsKeyEdges() {
        assertEquals(KeyEdge.DOWN, Parsers.keyEdge("0001 02df 00000001"))
        assertEquals(KeyEdge.UP, Parsers.keyEdge("0001 02df 00000000"))
        assertNull(Parsers.keyEdge("0000 0000 00000000"))
        assertNull(Parsers.keyEdge("0001 0072 00000001"))
        assertNull(Parsers.keyEdge("could not open /dev/input/event0"))
    }

    @Test
    fun locatesAUiNode() {
        val dump = """<node text="" content-desc="Screen recording" clickable="false" bounds="[0,0][10,10]" />""" +
            """<node text="" content-desc="Screen recording" clickable="true" bounds="[128,2198][345,2415]" />"""
        assertEquals(236 to 2306, Parsers.nodeCentre(dump, "content-desc" to "Screen recording", "clickable" to "true"))
        assertNull(Parsers.nodeCentre(dump, "content-desc" to "Torch"))
    }

    @Test
    fun quotesForTheShell() {
        assertEquals("'a'\\''b \$c'", Parsers.shellQuote("a'b \$c"))
    }
}
