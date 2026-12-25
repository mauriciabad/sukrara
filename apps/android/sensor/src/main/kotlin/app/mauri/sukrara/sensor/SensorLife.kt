// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor

import app.mauri.sukrara.core.model.SensorPhase
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SensorTiming
import java.time.Instant

/**
 * What is known about the current sensor (unix seconds): its start, end and when the first reading is due, and the
 * wear length it was given ([wearMin], minutes; kept when the end moves earlier: a sensor that ended early).
 */
data class SensorInfo(
    val serial: String,
    val startEpoch: Long,
    val endEpoch: Long,
    val warmupEndEpoch: Long,
    val wearMin: Int = ((endEpoch - startEpoch) / 60).toInt(),
    /** When this phone scanned a Libre 3 last, to start it or to take it (0 = not known, or not scanned). */
    val scannedEpoch: Long = 0,
)

/**
 * The sensor's life from its start, wear length and warm-up. The card's badge, ring and label helpers are drawn by the
 * graph renderer (`:core:graph`); this is only the state the hub needs, by the one warm-up rule ([SensorTiming]).
 */
object SensorLife {
    val DEFAULT_WEAR_MIN: Int = SensorProfile.Libre3.wearMin
    val DEFAULT_WARMUP_MIN: Int = SensorProfile.Libre3.warmupMin

    /** From the sensor's start, wear length and warm-up in minutes (0 or less = the Libre 3 defaults). */
    fun fromStart(serial: String, startEpoch: Long, wearMin: Int, warmupMin: Int = 0): SensorInfo =
        SensorInfo(
            serial,
            startEpoch,
            startEpoch + 60L * (if (wearMin > 0) wearMin else DEFAULT_WEAR_MIN),
            startEpoch + 60L * (if (warmupMin > 0) warmupMin else DEFAULT_WARMUP_MIN),
        )

    /**
     * Warming up: started, no reading since its start ([latestT] = newest reading's time, null = none) and not more than
     * [SensorTiming.WARMUP_GRACE_S] past the warm-up's end.
     */
    fun warming(info: SensorInfo, latestT: Long?, now: Long): Boolean =
        SensorTiming.warming(info.startEpoch, info.warmupEndEpoch, latestT, now)

    /**
     * The hub's sensor state for a running sensor at [now] ([SensorTiming.phase]); [endedAt] = when the sensor itself said
     * it ended (epoch s, null = it hasn't). Without that it is never [SensorState.Ended]: no reading of this run says nothing
     * about the ones before, so the hub decides it from the stored readings.
     */
    fun state(info: SensorInfo, latestT: Long?, now: Long, endedAt: Long? = null): SensorState {
        val end = Instant.ofEpochSecond(info.endEpoch)
        return when (SensorTiming.phase(info.startEpoch, info.warmupEndEpoch, info.endEpoch, latestT, now, endedAt)) {
            SensorPhase.WARMING -> SensorState.WarmingUp(Instant.ofEpochSecond(info.warmupEndEpoch), info.serial)
            SensorPhase.ACTIVE -> SensorState.Active(end, info.serial)
            SensorPhase.PAST_END -> SensorState.PastEnd(end, info.serial)
            SensorPhase.ENDED -> if (endedAt != null) SensorState.Ended else SensorState.PastEnd(end, info.serial)
        }
    }
}
