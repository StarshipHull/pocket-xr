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

/** Runs the shell command itself, with stand-ins for Android's pidof and am: the service runs while the file "running" is there. */
class GlassesHolderTest {
    private lateinit var dir: File
    private val running get() = File(dir, "running")
    private val calls get() = File(dir, "calls").takeIf { it.exists() }?.readText()?.trim().orEmpty()

    @Before fun setUp() {
        assumeTrue(File("/bin/sh").canExecute())
        dir = Files.createTempDirectory("holder").toFile()
        tool("pidof", "[ \"\$1\" = ${GlassesHolder.OWNER} ] && [ -f $dir/running ]")
    }

    @After fun tearDown() { if (::dir.isInitialized) dir.deleteRecursively() }

    private fun tool(name: String, body: String) = File(dir, name).run { writeText("#!/bin/sh\n$body\n"); setExecutable(true) }

    private fun run(): Int {
        val p = ProcessBuilder(GlassesHolder.freeCommand()).apply { environment()["PATH"] = "$dir:${System.getenv("PATH")}" }.start()
        assertTrue("the command ends by itself", p.waitFor(10, TimeUnit.SECONDS))
        return p.exitValue()
    }

    @Test fun `the service is stopped and gone when the command ends`() {
        running.createNewFile()
        tool("am", "echo \"\$@\" >> $dir/calls; (sleep 0.3; rm $dir/running) >/dev/null 2>&1 &")
        assertEquals(0, run())
        assertEquals("force-stop ${GlassesHolder.OWNER}", calls)
        assertFalse(running.exists())
    }

    @Test fun `without the service nothing is stopped`() {
        tool("am", "echo \"\$@\" >> $dir/calls")
        assertEquals(GlassesHolder.NOT_RUNNING, run())
        assertEquals("", calls)
    }

    @Test fun `a service that stays is reported`() {
        running.createNewFile()
        tool("am", "echo \"\$@\" >> $dir/calls")
        assertEquals(1, run())
    }
}
