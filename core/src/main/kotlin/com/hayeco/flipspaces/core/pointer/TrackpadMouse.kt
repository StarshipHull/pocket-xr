package com.hayeco.flipspaces.core.pointer

/**
 * 1.6.78 (a tester on a VITURE neckband, issue #273: a VITURE V1231 on Android 13, with its own small screen, a mouse
 * and no touchscreen): while the Space was up the trackpad hid Android's arrow over its screen, sent every mouse event
 * on it to the Space's pointer and captured the pointer on the phone's display. On a phone a finger still works the
 * trackpad, but with only a mouse its own buttons (Menu, Send logs) could not be reached. So the trackpad's screen
 * takes the mouse for the Space only when the device has a touchscreen; without one its arrow and clicks stay Android's.
 * The Space's own capture on the glasses is not decided here and stays.
 */
object TrackpadMouse {
    /** Android's InputDevice.SOURCE_TOUCHSCREEN: the touchscreen bit with the pointer class. */
    const val SOURCE_TOUCHSCREEN = 0x00001002

    /** Whether any of the input devices' sources (InputDevice.getSources, one a device) is a touchscreen. */
    fun hasTouchscreen(deviceSources: List<Int>): Boolean =
        deviceSources.any { it and SOURCE_TOUCHSCREEN == SOURCE_TOUCHSCREEN }

    /**
     * Unreleased (issue #273: "there's no way to open the menu"): what a tap at the view's very edge opens while the
     * trackpad and its Home and Menu buttons cannot be seen. The arrow stops at an edge, so it is easy to hit, and it works
     * whatever window is in front.
     */
    enum class Edge { MENU, LAUNCHER }

    /** The edge an arrow [y] down the view (0 the top, 1 the bottom) is at, or null. */
    fun edge(y: Float): Edge? = when {
        y <= EDGE -> Edge.MENU
        y >= 1f - EDGE -> Edge.LAUNCHER
        else -> null
    }

    private const val EDGE = 0.012f

    /** Where an arrow at [at] is between a screen's usable edges [from] and [to], 0 to 1. */
    fun share(at: Float, from: Float, to: Float): Float = if (to <= from) 0.5f else ((at - from) / (to - from)).coerceIn(0f, 1f)

    /**
     * Whether the trackpad's screen hides Android's arrow, sends its mouse events to the Space's pointer and captures the
     * pointer there: only while the Space is up and a finger can still work the trackpad. Unreleased (issue #273): or
     * nobody can see the trackpad ([padHidden]): on a neckband the glasses are the main screen's only view, so with the
     * Space on them Android's arrow moved unseen and the neckband's remote did nothing in the Space.
     */
    fun padTakesMouse(spaceUp: Boolean, touchscreen: Boolean, padHidden: Boolean = false): Boolean =
        spaceUp && (touchscreen || padHidden)
}
