// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import app.mauri.sukrara.core.model.SensorPhase
import app.mauri.sukrara.core.model.SensorTiming
import kotlinx.serialization.Serializable

/**
 * What the source says now of its sensor's end (epoch s), as [SensorTiming.phase] reads it: [start] (0 = not said: every
 * reading is this sensor's), [end] ([Rules.NEVER] = none known), [endedAt] = when the source said that it ended (null = it
 * doesn't say; [Rules.NEVER] = it has ended, whatever came before) and [sourceStart] = when the source started, while no
 * reading has come since (null = long ago).
 */
data class SensorEndNow(
    val end: Long,
    val endedAt: Long? = null,
    val sourceStart: Long? = null,
    val start: Long = 0,
) {
    /** Since when nothing was heard of it: its [latest] reading, or the source's start (one ahead of the clock says nothing). */
    fun heard(
        latest: Long?,
        now: Long,
    ): Long? = listOfNotNull(latest, sourceStart?.takeIf { it <= now }).maxOrNull()

    fun phase(
        latest: Long?,
        now: Long,
    ): SensorPhase = SensorTiming.phase(start, start, end, latest, now, endedAt, sourceStart?.takeIf { it <= now })
}

/** What the notice does: ring once, show again without sound (a restart), or go. */
enum class SensorEndedEffect { RING, SHOW, CLEAR }

/** As saved: whether it rang (false = *Mute all* holds it) and whether the person swiped it away. */
@Serializable
data class SavedSensorEnded(
    val rang: Boolean,
    val seen: Boolean = false,
)

/**
 * THE rules of *Sensor ended* on a device that doesn't read the wearer's own sensor (SPEC §10; the Mac's SensorEndedNotice
 * the same): a follower's phone and every Mac. No data is quiet from the sensor's end on, so this one notice says that the
 * readings stopped. The phone that reads your own glucose has its own (`SensorEndNotifier`) and never runs this.
 */
class SensorEndedNotice(
    saved: SavedSensorEnded? = null,
) {
    private var up: SavedSensorEnded? = saved

    /** What to save, null = nothing up. */
    val state: SavedSensorEnded? get() = up

    /**
     * The rules at [now]: the source's [sensor] (null = it says nothing of it now, which changes nothing), its newest
     * reading's time ([latest]), whether the notice and the alerts are on, and this device's Mute all ([muteAllUntil], 0 =
     * off).
     */
    fun evaluate(
        sensor: SensorEndNow?,
        latest: Long?,
        on: Boolean,
        muteAllUntil: Long,
        now: Long,
    ): SensorEndedEffect? {
        if (!on) return end()
        val was = up
        val phase = sensor?.phase(latest, now)
        // another sensor
        if (phase == SensorPhase.ACTIVE || phase == SensorPhase.WARMING) return end()
        // a reading of now: it still sends, whatever the source says of it. The hub's reading comes before its sensor, and a
        // wearer's phone with 0.26.0 says *ended* at the planned end
        if (latest != null && now - latest <= SensorTiming.STOPPED_AFTER_S) return end()
        if (phase == SensorPhase.ENDED) {
            val muted = muteAllUntil > now
            if (was == null) {
                val heard = sensor.heard(latest, now)
                if (heard != null && now - heard <= SensorTiming.STOPPED_AFTER_S) return null
                val ended = listOfNotNull(sensor.end.takeIf { it in 1..now }, latest).maxOrNull()
                if (ended == null || now - ended > RECENT_S) return null
                up = SavedSensorEnded(rang = !muted)
                return if (muted) null else SensorEndedEffect.RING
            }
            val rings = !was.rang && !muted
            up = was.copy(rang = was.rang || rings)
            return if (rings) SensorEndedEffect.RING else null
        }
        return null
    }

    /** The person swiped or clicked it away: it stays away until it rings again. */
    fun seen() {
        up = up?.copy(seen = true)
    }

    /** After a restart: what is up shows again without sound, unless it was swiped away. */
    fun resume(): SensorEndedEffect? = SensorEndedEffect.SHOW.takeIf { up?.let { it.rang && !it.seen } == true }

    /** Another person's readings, or none any more. */
    fun clear(): SensorEndedEffect? = end()

    /** When to evaluate again without a new input: when the readings will have stopped, or Mute all's end; null = never. */
    fun nextCheckAt(
        sensor: SensorEndNow?,
        latest: Long?,
        muteAllUntil: Long,
        now: Long,
    ): Long? {
        up?.let { return muteAllUntil.takeIf { until -> !it.rang && until > now && until != Rules.NEVER } }
        if (sensor == null || sensor.end == Rules.NEVER) return null
        val stopped = sensor.heard(latest, now)?.let { it + SensorTiming.STOPPED_AFTER_S + 1 } ?: 0
        // said to have ended, its planned end doesn't count
        return maxOf(sensor.end.takeIf { sensor.endedAt == null } ?: 0, stopped).takeIf { it > now }
    }

    private fun end(): SensorEndedEffect? {
        val was = up
        up = null
        return SensorEndedEffect.CLEAR.takeIf { was?.rang == true }
    }

    companion object {
        /** Told at most this long after it ended (s), as the wearer's own notice: not days later, to who follows since today. */
        const val RECENT_S = 12 * 3600L
    }
}
