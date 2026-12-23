// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor

import kotlin.math.abs

/**
 * When the sensor started, on the phone's clock as it runs now: THE time base of everything a sensor counts from its
 * start (#357, #358). A sensor has no date, only a count of the minutes or seconds it has run, so a value's time is this
 * start plus its count, and a start worked out before the phone's clock was changed puts every value in the wrong place.
 *
 * - The clock changed while the app runs: the start moves with it, by what the monotonic clock shows ([follow]).
 * - The clock changed while the app was closed, the phone was off, or before the sensor was started: the sensor's own
 *   count puts it right ([says], [measured], [answered]).
 *
 * A start that is right within the count's own coarseness stays, so a value sent again keeps its time. Every new one is
 * told once ([moved]), to be saved: the sensor's life counts from it too. A time zone or daylight saving moves nothing.
 */
internal class SensorStart(
    /** As saved with the pairing (epoch s, 0 = not known yet), maybe on the clock from before a change. */
    saved: Long,
    private val clockMs: () -> Long,
    /** The clock that runs on through the phone's sleep and never jumps (ms, `SystemClock.elapsedRealtime`). */
    private val elapsedMs: () -> Long,
    private val moved: (Long) -> Unit,
) {
    private var start: Long? = saved.takeIf { it > 0 }

    /** The phone's clock minus the monotonic one (ms) when [start] was last right. */
    private var offset = clockMs() - elapsedMs()

    /** The last answer's count ([answered]), and when it came (monotonic ms). */
    private var last: Pair<Long, Long>? = null

    /** The sensor's start (epoch s), null until the sensor said how long it has run. */
    val epochS: Long?
        get() {
            follow()
            return start
        }

    /**
     * The sensor says that it has run for [ageS] now. [lateS]: how much longer it may have (a count in whole minutes, a
     * message on its way); [earlyS]: how much less. The start known stays while it fits.
     */
    fun says(
        ageS: Long,
        lateS: Long = 0,
        earlyS: Long = JITTER_S,
    ): Long {
        follow()
        val latest = clockMs() / 1000 - ageS
        return start?.takeIf { it in latest - lateS - JITTER_S..latest + earlyS } ?: set(latest)
    }

    /**
     * A value the sensor measured [ageS] after its start, maybe a while ago (a stored one): the start known stays, unless the
     * value would come before it was measured ([earlyS] = by more than this), so the clock was set back.
     */
    fun measured(
        ageS: Long,
        earlyS: Long = JITTER_S,
    ): Long {
        follow()
        val latest = clockMs() / 1000 - ageS
        return start?.takeIf { it <= latest + earlyS } ?: set(latest)
    }

    /**
     * The value of a sensor that answers every question with its last one, [ageS] after its start; [polled] = this phone's
     * question, not something overheard. Null = its time can't be told yet: it doesn't fit the start known, and either the
     * clock was changed while nobody looked or the sensor sent an old value again, which must never pass for a new one. The
     * next answer with a later value settles it: that one wasn't there the last time, so it is no older than that.
     */
    fun answered(
        ageS: Long,
        polled: Boolean,
    ): Long? {
        follow()
        val latest = clockMs() / 1000 - ageS
        val at = elapsedMs()
        val before = last
        if (polled) last = ageS to at
        val known = start ?: return set(latest)
        val waitedS = if (polled && before != null && ageS > before.first) (at - before.second) / 1000 else null
        return when {
            known in latest - (waitedS ?: MINUTE_S) - JITTER_S..latest + JITTER_S -> known
            waitedS != null -> set(latest)
            else -> null
        }
    }

    /** The phone's clock was changed since the last look (more than a small correction): the start goes with it. */
    private fun follow() {
        val now = clockMs() - elapsedMs()
        val byS = (now - offset) / 1000
        if (abs(byS) <= JITTER_S) return
        offset = now
        start?.let { set(it + byS) }
    }

    private fun set(epochS: Long): Long {
        start = epochS
        offset = clockMs() - elapsedMs()
        moved(epochS)
        return epochS
    }

    companion object {
        /** Off by this much (s) is the same start: the network's small corrections, a message's way to the phone. */
        const val JITTER_S = 30L
        private const val MINUTE_S = 60L
    }
}
