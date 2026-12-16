// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.ModeBy
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpBolus
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpRate
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SuspendWhy
import app.mauri.sukrara.graph.stats.GlucosePoint
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * The made-up pump day of the settings' examples ([ExampleCard]) and the chart's goldens (synthetic only; the design prototype's `PumpDay`, as the debug builds'
 * SyntheticPump makes it): a dose-only 780G-like pump, now = the day's 19:00 ([NOW]); auto basal held when
 * glucose 25 min ahead is under 100, the set changed at 12:30 (delivery off 12:26-12:34), a Temp Target 150 16:00-17:45
 * with a pause 16:40-17:15, meals with boluses at 08:05, 13:55 and 18:52. [states] add a state on the last minutes.
 */
internal object PumpDayScene {
    /** A pump user's settings: the pump defaults took every treatment's mute line off ([GraphSettings.choosePump]). */
    val CONFIG = GraphConfig(marks = GraphSettings.pumpMarks(MarkShow.DEFAULT, pump = true))

    private const val MIN = 60L
    private const val H = 3600L
    const val NOW = 1_761_591_600L // 2025-10-27 19:00 UTC
    private val midnight = NOW - 19 * H

    private fun hm(
        h: Int,
        m: Int = 0,
    ) = h * H + m * MIN

    private fun gl(s: Double): Double {
        val t = s / 60

        fun b(
            c: Long,
            w: Double,
            a: Double,
        ) = a * exp(-Math.pow((t - c / 60.0) / w, 2.0))
        return 112 + b(hm(9, 5), 40.0, 82.0) + b(hm(9, 50), 30.0, 20.0) - b(hm(11, 30), 22.0, 46.0) +
            b(hm(14, 55), 45.0, 92.0) + b(hm(16), 30.0, 18.0) - b(hm(18, 10), 35.0, 14.0) + 3 * sin(t / 7) + 2 * sin(t / 13)
    }

    private fun frac(
        m: Double,
        td: Double,
        tp: Double,
    ): Double {
        if (m <= 0) return 1.0
        if (m >= td) return 0.0
        val tau = tp * (1 - tp / td) / (1 - 2 * tp / td)
        val a = 2 * tau / td
        val s = 1 / (1 - a + (1 + a) * exp(-td / tau))
        return 1 - s * (1 - a) * ((m * m / (tau * td * (1 - a)) - m / tau - 1) * exp(-m / tau) + 1)
    }

    private fun round(
        x: Double,
        step: Double,
    ) = (x / step).roundToLong() * step

    /** The glucose readings of the day up to now, every 5 min. */
    fun readings(): List<GlucosePoint> =
        (0..(19 * 12)).map { i ->
            val t = midnight + i * 300L
            GlucosePoint(t, gl((t - midnight).toDouble()).roundToInt(), if (t == NOW) 0.4 else null)
        }

    /** The hub's state at now with [states] on top (holding, pause, stopped, less, more, limited, temp, sleep, extended). */
    fun state(states: Set<String> = emptySet()): PumpState {
        val meals = listOf(hm(8, 5) to 5.2, hm(13, 55) to 6.5, hm(18, 52) to 6.0).map { (s, u) -> midnight + s to u }
        val doses = ArrayList<AutoDose>()
        val deliveries = ArrayList<Pair<Long, Double>>(meals)
        val first = midnight - 3 * H
        var t = first
        while (t <= NOW) {
            val s = t - midnight
            val p = gl((s + 25 * MIN).toDouble())
            val off = (s >= hm(16, 40) && s < hm(17, 15)) || (s >= hm(12, 26) && s < hm(12, 34))
            val target = s >= hm(16) && s < hm(17, 45)
            val since = meals.filter { it.first <= t }.minOfOrNull { (t - it.first) / MIN } ?: 999
            val r = if (off || p < 100) 0.0 else (0.45 + (p - 120) * 0.006).coerceIn(0.3, 0.9) * (if (target) 0.6 else 1.0)
            val u = round(r / 12, 0.025)
            if (u > 0) doses += AutoDose(t, u, bolus = false)
            val a = round(if (since < 30 || off || target) 0.0 else ((p - 150) * 0.0065).coerceIn(0.0, 0.45), 0.025)
            if (a >= 0.05) doses += AutoDose(t, a, bolus = true)
            deliveries += t to u + (if (a >= 0.05) a else 0.0)
            t += 300
        }
        val intervals =
            mutableListOf(
                DeliveryInterval(DeliveryKind.Suspended, midnight + hm(12, 26), midnight + hm(12, 34), why = SuspendWhy.Person),
                DeliveryInterval(DeliveryKind.Suspended, midnight + hm(16, 40), midnight + hm(17, 15), why = SuspendWhy.Person),
            )
        val modes =
            mutableListOf(
                PumpMode(
                    "less",
                    ModeKind.Less,
                    "Temp Target",
                    150.0,
                    start = midnight + hm(16),
                    expectedEnd = midnight + hm(17, 45),
                    end =
                        midnight + hm(17, 45),
                ),
                PumpMode("pause", ModeKind.Pause, "Pause", start = midnight + hm(16, 40), end = midnight + hm(17, 15)),
            )
        var status =
            PumpStatus(
                t = NOW,
                automation = PumpAutomation(Automation.Automatic, "SmartGuard", first, NOW),
                delivery = PumpDeliveryNow(DeliveryKind.Automated, t = NOW),
            )

        fun quiet(from: Long) = doses.removeAll { it.t > from }
        for (s in states) {
            when (s) {
                "holding" -> {
                    quiet(NOW - 25 * MIN)
                }

                "pause" -> {
                    quiet(NOW - 20 * MIN)
                    intervals +=
                        DeliveryInterval(DeliveryKind.Suspended, NOW - 20 * MIN, why = SuspendWhy.Person, expectedEnd = NOW + 40 * MIN)
                    modes += PumpMode("p", ModeKind.Pause, start = NOW - 20 * MIN, expectedEnd = NOW + 40 * MIN)
                }

                "stopped" -> {
                    quiet(NOW - 15 * MIN)
                    intervals += DeliveryInterval(DeliveryKind.Suspended, NOW - 15 * MIN, why = SuspendWhy.Fault)
                    modes += PumpMode("s", ModeKind.Stopped, start = NOW - 15 * MIN, by = ModeBy.Pump)
                }

                "over" -> {
                    quiet(NOW - 40 * MIN)
                    intervals +=
                        DeliveryInterval(DeliveryKind.Suspended, NOW - 40 * MIN, why = SuspendWhy.Person, expectedEnd = NOW - 15 * MIN)
                    modes += PumpMode("o", ModeKind.Pause, start = NOW - 40 * MIN, expectedEnd = NOW - 15 * MIN)
                }

                "less" -> {
                    modes += PumpMode("l", ModeKind.Less, start = NOW - 30 * MIN, expectedEnd = NOW + 90 * MIN)
                }

                "more" -> {
                    modes += PumpMode("m", ModeKind.More, percent = 135.0, start = NOW - 40 * MIN, expectedEnd = NOW + 50 * MIN)
                }

                "limited" -> {
                    status = status.copy(automation = PumpAutomation(Automation.Limited, "Safe Basal", NOW - 40 * MIN, NOW))
                    modes += PumpMode("lim", ModeKind.Limited, start = NOW - 40 * MIN, by = ModeBy.Pump)
                }

                "temp" -> {
                    quiet(NOW - 60 * MIN)
                    status = status.copy(automation = PumpAutomation(Automation.Manual, "Manual", NOW - 60 * MIN, NOW))
                    modes += PumpMode("t", ModeKind.Manual, percent = 50.0, start = NOW - 25 * MIN, expectedEnd = NOW + 20 * MIN)
                }

                "sleep" -> {
                    modes += PumpMode("z", ModeKind.Sleep, start = NOW - 3 * H, expectedEnd = NOW + 5 * H)
                }

                "extended" -> {
                    status =
                        status.copy(
                            bolus =
                                PumpBolus(
                                    BolusPhase.Extended,
                                    3.0,
                                    6.0,
                                    extUnits = 3.0,
                                    extMinutes = 120,
                                    end = NOW + 62 * MIN,
                                    t = NOW,
                                ),
                        )
                }
            }
        }
        val sorted = deliveries.sortedBy { it.first }
        val iob = ArrayList<IobPoint>()
        t = first
        while (t <= NOW) {
            var sum = 0.0
            for ((dt, u) in sorted) if (dt <= t) sum += u * frac((t - dt) / 60.0, 150.0, 45.0)
            iob += IobPoint(t, round(sum, 0.01))
            t += 300
        }
        status = status.copy(iob = PumpIob(iob.last().units, IobCounts.Bolus, NOW))
        return PumpState(
            status = status,
            iob = iob,
            doses = doses,
            slots = PumpRate.slots(doses),
            intervals = intervals.sortedBy { it.start },
            modes = modes.sortedBy { it.start },
        )
    }

    /**
     * The card's pump input for [states]: the shape's numbers as the hub would give them, and the chart. "marks" adds
     * the treatment row's pump marks (docs/54 G5): a bolus the pump hasn't confirmed at 18:10 (1.5u), a meal announced
     * as usual at 16:30, the sensor's signal lost at 16:05, the pump stopped at 17:20 and a fingerstick asked at 18:35.
     */
    fun card(states: Set<String> = emptySet()): PumpCard {
        val s = state(states)
        val chart = PumpFloor.chart(s, NOW)
        return PumpCard(
            t = NOW,
            iob = s.status!!.iob!!.units,
            rate = 0.57,
            usual = 0.57,
            chart =
                if ("marks" !in states) {
                    chart
                } else {
                    chart.copy(
                        entries =
                            listOf(
                                PumpEntry("u", NOW - 50 * MIN, MarkLook.UNCONFIRMED, 1.5),
                                PumpEntry("m", NOW - 150 * MIN, MarkLook.MEAL_USUAL),
                            ),
                        alarms =
                            listOf(
                                ChartAlarm(NOW - 175 * MIN, AlarmIcon.SIGNAL),
                                ChartAlarm(NOW - 100 * MIN, AlarmIcon.STOPPED),
                                ChartAlarm(NOW - 25 * MIN, AlarmIcon.AUTOMATION),
                            ),
                    )
                },
        )
    }
}
