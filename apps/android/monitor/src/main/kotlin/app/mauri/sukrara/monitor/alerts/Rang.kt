// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind

/**
 * A ring the rules decided, once its notification was [posted] (false: Android refused it or didn't answer in time). [slot]:
 * whose sound it is, an alert group's wire name, a pump alarm's kind, [SENSOR_ENDED] or [TEST]: each its own, since an answer stops
 * the sound of its slot, and one may ring as another goes. [late]: the post was given up, so it may still land.
 */
data class DueRing(
    val slot: String,
    val kind: AlertKind,
    val alarm: Boolean,
    val posted: Boolean = true,
    val late: Boolean = false,
) {
    internal val rank get() = RingRank(alarm, kind)

    /** Must be heard before [other]: its sound counts for both, never the other's. Not a test: no alert waits for that, and it for each. */
    internal fun leads(other: DueRing) = slot != TEST && (other.slot == TEST || rank < other.rank)

    /**
     * Whether this ring's sound, on its way, does for [other] too. Not when [other] leads, as a *Very low* that nobody answered does before
     * the plain one; and of two that are as urgent as each other only the same sound does: a *High*'s is none for a *Low*.
     */
    internal fun soundsFor(other: DueRing) = leads(other) || (kind == other.kind && !other.leads(this))

    /** Whether [other] is a ring of the same alert: this one, or another try of it. */
    internal fun isOf(other: DueRing) = slot == other.slot && kind == other.kind

    companion object {
        const val SENSOR_ENDED = "sensor_ended"
        const val TEST = "test"
    }
}

/** How a ring came out, and in [words] what *Recent activity* says of it. */
data class Rang(
    val by: By,
    val words: String,
    /** [By.NOBODY], but it vibrated, which is all that comes out of this phone as it is set now ([OwnRing.VIBRATES]). */
    val vibrated: Boolean = false,
) {
    enum class By {
        /** Android played it from its notification, as ever. */
        ANDROID,

        /** Android played nothing, so Sukrara did. */
        SUKRARA,

        /** Nothing was to sound: the person's own choice, or another alert of the same moment that sounds for both. */
        QUIET,

        /** It should have been heard and wasn't, or not yet: it rings again, unless Sukrara's own sound still comes out. */
        NOBODY,

        /**
         * The person stopped the sound before anybody heard it, which was no answer to this alert (*Close* on an alarm's page, or the
         * answer to another one): it rings again too, and nothing is wrong with the phone.
         */
        STOPPED,
    }

    /** Nobody has heard it: it rings again. */
    val again get() = by == By.NOBODY || by == By.STOPPED
}
