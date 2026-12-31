package com.hayeco.flipspaces.core.spatial

/**
 * Unreleased (issue #273, a VITURE Neckband Pro with a Luma Ultra, 30 Dec 2026): the neckband's own system service
 * ([OWNER]) keeps the glasses' USB connection open all the time, in SpaceWalker or not, so the Glasses Bridge could not
 * open them (its SDK answers -2 at the start) and the Space had no head tracking. With the service force-stopped the
 * bridge reads them. Phones have no such service and nothing happens there.
 *
 * The shell may stop the service but not start it: SpaceWalker's own head tracking is without it until the neckband
 * starts it again, at the latest at its next restart. So Pocket XR stops it only when that is switched on.
 */
object GlassesHolder {
    const val OWNER = "com.viture.xr"

    /** The answer of [freeCommand] when nothing held the glasses: not a neckband, or stopped before. */
    const val NOT_RUNNING = 3

    /** Stops [OWNER] and waits up to two seconds for it to be gone, as the glasses are free only then. */
    fun freeCommand(): List<String> = listOf(
        "sh", "-c",
        "pidof $OWNER >/dev/null || exit $NOT_RUNNING; am force-stop $OWNER || exit 1; " +
            "n=0; while pidof $OWNER >/dev/null; do n=\$((n+1)); [ \$n -gt 20 ] && exit 1; sleep 0.1; done",
    )
}
