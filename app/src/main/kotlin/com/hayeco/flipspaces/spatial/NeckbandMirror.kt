package com.hayeco.flipspaces.spatial

import android.content.Context
import android.os.Process
import com.hayeco.flipspaces.Log
import com.hayeco.flipspaces.core.ShizukuStatus
import com.hayeco.flipspaces.core.spatial.MirrorCover
import com.hayeco.flipspaces.platform.ShizukuBridge
import java.util.concurrent.Executors

/**
 * Unreleased (issue #273): the VITURE neckband's picture of its main screen, drawn over the Space on the glasses, hidden
 * while the Space is up ([MirrorCover] has the why). Needs the shell; one thread, so a hide and a show never cross.
 */
object NeckbandMirror {
    private const val TAG = "FlipSpaces/Mode"
    private val calls = Executors.newSingleThreadExecutor { Thread(it, "neckband-mirror").apply { isDaemon = true } }

    /** Not a neckband: asked once per process, so other phones run no more commands. */
    @Volatile private var notHere = false
    private var hidden = false

    /** The Space is on the glasses' display. */
    fun spaceUp(context: Context) {
        if (notHere || !ready(context)) return
        calls.execute {
            if (hidden || notHere) return@execute
            val r = ShizukuBridge.shell(MirrorCover.hideCommand(Process.myPid()))
            when (r.exitCode) {
                0 -> {
                    hidden = true
                    Log.i(TAG, "the neckband's picture of its main screen is hidden from the glasses while the Space is up")
                }
                MirrorCover.NOT_HERE -> notHere = true
                else -> Log.w(TAG, "the neckband's picture of its main screen could not be hidden, so it covers the Space: exit ${r.exitCode}, ${r.output.trim()}")
            }
        }
    }

    /** The Space closed: the glasses show the main screen again. */
    fun spaceEnded(context: Context) {
        if (notHere || !ready(context)) return
        calls.execute { if (hidden) show("the Space closed") }
    }

    /** At the start of the process, or with the shell back: a reboot ended the shell's loop with the picture still hidden. */
    fun restoreLeftOver(context: Context) {
        if (notHere || !ready(context)) return
        calls.execute { if (!hidden) show("left over from an earlier run", quiet = true) }
    }

    private fun show(why: String, quiet: Boolean = false) {
        val r = ShizukuBridge.shell(MirrorCover.showCommand())
        if (r.exitCode == 0) hidden = false
        if (r.exitCode != 0) Log.w(TAG, "the neckband's picture of its main screen could not be put back ($why): exit ${r.exitCode}, ${r.output.trim()}")
        else if (!quiet) Log.i(TAG, "the neckband's picture of its main screen is back on the glasses ($why)")
    }

    private fun ready(context: Context) = ShizukuBridge.status(context.applicationContext) == ShizukuStatus.READY
}
