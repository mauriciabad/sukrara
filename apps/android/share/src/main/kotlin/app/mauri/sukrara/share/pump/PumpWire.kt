// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.pump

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
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.model.pump.PumpBolus
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpFresh
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpSpan
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.core.model.pump.SuspendWhy
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.PumpPayload
import app.mauri.sukrara.protocol.event.PumpRows
import app.mauri.sukrara.protocol.event.PumpSrc
import app.mauri.sukrara.protocol.event.WireAlarm
import app.mauri.sukrara.protocol.event.WireAuto
import app.mauri.sukrara.protocol.event.WireBattery
import app.mauri.sukrara.protocol.event.WireBolus
import app.mauri.sukrara.protocol.event.WireDelivery
import app.mauri.sukrara.protocol.event.WireDose
import app.mauri.sukrara.protocol.event.WireInsulin
import app.mauri.sukrara.protocol.event.WireInterval
import app.mauri.sukrara.protocol.event.WireIob
import app.mauri.sukrara.protocol.event.WireIobPoint
import app.mauri.sukrara.protocol.event.WireMode
import app.mauri.sukrara.protocol.event.WirePart
import app.mauri.sukrara.protocol.event.WirePumpStatus

/**
 * The pump hub's data on the wire and back (PROTOCOL-v2 "Pump"; the Mac's FollowerPump the same): the wearer's phone
 * turns its [PumpState] into the `pump` event and each hour's chunk rows; a follower turns them back into [PumpUpdate]s
 * for its one `sukrara` source. An id this app doesn't know reads as `unknown` where the model's enum has one, else the
 * row is dropped.
 */
object PumpWire {
    /** The follower's source id: one wearer's pump, whatever their source (contracts/pump "The hub"). */
    const val SOURCE_ID = "sukrara"

    /** The event's rows reach this far back from its `t`: the rate's longest window (1 h) and holding's 15 min. */
    const val RECENT_S = 75 * 60L

    private const val CAP_RATE = "rate"
    private const val CAP_SPLIT = "split"
    private const val CAP_IOB = "iob"
    private const val CAP_MINUS = "minus"
    private const val CAP_MAX = "max"
    private const val CAP_BOLUS = "bolus"

    // ------------------------------------------------------------------------------------------------ the wearer

    /**
     * The `pump` event for [state] at [now] ([params]: the wearer's own, for her usual and typical peak): null = nothing
     * to say yet (a source attached that said nothing); [PumpPayload.none] = no pump source.
     */
    fun payload(
        state: PumpState,
        now: Long,
        params: PumpParams,
    ): PumpPayload? {
        val src = state.source ?: return PumpPayload()
        val st = state.status ?: return null
        val n = state.now(now, params)
        val from = st.t - RECENT_S
        val running = state.modes.filter { it.start <= now && (it.end ?: Long.MAX_VALUE) > from }
        val newestParts =
            state.parts
                .groupBy { it.kind }
                .values
                .map { ps -> ps.maxBy { it.start } }
                .sortedBy { it.start }
        return PumpPayload(
            src = src(src),
            status = status(st),
            max = state.maxBasal,
            usual = n?.usual,
            peak = n?.peak,
            rows =
                PumpRows(
                    dose = state.doses.filter { it.t >= from }.map(::dose),
                    ivl = state.intervals.filter { (it.end ?: Long.MAX_VALUE) >= from }.map(::interval),
                    mode = running.map(::mode),
                    part = newestParts.map(::part),
                    // every alarm open now and those that ended in these 75 min: a follower's pump alarms read the
                    // open ones (contracts/alerts/SPEC.md §8), the chart its icons
                    alarm = state.alarms.filter { (it.cleared ?: Long.MAX_VALUE) >= from }.map(::alarm),
                ),
        )
    }

    /**
     * [state]'s rows by the hour they belong to (PROTOCOL-v2 "Pump rows in the hour chunk"), hours from [from]; a row
     * timed after [until] (a mode set ahead on Nightscout) waits for its time: a follower refuses a whole chunk with a
     * row in its future, the hour's readings too.
     */
    fun hours(
        state: PumpState,
        from: Long,
        until: Long = Long.MAX_VALUE,
    ): Map<Long, PumpRows> {
        val out = HashMap<Long, PumpRowsBuilder>()

        fun at(t: Long) = if (t < from || t > until) null else out.getOrPut(Wire.hourOf(t)) { PumpRowsBuilder() }
        state.iob.forEach { at(it.t)?.iob?.add(WireIobPoint(it.t, it.units)) }
        state.doses.forEach { at(it.t)?.dose?.add(dose(it)) }
        state.intervals.forEach { at(it.start)?.ivl?.add(interval(it)) }
        state.modes.forEach { at(it.start)?.mode?.add(mode(it)) }
        state.parts.forEach { at(it.start)?.part?.add(part(it)) }
        state.alarms.forEach { at(it.t)?.alarm?.add(alarm(it)) }
        return out.mapValues { it.value.build() }
    }

    private class PumpRowsBuilder {
        val iob = mutableListOf<WireIobPoint>()
        val dose = mutableListOf<WireDose>()
        val ivl = mutableListOf<WireInterval>()
        val mode = mutableListOf<WireMode>()
        val part = mutableListOf<WirePart>()
        val alarm = mutableListOf<WireAlarm>()

        fun build() = PumpRows(iob, dose, ivl, mode, part, alarm)
    }

    private fun src(i: PumpSourceInfo): PumpSrc {
        val c = i.caps
        val caps =
            listOfNotNull(
                CAP_RATE.takeIf { c.liveRate },
                CAP_SPLIT.takeIf { c.separatesAutoBoluses },
                CAP_IOB.takeIf { c.sendsIob },
                CAP_MINUS.takeIf { c.sendsMinus },
                CAP_MAX.takeIf { c.sendsMax },
                CAP_BOLUS.takeIf { c.liveBolus },
            )
        return PumpSrc(i.id, i.rank.id, i.everyS, i.delayS, i.bolusWindowMin, caps)
    }

    private fun status(s: PumpStatus) =
        WirePumpStatus(
            model = s.model,
            algo = s.algorithm.id,
            t = s.t,
            auto = s.automation?.let { WireAuto(it.state.id, it.name, it.since, it.t) },
            dlv = s.delivery?.let { WireDelivery(it.kind.id, it.why?.id, it.rate, it.until, it.t) },
            iob = s.iob?.let { WireIob(it.units, it.counts.id, it.t) },
            ins = s.insulin?.let { WireInsulin(it.units, it.atLeast, it.t) },
            bat = s.battery?.let(::battery),
            ctl = s.controller?.let(::battery),
            bolus =
                s.bolus?.let {
                    WireBolus(
                        it.phase.id,
                        it.delivered,
                        it.programmed,
                        it.extUnits,
                        it.extMinutes,
                        it.estimated,
                        it.end,
                        it.ended?.id,
                        it.meal?.id,
                        it.t,
                    )
                },
            unc = s.uncertain,
            alarm = s.alarm?.let(::alarm),
        )

    private fun battery(b: PumpBattery) = WireBattery(b.pct, b.charging, b.t)

    private fun alarm(a: PumpAlarm) = WireAlarm(a.kind.id, a.code, a.t, a.cleared)

    private fun dose(d: AutoDose) = WireDose(d.t, d.units, d.bolus)

    private fun interval(i: DeliveryInterval) =
        WireInterval(
            i.kind.id,
            i.start,
            i.end,
            i.expectedEnd,
            i.rate,
            i.percent,
            i.units,
            i.why?.id,
        )

    private fun mode(m: PumpMode) = WireMode(m.id, m.kind.id, m.name, m.target, m.percent, m.start, m.expectedEnd, m.end, m.by.id)

    private fun part(p: PumpPart) = WirePart(p.kind.id, p.look?.id, p.type, p.lifeDays, p.start, p.by.id)

    // ------------------------------------------------------------------------------------------------ the follower

    /** The follower's source for [p] (null = no pump): the wearer's cadence and capabilities, rank `sukrara`. */
    fun info(p: PumpPayload): PumpSourceInfo? {
        val s = p.src ?: return null
        val st = p.status ?: return null
        val caps =
            PumpCaps(
                liveRate = CAP_RATE in s.caps,
                separatesAutoBoluses = CAP_SPLIT in s.caps,
                sendsIob = CAP_IOB in s.caps,
                sendsMinus = CAP_MINUS in s.caps,
                sendsMax = CAP_MAX in s.caps,
                liveBolus = CAP_BOLUS in s.caps,
            )
        return PumpSourceInfo(
            id = SOURCE_ID,
            model = st.model,
            algorithm = PumpAlgorithm.of(st.algo) ?: PumpAlgorithm.Unknown,
            caps = caps,
            rank = PumpRank.Sukrara,
            everyS = s.every.coerceIn(EVERY_MIN, EVERY_MAX),
            delayS = s.delay.coerceIn(0, DELAY_MAX),
            bolusWindowMin = s.bw?.takeIf { it in 1..BW_MAX },
        )
    }

    /**
     * What [p] says of the pump's alarms now (contracts/alerts/SPEC.md §8): the alarms open at its status's `t` (its rows'
     * and the status's own), old from the source's cadence; [PumpAlarmsNow.NoPump] for a "no pump" event. The newest
     * event is the whole truth of now.
     */
    fun alarmsNow(p: PumpPayload): PumpAlarmsNow {
        val i = info(p) ?: return PumpAlarmsNow.NoPump
        val st = p.status ?: return PumpAlarmsNow.NoPump
        val open =
            (p.rows.alarm + listOfNotNull(st.alarm))
                .filter { it.clr == null }
                .mapNotNull(::alarm)
                .distinctBy { it.kind to it.t }
        return PumpAlarmsNow(st.t, PumpFresh.staleAfterS(i.everyS, i.delayS), open)
    }

    /** One pump event as one update: the status replaced (with her usual and peak as sent), its rows upserted. */
    fun update(p: PumpPayload): PumpUpdate? {
        val st = p.status ?: return null
        return rows(p.rows, null).copy(status = status(st, p.usual, p.peak), maxBasal = p.max)
    }

    /** One chunk's `p`: the hour's rows, covering the hour (what it lacks is gone, parts aside). */
    fun update(
        hour: Long,
        rows: PumpRows,
    ): PumpUpdate = rows(rows, PumpSpan(hour, hour + Wire.HOUR - 1))

    private fun rows(
        r: PumpRows,
        covers: PumpSpan?,
    ) = PumpUpdate(
        iob = r.iob.map { IobPoint(it.t, it.u) },
        doses = r.dose.map { AutoDose(it.t, it.u, it.b) },
        intervals = r.ivl.map(::interval),
        modes = r.mode.mapNotNull(::mode),
        parts = r.part.mapNotNull(::part),
        alarms = r.alarm.mapNotNull(::alarm),
        covers = covers,
    )

    private fun status(
        s: WirePumpStatus,
        usual: Double?,
        peak: Double?,
    ) = PumpStatus(
        t = s.t,
        model = s.model,
        algorithm = PumpAlgorithm.of(s.algo) ?: PumpAlgorithm.Unknown,
        automation = s.auto?.let { PumpAutomation(Automation.of(it.st) ?: Automation.Unknown, it.name, it.since, it.t) },
        delivery =
            s.dlv?.let {
                PumpDeliveryNow(
                    DeliveryKind.of(it.k) ?: DeliveryKind.Unknown,
                    SuspendWhy.of(it.why),
                    it.uh,
                    it.until,
                    it.t,
                )
            },
        iob = s.iob?.let { i -> IobCounts.of(i.counts)?.let { PumpIob(i.u, it, i.t) } },
        insulin = s.ins?.let { PumpInsulin(it.u, it.min, it.t) },
        battery = s.bat?.let(::battery),
        controller = s.ctl?.let(::battery),
        bolus =
            s.bolus?.let { b ->
                BolusPhase.of(b.ph)?.let {
                    PumpBolus(it, b.u, b.of, b.xu, b.xm, b.est, b.end, BolusEnd.of(b.ended), b.t, MealSize.of(b.meal))
                }
            },
        uncertain = s.unc,
        alarm = s.alarm?.let(::alarm),
        usual = usual,
        peak = peak,
    )

    private fun battery(b: WireBattery) = PumpBattery(b.pct, b.chg, b.t)

    private fun alarm(a: WireAlarm) = AlarmKind.of(a.k)?.let { PumpAlarm(it, a.code, a.t, a.clr) }

    private fun interval(i: WireInterval) =
        DeliveryInterval(DeliveryKind.of(i.k) ?: DeliveryKind.Unknown, i.start, i.end, i.exp, i.uh, i.pct, i.u, SuspendWhy.of(i.why))

    private fun mode(m: WireMode) =
        ModeKind.of(m.k)?.let { PumpMode(m.id, it, m.name, m.target, m.pct, m.start, m.exp, m.end, ModeBy.of(m.by) ?: ModeBy.Person) }

    private fun part(p: WirePart) =
        PartKind.of(p.k)?.let { PumpPart(it, SiteLook.of(p.look), p.type, p.life, p.start, PartBy.of(p.by) ?: PartBy.Person) }

    private const val EVERY_MIN = 60L
    private const val EVERY_MAX = 86_400L
    private const val DELAY_MAX = 86_400L
    private const val BW_MAX = 240
}
