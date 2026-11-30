package com.lehungryboi.cum.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomSwipeRecognizerTest {
    @Test
    fun disabledGesturePassesThrough() {
        val recognizer = BottomSwipeRecognizer(density = 1f, onSwipeUp = {})
        assertFalse(recognizer.onEvent(TouchAction.DOWN, 100f, 950f, 1000f, enabled = false))
    }

    @Test
    fun touchOutsideBottomZonePassesThrough() {
        val recognizer = BottomSwipeRecognizer(density = 1f, onSwipeUp = {})
        assertFalse(recognizer.onEvent(TouchAction.DOWN, 100f, 900f, 1000f, enabled = true))
    }

    @Test
    fun upwardBottomSwipeIsConsumedAndTriggersOnce() {
        var launches = 0
        val recognizer = BottomSwipeRecognizer(density = 1f, onSwipeUp = { launches++ })

        assertTrue(recognizer.onEvent(TouchAction.DOWN, 180f, 970f, 1000f, enabled = true))
        assertTrue(recognizer.onEvent(TouchAction.MOVE, 180f, 920f, 1000f, enabled = false))
        assertEquals(0, launches)
        assertTrue(recognizer.onEvent(TouchAction.MOVE, 184f, 890f, 1000f, enabled = false))
        assertTrue(recognizer.onEvent(TouchAction.UP, 184f, 870f, 1000f, enabled = false))
        assertEquals(1, launches)
        assertFalse(recognizer.onEvent(TouchAction.MOVE, 184f, 800f, 1000f, enabled = false))
    }

    @Test
    fun horizontalMovementDoesNotOpenRecents() {
        var launches = 0
        val recognizer = BottomSwipeRecognizer(density = 1f, onSwipeUp = { launches++ })

        assertTrue(recognizer.onEvent(TouchAction.DOWN, 100f, 970f, 1000f, enabled = true))
        assertTrue(recognizer.onEvent(TouchAction.MOVE, 220f, 880f, 1000f, enabled = true))
        assertTrue(recognizer.onEvent(TouchAction.UP, 220f, 880f, 1000f, enabled = true))
        assertEquals(0, launches)
    }

    @Test
    fun shortBottomTouchIsConsumedButDoesNotOpenRecents() {
        var launches = 0
        val recognizer = BottomSwipeRecognizer(density = 1f, onSwipeUp = { launches++ })

        assertTrue(recognizer.onEvent(TouchAction.DOWN, 100f, 970f, 1000f, enabled = true))
        assertTrue(recognizer.onEvent(TouchAction.UP, 100f, 960f, 1000f, enabled = true))
        assertEquals(0, launches)
    }
}
