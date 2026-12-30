package com.hayeco.flipspaces.core.pointer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.6.78 (a tester on a VITURE neckband, issue #273): a mouse-only device keeps Android's arrow on the trackpad. */
class TrackpadMouse1678Test {
    private val keyboard = 0x00000101
    private val mouse = 0x00002002
    private val stylus = 0x00004002
    private val touchpad = 0x00100008

    @Test fun aPhoneWithATouchscreenHasOne() {
        assertTrue(TrackpadMouse.hasTouchscreen(listOf(keyboard, TrackpadMouse.SOURCE_TOUCHSCREEN or stylus, mouse)))
        assertTrue(TrackpadMouse.hasTouchscreen(listOf(TrackpadMouse.SOURCE_TOUCHSCREEN)))
    }

    @Test fun aMouseStylusOrTouchpadIsNoTouchscreen() {
        // The mouse and the stylus share the pointer class bit with the touchscreen, but not its own bit.
        assertFalse(TrackpadMouse.hasTouchscreen(listOf(keyboard, mouse, stylus, touchpad)))
        assertFalse(TrackpadMouse.hasTouchscreen(emptyList()))
    }

    @Test fun theArrowsPlaceIsItsShareOfTheScreen() {
        assertEquals(0f, TrackpadMouse.share(36f, 36f, 1079f), 0f)
        assertEquals(1f, TrackpadMouse.share(1079f, 36f, 1079f), 0f)
        assertEquals(0f, TrackpadMouse.share(0f, 36f, 1079f), 0f)
        assertEquals(0.5f, TrackpadMouse.share(960f, 0f, 1920f), 0f)
    }

    @Test fun onlyTheVeryEdgesOpenTheMenuAndTheLauncher() {
        assertEquals(TrackpadMouse.Edge.MENU, TrackpadMouse.edge(0f))
        assertEquals(TrackpadMouse.Edge.LAUNCHER, TrackpadMouse.edge(1f))
        for (y in listOf(0.02f, 0.5f, 0.98f)) assertEquals(null, TrackpadMouse.edge(y))
    }

    @Test fun thePadTakesTheMouseOnlyWithTheSpaceUpAndATouchscreen() {
        assertTrue(TrackpadMouse.padTakesMouse(spaceUp = true, touchscreen = true))
        // The neckband: a mouse alone, so its arrow and clicks stay Android's on the trackpad's screen.
        assertFalse(TrackpadMouse.padTakesMouse(spaceUp = true, touchscreen = false))
        assertFalse(TrackpadMouse.padTakesMouse(spaceUp = false, touchscreen = true))
        assertFalse(TrackpadMouse.padTakesMouse(spaceUp = false, touchscreen = false))
        // The glasses show the Space alone: the trackpad's arrow and buttons cannot be seen, so the Space has the mouse.
        assertTrue(TrackpadMouse.padTakesMouse(spaceUp = true, touchscreen = false, padHidden = true))
        assertFalse(TrackpadMouse.padTakesMouse(spaceUp = false, touchscreen = false, padHidden = true))
    }
}
