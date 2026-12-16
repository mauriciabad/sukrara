// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.model.wake.SleepPoll

/**
 * How long a sleeping phone may leave the next call to a Nightscout site ([SleepPoll]). Awake, a reading that isn't there yet
 * is asked for again every 30 s; asleep it would come a whole wake-up later, each time, on a site that gets its readings late.
 * So a miss asks again after a minute, then two, and the next calls go [LATER_S] later, until the site is on time again.
 */
internal class SiteSleep {
    private var misses = 0
    private var laterS = 0L

    /** [planS] = the awake wait ([NsPoll]) after a call at [nowS] that knows [newest] and [previous]; the rest as [SleepPoll.waitS]. */
    fun waitS(
        planS: Long,
        nowS: Long,
        newest: Long?,
        previous: Long?,
        startedS: Long,
        failures: Int,
        low: Boolean,
    ): Long? {
        val quietS = nowS - maxOf(newest ?: 0, startedS)
        if (failures > 0 || newest == null) return SleepPoll.waitS(planS, quietS, failures)
        val cadence = previous?.let { (newest - it).coerceIn(NsPoll.MIN_CADENCE_S, NsPoll.MAX_CADENCE_S) } ?: NsPoll.MAX_CADENCE_S
        if (nowS - newest > cadence + NsPoll.UPLOAD_LAG_S) {
            misses++
            laterS = minOf(laterS + LATER_S, LATER_MAX_S)
            return SleepPoll.waitS(planS, quietS, misses, low)
        }
        if (misses == 0) laterS = maxOf(0, laterS - 1)
        misses = 0
        return SleepPoll.waitS(planS, quietS, low = low, stepS = cadence)?.plus(laterS)
    }

    companion object {
        const val LATER_S = 30L
        const val LATER_MAX_S = 90L
    }
}
