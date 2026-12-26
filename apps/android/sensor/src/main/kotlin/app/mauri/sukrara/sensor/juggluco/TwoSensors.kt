// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.juggluco

import app.mauri.sukrara.core.model.SensorTiming

/**
 * One sensor's readings as the rule sees them: when each was taken ([times], s, oldest first, on a clock that never
 * jumps) and when the sensor was started ([startS], on the same clock).
 */
internal data class SensorSeen(
    val startS: Long,
    val times: List<Long>,
) {
    val last: Long get() = times.last()
}

/**
 * THE sensor whose readings count when a source reads two at once (#374; contracts/sensor/two-sensors.json, the Mac's
 * `TwoSensors` is the same). It is decided only here: [next].
 */
internal object TwoSensors {
    /** The one that counts has given nothing for this long: the other's turn, a minute before it would be said to have ended. */
    const val CHANGE_AFTER_S = SensorTiming.STOPPED_AFTER_S - 60

    /** The other gives readings alone for this long first: both may have been cut off, and the first come back seconds later. */
    const val SETTLE_S = 180L

    /** A longer gap between two readings starts another run (two readings of a 5-minute sensor and some slack). */
    const val RUN_GAP_S = 660L

    /**
     * Changed by itself, the other's readings count from this long after the first one's last: a trend never goes over
     * such a step (`TrendRate.MAX_STEP_S`), so the difference between two sensors is never an arrow.
     */
    const val HAND_OVER_S = 751L

    /** The sensor that counts at [now]: [counts] was until now (null = none known), [sensors] by name. */
    fun next(
        counts: String?,
        sensors: Map<String, SensorSeen>,
        now: Long,
    ): String? {
        val seen = sensors.filterValues { it.times.isNotEmpty() }
        val first = seen[counts]
        if (first != null && now - first.last < CHANGE_AFTER_S) return counts
        val giving = seen.filter { (name, s) -> name != counts && now - s.last <= SensorTiming.STOPPED_AFTER_S }
        val ready = if (first == null) giving else giving.filterValues { it.alone(first) }
        return ready.longest() ?: counts ?: seen.maxByOrNull { it.value.last }?.key
    }

    /** It began after [first] stopped, or went on without it: its unbroken readings since then span [SETTLE_S]. */
    private fun SensorSeen.alone(first: SensorSeen): Boolean {
        if (times.first() > first.last) return true
        var run = last
        for (t in times.asReversed()) if (run - t <= RUN_GAP_S) run = t else break
        return last - maxOf(run, first.last) >= SETTLE_S
    }

    /** The one started first. */
    private fun Map<String, SensorSeen>.longest(): String? = minByOrNull { it.value.startS }?.key
}
