package com.hayeco.flipspaces.spatial

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.core.content.ContextCompat
import com.hayeco.flipspaces.Log
import com.hayeco.flipspaces.core.ShizukuStatus
import com.hayeco.flipspaces.core.spatial.MirrorCover
import com.hayeco.flipspaces.platform.ShizukuBridge
import java.util.concurrent.Executors

/**
 * Unreleased (issue #273): the VITURE neckband's picture of its main screen, drawn over the Space on the glasses, hidden
 * while the Space is up ([MirrorCover] has the why). Needs the shell; one thread, so a hide and a show never cross.
 *
 * Only while the trackpad is in front on the main screen ([MirrorCover.hide]): anything else there (a prompt, the home
 * screen) has to be seen to be answered, and the neckband has no other screen. With the picture hidden the trackpad cannot
 * be seen either, so the mouse and the keys on the main screen go to the Space ([mainScreenHidden]).
 */
object NeckbandMirror {
    private const val TAG = "FlipSpaces/Mode"
    private const val SETTLE_MS = 400L
    private val calls = Executors.newSingleThreadExecutor { Thread(it, "neckband-mirror").apply { isDaemon = true } }

    /** Not a neckband: asked once per process, so other phones run no more commands. */
    @Volatile private var notHere = false
    @Volatile private var hidden = false
        set(value) {
            if (field == value) return
            field = value
            main.post { listeners.toList().forEach { it() } }
        }

    /** The glasses show the Space alone, so nothing on the main screen can be seen. Any thread. */
    val mainScreenHidden: Boolean get() = hidden

    /** Called on the main thread when [mainScreenHidden] changed. */
    val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    private val main = Handler(Looper.getMainLooper())
    private var space = false
    private var padInFront = false
    private var menuOpen = false
    private var app: Context? = null
    private val settle = Runnable { sync() }
    private var watching = false

    /** The Space is on the glasses' display. */
    fun spaceUp(context: Context) {
        app = context.applicationContext
        space = true
        sync()
    }

    /** The trackpad came in front on the main screen, or something else did (a prompt, the home screen). Main thread. */
    fun trackpadInFront(context: Context, front: Boolean) {
        app = context.applicationContext
        padInFront = front
        // The trackpad pauses for a moment as it is made again; the picture does not blink for that.
        main.removeCallbacks(settle)
        main.postDelayed(settle, SETTLE_MS)
    }

    /** The trackpad's Menu slid in or out: it is seen while it is open. Main thread. */
    fun trackpadMenu(context: Context, open: Boolean) {
        if (menuOpen == open) return
        menuOpen = open
        trackpadInFront(context, padInFront)
    }

    private fun sync() {
        val context = app ?: return
        if (notHere || !ready(context)) return
        val hide = MirrorCover.hide(space, padInFront, menuOpen)
        calls.execute {
            if (!hide) {
                if (hidden) show(if (space) if (menuOpen) "the trackpad's Menu is open" else "something else is in front on the main screen" else "the Space closed")
                return@execute
            }
            if (hidden || notHere) return@execute
            val r = ShizukuBridge.shell(MirrorCover.hideCommand(Process.myPid()))
            when (r.exitCode) {
                0 -> {
                    hidden = true
                    watchShutdown(context.applicationContext)
                    Log.i(TAG, "the neckband's picture of its main screen is hidden from the glasses while the Space is up")
                }
                MirrorCover.NOT_HERE -> notHere = true
                else -> Log.w(TAG, "the neckband's picture of its main screen could not be hidden, so it covers the Space: exit ${r.exitCode}, ${r.output.trim()}")
            }
        }
    }

    /** The Space closed: the glasses show the main screen again. */
    fun spaceEnded(context: Context) {
        app = context.applicationContext
        space = false
        sync()
    }

    /** At the start of the process, or with the shell back: a reboot ended the shell's loop with the picture still hidden. */
    fun restoreLeftOver(context: Context) {
        if (notHere || !ready(context)) return
        calls.execute { if (!hidden) show("left over from an earlier run", quiet = true) }
    }

    /** Android keeps the picture hidden over a restart: put back at the shutdown's broadcast, should the shell's loop be late. */
    private fun watchShutdown(app: Context) {
        if (watching) return
        watching = true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val pending = goAsync()
                calls.execute {
                    if (hidden) show("Android shuts down")
                    pending.finish()
                }
            }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(Intent.ACTION_SHUTDOWN), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun show(why: String, quiet: Boolean = false) {
        val r = ShizukuBridge.shell(MirrorCover.showCommand())
        if (r.exitCode == 0) hidden = false
        if (r.exitCode != 0) Log.w(TAG, "the neckband's picture of its main screen could not be put back ($why): exit ${r.exitCode}, ${r.output.trim()}")
        else if (!quiet) Log.i(TAG, "the neckband's picture of its main screen is back on the glasses ($why)")
    }

    private fun ready(context: Context) = ShizukuBridge.status(context.applicationContext) == ShizukuStatus.READY
}
