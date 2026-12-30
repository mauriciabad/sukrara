// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import java.util.concurrent.ConcurrentHashMap

/**
 * Who says a ring on the wrist, where Sukrara has an app of its own on the watch and the watch also shows this phone's
 * notifications (Pebble, docs/68 "One ring, one way"): the app that is open there, or the notification, never both.
 */
fun interface WristRings {
    /**
     * [kind] is about to ring on this phone, [locked] or in the person's hand. True: its notification is for this phone only.
     * Then the watch's own app says it, or, where that fails, [the notification goes to the watch after all][WristPost].
     * [quiet]: this phone's Do Not Disturb or the alert's own channel keeps it silent, so the watch's app only shows it. Silent mode doesn't.
     * Answers at once from what is known.
     */
    fun takes(
        kind: String,
        locked: Boolean,
        quiet: Boolean,
    ): Boolean

    /**
     * [kind] rang where no watch looks (the glucose notification carries it), as nothing said yet that the alerts go to one. If they do,
     * the watch gets it once that is known; this phone's ring has not waited for it.
     */
    fun missed(
        kind: String,
        locked: Boolean,
    ) = Unit

    companion object {
        /** No such app: every ring's notification is as it always was. */
        val None = WristRings { _, _, _ -> false }
    }
}

/**
 * The [WristRings] of a link that starts later than the first alert may ring: *No data* starts Sukrara itself when Android ended it, and
 * its next ring is an hour away. Until [come] every ring's notification is as it always was, and what no watch saw is told then.
 */
class WristRingsLater : WristRings {
    private val early = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var link: WristRings? = null

    /** [rings] answers from now on. */
    fun come(rings: WristRings) {
        link = rings
        tell(rings)
    }

    override fun takes(
        kind: String,
        locked: Boolean,
        quiet: Boolean,
    ): Boolean = link?.takes(kind, locked, quiet) ?: false

    // noted first, then told: a link that comes in this very moment finds it, or is found
    override fun missed(
        kind: String,
        locked: Boolean,
    ) {
        if (!locked) return
        early += kind
        link?.let(::tell)
    }

    private fun tell(rings: WristRings) {
        for (kind in early) if (early.remove(kind)) rings.missed(kind, locked = true)
    }
}

/** What [WristRings] asks of the phone's own notifications. */
fun interface WristPost {
    /** Gives [kind]'s notification, which was for the phone only, to the watch, without a sound here; false: it is no longer up. */
    fun toWatch(kind: String): Boolean

    /** Whether the person keeps [kind] silent on this phone now: a ring that waited for a watch comes to it as it would ring here. */
    fun quiet(kind: String): Boolean = false
}
