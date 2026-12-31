package com.hayeco.flipspaces.core.spatial

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #273: glasses with 6DoF whose cameras cannot make out a dim room are not glasses without 6DoF. */
class NeedsLightTest {
    @After fun tearDown() { SixDof.live = false; SixDof.source = false }

    private fun set(source: Boolean, live: Boolean) { SixDof.source = source; SixDof.live = live }

    @Test fun `a source without a reliable position needs light`() {
        set(source = true, live = false)
        assertTrue(FollowMode.SPACE_LOCKED.needsLight)
        assertFalse("still not to be chosen", FollowMode.SPACE_LOCKED.available)
    }

    @Test fun `glasses without a source do not ask for light`() {
        set(source = false, live = false)
        assertFalse(FollowMode.SPACE_LOCKED.needsLight)
    }

    @Test fun `once live nothing is asked`() {
        set(source = true, live = true)
        assertFalse(FollowMode.SPACE_LOCKED.needsLight)
    }

    @Test fun `the other modes never need it`() {
        set(source = true, live = false)
        assertFalse(FollowMode.BODY_ANCHOR.needsLight || FollowMode.SMOOTH_FOLLOW.needsLight)
    }
}
