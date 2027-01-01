package com.hayeco.flipspaces.core.spatial

/**
 * Unreleased (#273, a VITURE Neckband Pro, Android 13, with a Luma Ultra, 30 Dec 2026): outside SpaceWalker the
 * neckband shows its main screen on the glasses in a full screen system overlay of its own ([OWNER], window
 * "ModelServer-Overlay-N"). The Space ran on the glasses' display the whole time, drawn at 90 Hz, but under that overlay,
 * so only the main screen was seen. Android hides the overlay while its owner's SYSTEM_ALERT_WINDOW app op is "ignore",
 * and shows it again on "default"; seen on the neckband: hidden within a second, the Space alone on the glasses in 3D.
 * Turning the neckband's own 3D setting off instead does not work: the glasses then show the main screen itself.
 *
 * The overlay must come back whatever ends the Space, or the glasses stay black outside it, and Android keeps the op over
 * a restart (seen: they were black after one). So each hide leaves a loop in the shell that puts the op back once any of
 * these is no longer so ([held]): Pocket XR's process is there, its wish (a file only it makes and deletes, so it can end
 * the hiding with no shell at hand) is there, and Android is not shutting down.
 */
object MirrorCover {
    /** The neckband's app that draws the main screen over the glasses' display. */
    const val OWNER = "com.eden.modelserver"

    /** SpaceWalker: while it runs the glasses show its picture, not [OWNER]'s. */
    const val SPACEWALKER = "com.viture.launcher"

    private const val OP = "SYSTEM_ALERT_WINDOW"

    /** Line 1: which hide is the newest, so an older one's loop leaves the op alone. Line 2: the op's mode before it. */
    const val MARK = "/data/local/tmp/pocketxr-mirror-cover"

    /** The answers of [hideCommand] that say the op was not touched. */
    const val NOT_HERE = 3
    const val IN_SPACEWALKER = 5
    const val HIDDEN_BY_USER = 6
    private const val PUT_BACK = 4

    fun untouched(exit: Int): Boolean = exit == NOT_HERE || exit == IN_SPACEWALKER || exit == HIDDEN_BY_USER

    /** Set by Android as it starts to shut down or restart, before it stops the apps. */
    private const val SHUTDOWN = "sys.shutdown.requested"

    /** About five minutes of tries, one a second. */
    private const val TRIES = 300

    /**
     * Hides the overlay while the process [pid] lives and the file [wish] exists. [n] tells this hide from the process's
     * others. The loop starts before the op is changed: if it came after and failed, nothing would put the op back.
     */
    fun hideCommand(pid: Int, n: Long, wish: String): List<String> {
        val id = "$pid-$n"
        val newest = "[ \"\$(sed -n 1p $MARK 2>/dev/null)\" = $id ]"
        val held = "[ -d /proc/$pid ] && [ -e \"$wish\" ] && [ -z \"\$(getprop $SHUTDOWN)\" ] && $newest"
        val loop = "while $held; do sleep 1; done; n=0; " +
            "while $newest && [ \$n -lt $TRIES ]; do { ${putBack()}; } && break; n=\$((n+1)); sleep 1; done"
        return sh(
            "pm path $OWNER >/dev/null 2>&1 || exit $NOT_HERE; " +
                "pidof $SPACEWALKER >/dev/null 2>&1 && exit $IN_SPACEWALKER; " +
                // A mark left by an earlier hide has the mode from before it; the op itself is then "ignore" by our hand.
                "was=\$(sed -n 2p $MARK 2>/dev/null); if [ -z \"\$was\" ]; then " +
                "was=\$(appops get $OWNER $OP | sed -n \"s/^$OP: \\([a-z]*\\).*/\\1/p\" | head -n 1); " +
                "[ \"\$was\" = ignore ] && exit $HIDDEN_BY_USER; fi; [ -n \"\$was\" ] || was=default; " +
                // Removed first: a mark another shell user wrote cannot be written over.
                "rm -f $MARK; { echo $id; echo \$was; } > $MARK || exit 1; " +
                "setsid sh -c '$loop' >/dev/null 2>&1 </dev/null & " +
                "appops set $OWNER $OP ignore || { ${putBack()}; exit 1; }; " +
                // What ended while this ran: the loop may have put the op back before it was changed here.
                "{ $held; } || { ${putBack()}; exit $PUT_BACK; }",
        )
    }

    /**
     * Shows the overlay again when Pocket XR hid it ([MARK]), so an op the user set is left as it is. [sure]: Pocket XR
     * knows it may be hidden, mark or not.
     */
    fun showCommand(sure: Boolean): List<String> =
        sh((if (sure) "" else "[ -f $MARK ] || exit 0; ") + putBack())

    private fun putBack() =
        "m=\$(sed -n 2p $MARK 2>/dev/null); appops set $OWNER $OP \${m:-default} && rm -f $MARK"

    private fun sh(script: String) = listOf("sh", "-c", script)

    /** What decides whether the overlay may be hidden. */
    data class Now(
        /** The setting. */
        val on: Boolean,
        /** The Space is what the glasses' display shows: not stopped, no other app over it. */
        val spaceShown: Boolean,
        /** The trackpad is in front on the neckband's own screen. Anything else there has to be seen to be answered. */
        val trackpadInFront: Boolean,
        /** Something open on the trackpad that has to be seen (its Menu, a question, typing), or null. */
        val needsEyes: String? = null,
        /** PC VR: what ends it is on the trackpad. */
        val pcVr: Boolean = false,
    )

    /** Null when the overlay may be hidden, else why the main screen stays seen, for the log. */
    fun seenBecause(now: Now): String? = when {
        !now.on -> "the setting is off"
        !now.spaceShown -> "the Space is not on the glasses"
        !now.trackpadInFront -> "something else is in front on the main screen"
        now.pcVr -> "PC VR is open"
        else -> now.needsEyes
    }
}

/**
 * Unreleased (#273): the next step for [MirrorCover], one shell command at a time. The rule: from the moment a hide is asked
 * for, the overlay may be hidden ([mayBeHidden]) until a show has worked, whatever the hide answered. A hide that failed is
 * therefore undone before another is tried, and a show that failed is tried until it works. Not thread safe.
 */
class MirrorSwitch(private val retryMs: Long = 2_000L, private val hideTries: Int = 3) {
    enum class Step { HIDE, SHOW }

    /** The overlay is hidden and wanted so: the main screen cannot be seen. */
    var hidden = false
        private set
    var mayBeHidden = false
        private set
    private var wanted = false
    private var busy: Step? = null
    private var notBeforeMs = 0L
    private var failures = 0
    private var again = false

    /** An earlier run of Pocket XR may have left it hidden. */
    fun leftOver() { mayBeHidden = true }

    /** The shell is back: its loop may have gone with it, so a hide still wanted is made again. */
    fun shellBack() {
        notBeforeMs = 0L
        if (hidden) again = true
    }

    /** What to run now, or null. Answer with [done]. [shell] is asked only when there is something to run. */
    fun next(want: Boolean, nowMs: Long, shell: () -> Boolean): Step? {
        if (want && !wanted) failures = 0
        wanted = want
        if (!want) {
            // The wish is gone at once and the loop acts on it, so from here the main screen counts as seen.
            hidden = false
            again = false
        }
        if (busy != null || nowMs < notBeforeMs) return null
        val step = when {
            hidden -> if (again) Step.HIDE else null
            mayBeHidden -> Step.SHOW
            want && failures < hideTries -> Step.HIDE
            else -> null
        } ?: return null
        if (!shell()) return null
        busy = step
        again = false
        if (step == Step.HIDE) mayBeHidden = true
        return step
    }

    /** [step] ended: it [worked], or it left the op as it was ([untouched]). */
    fun done(step: Step, worked: Boolean, untouched: Boolean, nowMs: Long) {
        busy = null
        when (step) {
            Step.HIDE -> {
                hidden = worked && wanted
                if (!worked) {
                    failures++
                    notBeforeMs = if (untouched) nowMs + retryMs else 0L
                    if (untouched) mayBeHidden = false
                }
            }
            Step.SHOW -> if (worked) mayBeHidden = false else notBeforeMs = nowMs + retryMs
        }
    }
}
