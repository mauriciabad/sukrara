// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.wake

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.platform.durationBetween
import app.mauri.sukrara.core.platform.seconds

/**
 * How long a sleeping phone may leave an internet source's next call ([Wakes]), in seconds from now; awake, the source's own
 * plan (poll.json) stands. Always at least that plan, so a source is never asked more often than an awake phone asks it.
 *
 * - Every [EVERY_S]: what a 5-minute sensor gives, also from a source with a reading a minute (12 wake-ups an hour, not 60).
 * - [LOW_S] while the glucose is at, or could reach, the person's highest low limit before the next call: the alert that
 *   can't wait.
 * - After a failure [FAILED_S] by their number in a row: a first failure is often the Wi-Fi coming back as the phone wakes.
 * - Nothing new for [QUIET_S], failing or not: every [RARE_S], as rarely as monitoring's own health check, which then
 *   rides along. *No data* has rung by then, on its own alarm.
 */
object SleepPoll {
    const val EVERY_S = 300L
    const val LOW_S = 120L
    val FAILED_S = listOf(60L, 120L, 300L)
    const val QUIET_S = 3600L
    const val RARE_S = 900L

    /** The glucose counts as near a low this close above the limit, or this many minutes of its fall away from it. */
    const val NEAR_MGDL = 10
    const val FALL_MIN = 5

    private const val FALL_FROM_S = 240L
    private const val FALL_OVER_S = 900L

    /** A reading older than this says nothing about now. */
    const val FRESH_S = 900L

    /**
     * [planS] = the source's own wait; [quietS] = how long ago its newest reading was, or since it was first asked; [failures]
     * in a row; [low] = [near]. [stepS]: the source has something new only every so often, on its plan's beat (a call off it
     * would find nothing new): the wait grows by whole steps. Null stays null: only the person acts.
     */
    fun waitS(
        planS: Long?,
        quietS: Long,
        failures: Int = 0,
        low: Boolean = false,
        stepS: Long = 1,
    ): Long? {
        planS ?: return null
        val least =
            when {
                quietS >= QUIET_S -> RARE_S
                failures > 0 -> FAILED_S[(failures - 1).coerceAtMost(FAILED_S.size - 1)]
                low && quietS < FRESH_S -> LOW_S
                else -> EVERY_S
            }
        if (planS >= least) return planS
        // the last step that isn't past it; at least one
        return planS + (least - planS) / stepS * stepS
    }

    /**
     * Whether a low could be due before the next call: the newest of [readings] near the low [limit] (mg/dL, null = no low
     * alert is on), or falling to it as fast as since the reading [FALL_MIN] minutes or more before it.
     */
    fun near(
        readings: List<Reading>,
        limit: Int?,
    ): Boolean {
        val newest = readings.maxByOrNull { it.t } ?: return false
        limit ?: return false
        val before =
            readings
                .filter { durationBetween(it.t, newest.t).seconds in FALL_FROM_S..FALL_OVER_S }
                .maxByOrNull { it.t }
        val fall =
            before?.let { (it.mgdl - newest.mgdl) * 60.0 / durationBetween(it.t, newest.t).seconds }?.coerceAtLeast(0.0) ?: 0.0
        return newest.mgdl - fall * FALL_MIN <= limit + NEAR_MGDL
    }
}
