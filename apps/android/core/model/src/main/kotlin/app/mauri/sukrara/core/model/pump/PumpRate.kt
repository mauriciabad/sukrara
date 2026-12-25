// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import java.lang.Math

/** The rate the shape's point shows and the flow it comes with; [uh] null = no live rate (the neutral form). */
data class PumpRateNow(
    val uh: Double?,
    val flow: PumpFlow,
)

/**
 * THE rate and the flow now (contracts/pump/README.md "The rate", "Holding and the flow"; cases/rate.json,
 * holding.json; the Mac's PumpRate the same).
 */
object PumpRate {
    const val SLOT_S = 300L

    /** Three whole empty slots with no automatic insulin: holding. */
    const val HOLD_S = 900L

    /** A source with no automatic dose in this long sends none: no live rate from doses. */
    const val DOSES_S = 86_400L

    /** The start of [t]'s 5-minute slot. */
    fun slotOf(t: Long): Long = Math.floorDiv(t, SLOT_S) * SLOT_S

    /** Doses grouped into their 5-minute slots, oldest first. */
    fun slots(doses: List<AutoDose>): List<AutoSlot> =
        doses
            .groupBy { slotOf(it.t) }
            .map { (s, ds) ->
                AutoSlot(s, ds.filter { !it.bolus }.sumOf { it.units }, ds.filter { it.bolus }.sumOf { it.units }, ds.size)
            }.sortedBy { it.start }

    /** The rate and flow now: holding, paused, pause over and stopped show 0 at once, even with no live rate. */
    fun now(
        now: Long,
        status: PumpStatus,
        modes: List<PumpMode>,
        slots: List<AutoSlot>,
        intervals: List<DeliveryInterval>,
        windowMin: Int,
        corrections: Boolean,
        bolusWindowMin: Int? = null,
        liveRate: Boolean = false,
    ): PumpRateNow {
        val flow = flow(now, status, modes, slots, intervals)
        // what the pump's state says is known even where the source sends no rate: 0 goes in
        if (flow != PumpFlow.Flowing) return PumpRateNow(0.0, flow)
        return PumpRateNow(uh(now, status, slots, windowMin, corrections, bolusWindowMin, liveRate), flow)
    }

    /**
     * The rate before the flow: the reported rate plus the window's automatic boluses, or a dose-only window. A source
     * that reports its rate ([liveRate]) but doesn't know it now has no live rate: its slots hold only boluses, never
     * its basal.
     */
    fun uh(
        now: Long,
        status: PumpStatus,
        slots: List<AutoSlot>,
        windowMin: Int,
        corrections: Boolean,
        bolusWindowMin: Int? = null,
        liveRate: Boolean = false,
    ): Double? {
        val reported = status.delivery?.rate
        val bolusW = (bolusWindowMin ?: windowMin) * 60L
        val w = windowMin * 60L
        if (reported != null) {
            if (!corrections) return reported
            return reported + inWindow(slots, now, bolusW).sumOf { it.bolus } * 3600.0 / bolusW
        }
        if (liveRate) return null
        val auto = status.automation?.state
        if (auto == Automation.Manual || auto == Automation.Off) return null
        if (slots.none { it.start > now - DOSES_S && it.start <= now }) return null
        val got = inWindow(slots, now, w)
        val units = got.sumOf { it.basal } + (if (corrections) got.sumOf { it.bolus } else 0.0)
        return units * 3600.0 / w
    }

    /** Stopped, pause over, paused, holding, else flowing (contracts/pump/README.md "Holding and the flow"). */
    fun flow(
        now: Long,
        status: PumpStatus,
        modes: List<PumpMode>,
        slots: List<AutoSlot>,
        intervals: List<DeliveryInterval>,
    ): PumpFlow =
        stateFlow(now, status, modes)
            ?: if (holding(now, status, slots, intervals)) PumpFlow.Holding else PumpFlow.Flowing

    /** The flow the pump's state and the modes say (stopped, pause over, paused, holding), null = none. */
    fun stateFlow(
        now: Long,
        status: PumpStatus,
        modes: List<PumpMode>,
    ): PumpFlow? {
        val running = modes.filter { it.start <= now && (it.end == null || it.end > now) }
        val d = status.delivery
        val suspended = d?.kind == DeliveryKind.Suspended
        if (running.any { it.kind == ModeKind.Stopped } || (suspended && d?.why == SuspendWhy.Fault)) {
            return PumpFlow.Stopped
        }
        val pause = running.firstOrNull { it.kind == ModeKind.Pause }
        val byHer = suspended && (d?.why == null || d.why == SuspendWhy.Person)
        if ((pause?.expectedEnd != null && pause.expectedEnd <= now) || (byHer && d?.until != null && d.until <= now)) {
            return PumpFlow.PauseOver
        }
        if (pause != null || byHer) return PumpFlow.Paused
        return if (suspended) PumpFlow.Holding else null
    }

    /**
     * Holding without the pump saying so: automation automatic, the source's rate unknown or 0, and no automatic
     * insulin in the 15 min before the last contact, with something known before them.
     */
    fun holding(
        now: Long,
        status: PumpStatus,
        slots: List<AutoSlot>,
        intervals: List<DeliveryInterval>,
    ): Boolean {
        if (status.automation?.state != Automation.Automatic) return false
        if ((status.delivery?.rate ?: 0.0) > 0.0) return false
        val cover = minOf(now, status.t)
        val from = cover - HOLD_S
        val known = slots.any { it.start < from } || intervals.any { it.start < from }
        if (!known) return false
        val slotInsulin = slots.any { it.units > 0 && it.start + SLOT_S > from && it.start < cover }
        val ivInsulin =
            intervals.any {
                it.kind != DeliveryKind.Suspended &&
                    (it.rate ?: 0.0) > 0 &&
                    it.start < cover &&
                    (it.end ?: Long.MAX_VALUE) > from
            }
        return !slotInsulin && !ivInsulin
    }

    /** The slots whose start is in `(now − w, now]`. */
    private fun inWindow(
        slots: List<AutoSlot>,
        now: Long,
        w: Long,
    ): List<AutoSlot> = slots.filter { it.start > now - w && it.start <= now }
}
