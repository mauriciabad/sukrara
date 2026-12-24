// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import java.time.Instant

/** What a sensor is doing (#343, contracts/sensor/life.json `phases`): [PAST_END] = past its end, its readings still come. */
enum class SensorPhase { WARMING, ACTIVE, PAST_END, ENDED }

/**
 * THE sensor-life numbers on Android: the card's badge and warm-up (`:core:graph` SensorLife), the alert engine's quiet
 * `no_data` (`:core:alerts` SensorWindow) and the sensor source (`:sensor` SensorLife) all decide with these, so the badge
 * and the alerts never disagree about a warm-up. The Mac's `SukraraCore` SensorTiming has the same numbers; both apps'
 * tests check them against contracts/sensor/life.json.
 */
object SensorTiming {
    /** The warm-up state lasts until the first reading, at most this long past the warm-up's end (s). */
    const val WARMUP_GRACE_S = 15 * 60L

    /** The warm-up when the sensor doesn't say (minutes). */
    const val DEFAULT_WARMUP_MIN = 60

    /**
     * The warm-up for *No data* when the source says only that the sensor warms up, not until when (minutes): 2 h, the
     * longest there is (a Guardian 4's, a Simplera's). MiniMed Mobile's notification is the one that does (#344).
     */
    const val SAID_WARMUP_MIN = 120

    /** The wear length when the sensor doesn't say (minutes): 15 days. */
    const val DEFAULT_WEAR_MIN = 15 * 24 * 60

    /** A sensor past its end has ended once its newest reading is older than this (s): the age from which it no longer alerts. */
    const val STOPPED_AFTER_S = 15 * 60L

    /**
     * Warming up at [now] (epoch s): the sensor started ([startS]), no reading since its start ([latestT] = the newest
     * reading's time, null = none) and not more than [WARMUP_GRACE_S] past the warm-up's end ([warmupEndS]).
     */
    fun warming(
        startS: Long,
        warmupEndS: Long,
        latestT: Long?,
        now: Long,
    ): Boolean = now >= startS && now < warmupEndS + WARMUP_GRACE_S && (latestT == null || latestT < startS)

    /**
     * The sensor's phase at [now] (all epoch s): it ends when its readings stop, not at its end. [latestT] = the newest
     * reading's time (one from before [startS] is the sensor's before); [endedAtS] = when the source said it ended (null =
     * it doesn't say), true until a newer reading comes. Without that, from [endS] on it is past its end while the newest
     * reading is at most [STOPPED_AFTER_S] old. [sourceStartS] = when the source started: no reading since is no news of
     * the sensor, so its readings get the same time from there to come (null = it has long been running). [shownUntilS] = until
     * when the source's word that its app still shows the last reading's number is believed (null = none): it only delays the
     * end, never a reading (contracts/alerts/SPEC.md §10).
     */
    fun phase(
        startS: Long,
        warmupEndS: Long,
        endS: Long,
        latestT: Long?,
        now: Long,
        endedAtS: Long? = null,
        sourceStartS: Long? = null,
        shownUntilS: Long? = null,
    ): SensorPhase {
        val newest = latestT?.takeIf { it >= startS }
        val heard = listOfNotNull(newest, sourceStartS).maxOrNull()
        return when {
            endedAtS != null && (newest == null || newest <= endedAtS) -> SensorPhase.ENDED
            now < endS -> if (warming(startS, warmupEndS, latestT, now)) SensorPhase.WARMING else SensorPhase.ACTIVE
            heard != null && now - heard <= STOPPED_AFTER_S -> SensorPhase.PAST_END
            shownUntilS != null && now < shownUntilS -> SensorPhase.PAST_END
            else -> SensorPhase.ENDED
        }
    }
}

/**
 * This state of a source at [nowS] with the newest reading at [latestS]: THE end rule ([SensorTiming.phase]) for a sensor
 * whose end is known, whatever source says it and however rarely that source speaks. What the source itself says
 * (ended, warming up, a step for the person) stays. [sourceStartS] = when the source started, [shownUntilS] = until when its app's
 * word that the last number still shows delays the end ([SensorTiming.phase]).
 */
fun SensorState.at(
    latestS: Long?,
    nowS: Long,
    sourceStartS: Long? = null,
    shownUntilS: Long? = shownUntil?.epochSecond,
): SensorState {
    val end = endsAt?.epochSecond ?: return this
    val id = (this as? SensorState.Active)?.id ?: (this as? SensorState.PastEnd)?.id
    val start = end - SensorTiming.DEFAULT_WEAR_MIN * 60L
    val unheard = unheardSince(latestS, nowS, sourceStartS)
    val shown = shownUntilS?.takeIf { it > nowS }?.let(Instant::ofEpochSecond)
    return when (SensorTiming.phase(start, start, end, latestS, nowS, sourceStartS = unheard, shownUntilS = shownUntilS)) {
        SensorPhase.WARMING, SensorPhase.ACTIVE -> SensorState.Active(Instant.ofEpochSecond(end), id, shown)
        SensorPhase.PAST_END -> SensorState.PastEnd(Instant.ofEpochSecond(end), id, unheard?.let(Instant::ofEpochSecond), shown)
        SensorPhase.ENDED -> SensorState.Ended
    }
}

/** When [at] next answers something else without a new reading: the end, then its readings too old; null = never. */
fun SensorState.nextPhaseAt(
    latestS: Long?,
    nowS: Long,
    sourceStartS: Long? = null,
    shownUntilS: Long? = shownUntil?.epochSecond,
): Long? {
    val end = endsAt?.epochSecond ?: return null
    if (nowS < end) return end
    val heard = listOfNotNull(latestS, unheardSince(latestS, nowS, sourceStartS)).maxOrNull()
    return listOfNotNull(heard?.let { it + SensorTiming.STOPPED_AFTER_S + 1 }, shownUntilS).maxOrNull()?.takeIf { it > nowS }
}

/** [sourceStartS] while no reading has come since and one still may, else null (also one ahead of a clock set back). */
private fun unheardSince(
    latestS: Long?,
    nowS: Long,
    sourceStartS: Long?,
): Long? = sourceStartS?.takeIf { (latestS == null || latestS < it) && nowS - it in 0..SensorTiming.STOPPED_AFTER_S }
