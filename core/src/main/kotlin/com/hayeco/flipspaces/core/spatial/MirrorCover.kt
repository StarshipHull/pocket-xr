package com.hayeco.flipspaces.core.spatial

/**
 * Unreleased (issue #273, a VITURE Neckband Pro, Android 13, with a Luma Ultra, 30 Dec 2026): outside SpaceWalker the
 * neckband shows its main screen on the glasses in a full screen system overlay of its own ([OWNER], window
 * "ModelServer-Overlay-N"). The Space ran on the glasses' display the whole time, drawn at 90 Hz, but under that overlay,
 * so only the main screen was seen. Android hides the overlay while its owner's SYSTEM_ALERT_WINDOW app op is "ignore",
 * and shows it again on "default"; seen on the neckband: hidden within a second, the Space alone on the glasses in 3D.
 * Turning the neckband's own 3D setting off instead does not work: the glasses then show the main screen itself.
 *
 * The overlay must come back whatever ends Pocket XR (SpaceWalker force-stops it), or the glasses would stay black
 * outside the Space. So the shell keeps a small loop of its own that watches Pocket XR's process and puts the op back.
 * Android keeps the op over a restart (seen: the glasses were black after one), and no shell runs then to put it back, so
 * the loop puts it back as soon as Android starts to shut down.
 */
object MirrorCover {
    /** The neckband's app that draws the main screen over the glasses' display. */
    const val OWNER = "com.eden.modelserver"

    private const val OP = "SYSTEM_ALERT_WINDOW"

    /** Which Pocket XR process hid the overlay last: an older process's loop then leaves it alone. */
    const val MARK = "/data/local/tmp/pocketxr-mirror-cover"

    /** The answer of [hideCommand] on a device without [OWNER]: nothing to do, now or later. */
    const val NOT_HERE = 3

    /**
     * The overlay is hidden for the Space only while Pocket XR's trackpad has the main screen: anything else there must be
     * seen, and so must the trackpad's own Menu while it is open.
     */
    fun hide(spaceUp: Boolean, trackpadInFront: Boolean, menuOpen: Boolean = false): Boolean = spaceUp && trackpadInFront && !menuOpen

    private const val EVERY_S = 1

    /** Set by Android as it starts to shut down or restart, before it stops the apps. */
    private const val SHUTDOWN = "sys.shutdown.requested"

    /**
     * Hides the overlay for the process [pid], and leaves a loop behind that shows it again once that process is gone.
     * The loop ends by itself when the overlay was shown again by [showCommand], or when a newer process took over.
     */
    fun hideCommand(pid: Int): List<String> {
        val loop = "while [ -d /proc/$pid ] && [ \"\$(cat $MARK 2>/dev/null)\" = $pid ] && [ -z \"\$(getprop $SHUTDOWN)\" ]; do sleep $EVERY_S; done; " +
            "if [ \"\$(cat $MARK 2>/dev/null)\" = $pid ]; then ${show()}; fi"
        return listOf(
            "sh", "-c",
            "pm path $OWNER >/dev/null 2>&1 || exit $NOT_HERE; " +
                "old=\"\$(cat $MARK 2>/dev/null)\"; echo $pid > $MARK || exit 1; " +
                // The loop first: if the op changed and the loop failed, nothing would put it back.
                "if [ \"\$old\" != $pid ]; then setsid sh -c '$loop' >/dev/null 2>&1 </dev/null & fi; " +
                "appops set $OWNER $OP ignore",
        )
    }

    /** Shows the overlay again, only when Pocket XR hid it ([MARK]), so an op the user set is left as it is. */
    fun showCommand(): List<String> = listOf("sh", "-c", "[ -f $MARK ] || exit 0; ${show()}")

    private fun show() = "appops set $OWNER $OP default && rm -f $MARK"
}
