// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.alarm

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.AlarmUp
import app.mauri.sukrara.core.model.AlarmsNow
import app.mauri.sukrara.core.model.AlertQuietSide

/**
 * What an alarm's page over the lock screen shows (#368), decided from the alerts up now and never by the page itself: it
 * opens on [Opening], follows the alarm while it is [Up], and once none is left says what became of it ([Quiet], [Over]) or,
 * when there is nothing true and short to say, just goes ([Gone]).
 */
sealed interface AlarmPage {
    /** The alert it is about, or was; null = not known yet. */
    val alarm: AlarmUp?

    /** Android opens the page right after the ring, maybe before the alerts said what is up: [title] = the ring's own. */
    data class Opening(
        val title: String?,
    ) : AlarmPage {
        override val alarm: AlarmUp? get() = null
    }

    /** [alarm] rang last; [also]: the other alerts up. */
    data class Up(
        override val alarm: AlarmUp,
        val also: List<String> = emptyList(),
    ) : AlarmPage

    /** The side of [alarm] is quiet though glucose may be as it was: muted, after a treatment, on its way back. */
    data class Quiet(
        override val alarm: AlarmUp,
        val side: AlertQuietSide,
    ) : AlarmPage

    /** [alarm] is over and glucose is in range with a reading of now: the only time the page says so. */
    data class Over(
        override val alarm: AlarmUp,
    ) : AlarmPage

    /** [alarm] isn't up any more and that says nothing about the glucose (swiped away, answered elsewhere): the page goes. */
    data class Gone(
        override val alarm: AlarmUp,
    ) : AlarmPage

    /** Nothing to answer any more: the page closes by itself. */
    val done: Boolean get() = this is Quiet || this is Over || this is Gone

    /**
     * The page at [now]. Another alert that rings like an alarm takes it; one that doesn't keeps it only on the same side (a
     * very low that is a low now): that is still the person's low.
     */
    fun next(now: AlarmsNow): AlarmPage {
        val last = alarm
        val main = now.up.firstOrNull { it.alarm } ?: now.up.firstOrNull { last == null || it.side() == last.side() }
        if (main != null) return Up(main, now.up.filter { it.kind != main.kind }.map { it.title })
        if (last == null) return this
        val quiet = now.quiet.firstOrNull { q -> q.reason != null && last.side().let { it != null && it == q.side() } }
        return when {
            quiet != null -> Quiet(last, quiet)
            now.calm -> Over(last)
            else -> Gone(last)
        }
    }
}

/** Whether this page is about something more pressing than [was]: a more severe alert, or one of another side. */
fun AlarmPage.outranks(was: AlarmPage): Boolean {
    val now = (this as? AlarmPage.Up)?.alarm ?: return false
    val before = was.alarm ?: return false
    if (now.kind == before.kind) return false
    return now.side() != before.side() || severity(now) > severity(before)
}

private fun severity(a: AlarmUp): Int = AlertKind.fromWire(a.kind)?.severity ?: 0

private fun AlarmUp.side(): Side? = AlertKind.fromWire(kind)?.side

private fun AlertQuietSide.side(): Side? = AlertKind.fromWire(kind)?.side
