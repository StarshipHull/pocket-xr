package com.hayeco.flipspaces.core.spatial

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Issue #273: the scripts are run for real, with stand-ins for pm and appops that write down what they were asked. */
class MirrorCoverTest {
    private lateinit var dir: File
    private val mark get() = File(dir, "mark")
    private val op get() = File(dir, "op").takeIf { it.exists() }?.readText()?.trim()
    private val apps = mutableListOf<Process>()

    @Before
    fun setUp() {
        assumeTrue("needs /proc and setsid", File("/proc/self").exists() && File("/usr/bin/setsid").exists())
        dir = Files.createTempDirectory("mirror-cover").toFile()
        tool("pm", "exit 0")
        tool("getprop", "cat ${dir.path}/shutdown 2>/dev/null")
        tool("appops", "echo \$4 > ${dir.path}/op")
    }

    @After
    fun tearDown() {
        apps.forEach { it.destroyForcibly().waitFor() }
        if (::dir.isInitialized) {
            mark.delete() // Ends a loop still running.
            dir.deleteRecursively()
        }
    }

    @Test
    fun aPromptOrTheHomeScreenIsSeen() {
        assertTrue(MirrorCover.hide(spaceUp = true, trackpadInFront = true))
        assertFalse(MirrorCover.hide(spaceUp = true, trackpadInFront = false))
        assertFalse(MirrorCover.hide(spaceUp = false, trackpadInFront = true))
        assertFalse(MirrorCover.hide(spaceUp = true, trackpadInFront = true, menuOpen = true))
    }

    @Test
    fun hiddenUntilShownAgain() {
        assertEquals(0, run(MirrorCover.hideCommand(app().pid().toInt())))
        assertEquals("ignore", op)
        assertEquals(0, run(MirrorCover.showCommand()))
        assertEquals("default", op)
        assertFalse(mark.exists())
    }

    @Test
    fun comesBackWhenPocketXrIsStopped() {
        val app = app()
        run(MirrorCover.hideCommand(app.pid().toInt()))
        Thread.sleep(2500)
        assertEquals("still hidden while it runs", "ignore", op)
        app.destroyForcibly().waitFor()
        assertTrue(until { op == "default" && !mark.exists() })
    }

    @Test
    fun comesBackBeforeARestart() {
        run(MirrorCover.hideCommand(app().pid().toInt()))
        assertEquals("ignore", op)
        File(dir, "shutdown").writeText("1reboot")
        assertTrue(until { op == "default" && !mark.exists() })
    }

    @Test
    fun anOlderProcessLeavesItToTheNewerOne() {
        val old = app()
        run(MirrorCover.hideCommand(old.pid().toInt()))
        val new = app()
        run(MirrorCover.hideCommand(new.pid().toInt()))
        old.destroyForcibly().waitFor()
        Thread.sleep(3000)
        assertEquals("ignore", op)
        assertEquals(new.pid().toString(), mark.readText().trim())
    }

    @Test
    fun otherDevicesAndTheUsersOwnChoiceAreLeftAlone() {
        tool("pm", "exit 1")
        assertEquals(MirrorCover.NOT_HERE, run(MirrorCover.hideCommand(app().pid().toInt())))
        assertEquals(0, run(MirrorCover.showCommand()))
        assertEquals(null, op)
        assertFalse(mark.exists())
    }

    private fun app(): Process = ProcessBuilder("sleep", "60").start().also { apps += it }

    private fun tool(name: String, does: String) = File(dir, name).run {
        writeText("#!/bin/sh\n$does\n")
        setExecutable(true)
    }

    private fun run(command: List<String>): Int {
        val p = ProcessBuilder(command.map { it.replace(MirrorCover.MARK, mark.path) }).redirectErrorStream(true)
        p.environment()["PATH"] = dir.path + ":" + System.getenv("PATH")
        val process = p.start()
        assertTrue("the loop does not hold the command open", process.waitFor(2, TimeUnit.SECONDS))
        return process.exitValue()
    }

    private fun until(test: () -> Boolean): Boolean {
        repeat(80) { if (test()) return true else Thread.sleep(100) }
        return false
    }
}
