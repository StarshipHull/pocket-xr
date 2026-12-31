package com.hayeco.flipspaces.core.spatial

/**
 * Unreleased (issue #273): whether an installed Glasses Bridge counts as there. Its signature says it is a real one
 * ([sameKey] as this Pocket XR, or the [releaseKey]), but Android lets Pocket XR bind it only with the bridge's LINK
 * permission ([linkGranted]), which goes to apps signed with the bridge's own key. A test copy next to the released bridge
 * passed the first check and failed the second, so every try to read or switch the glasses put Android's refusal on them.
 */
object BridgeTrust {
    enum class Verdict { USABLE, UNKNOWN_SIGNER, NO_LINK }

    fun verdict(sameKey: Boolean, releaseKey: Boolean, linkGranted: Boolean): Verdict = when {
        !sameKey && !releaseKey -> Verdict.UNKNOWN_SIGNER
        !linkGranted -> Verdict.NO_LINK
        else -> Verdict.USABLE
    }
}
