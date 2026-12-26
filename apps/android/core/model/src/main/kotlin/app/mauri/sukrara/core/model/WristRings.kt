// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

/**
 * Who says a ring on the wrist, where Sukrara has an app of its own on the watch and the watch also shows this phone's
 * notifications (Pebble, docs/68 "One ring, one way"): the app that is open there, or the notification, never both.
 */
fun interface WristRings {
    /**
     * [kind] is about to ring on this phone, [locked] or in the person's hand. True: its notification is for this phone only.
     * Then the watch's own app says it, or, where that fails, [the notification goes to the watch after all][WristPost].
     * Answers at once from what is known.
     */
    fun takes(
        kind: String,
        locked: Boolean,
    ): Boolean

    companion object {
        /** No such app: every ring's notification is as it always was. */
        val None = WristRings { _, _ -> false }
    }
}

/** Gives [kind]'s notification, which was for the phone only, to the watch, without a sound here; false: it is no longer up. */
fun interface WristPost {
    fun toWatch(kind: String): Boolean
}
