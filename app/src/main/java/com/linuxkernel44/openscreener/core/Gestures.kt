package com.linuxkernel44.openscreener.core

enum class Gesture { SINGLE, DOUBLE, TRIPLE, LONG }

/** Runs a task later; the returned function cancels it. */
fun interface Scheduler {
    fun schedule(delayMs: Long, task: () -> Unit): () -> Unit
}

data class GestureConfig(
    /** Longest pause between a release and the next press of the same gesture. */
    val windowMs: Long,
    /** Highest press count that has an action: no need to wait for more. */
    val maxTaps: Int,
    val longPress: Boolean,
    val longPressMs: Long = 500,
)

/**
 * Turns raw key down/up events into gestures. Not thread safe: feed it, and run the
 * scheduled tasks, from a single thread.
 */
class GestureDetector(
    private val scheduler: Scheduler,
    private val config: () -> GestureConfig,
    private val emit: (Gesture) -> Unit,
) {
    private var taps = 0
    private var down = false
    private var longFired = false
    private var cancelWindow: (() -> Unit)? = null
    private var cancelLong: (() -> Unit)? = null

    /** True between the first press of a gesture and the moment it is emitted. */
    val busy: Boolean get() = down || taps > 0

    fun onDown() {
        if (down) return
        down = true
        longFired = false
        cancelWindow?.invoke()
        cancelWindow = null
        val current = config()
        // A long press only counts as the first press: "tap then hold" stays a tap sequence.
        if (current.longPress && taps == 0) {
            cancelLong = scheduler.schedule(current.longPressMs) {
                cancelLong = null
                longFired = true
                emit(Gesture.LONG)
            }
        }
    }

    fun onUp() {
        if (!down) return
        down = false
        cancelLong?.invoke()
        cancelLong = null
        if (longFired) {
            longFired = false
            return
        }
        taps++
        val current = config()
        if (taps >= current.maxTaps.coerceIn(1, 3)) {
            flush()
        } else {
            cancelWindow = scheduler.schedule(current.windowMs) {
                cancelWindow = null
                flush()
            }
        }
    }

    fun reset() {
        cancelWindow?.invoke()
        cancelLong?.invoke()
        cancelWindow = null
        cancelLong = null
        taps = 0
        down = false
        longFired = false
    }

    private fun flush() {
        val gesture = when (taps) {
            1 -> Gesture.SINGLE
            2 -> Gesture.DOUBLE
            else -> Gesture.TRIPLE
        }
        taps = 0
        emit(gesture)
    }
}
