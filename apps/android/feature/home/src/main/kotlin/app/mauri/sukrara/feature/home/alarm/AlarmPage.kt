// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.alarm

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.AlarmUp
import app.mauri.sukrara.core.model.AlertQuietReason
import app.mauri.sukrara.core.model.AlertQuietSide
import java.time.Instant

/**
 * What an alarm's page over the lock screen shows (#368), decided from the alerts up now and never by the page itself: it
 * opens on [Opening], follows the alarm while it is [Up], and once none is left says what became of it ([Muted], [Over])
 * and closes by itself.
 */
sealed interface AlarmPage {
    /** Android opens the page right after the ring, maybe before the alerts said what is up: [title] = the ring's own. */
    data class Opening(
        val title: String?,
    ) : AlarmPage

    /** [alarm] rang last; [also]: the other alerts up. */
    data class Up(
        val alarm: AlarmUp,
        val also: List<String> = emptyList(),
    ) : AlarmPage

    /** The side of [alarm] was muted until [until], from here or anywhere; null = with no end. */
    data class Muted(
        val alarm: AlarmUp,
        val until: Instant?,
    ) : AlarmPage

    /** [alarm] ended: glucose is back, a treatment answered it, a reading came, or it was swiped away. */
    data class Over(
        val alarm: AlarmUp,
    ) : AlarmPage

    /** Nothing to answer any more: the page closes by itself. */
    val done: Boolean get() = this is Muted || this is Over

    /** The page once [up] (the newest ring first) and the muted sides ([quiet]) are these. */
    fun next(
        up: List<AlarmUp>,
        quiet: List<AlertQuietSide>,
    ): AlarmPage {
        up.firstOrNull { it.alarm }?.let { main -> return Up(main, up.filter { it.kind != main.kind }.map { it.title }) }
        val last =
            when (this) {
                is Opening -> return this
                is Up -> alarm
                is Muted -> alarm
                is Over -> alarm
            }
        val side = AlertKind.fromWire(last.kind)?.side
        val muted =
            quiet.firstOrNull { side != null && it.reason == AlertQuietReason.Muted && AlertKind.fromWire(it.kind)?.side == side }
        return if (muted != null) Muted(last, muted.until) else Over(last)
    }
}
