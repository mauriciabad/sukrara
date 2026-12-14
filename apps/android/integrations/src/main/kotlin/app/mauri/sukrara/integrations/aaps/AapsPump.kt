// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.aaps

import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.model.pump.PumpBolus
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate

/**
 * The extras of AAPS's broadcast `info.nightscout.androidaps.status` that Sukrara reads (docs/53 §3.2; its *External
 * Companion Apps* plugin, once *Samsung Tizen*: TizenPlugin.kt at AAPS 4.0.1). Each is null when missing, of another
 * type or out of range. Times are AAPS's epoch milliseconds. The rest (glucose, carbs, the loop's JSON, the profile's
 * name, its texts) is never read.
 */
data class AapsExtras(
    /** The pump's last contact (`pump.lastDataTime`). */
    val pumpTimeStamp: Long? = null,
    /** When AAPS worked out the basal and active insulin it sends (its clock at sending). */
    val basalTimeStamp: Long? = null,
    /** Active insulin, net of the scheduled basal (`bolusIob + basalIob`). */
    val iob: Double? = null,
    val bolusIob: Double? = null,
    val basalIob: Double? = null,
    /** The profile's basal now, u/h. */
    val baseBasal: Double? = null,
    val tempBasalStart: Long? = null,
    val tempBasalDurationInMinutes: Long? = null,
    /** An absolute temp basal, u/h; else [tempBasalPercent] of [baseBasal]. */
    val tempBasalAbsolute: Double? = null,
    val tempBasalPercent: Int? = null,
    val pumpBattery: Int? = null,
    val pumpReservoir: Double? = null,
    /** This phone's battery (AAPS runs here). */
    val phoneBattery: Int? = null,
    /** When the loop last set a temp basal itself: only with a closed loop that acted. */
    val enactedTimeStamp: Long? = null,
    /** A bolus going in (not an SMB): the share given, 0–100. */
    val progressPercent: Int? = null,
) {
    companion object {
        const val ACTION = "info.nightscout.androidaps.status"
    }
}

/**
 * AAPS's broadcast → THE pump model (docs/54 I3): one per process, it remembers the basal interval running and the loop's
 * last act across broadcasts. Pure: no Android, the clock given. AAPS sends after each loop, each sensitivity run and each
 * step of a bolus. What it doesn't send (automatic doses, modes, parts, the running mode) stays unsaid: the Nightscout
 * site of the same AAPS fills it ([app.mauri.sukrara.core.model.pump.PumpKin]).
 */
class AapsPump {
    private var running: DeliveryInterval? = null
    private var lastAt: Long? = null
    private var enactedT: Long? = null

    /** The update for [x] received at [now] (epoch s); null = no pump in it (none connected yet). */
    fun read(
        x: AapsExtras,
        now: Long,
    ): PumpUpdate? {
        val pumpT = seconds(x.pumpTimeStamp, now)?.takeIf { it > 0 } ?: return null
        val at = seconds(x.basalTimeStamp, now)?.let { minOf(it, now) } ?: now
        seconds(x.enactedTimeStamp, now)?.let { t -> enactedT = maxOf(enactedT ?: t, t) }
        val automation =
            enactedT
                ?.takeIf { at - it <= EVIDENCE_S }
                ?.let { PumpAutomation(Automation.Automatic, "Closed loop", null, it) }
        val base = x.baseBasal?.takeIf { it.isFinite() && it in 0.0..MAX_RATE }
        val temp = temp(x, at, base, automation != null)
        val intervals = intervals(temp, base, at)
        val iob =
            (x.iob ?: x.bolusIob?.let { b -> x.basalIob?.let { b + it } })
                ?.takeIf { it.isFinite() && it in -MAX_IOB..MAX_IOB }
        val delivery =
            if (temp != null) {
                PumpDeliveryNow(temp.kind, rate = temp.rate, until = temp.expectedEnd, t = at)
            } else {
                PumpDeliveryNow(DeliveryKind.Scheduled, rate = base, t = at)
            }
        val status =
            PumpStatus(
                t = pumpT,
                algorithm = PumpAlgorithm.Phone,
                automation = automation,
                delivery = delivery,
                iob = iob?.let { PumpIob(it, IobCounts.Net, at) },
                insulin = x.pumpReservoir?.takeIf { it.isFinite() && it in 0.0..MAX_RESERVOIR }?.let { PumpInsulin(it, t = pumpT) },
                battery = x.pumpBattery?.takeIf { it in 1..100 }?.let { PumpBattery(it.toDouble(), t = pumpT) },
                controller = x.phoneBattery?.takeIf { it in 0..100 }?.let { PumpBattery(it.toDouble(), t = at) },
                bolus = bolus(x.progressPercent, at),
            )
        return PumpUpdate(status = status, iob = listOfNotNull(iob?.let { IobPoint(at, it) }), intervals = intervals)
    }

    /** The temp basal running at [at], null = none (the scheduled basal). */
    private fun temp(
        x: AapsExtras,
        at: Long,
        base: Double?,
        loop: Boolean,
    ): DeliveryInterval? {
        val start = x.tempBasalStart?.takeIf { it > 0 }?.let { it / 1000 } ?: return null
        val minutes = x.tempBasalDurationInMinutes?.takeIf { it in 1..MAX_TEMP_MIN } ?: return null
        val end = start + minutes * 60
        if (start > at || end <= at) return null
        val percent = x.tempBasalPercent?.takeIf { it in 0..MAX_PERCENT }
        val rate =
            x.tempBasalAbsolute?.takeIf { it.isFinite() && it in 0.0..MAX_RATE }
                ?: percent?.let { p -> base?.let { it * p / 100.0 } }
        // the loop's temp basals are its own work; without its act lately it may be hers
        val kind = if (loop) DeliveryKind.Automated else DeliveryKind.Temp
        return DeliveryInterval(kind, start, null, end, rate, percent?.toDouble())
    }

    /**
     * The interval running at [at] (its end a step ahead, so a broadcast that never comes ends it there) and the one it
     * replaced, ended where the new one starts.
     */
    private fun intervals(
        temp: DeliveryInterval?,
        base: Double?,
        at: Long,
    ): List<DeliveryInterval> {
        val prev = running
        val last = lastAt
        val gap = last == null || at - last > GAP_S
        val same =
            prev != null &&
                !gap &&
                if (temp != null) {
                    prev.kind != DeliveryKind.Scheduled && prev.start == temp.start
                } else {
                    prev.kind == DeliveryKind.Scheduled && prev.rate == base
                }
        val out = ArrayList<DeliveryInterval>(2)
        var start = at
        if (prev != null && !same && last != null) {
            val boundary = temp?.start ?: prev.expectedEnd?.takeIf { it <= at } ?: at
            val end = boundary.coerceIn(prev.start, maxOf(prev.start, last + EVERY_S))
            out += prev.copy(end = end)
            if (temp == null && !gap) start = end
        }
        val cur =
            if (temp != null) {
                temp.copy(end = minOf(temp.expectedEnd ?: Long.MAX_VALUE, at + EVERY_S))
            } else {
                DeliveryInterval(DeliveryKind.Scheduled, if (same) prev!!.start else start, at + EVERY_S, rate = base)
            }
        out += cur
        running = cur
        lastAt = at
        return out
    }

    private fun bolus(
        percent: Int?,
        at: Long,
    ): PumpBolus? {
        val p = percent?.takeIf { it in 0..100 } ?: return null
        return if (p < 100) {
            PumpBolus(BolusPhase.Delivering, t = at, percent = p.toDouble())
        } else {
            PumpBolus(BolusPhase.Finished, ended = BolusEnd.Completed, t = at, percent = 100.0)
        }
    }

    companion object {
        /** AAPS sends after each loop (every reading, about 5 min), live while a bolus goes in. */
        const val EVERY_S = 300L

        /** A broadcast after this long starts the basal anew: the time between isn't known. */
        const val GAP_S = 15 * 60L

        /** The loop's act counts this long as closing the loop (Nightscout's AAPS evidence, NsPump.EVIDENCE_S). */
        const val EVIDENCE_S = 35 * 60L

        private const val MAX_RATE = 50.0
        private const val MAX_IOB = 100.0
        private const val MAX_RESERVOIR = 1000.0
        private const val MAX_PERCENT = 1000
        private const val MAX_TEMP_MIN = 24 * 60L

        /** A time AAPS sent, in s: null when out of the last day or ahead of the clock. */
        private fun seconds(
            ms: Long?,
            now: Long,
        ): Long? = ms?.let { it / 1000 }?.takeIf { it in (now - 86_400)..(now + 300) }

        /** What AAPS's broadcast can say ([PumpCaps]): a loop's live rate and net active insulin, a bolus's progress. */
        val INFO =
            PumpSourceInfo(
                AapsSystem.ID,
                null,
                PumpAlgorithm.Phone,
                PumpCaps(
                    liveRate = true,
                    separatesAutoBoluses = true,
                    sendsIob = true,
                    sendsMinus = true,
                    sendsMax = false,
                    liveBolus = true,
                ),
                PumpRank.PhoneApp,
                everyS = EVERY_S,
                delayS = 0,
                system = AapsSystem.ID,
            )
    }
}
