package com.linuxkernel44.openscreener.core

/** Linux key code of the OnePlus Plus Key / Oppo Snap Key (BTN_TRIGGER_HAPPY32). */
const val SNAP_KEY_CODE = 0x2df

enum class KeyEdge { DOWN, UP }

object Parsers {
    private val devicePath = Regex("""add device \d+: (/dev/input/event\d+)""")

    /** Finds, in `getevent -pl` output, the input device that reports the Snap Key. */
    fun snapKeyDevice(geteventList: String): String? {
        var path: String? = null
        for (line in geteventList.lineSequence()) {
            devicePath.find(line)?.let { path = it.groupValues[1] }
            if ("BTN_TRIGGER_HAPPY32" in line) return path
        }
        return null
    }

    /** Parses one line of `getevent <device>` (type, code and value in hex). */
    fun keyEdge(line: String): KeyEdge? {
        val parts = line.trim().split(Regex("\\s+"))
        if (parts.size < 3) return null
        val (type, code, value) = parts.takeLast(3)
        if (type.toIntOrNull(16) != 1 || code.toIntOrNull(16) != SNAP_KEY_CODE) return null
        return when (value.toLongOrNull(16)) {
            1L -> KeyEdge.DOWN
            0L -> KeyEdge.UP
            else -> null
        }
    }

    private val node = Regex("<node [^>]*>")
    private val bounds = Regex("""bounds="\[(\d+),(\d+)]\[(\d+),(\d+)]"""")

    /** Centre of the first `uiautomator dump` node carrying every one of the [attributes]. */
    fun nodeCentre(dump: String, vararg attributes: Pair<String, String>): Pair<Int, Int>? {
        val wanted = attributes.map { (name, value) -> " $name=\"${escapeXml(value)}\"" }
        val match = node.findAll(dump).map { it.value }.firstOrNull { tag -> wanted.all { it in tag } }
            ?: return null
        val (left, top, right, bottom) = bounds.find(match)?.destructured ?: return null
        return (left.toInt() + right.toInt()) / 2 to (top.toInt() + bottom.toInt()) / 2
    }

    private fun escapeXml(value: String) = value
        .replace("&", "&amp;").replace("\"", "&quot;")
        .replace("<", "&lt;").replace(">", "&gt;")

    /** Single-quotes a value for `sh`. */
    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
