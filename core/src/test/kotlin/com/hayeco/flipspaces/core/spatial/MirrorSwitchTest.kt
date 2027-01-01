package com.hayeco.flipspaces.core.spatial

import com.hayeco.flipspaces.core.spatial.MirrorSwitch.Step.HIDE
import com.hayeco.flipspaces.core.spatial.MirrorSwitch.Step.SHOW
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #273: a neckband's main screen may be hidden only as long as it can be brought back. */
class MirrorSwitchTest {
    private val s = MirrorSwitch(retryMs = 2_000L, hideTries = 3)
    private fun MirrorSwitch.step(want: Boolean, at: Long, shell: Boolean = true) = next(want, at) { shell }

    @Test fun hidesOnceAndShowsOnce() {
        assertEquals(HIDE, s.step(true, 0))
        assertNull("one command at a time", s.step(true, 1))
        s.done(HIDE, worked = true, untouched = false, nowMs = 2)
        assertTrue(s.hidden)
        assertNull(s.step(true, 3))
        assertEquals(SHOW, s.step(false, 4))
        assertFalse("seen as soon as it is no longer wanted", s.hidden)
        s.done(SHOW, worked = true, untouched = false, nowMs = 5)
        assertNull(s.step(false, 6))
        assertFalse(s.mayBeHidden)
    }

    @Test fun aHideThatFailedIsUndoneBeforeTheNext() {
        repeat(3) {
            assertEquals(HIDE, s.step(true, 0))
            s.done(HIDE, worked = false, untouched = false, nowMs = 0)
            assertFalse(s.hidden)
            assertEquals(SHOW, s.step(true, 0))
            s.done(SHOW, worked = true, untouched = false, nowMs = 0)
        }
        assertNull("given up until it is wanted anew", s.step(true, 60_000))
        s.step(false, 60_001)
        assertEquals(HIDE, s.step(true, 60_002))
    }

    @Test fun aShowThatFailedIsTriedUntilItWorks() {
        s.step(true, 0)
        s.done(HIDE, worked = true, untouched = false, nowMs = 0)
        var at = 0L
        repeat(20) {
            assertEquals(SHOW, s.step(false, at))
            s.done(SHOW, worked = false, untouched = false, nowMs = at)
            assertNull(s.step(false, at + 1_999))
            at += 2_000
        }
        assertEquals(SHOW, s.step(false, at))
    }

    @Test fun withoutAShellItWaitsAndThenShows() {
        s.step(true, 0)
        s.done(HIDE, worked = true, untouched = false, nowMs = 0)
        assertNull(s.step(false, 1, shell = false))
        assertFalse(s.hidden)
        // The Space is up again before the shell is: what the loop did meanwhile is not known, so it is shown first.
        assertNull(s.step(true, 2, shell = false))
        s.shellBack()
        assertEquals(SHOW, s.step(true, 3))
        s.done(SHOW, worked = true, untouched = false, nowMs = 4)
        assertEquals(HIDE, s.step(true, 5))
    }

    @Test fun theShellComingBackWhileHiddenStartsANewLoop() {
        s.step(true, 0)
        s.done(HIDE, worked = true, untouched = false, nowMs = 0)
        s.shellBack()
        assertEquals(HIDE, s.step(true, 1))
        s.done(HIDE, worked = true, untouched = false, nowMs = 2)
        assertTrue(s.hidden)
        assertNull(s.step(true, 3))
    }

    @Test fun noLongerWantedWhileItHides() {
        s.step(true, 0)
        assertNull(s.step(false, 1))
        s.done(HIDE, worked = true, untouched = false, nowMs = 2)
        assertFalse(s.hidden)
        assertEquals(SHOW, s.step(false, 3))
    }

    @Test fun anEarlierRunsIsShownFirst() {
        s.leftOver()
        assertEquals(SHOW, s.step(true, 0))
        s.done(SHOW, worked = true, untouched = false, nowMs = 1)
        assertEquals(HIDE, s.step(true, 2))
    }

    @Test fun whateverHappensItEndsSeen() {
        repeat(2_000) { seed ->
            val r = Random(seed)
            val m = MirrorSwitch()
            var at = 0L
            var opHidden = false
            var running: MirrorSwitch.Step? = null
            fun finish(works: Boolean) {
                val step = running ?: return
                running = null
                // A command that failed, or timed out, may still have changed the op.
                if (works || r.nextBoolean()) opHidden = step == HIDE
                m.done(step, works, untouched = false, nowMs = at)
                if (m.hidden) assertTrue(opHidden)
            }
            repeat(60) {
                at += r.nextLong(900)
                when (r.nextInt(5)) {
                    0 -> finish(r.nextInt(3) > 0)
                    1 -> m.shellBack()
                    else -> m.next(r.nextBoolean(), at) { r.nextInt(4) > 0 }?.let { running = it }
                }
                if (opHidden) assertTrue("seed $seed: hidden and forgotten", m.mayBeHidden || running != null)
            }
            repeat(5) {
                finish(true)
                at += 3_000
                m.next(false, at) { true }?.let { running = it }
            }
            finish(true)
            assertFalse("seed $seed", opHidden)
            assertFalse(m.mayBeHidden)
        }
    }
}
