// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.debug

import android.content.Context
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import java.time.Duration
import java.time.Instant
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Debug builds only (emulator screenshots and QA): a made-up wearer source, switched on with the DebugFakes command
 * `SYNTHETIC`. One reading a minute (or every [everyMinutes]: a 5-minute source like MiniMed's) on a 3-hour sine between
 * 45 and 215 mg/dL (very low to high), with a 3-day backfill (or [backfillHours]: a new source's first days). Bluetooth off pauses it (Interrupted) like a real sensor; [frozen] stops new readings so the stale states
 * can be shot by moving the emulator's clock.
 */
class SyntheticSource(
    private val clock: Clock,
    /** Minutes added to the time before it goes into the curve (puts a low or a high "now" for a screenshot). */
    private val shiftMinutes: Long,
    private val frozen: () -> Boolean,
    /** When the made-up sensor ends (the sensor-end warning and countdown can be shot with a near end). */
    private val endsAt: Instant = clock.now() + Duration.ofDays(10),
    /** While set and ahead, the made-up sensor warms up until then: no readings, the warm-up countdown shows. */
    private val readyAt: Instant? = null,
    /** Minutes after [readyAt] until the first reading (*Waiting for the first reading*, past 15 the give-up). */
    private val lateMinutes: Long = 0,
    /** Minutes between readings (1 = a sensor read here; 5 = MiniMed's notification, CareLink). */
    private val everyMinutes: Long = 1,
    /** Hours of readings before now at the start. */
    private val backfillHours: Long = BACKFILL_MINUTES / 60,
    /** A flat value instead of the curve (mg/dL; 0 = the curve): a high that stays, for the unexplained-high checklist. */
    private val level: Int = 0,
) : ReadingSource {
    private fun at(t: Instant): Reading = if (level > 0) Reading(t, level, 0.0, ID) else reading(t, shiftMinutes)

    private val bluetooth = MutableStateFlow(true)

    /** Each made-up sensor is a new one (a second `SYNTHETIC` replaces it, like a new sensor). */
    private val id = "synthetic-${clock.now().toEpochMilli()}"
    private val mutableStatus = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)
    private val mutableSensor =
        MutableStateFlow(
            if (readyAt != null && readyAt.isAfter(clock.now())) {
                SensorState.WarmingUp(readyAt, id)
            } else {
                SensorState.Active(endsAt = endsAt, id = id)
            },
        )

    override val sensor: StateFlow<SensorState> = mutableSensor.asStateFlow()

    override val status: StateFlow<SourceStatus> = mutableStatus.asStateFlow()

    override val readings: Flow<List<Reading>> =
        flow {
            // a warming-up sensor sends nothing until it's ready (like a real one), then starts without a backfill
            val ready = readyAt?.takeIf { mutableSensor.value is SensorState.WarmingUp }
            if (ready != null) {
                delay(Duration.between(clock.now(), ready.plusSeconds(lateMinutes * 60)).toMillis().coerceAtLeast(0))
                mutableSensor.value = SensorState.Active(endsAt = endsAt, id = id)
            }
            var last = clock.now().truncatedTo(java.time.temporal.ChronoUnit.MINUTES)
            val back = if (ready != null) 0L else backfillHours * 60
            emit((back downTo 0 step everyMinutes).map { at(last - Duration.ofMinutes(it)) })
            mutableStatus.value = SourceStatus.Live(last)
            while (true) {
                val next = last + Duration.ofMinutes(everyMinutes)
                delay(Duration.between(clock.now(), next).toMillis().coerceAtLeast(0))
                last = next
                if (bluetooth.value && !frozen()) {
                    emit(listOf(at(next)))
                    mutableStatus.value = SourceStatus.Live(next)
                } else if (mutableStatus.value is SourceStatus.Live) {
                    mutableStatus.value = SourceStatus.Interrupted(next)
                }
            }
        }

    override fun onBluetoothOn() {
        bluetooth.value = true
    }

    override fun onBluetoothOff() {
        bluetooth.value = false
    }

    companion object {
        val ID = SourceId("synthetic")

        // three days, so the 1-day and 7-day rings (they need a quarter of their window) show on every card
        private const val BACKFILL_MINUTES = 3 * 1440L
        private const val PERIOD_MINUTES = 180.0
        private const val MIDDLE = 130.0
        private const val AMPLITUDE = 85.0
        private const val PREFS = "debug-fakes"
        private const val KEY_ON = "synthetic"
        private const val KEY_FROZEN = "syntheticFrozen"
        private const val KEY_SHIFT = "syntheticShift"
        private const val KEY_ENDS_AT = "syntheticEndsAt"
        private const val KEY_READY_AT = "syntheticReadyAt"
        private const val KEY_EVERY = "syntheticEvery"
        private const val KEY_HOURS = "syntheticHours"
        private const val KEY_LEVEL = "syntheticLevel"
        private const val KEY_LATE = "late"

        /** The curve's lowest point is this many minutes into its cycle. */
        const val TROUGH_MINUTE = 135

        fun reading(
            t: Instant,
            shiftMinutes: Long = 0,
        ): Reading {
            val phase = 2 * PI * (t.epochSecond / 60.0 + shiftMinutes) / PERIOD_MINUTES
            val rate = AMPLITUDE * 2 * PI / PERIOD_MINUTES * cos(phase)
            return Reading(t, (MIDDLE + AMPLITUDE * sin(phase)).roundToInt(), rate, ID)
        }

        fun isOn(context: Context) = prefs(context).getBoolean(KEY_ON, false)

        fun isFrozen(context: Context) = prefs(context).getBoolean(KEY_FROZEN, false)

        fun shift(context: Context) = prefs(context).getLong(KEY_SHIFT, 0)

        /** The made-up sensor's end, or null = 10 days from when the source starts. */
        fun endsAt(context: Context): Instant? = prefs(context).getLong(KEY_ENDS_AT, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)

        /** Minutes between readings (`every`, default 1). */
        fun every(context: Context): Long = prefs(context).getLong(KEY_EVERY, 1).coerceIn(1, 15)

        /** A flat value instead of the curve (`level`, mg/dL; 0 = the curve). */
        fun level(context: Context): Int = prefs(context).getInt(KEY_LEVEL, 0)

        /** Hours of backfill (`hours`, default three days). */
        fun hours(context: Context): Long = prefs(context).getLong(KEY_HOURS, BACKFILL_MINUTES / 60).coerceIn(0, 90 * 24)

        /** The made-up sensor's warm-up end, or null = no warm-up. */
        fun readyAt(context: Context): Instant? = prefs(context).getLong(KEY_READY_AT, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)

        /** Minutes the first reading comes after the warm-up's end (`lateMin`, default 0). */
        fun late(context: Context): Long = prefs(context).getLong(KEY_LATE, 0).coerceIn(0, 60)

        /** The shift that puts [now] at [cycleMinute] of the curve's 180-minute cycle (135 = the lowest point). */
        fun shiftFor(
            now: Instant,
            cycleMinute: Int,
        ): Long = Math.floorMod(cycleMinute - now.epochSecond / 60, PERIOD_MINUTES.toLong())

        fun set(
            context: Context,
            on: Boolean,
            frozen: Boolean,
            shift: Long,
            endsAt: Instant?,
            readyAt: Instant? = null,
            every: Long = 1,
            hours: Long = BACKFILL_MINUTES / 60,
            level: Int = 0,
            late: Long = 0,
        ) = prefs(context)
            .edit()
            .putInt(KEY_LEVEL, level)
            .putLong(KEY_LATE, late)
            .putLong(KEY_EVERY, every)
            .putLong(KEY_HOURS, hours)
            .putBoolean(KEY_ON, on)
            .putBoolean(KEY_FROZEN, frozen)
            .putLong(KEY_SHIFT, shift)
            .putLong(KEY_ENDS_AT, endsAt?.toEpochMilli() ?: 0)
            .putLong(KEY_READY_AT, readyAt?.toEpochMilli() ?: 0)
            .commit()

        /** Device-protected: the made-up sensor replaces the real one before the first unlock after a restart too (#160). */
        private fun prefs(
            context: Context,
        ) = context.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }
}
