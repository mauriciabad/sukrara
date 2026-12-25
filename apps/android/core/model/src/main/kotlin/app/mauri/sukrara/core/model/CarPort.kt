// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import app.mauri.sukrara.core.model.minimed.AccessRestriction
import kotlinx.coroutines.flow.StateFlow

/** What Settings › Android Auto and home's tip need of `:car` (docs/58). */
interface CarPort {
    val state: StateFlow<CarState>

    /**
     * Whether a tap on the car's screen may be what opens Sukrara now: from Android Auto's word that a car is there until no card of
     * Sukrara's can be on its screen any more. null = not known: Android Auto hasn't answered this process yet, or failed. For whether
     * opening Sukrara answers an alert (contracts/alerts/SPEC.md §4), which nobody else decides.
     */
    val carMayTap: StateFlow<Boolean?>

    /** A page came back to the front: the access may have changed on Android's page. */
    fun refresh()

    /** Android's page of Sukrara's notification access, also where Android refuses it there: only then App info offers the way out. */
    fun openAccess()

    /** Sukrara's App info: *⋮ › Allow restricted settings*, offered only after [openAccess] was refused once (docs/51). */
    fun openAppInfo()

    /** The bench: puts [letter] on both covers, under a title of its own; null = the glucose or the song's own cover again. Never a number. */
    fun showLetter(letter: Char?)
}

data class CarState(
    /** Android Auto is on this phone and enabled. */
    val installed: Boolean = true,
    val connected: Boolean = false,
    /** A car was connected at least once: only then does home's tip show. */
    val everConnected: Boolean = false,
    val access: Boolean = false,
    val restriction: AccessRestriction = AccessRestriction.None,
    /** The music app whose card has the glucose now, by its name; null = none. */
    val onMusicOf: String? = null,
    /** *Sukrara's card* is up now. Neither this nor [onMusicOf]: the car shows nothing of Sukrara's. */
    val ownCard: Boolean = false,
    /**
     * *Sukrara's card* is on, a car is connected and no music app is open, but the card doesn't stand: Sukrara can't tell which app
     * the headphones' play button starts, and would take it from that app after an alert. Music from an app that they can start ends it.
     */
    val ownCardWaits: Boolean = false,
    /** Our card has just ended, and the next one comes within seconds (docs/58 "How a card ends"). */
    val soon: Boolean = false,
)
