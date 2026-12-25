package com.linuxkernel44.openscreener.core

import org.junit.Assert.assertEquals
import org.junit.Test

class GestureDetectorTest {
    private var now = 0L
    private val tasks = mutableListOf<Pair<Long, () -> Unit>>()
    private val gestures = mutableListOf<Gesture>()
    private var config = GestureConfig(windowMs = 300, maxTaps = 3, longPress = true)

    private val detector = GestureDetector(
        scheduler = { delay, task ->
            val entry = (now + delay) to task
            tasks += entry
            val cancel: () -> Unit = { tasks.remove(entry) }
            cancel
        },
        config = { config },
        emit = { gestures += it },
    )

    private fun advance(ms: Long) {
        val end = now + ms
        while (true) {
            val next = tasks.filter { it.first <= end }.minByOrNull { it.first } ?: break
            tasks.remove(next)
            now = next.first
            next.second()
        }
        now = end
    }

    private fun tap(holdMs: Long = 80) {
        detector.onDown()
        advance(holdMs)
        detector.onUp()
    }

    @Test
    fun singlePressWaitsForTheWindow() {
        tap()
        advance(299)
        assertEquals(emptyList<Gesture>(), gestures)
        advance(1)
        assertEquals(listOf(Gesture.SINGLE), gestures)
    }

    @Test
    fun doubleAndTriplePresses() {
        tap(); advance(200); tap(); advance(400)
        tap(); advance(100); tap(); advance(100); tap()
        assertEquals(listOf(Gesture.DOUBLE, Gesture.TRIPLE), gestures)
    }

    @Test
    fun pressesTooFarApartStaySingle() {
        tap(); advance(400); tap(); advance(400)
        assertEquals(listOf(Gesture.SINGLE, Gesture.SINGLE), gestures)
    }

    @Test
    fun firesAtOnceWhenNothingLongerIsAssigned() {
        config = config.copy(maxTaps = 1)
        tap()
        assertEquals(listOf(Gesture.SINGLE), gestures)
    }

    @Test
    fun longPressFiresWhileHeldAndOnlyOnce() {
        detector.onDown()
        advance(500)
        assertEquals(listOf(Gesture.LONG), gestures)
        detector.onUp()
        advance(1_000)
        assertEquals(listOf(Gesture.LONG), gestures)
    }

    @Test
    fun holdingAfterATapIsNotALongPress() {
        tap(); advance(100); tap(holdMs = 900); advance(400)
        assertEquals(listOf(Gesture.DOUBLE), gestures)
    }

    @Test
    fun resetForgetsAPendingPress() {
        tap()
        detector.reset()
        advance(1_000)
        assertEquals(emptyList<Gesture>(), gestures)
    }
}
