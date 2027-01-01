package com.hayeco.flipspaces.spatial

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.Display
import androidx.core.content.ContextCompat
import com.hayeco.flipspaces.Log
import com.hayeco.flipspaces.core.ShizukuStatus
import com.hayeco.flipspaces.core.spatial.MirrorCover
import com.hayeco.flipspaces.core.spatial.MirrorSwitch
import com.hayeco.flipspaces.pcvr.PcVrSession
import com.hayeco.flipspaces.platform.ShizukuBridge
import java.io.File
import java.util.concurrent.Executors

/**
 * Unreleased (#273): the VITURE neckband's picture of its main screen, drawn over the Space on the glasses, hidden while
 * the Space is up ([MirrorCover] has the why). Off until switched on ([SpaceStore.hideNeckbandScreen]); needs the shell.
 *
 * With the picture hidden the trackpad cannot be seen either, so the mouse and the keys on the main screen go to the Space
 * ([mainScreenHidden]). What decides is looked at every [EVERY_MS] while the trackpad is in front, so nothing that ends the
 * Space or opens on the trackpad has to say so here. Main thread; the shell commands have one thread, so they never cross.
 */
object NeckbandMirror {
    private const val TAG = "FlipSpaces/Mode"
    private const val EVERY_MS = 300L

    /** The trackpad goes for a moment as it is made again; the picture does not blink for that. */
    private const val SETTLE_MS = 400L
    private const val PREFS = "neckband_mirror"
    private const val KEY_MAY_BE_HIDDEN = "may_be_hidden"

    /** The trackpad on the neckband's own screen. */
    interface Pad {
        /** What is open on it that has to be seen, for the log, or null. */
        fun needsEyes(): String?
    }

    private val calls = Executors.newSingleThreadExecutor { Thread(it, "neckband-mirror").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val switch = MirrorSwitch()
    private var app: Context? = null
    private var pad: Pad? = null
    private var padGoneMs = 0L
    private var hides = 0L
    private var wished = false
    private var loggedSeen: String? = null
    private var watchingShutdown = false

    /** The glasses show the Space alone, so nothing on the main screen can be seen. Any thread. */
    @Volatile var mainScreenHidden = false
        private set

    /** Called on the main thread when [mainScreenHidden] changed. */
    val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    /** A VITURE neckband: it has the app that draws the picture. */
    fun here(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(MirrorCover.OWNER, 0) }.isSuccess

    private val tick = Runnable { look() }

    /** At the start of the process: an earlier run may have ended with the picture hidden. Put back whatever the setting says. */
    fun restoreLeftOver(context: Context) {
        if (!here(context)) return
        app = context.applicationContext
        wish()?.delete()
        switch.leftOver()
        look()
    }

    fun shellBack() {
        if (app == null) return
        switch.shellBack()
        look()
    }

    /** [p] came in front. Only the neckband's own screen counts: in SpaceWalker the trackpad is a window on its display. */
    fun trackpadResumed(context: Context, p: Pad) {
        if (context.display?.displayId != Display.DEFAULT_DISPLAY || !SpaceStore(context).hideNeckbandScreen || !here(context)) return
        app = context.applicationContext
        pad = p
        padGoneMs = 0L
        look()
    }

    fun trackpadPaused(p: Pad) {
        if (pad === p) padGoneMs = SystemClock.uptimeMillis()
    }

    private fun look() {
        main.removeCallbacks(tick)
        val context = app ?: return
        val now = SystemClock.uptimeMillis()
        if (padGoneMs != 0L && now - padGoneMs >= SETTLE_MS) pad = null
        val p = pad
        val seen = MirrorCover.seenBecause(
            MirrorCover.Now(
                // Without the trackpad the reason is [MirrorCover.Now.trackpadInFront], not the setting.
                on = p == null || SpaceStore(context).hideNeckbandScreen,
                spaceShown = SpaceSession.routesToSpace && SpaceActivity.alive()?.aloneOnGlasses == true,
                trackpadInFront = p != null,
                needsEyes = p?.needsEyes(),
                pcVr = PcVrSession.isOpen,
            ),
        )
        if (seen != null && wished) {
            // First, and with no shell needed: the shell's loop puts the picture back once this file is gone.
            wished = false
            loggedSeen = seen
            wish()?.delete()
        }
        var noShell = false
        val step = switch.next(seen == null, now) { (ShizukuBridge.status(context) == ShizukuStatus.READY).also { noShell = !it } }
        when (step) {
            MirrorSwitch.Step.HIDE -> hide(context)
            MirrorSwitch.Step.SHOW -> show(context)
            null -> Unit
        }
        tell()
        // Without the trackpad or the shell there is nothing to look for: [shellBack] and [trackpadResumed] start it again.
        if (pad != null || (switch.mayBeHidden && !noShell)) main.postDelayed(tick, EVERY_MS)
    }

    private fun tell() {
        if (mainScreenHidden == switch.hidden) return
        mainScreenHidden = switch.hidden
        listeners.forEach { it() }
    }

    private fun hide(context: Context) {
        val file = wish()
        val made = file != null && runCatching { file.parentFile?.mkdirs(); file.writeText("") }.isSuccess
        wished = made
        watchShutdown(context)
        val n = ++hides
        calls.execute {
            prefs(context).edit().putBoolean(KEY_MAY_BE_HIDDEN, true).commit()
            val r = if (!made) null else ShizukuBridge.shell(MirrorCover.hideCommand(Process.myPid(), n, file!!.path))
            val untouched = r == null || MirrorCover.untouched(r.exitCode)
            if (untouched) prefs(context).edit().remove(KEY_MAY_BE_HIDDEN).commit()
            main.post {
                switch.done(MirrorSwitch.Step.HIDE, r?.exitCode == 0, untouched, SystemClock.uptimeMillis())
                when (r?.exitCode) {
                    0 -> Log.i(TAG, "the neckband's picture of its main screen is hidden from the glasses while the Space is up")
                    null -> Log.w(TAG, "the neckband's picture of its main screen is not hidden: no file could be made to end it by")
                    MirrorCover.IN_SPACEWALKER -> Log.i(TAG, "the neckband's picture of its main screen is left alone: SpaceWalker is running")
                    else -> Log.w(TAG, "the neckband's picture of its main screen could not be hidden, so it covers the Space: exit ${r.exitCode}, ${r.output.trim()}")
                }
                look()
            }
        }
    }

    private fun show(context: Context) = calls.execute {
        val sure = prefs(context).getBoolean(KEY_MAY_BE_HIDDEN, false)
        val r = ShizukuBridge.shell(MirrorCover.showCommand(sure))
        if (r.exitCode == 0) prefs(context).edit().remove(KEY_MAY_BE_HIDDEN).commit()
        main.post {
            switch.done(MirrorSwitch.Step.SHOW, r.exitCode == 0, false, SystemClock.uptimeMillis())
            val why = loggedSeen ?: "left over from an earlier run"
            if (r.exitCode != 0) Log.w(TAG, "the neckband's picture of its main screen could not be put back ($why), tried again: exit ${r.exitCode}, ${r.output.trim()}")
            else if (sure) Log.i(TAG, "the neckband's picture of its main screen is back on the glasses ($why)")
            look()
        }
    }

    /** Android keeps the picture hidden over a restart: put back at the shutdown's broadcast too, should the shell's loop be late. */
    private fun watchShutdown(app: Context) {
        if (watchingShutdown) return
        watchingShutdown = true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                wish()?.delete()
                wished = false
                if (!switch.mayBeHidden) return
                val pending = goAsync()
                calls.execute {
                    ShizukuBridge.shell(MirrorCover.showCommand(sure = true), timeoutSeconds = 3)
                    pending.finish()
                }
            }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(Intent.ACTION_SHUTDOWN), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Where the shell can see it: Pocket XR's own folder on the shared storage. */
    private fun wish(): File? = app?.getExternalFilesDir(null)?.let { File(it, "neckband-screen-hidden") }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
