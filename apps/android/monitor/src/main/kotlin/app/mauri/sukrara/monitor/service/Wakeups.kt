// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.service

import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.graph.Freshness
import app.mauri.sukrara.graph.cardInfo
import app.mauri.sukrara.graph.sensorNextChangeAt
import java.time.Duration
import java.time.Instant

/** The two alarms of the monitor (AlarmManager in the app, a fake in tests). */
interface Alarms {
    /** One wake-up [after] from now on the monotonic clock, exact when allowed, replacing the previous one. */
    fun scheduleHealthCheck(after: Duration)

    /** One non-waking alarm at [at] (wall clock), replacing the previous one; null cancels it. */
    fun scheduleFreshnessStep(at: Instant?)
}

/**
 * The health check: every [INTERVAL] a wake-up asks the starter to (re)start the service, so a service Android killed
 * comes back even when nothing else happens (no reading, no app open). Rescheduled on every fire, boot, update and
 * time change; the alarm is on the monotonic clock, so a clock change never pushes it away. It never evaluates
 * alerts: the alert check runs on its own alarm without the service and calls the starter too.
 */
class HealthCheck(
    private val alarms: Alarms,
    private val starter: MonitorStarter,
    /**
     * What else waits for something while no service runs: a request to follow someone, asked beside a source with nothing left to
     * read (#392). The phone stays awake until it returns.
     */
    private val waiting: suspend () -> Unit = {},
) {
    fun schedule() = alarms.scheduleHealthCheck(INTERVAL)

    suspend fun onFire(): StartResult {
        schedule()
        return starter.start(StartReason.HealthCheck).also { waiting() }
    }

    companion object {
        val INTERVAL: Duration = Duration.ofMinutes(15)
    }
}

/**
 * Redraws the glucose surfaces when the latest reading crosses one of the renderer's freshness steps without a new
 * reading (time shown at 90 s, struck through at 5 min, "no readings since" at 20 min, graph gone at 3 h), or the
 * sensor one of its own (#226: each minute of a warm-up, *Almost ready*, the end: `sensorNextChangeAt`). One
 * non-waking alarm; none while nothing will change.
 */
class FreshnessTicker(
    private val alarms: Alarms,
) {
    private var planned: Instant? = null

    /**
     * Arms the alarm for the latest reading at [latest] (old from [staleS]) and the [sensor], seen at [now]; [pump] = the
     * pump card's own next step ([app.mauri.sukrara.graph.PumpCard.nextChangeAt]), folded into the same one alarm.
     */
    @Synchronized
    fun plan(
        latest: Instant?,
        now: Instant,
        sensor: SensorState = SensorState.None,
        staleS: Long? = null,
        pump: Instant? = null,
    ) {
        val at = listOfNotNull(nextStep(latest, now, sensor, staleS), pump?.takeIf { it > now }).minOrNull()
        if (at == planned) return
        planned = at
        alarms.scheduleFreshnessStep(at)
    }

    /** The step came: forget it so the next [plan] arms the following one. */
    @Synchronized
    fun fired() {
        planned = null
    }

    companion object {
        /** The renderer's next step after [now] for a reading at [latest] (old from [staleS]) and the [sensor]; null = none. */
        fun nextStep(
            latest: Instant?,
            now: Instant,
            sensor: SensorState = SensorState.None,
            staleS: Long? = null,
        ): Instant? {
            val l = latest?.epochSecond
            val n = now.epochSecond
            return listOfNotNull(Freshness.nextChangeAt(l, n, staleS), sensorNextChangeAt(sensor.cardInfo(), l, n))
                .minOrNull()
                ?.let(Instant::ofEpochSecond)
        }
    }
}
