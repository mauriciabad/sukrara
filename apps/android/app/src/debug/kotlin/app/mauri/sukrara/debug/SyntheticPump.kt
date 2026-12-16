// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.debug

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.MealSize
import app.mauri.sukrara.core.model.pump.ModeBy
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAmount
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.model.pump.PumpBolus
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpRate
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpSpan
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.core.model.pump.SuspendWhy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.exp
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * The debug builds' made-up pump (docs/54 A2; contracts/pump/synthetic.json; the Mac's SyntheticPump the same): nine
 * days of the made-up day ending at now (auto basal, a hold before a low, a set change at 12:30, sport with a temp
 * target and a pause, three meals), then the [states] asked for on top. Now is the day's 19:00, so the day's own
 * events are always in the past. Regenerated every minute. Never in a release build (this source set).
 */
class SyntheticPump(
    private val clock: Clock,
    val kind: Kind = Kind.Pump,
    val states: Set<String> = emptySet(),
    /** The alarms the previous made-up state left open: a real pump ends them when they stop, so this one does. */
    private val closing: List<PumpAlarm> = emptyList(),
) : PumpSource {
    /** [Pump]: a pump-run, dose-only system (a 780G-like day); [Loop]: a phone-run loop that reports rates (AAPS-like). */
    enum class Kind(
        val id: String,
    ) {
        Pump("pump"),
        Loop("loop"),
        ;

        companion object {
            fun of(id: String?): Kind? = entries.firstOrNull { it.id == id }
        }
    }

    override val info: PumpSourceInfo = info(kind)

    /** Completes once the hub has merged the first update (a flow's emit returns after its collector ran). */
    val emitted = CompletableDeferred<Unit>()

    override val updates: Flow<PumpUpdate> =
        flow {
            // a real alarm keeps its start (the hub keys alarms by kind and time; a follower rings once per alarm,
            // contracts/alerts/SPEC.md §8): each open alarm's first start stays, and the previous state's ones end now
            var since: Map<AlarmKind, Long>? = null
            var closedAt: Long? = null
            while (true) {
                val now = clock.now().epochSecond
                val u = day(now, kind, states)
                val first =
                    since ?: u.alarms
                        .filter { it.cleared == null }
                        .associate { it.kind to it.t }
                        .also { since = it }
                val ended = closedAt ?: now.also { closedAt = it }

                fun stable(a: PumpAlarm) = if (a.cleared == null) first[a.kind]?.let { a.copy(t = it) } ?: a else a
                emit(
                    u.copy(
                        status = u.status?.let { st -> st.copy(alarm = st.alarm?.let(::stable)) },
                        alarms = u.alarms.map(::stable) + closing.map { it.copy(cleared = ended) },
                    ),
                )
                emitted.complete(Unit)
                delay(60_000)
            }
        }

    companion object {
        const val ID = "synthetic"

        /** Every state the command takes (contracts/pump/synthetic.json `states`). */
        val STATES =
            listOf(
                "auto",
                "holding",
                "suspend-low",
                "suspend-controller",
                "limited",
                "enter-bg",
                "manual",
                "off",
                "temp",
                "unknown",
                "less",
                "more",
                "sleep",
                "pause",
                "pause-open",
                "pause-over",
                "stopped",
                "bolus-starting",
                "bolus",
                "extended",
                "dual",
                "bolus-finished",
                "bolus-cancelled",
                "bolus-uncertain",
                "old",
                "lost",
                "set-new",
                "set-due",
                "set-late",
                "refill",
                "insulin-low",
                "insulin-floor",
                "battery-low",
                "charging",
                "controller-low",
                "meal-less",
                "meal-usual",
                "meal-more",
                "signal-lost",
            )

        const val DAYS = 9

        /** The hub's state at [now] in one line: the debug dump (`PUMP` logs it). */
        fun describe(
            s: PumpState,
            now: Long,
            params: PumpParams = PumpParams(),
        ): String {
            val src = s.source ?: return "no pump source"
            val st = s.status ?: return "${src.id}: nothing heard yet"
            val n = s.now(now, params)!!
            val parts =
                s.parts.groupBy { it.kind }.values.map { it.maxBy { p -> p.start } }.joinToString(" ") { p ->
                    val left =
                        p.lifeDays?.let { PumpDays.text(PumpDays.left(p.start, it, now, params.dayStartMin, params.zone)) }
                    "${p.kind.id}${left?.let { "=$it" } ?: ""}"
                }
            return listOf(
                "source=${src.id} model=${src.model} algorithm=${src.algorithm.id} rank=${src.rank.id}",
                "link=${n.link.id} age=${n.ageS}s",
                "automation=${st.automation?.state?.id}(${st.automation?.name}) delivery=${st.delivery?.kind?.id}" +
                    (st.delivery?.why?.let { "/${it.id}" } ?: ""),
                "flow=${n.rate.flow.id} rate=${n.rate.uh?.let { PumpAmount.number(it) + "u/h" } ?: "none"}",
                "usual=${n.usual?.let {
                    PumpAmount.number(
                        it,
                    )
                }} full=${n.full?.let { PumpAmount.number(it) }} peak=${PumpAmount.number(n.peak)}",
                "iob=${n.iob?.let { PumpAmount.number(it.units) + "/" + it.counts.id }}",
                "overrides=[${n.overrides.joinToString(",") { it.kind.id }}]",
                "modes=[${n.modes.joinToString(",") { it.kind.id + (it.name?.let { w -> "($w)" } ?: "") }}]",
                "bolus=${st.bolus?.let { b ->
                    b.phase.id + " " + (b.delivered ?: 0.0) + "/" + b.programmed + (b.ended?.let { " " + it.id } ?: "")
                }}",
                "uncertain=${st.uncertain} alarm=${n.alarm?.kind?.id}",
                "insulin=${st.insulin?.units ?: st.insulin?.atLeast?.let {
                    ">$it"
                }} battery=${st.battery?.pct}${if (st.battery?.charging == true) "+" else ""} " +
                    "controller=${st.controller?.pct}",
                "parts=[$parts]",
                "series iob=${s.iob.size} doses=${s.doses.size} slots=${s.slots.size} intervals=${s.intervals.size} modes=${s.modes.size}",
            ).joinToString(" | ")
        }

        private const val MIN = 60L
        private const val H = 3600L
        private const val SLOT = PumpRate.SLOT_S

        fun info(kind: Kind) =
            when (kind) {
                Kind.Pump -> {
                    PumpSourceInfo(
                        ID,
                        "minimed_780g",
                        PumpAlgorithm.Pump,
                        PumpCaps(
                            liveRate = false,
                            separatesAutoBoluses = true,
                            sendsIob = true,
                            sendsMinus = false,
                            sendsMax = false,
                            liveBolus = true,
                        ),
                        PumpRank.Pump,
                        everyS = 300,
                        delayS = 60,
                    )
                }

                Kind.Loop -> {
                    PumpSourceInfo(
                        ID,
                        "omnipod_dash",
                        PumpAlgorithm.Phone,
                        PumpCaps(
                            liveRate = true,
                            separatesAutoBoluses = true,
                            sendsIob = true,
                            sendsMinus = true,
                            sendsMax = true,
                            liveBolus = true,
                        ),
                        PumpRank.Pump,
                        everyS = 300,
                        delayS = 60,
                    )
                }
            }

        private fun hm(
            h: Int,
            m: Int = 0,
        ) = h * H + m * MIN

        /** The made-up day's glucose at [s] seconds after its midnight (the prototype's PumpDay). */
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

        /** The share of a dose still active [m] minutes after it ([td]: its duration, [tp]: its peak). */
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

        private val MEALS = listOf(hm(8, 5) to 5.2, hm(13, 55) to 6.5, hm(18, 52) to 6.0)
        private val SITE = hm(12, 30)
        private val SITE_OFF = hm(12, 26) to hm(12, 34)
        private val TARGET = hm(16) to hm(17, 45)
        private val PAUSE = hm(16, 40) to hm(17, 15)
        private val NOW_OF_DAY = hm(19)

        private fun round(
            x: Double,
            step: Double,
        ) = (x / step).roundToLong() * step

        /** The whole update at [now]: the made-up days, then [states] on the last minutes. */
        fun day(
            now: Long,
            kind: Kind,
            states: Set<String>,
        ): PumpUpdate {
            val loop = kind == Kind.Loop
            val age =
                if ("lost" in states) {
                    2 * H
                } else if ("old" in states) {
                    12 * MIN
                } else {
                    0L
                }
            val last = now - age
            // the day's midnight of each day k (0 = today, now = 19:00)
            val midnight0 = last - NOW_OF_DAY
            val first = PumpRate.slotOf(last - DAYS * 86_400L)

            fun origin(t: Long) = midnight0 + Math.floorDiv(t - midnight0, 86_400L) * 86_400L

            fun glucose(t: Long): Double {
                val o = origin(t)
                val k = (o - midnight0) / 86_400L
                val g = gl((t - o).toDouble())
                if (k == 0L) return g
                val m = (t - o) / 60.0
                return 112 + (g - 112) * (1 + 0.38 * sin(k * 1.7)) + 9 * sin(k * 0.9) + 6 * sin(m / 37)
            }

            fun within(
                t: Long,
                span: Pair<Long, Long>,
            ): Boolean {
                val s = t - origin(t)
                return s >= span.first && s < span.second
            }
            val days = (-DAYS..0).map { midnight0 + it * 86_400L }
            val boluses = days.flatMap { o -> MEALS.map { (s, u) -> (o + s) to u } }.filter { it.first <= last }
            val doses = mutableListOf<AutoDose>()
            var intervals = mutableListOf<DeliveryInterval>()
            val deliveries = mutableListOf<Pair<Long, Double>>()
            deliveries += boluses
            var lastRate = 0.0
            var t = first
            while (t <= last) {
                val p = glucose(t + 25 * MIN)
                val off = within(t, PAUSE) || within(t, SITE_OFF)
                val hold = p < 100
                val target = within(t, TARGET)
                val since = boluses.filter { it.first <= t }.minOfOrNull { (t - it.first) / MIN } ?: 999
                if (!loop) {
                    val r = if (off || hold) 0.0 else (0.45 + (p - 120) * 0.006).coerceIn(0.3, 0.9) * (if (target) 0.6 else 1.0)
                    val u = round(r / 12, 0.025)
                    if (u > 0) doses += AutoDose(t, u, bolus = false)
                    val a = round(if (since < 30 || off || target) 0.0 else ((p - 150) * 0.0065).coerceIn(0.0, 0.45), 0.025)
                    if (a >= 0.05) doses += AutoDose(t, a, bolus = true)
                    deliveries += t to u + (if (a >= 0.05) a else 0.0)
                } else {
                    val r = if (off || hold) 0.0 else (0.8 + (p - 110) * 0.028).coerceIn(0.05, 3.2) * (if (target) 0.7 else 1.0)
                    lastRate = round(r, 0.05)
                    intervals +=
                        DeliveryInterval(
                            if (off) DeliveryKind.Suspended else DeliveryKind.Automated,
                            t,
                            end = if (t + SLOT > last) null else t + SLOT,
                            expectedEnd = t + 30 * MIN,
                            rate = lastRate,
                            why = if (off) SuspendWhy.Person else null,
                        )
                    val a = round(if (since < 30 || off || target) 0.0 else ((p - 160) * 0.008).coerceIn(0.0, 0.8), 0.05)
                    if (a >= 0.1) doses += AutoDose(t, a, bolus = true)
                    // net of the scheduled 0.8 u/h: a loop's active insulin goes below 0
                    deliveries += t to (lastRate - 0.8) / 12 + (if (a >= 0.1) a else 0.0)
                }
                t += SLOT
            }
            val modes = mutableListOf<PumpMode>()
            for ((k, o) in days.withIndex()) {
                if (o + TARGET.second <= last) {
                    modes +=
                        PumpMode(
                            "less-$k",
                            ModeKind.Less,
                            if (loop) "Activity" else "Temp Target",
                            target = 150.0,
                            start = o + TARGET.first,
                            expectedEnd = o + TARGET.second,
                            end = o + TARGET.second,
                        )
                }
                if (o + PAUSE.second <= last) {
                    modes += PumpMode("pause-$k", ModeKind.Pause, "Pause", start = o + PAUSE.first, end = o + PAUSE.second)
                    if (!loop) {
                        intervals += DeliveryInterval(DeliveryKind.Suspended, o + PAUSE.first, o + PAUSE.second, why = SuspendWhy.Person)
                    }
                }
                if (!loop && o + SITE_OFF.second <= last) {
                    intervals += DeliveryInterval(DeliveryKind.Suspended, o + SITE_OFF.first, o + SITE_OFF.second, why = SuspendWhy.Person)
                }
            }
            val (td, tp) = if (loop) 300.0 to 75.0 else 150.0 to 45.0
            val sorted = deliveries.sortedBy { it.first }

            fun iobAt(at: Long) = sorted.sumOf { (dt, u) -> if (dt <= at) u * frac((at - dt) / 60.0, td, tp) else 0.0 }
            val iob = mutableListOf<IobPoint>()
            var lo = 0
            t = first
            while (t <= last) {
                while (lo < sorted.size && sorted[lo].first < t - td.toLong() * MIN) lo++
                var sum = 0.0
                for (i in lo until sorted.size) {
                    val (dt, u) = sorted[i]
                    if (dt > t) break
                    sum += u * frac((t - dt) / 60.0, td, tp)
                }
                iob += IobPoint(t, round(if (loop) sum else maxOf(0.0, sum), 0.01))
                t += SLOT
            }
            val siteStart = midnight0 + SITE
            var parts =
                mutableListOf(
                    PumpPart(
                        PartKind.Site,
                        if (loop) SiteLook.Pod else SiteLook.Set,
                        if (loop) "omnipod-dash" else "minimed-extended",
                        if (loop) 3 else 7,
                        siteStart,
                        PartBy.Pump,
                    ),
                    PumpPart(PartKind.Insulin, start = siteStart, by = PartBy.Pump),
                )
            if (!loop) parts += PumpPart(PartKind.Battery, start = last - 5 * 86_400L, by = PartBy.Pump)
            var status =
                PumpStatus(
                    t = last,
                    model = info(kind).model,
                    algorithm = info(kind).algorithm,
                    automation = PumpAutomation(Automation.Automatic, if (loop) "Closed loop" else "SmartGuard", first, last),
                    delivery = PumpDeliveryNow(DeliveryKind.Automated, rate = if (loop) lastRate else null, t = last),
                    iob =
                        PumpIob(
                            round(iobAt(last).let { if (loop) it else maxOf(0.0, it) }, 0.01),
                            if (loop) IobCounts.Net else IobCounts.Bolus,
                            last,
                        ),
                    insulin = PumpInsulin(112.0, t = last),
                    battery = if (loop) null else PumpBattery(80.0, false, last),
                    controller = PumpBattery(46.0, false, last),
                )
            val alarms = mutableListOf<PumpAlarm>()

            /** No automatic insulin after [from]: the doses go, a loop's rates drop to 0 (as [kind] / [why] say). */
            fun quiet(
                from: Long,
                kind: DeliveryKind = DeliveryKind.Automated,
                why: SuspendWhy? = null,
            ) {
                doses.removeAll { it.t > from }
                intervals =
                    intervals
                        .map {
                            if (loop && it.start > from) it.copy(kind = kind, rate = 0.0, why = why) else it
                        }.toMutableList()
                if (!loop && kind == DeliveryKind.Suspended) intervals += DeliveryInterval(kind, from, why = why)
                status = status.copy(delivery = status.delivery?.copy(rate = if (loop) 0.0 else null))
            }

            fun suspend(
                why: SuspendWhy,
                from: Long,
                until: Long? = null,
            ) {
                quiet(from, DeliveryKind.Suspended, why)
                status = status.copy(delivery = PumpDeliveryNow(DeliveryKind.Suspended, why, if (loop) 0.0 else null, until, last))
            }

            fun auto(
                state: Automation,
                name: String?,
                since: Long,
            ) {
                status = status.copy(automation = PumpAutomation(state, name, since, last))
            }
            for (s in STATES.filter { it in states }) {
                when (s) {
                    "holding" -> {
                        quiet(last - 20 * MIN)
                    }

                    "suspend-low" -> {
                        suspend(SuspendWhy.Low, last - 15 * MIN)
                    }

                    "suspend-controller" -> {
                        suspend(SuspendWhy.Controller, last - 15 * MIN)
                    }

                    "limited" -> {
                        val name = if (loop) "Low glucose suspend" else "Safe Basal"
                        auto(Automation.Limited, name, last - 40 * MIN)
                        modes += PumpMode("limited", ModeKind.Limited, name, start = last - 40 * MIN, by = ModeBy.Pump)
                    }

                    "enter-bg" -> {
                        auto(Automation.Limited, "Safe Basal", last - 105 * MIN)
                        modes +=
                            PumpMode(
                                "limited",
                                ModeKind.Limited,
                                "Safe Basal",
                                start = last - 105 * MIN,
                                expectedEnd = last + 135 * MIN,
                                by = ModeBy.Pump,
                            )
                        alarms += PumpAlarm(AlarmKind.BgRequired, "bg_required", last - 5 * MIN)
                    }

                    "manual" -> {
                        auto(Automation.Manual, "Manual", last - 40 * MIN)
                        quiet(last - 40 * MIN, DeliveryKind.Scheduled)
                        status = status.copy(delivery = PumpDeliveryNow(DeliveryKind.Scheduled, rate = 0.8, t = last))
                        modes += PumpMode("manual", ModeKind.Manual, "Manual", start = last - 40 * MIN)
                    }

                    "off" -> {
                        auto(Automation.Off, "Off", last - 40 * MIN)
                        quiet(last - 40 * MIN, DeliveryKind.Scheduled)
                        status = status.copy(delivery = PumpDeliveryNow(DeliveryKind.Scheduled, rate = 0.8, t = last))
                    }

                    "temp" -> {
                        auto(Automation.Manual, "Manual", last - 40 * MIN)
                        quiet(last - 40 * MIN, DeliveryKind.Scheduled)
                        val iv =
                            DeliveryInterval(DeliveryKind.Temp, last - 10 * MIN, expectedEnd = last + 20 * MIN, rate = 0.4, percent = 50.0)
                        intervals.removeAll { it.start >= iv.start }
                        intervals += iv
                        status = status.copy(delivery = PumpDeliveryNow(DeliveryKind.Temp, rate = 0.4, until = last + 20 * MIN, t = last))
                        modes +=
                            PumpMode(
                                "temp",
                                ModeKind.Manual,
                                "Temp Basal",
                                percent = 50.0,
                                start = last - 10 * MIN,
                                expectedEnd = last + 20 * MIN,
                            )
                    }

                    "unknown" -> {
                        status =
                            status.copy(
                                automation = PumpAutomation(Automation.Unknown, t = last),
                                delivery = PumpDeliveryNow(DeliveryKind.Unknown, t = last),
                            )
                    }

                    "less" -> {
                        modes +=
                            PumpMode(
                                "less",
                                ModeKind.Less,
                                if (loop) "Activity" else "Temp Target",
                                target = 150.0,
                                start = last - 30 * MIN,
                                expectedEnd = last + 90 * MIN,
                            )
                    }

                    "more" -> {
                        modes +=
                            PumpMode(
                                "more",
                                ModeKind.More,
                                "Boost",
                                percent = 135.0,
                                start = last - 10 * MIN,
                                expectedEnd = last + 50 * MIN,
                            )
                    }

                    "sleep" -> {
                        modes += PumpMode("sleep", ModeKind.Sleep, "Sleep", start = last - 3 * H, expectedEnd = last + 5 * H)
                    }

                    "pause" -> {
                        suspend(SuspendWhy.Person, last - 20 * MIN, last + 40 * MIN)
                        modes += PumpMode("pause", ModeKind.Pause, "Pause", start = last - 20 * MIN, expectedEnd = last + 40 * MIN)
                    }

                    "pause-open" -> {
                        suspend(SuspendWhy.Person, last - 20 * MIN)
                        modes += PumpMode("pause", ModeKind.Pause, "Pause", start = last - 20 * MIN)
                    }

                    "pause-over" -> {
                        suspend(SuspendWhy.Person, last - 70 * MIN, last - 10 * MIN)
                        modes += PumpMode("pause", ModeKind.Pause, "Pause", start = last - 70 * MIN, expectedEnd = last - 10 * MIN)
                    }

                    "stopped" -> {
                        suspend(SuspendWhy.Fault, last - 15 * MIN)
                        modes += PumpMode("stopped", ModeKind.Stopped, start = last - 15 * MIN, by = ModeBy.Pump)
                        alarms += PumpAlarm(AlarmKind.Occlusion, "occlusion", last - 15 * MIN)
                    }

                    "bolus-starting" -> {
                        status = status.copy(bolus = PumpBolus(BolusPhase.Starting, 0.0, 4.0, t = last))
                    }

                    "bolus" -> {
                        status = status.copy(bolus = PumpBolus(BolusPhase.Delivering, 2.1, 6.0, estimated = true, t = last))
                    }

                    "extended" -> {
                        status =
                            status.copy(
                                bolus =
                                    PumpBolus(
                                        BolusPhase.Extended,
                                        1.5,
                                        4.0,
                                        extUnits = 2.5,
                                        extMinutes = 120,
                                        end = last + 80 * MIN,
                                        t = last,
                                    ),
                            )
                    }

                    "dual" -> {
                        status =
                            status.copy(
                                bolus =
                                    PumpBolus(
                                        BolusPhase.Delivering,
                                        1.2,
                                        3.0,
                                        extUnits = 3.0,
                                        extMinutes = 120,
                                        end = last + 121 * MIN,
                                        t = last,
                                    ),
                            )
                    }

                    "bolus-finished" -> {
                        status =
                            status.copy(bolus = PumpBolus(BolusPhase.Finished, 6.0, 6.0, ended = BolusEnd.Completed, t = last - 2 * MIN))
                    }

                    "bolus-cancelled" -> {
                        status =
                            status.copy(bolus = PumpBolus(BolusPhase.Finished, 2.0, 5.0, ended = BolusEnd.Cancelled, t = last - 2 * MIN))
                    }

                    "bolus-uncertain" -> {
                        status =
                            status.copy(
                                bolus = PumpBolus(BolusPhase.Uncertain, programmed = 1.5, ended = BolusEnd.Uncertain, t = last - 50 * MIN),
                                uncertain = true,
                            )
                    }

                    "meal-less", "meal-usual", "meal-more" -> {
                        status =
                            status.copy(
                                bolus =
                                    PumpBolus(
                                        BolusPhase.Finished,
                                        3.0,
                                        3.0,
                                        ended = BolusEnd.Completed,
                                        t = last - 40 * MIN,
                                        meal = MealSize.of(s.removePrefix("meal-")),
                                    ),
                            )
                    }

                    "signal-lost" -> {
                        alarms += PumpAlarm(AlarmKind.SensorSignal, "lost_sensor_signal", last - 75 * MIN, cleared = last - 55 * MIN)
                    }

                    "set-new", "set-due", "set-late" -> {
                        val life = if (loop) 3 else 7
                        val start =
                            when (s) {
                                "set-new" -> last - 30 * MIN
                                "set-due" -> last - life * 86_400L
                                else -> last - (life + 1) * 86_400L
                            }
                        val changed = setOf(PartKind.Site, PartKind.Insulin)
                        parts = parts.map { if (it.kind in changed) it.copy(start = start) else it }.toMutableList()
                    }

                    "refill" -> {
                        // a new reservoir without a set change: the insulin part only
                        parts = parts.map { if (it.kind == PartKind.Insulin) it.copy(start = last - 20 * MIN) else it }.toMutableList()
                    }

                    "insulin-low" -> {
                        status = status.copy(insulin = PumpInsulin(8.0, t = last))
                        alarms += PumpAlarm(AlarmKind.InsulinLow, "insulin_low", last - 5 * MIN)
                    }

                    "insulin-floor" -> {
                        status = status.copy(insulin = PumpInsulin(null, atLeast = 50.0, t = last))
                    }

                    "battery-low" -> {
                        status = status.copy(battery = PumpBattery(12.0, false, last))
                        alarms += PumpAlarm(AlarmKind.BatteryLow, "battery_low", last - 5 * MIN)
                    }

                    "charging" -> {
                        status = status.copy(battery = PumpBattery(40.0, true, last))
                    }

                    "controller-low" -> {
                        status = status.copy(controller = PumpBattery(9.0, false, last))
                    }

                    else -> {
                        Unit
                    }
                }
            }
            status = status.copy(alarm = alarms.maxByOrNull { it.t })
            return PumpUpdate(
                status = status,
                iob = iob,
                doses = doses,
                intervals = intervals.sortedBy { it.start },
                modes = modes.sortedBy { it.start },
                parts = parts,
                alarms = alarms,
                maxBasal = if (loop) 3.0 else null,
                covers = PumpSpan(first, now),
            )
        }
    }
}
