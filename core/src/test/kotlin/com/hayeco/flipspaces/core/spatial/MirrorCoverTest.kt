package com.hayeco.flipspaces.core.spatial

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** #273: the scripts are run for real, with stand-ins for Android's commands. The op must come back whatever goes wrong. */
class MirrorCoverTest {
    private lateinit var dir: File
    private val mark get() = File(dir, "mark")
    private val wish get() = File(dir, "wish")
    private val op get() = File(dir, "op").readText().trim()
    private val apps = mutableListOf<Process>()
    private var hides = 0L

    @Before
    fun setUp() {
        assumeTrue("needs /proc and setsid", File("/proc/self").exists() && File("/usr/bin/setsid").exists())
        dir = Files.createTempDirectory("mirror-cover").toFile()
        tool("pm", "exit 0")
        tool("pidof", "exit 1")
        tool("getprop", "cat ${dir.path}/shutdown 2>/dev/null")
        tool("appops", "$SET; echo \"SYSTEM_ALERT_WINDOW: \$(cat ${dir.path}/op); time=+1s ago\"")
        File(dir, "op").writeText("default")
        wish.writeText("")
    }

    @After
    fun tearDown() {
        apps.forEach { it.destroyForcibly().waitFor() }
        if (::dir.isInitialized) {
            wish.delete() // Ends a loop still running.
            mark.delete()
            dir.deleteRecursively()
        }
    }

    @Test
    fun theMainScreenIsSeenWheneverItIsNeeded() {
        val all = MirrorCover.Now(on = true, spaceShown = true, trackpadInFront = true)
        assertNull(MirrorCover.seenBecause(all))
        for (now in listOf(all.copy(on = false), all.copy(spaceShown = false), all.copy(trackpadInFront = false), all.copy(pcVr = true))) {
            assertNotNull(MirrorCover.seenBecause(now))
        }
        assertEquals("the Menu", MirrorCover.seenBecause(all.copy(needsEyes = "the Menu")))
    }

    @Test
    fun hiddenUntilShownAgain() {
        assertEquals(0, hide(app()))
        assertEquals("ignore", op)
        assertEquals(0, run(MirrorCover.showCommand(sure = false)))
        assertEquals("default", op)
        assertFalse(mark.exists())
    }

    @Test
    fun comesBackWhenPocketXrIsStopped() {
        val app = app()
        hide(app)
        Thread.sleep(2500)
        assertEquals("still hidden while it runs", "ignore", op)
        app.destroyForcibly().waitFor()
        assertTrue(until { op == "default" && !mark.exists() })
    }

    @Test
    fun comesBackWithoutAShellOnceTheWishIsGone() {
        hide(app())
        wish.delete()
        assertTrue(until { op == "default" && !mark.exists() })
    }

    @Test
    fun comesBackBeforeARestart() {
        hide(app())
        File(dir, "shutdown").writeText("1reboot")
        assertTrue(until { op == "default" && !mark.exists() })
    }

    @Test
    fun neverStaysHiddenForAProcessOrAWishGoneBeforeTheCommandRan() {
        val gone = app()
        gone.destroyForcibly().waitFor()
        assertTrue(hide(gone) != 0)
        assertEquals("default", op)
        wish.delete()
        assertTrue(hide(app()) != 0)
        assertEquals("default", op)
        Thread.sleep(1500)
        assertEquals("default", op)
        assertFalse(mark.exists())
    }

    @Test
    fun aRestoreThatFailsIsTriedAgain() {
        hide(app())
        tool("appops", "exit 1")
        wish.delete()
        Thread.sleep(2500)
        assertEquals("ignore", op)
        tool("appops", SET)
        assertTrue(until { op == "default" && !mark.exists() })
    }

    @Test
    fun theSameProcessHidingAgainIsWatchedAgain() {
        val app = app()
        hide(app)
        run(MirrorCover.showCommand(sure = true))
        hide(app)
        hide(app) // With no show between: the shell came back.
        Thread.sleep(2500)
        assertEquals("the older loops leave it alone", "ignore", op)
        app.destroyForcibly().waitFor()
        assertTrue(until { op == "default" && !mark.exists() })
    }

    @Test
    fun anOlderProcessLeavesItToTheNewerOne() {
        val old = app()
        hide(old)
        val new = app()
        hide(new)
        old.destroyForcibly().waitFor()
        Thread.sleep(2500)
        assertEquals("ignore", op)
        new.destroyForcibly().waitFor()
        assertTrue(until { op == "default" && !mark.exists() })
    }

    @Test
    fun aHideAndroidRefusedIsUndone() {
        tool("appops", "[ \"\$4\" = ignore ] && { echo ignore > ${dir.path}/op; exit 1; }; $SET")
        assertEquals(1, hide(app()))
        assertEquals("default", op)
        assertFalse(mark.exists())
    }

    @Test
    fun theModeFromBeforeComesBackAlsoAfterALeftOver() {
        File(dir, "op").writeText("allow")
        val app = app()
        hide(app)
        // The shell's loop was lost and a new run of Pocket XR hides it again: "ignore" was ours, "allow" the mode before.
        hide(app())
        run(MirrorCover.showCommand(sure = true))
        assertEquals("allow", op)
    }

    @Test
    fun knownToBeHiddenItComesBackWithoutAMark() {
        File(dir, "op").writeText("ignore")
        run(MirrorCover.showCommand(sure = false))
        assertEquals("the user's own", "ignore", op)
        run(MirrorCover.showCommand(sure = true))
        assertEquals("default", op)
    }

    @Test
    fun otherDevicesSpaceWalkerAndTheUsersOwnChoiceAreLeftAlone() {
        val app = app()
        tool("pm", "exit 1")
        assertEquals(MirrorCover.NOT_HERE, hide(app))
        tool("pm", "exit 0")
        tool("pidof", "exit 0")
        assertEquals(MirrorCover.IN_SPACEWALKER, hide(app))
        tool("pidof", "exit 1")
        assertEquals("default", op)
        File(dir, "op").writeText("ignore")
        assertEquals(MirrorCover.HIDDEN_BY_USER, hide(app))
        assertEquals("ignore", op)
        assertFalse(mark.exists())
    }

    private fun hide(app: Process) = run(MirrorCover.hideCommand(app.pid().toInt(), ++hides, wish.path))

    private fun app(): Process = ProcessBuilder("sleep", "60").start().also { apps += it }

    /** `appops set <package> <op> <mode>` as Android keeps it; anything else falls through. */
    private val SET get() = "if [ \"\$1\" = set ]; then echo \$4 > ${dir.path}/op; exit 0; fi"

    private fun tool(name: String, does: String) {
        // Moved into place: a loop may be running the old one.
        val f = File(dir, "$name.new").apply { writeText("#!/bin/sh\n$does\n"); setExecutable(true) }
        Files.move(f.toPath(), File(dir, name).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }

    private fun run(command: List<String>): Int {
        val p = ProcessBuilder(command.map { it.replace(MirrorCover.MARK, mark.path) }).redirectErrorStream(true)
        p.environment()["PATH"] = dir.path + ":" + System.getenv("PATH")
        val process = p.start()
        assertTrue("the loop does not hold the command open", process.waitFor(5, TimeUnit.SECONDS))
        return process.exitValue()
    }

    private fun until(test: () -> Boolean): Boolean {
        repeat(80) { if (test()) return true else Thread.sleep(100) }
        return false
    }
}
