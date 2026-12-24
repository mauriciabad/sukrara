// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import app.mauri.sukrara.core.model.pump.PumpSystem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * What Sukrara's chip does now beside other apps' Live Updates (Settings › Status bar › *Hide the chip*, #345, #281).
 * Android 16 and 17 cut two chips or more to their icons and hide every notification icon while any chip shows.
 */
enum class ChipBeside {
    /** None shows, or Sukrara isn't asked to look: the chip as it is. */
    ALONE,

    /** One shows that the chip hides for: it keeps its text, the glucose leaves the status bar until it ends or an alert goes on. */
    HIDES,

    /** Only ones the chip stays for: Android draws just its icon, so the icon is the glucose with its arrow. */
    SHARES,
}

/** An app that showed a Live Update or a call: its package and its [name] then. */
data class LiveUpdateApp(
    val pkg: String,
    val name: String,
)

/**
 * What Settings › Status bar › *Hide the chip* shows: Android's notification access is [allowed] (or [restricted], an
 * install from a file), the [apps] seen so far and those [showing] a Live Update now (packages; none while Sukrara
 * doesn't look). [pump]: the pump whose app Sukrara reads through the same access (MiniMed's gives the glucose too), so
 * taking it away stops that as well; null = none.
 */
data class LiveUpdatesNow(
    val allowed: Boolean = false,
    val restricted: Boolean = false,
    val apps: List<LiveUpdateApp> = emptyList(),
    val showing: Set<String> = emptySet(),
    val pump: PumpSystem? = null,
)

/** Other apps' Live Updates, as the settings page sees them (`:integrations`' `LiveUpdateWatch`). */
interface LiveUpdatesPort {
    val now: Flow<LiveUpdatesNow>

    /** The page came back: the access may have changed on Android's page. */
    fun refresh()

    /** Android's page of Sukrara's notification access (App info first where Android blocks it). */
    fun openAccess()

    /** A build or a test without them. */
    object None : LiveUpdatesPort {
        override val now: Flow<LiveUpdatesNow> = flowOf(LiveUpdatesNow())

        override fun refresh() = Unit

        override fun openAccess() = Unit
    }
}
