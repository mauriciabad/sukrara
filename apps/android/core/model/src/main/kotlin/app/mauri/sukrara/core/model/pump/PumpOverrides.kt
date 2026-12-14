// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

/** A state that takes a header slot: since when, and its set end (an end: a ring; none: a square). */
data class PumpOverride(
    val kind: OverrideKind,
    val since: Long?,
    val end: Long?,
)

/**
 * The states that take a header slot, most important first (contracts/pump/README.md "Overrides"; cases/overrides.json;
 * docs/50 "Slots and their priority"; the Mac's PumpOverrides the same). G2 draws them.
 */
object PumpOverrides {
    /** [treatment]: the last treatment logged in Sukrara (kind [OverrideKind.Treatment]) while it holds a slot. */
    fun active(
        now: Long,
        status: PumpStatus,
        modes: List<PumpMode>,
        treatment: PumpOverride? = null,
    ): List<PumpOverride> {
        val out = mutableListOf<PumpOverride>()
        val running = modes.filter { it.start <= now && (it.end == null || it.end > now) }.sortedByDescending { it.start }
        val d = status.delivery
        val flow = PumpRate.stateFlow(now, status, modes)
        when (flow) {
            PumpFlow.Stopped -> {
                val m = running.firstOrNull { it.kind == ModeKind.Stopped }
                out += PumpOverride(OverrideKind.Stopped, m?.start, null)
            }

            PumpFlow.PauseOver -> {
                val m = running.firstOrNull { it.kind == ModeKind.Pause }
                out += PumpOverride(OverrideKind.PauseOver, m?.expectedEnd ?: d?.until, null)
            }

            PumpFlow.Paused -> {
                val m = running.firstOrNull { it.kind == ModeKind.Pause }
                out +=
                    if (m != null) {
                        PumpOverride(OverrideKind.Paused, m.start, m.expectedEnd)
                    } else {
                        PumpOverride(OverrideKind.Paused, null, d?.until)
                    }
            }

            else -> {
                Unit
            }
        }
        // a stop or a pause cancels any bolus on every pump: a bolus only beside insulin that flows
        val b = status.bolus
        if (b != null && (flow == null || flow == PumpFlow.Holding)) {
            when (b.phase) {
                BolusPhase.Starting, BolusPhase.Delivering -> {
                    out += PumpOverride(OverrideKind.Bolus, null, null)
                    // a dual wave: its slow part to come takes its own place (until its end, when the source says it)
                    if ((b.extUnits ?: 0.0) > 0 && (b.extMinutes ?: 0) > 0) out += PumpOverride(OverrideKind.Extended, null, b.end)
                }

                BolusPhase.Extended -> {
                    if (b.end == null || b.end > now) out += PumpOverride(OverrideKind.Extended, null, b.end)
                }

                else -> {
                    Unit
                }
            }
        }
        for (m in running) {
            if (m.expectedEnd != null && m.expectedEnd <= now) continue
            val kind =
                when (m.kind) {
                    ModeKind.Limited -> OverrideKind.Limited
                    ModeKind.Manual -> OverrideKind.Manual
                    ModeKind.More -> OverrideKind.More
                    ModeKind.Less -> OverrideKind.Less
                    ModeKind.Sleep -> OverrideKind.Sleep
                    ModeKind.Pause, ModeKind.Stopped -> null
                } ?: continue
            if (out.none { it.kind == kind }) out += PumpOverride(kind, m.start, m.expectedEnd)
        }
        val auto = status.automation
        val fromStatus =
            when (auto?.state) {
                Automation.Limited -> OverrideKind.Limited
                Automation.Manual, Automation.Off -> OverrideKind.Manual
                else -> null
            }
        if (fromStatus != null && out.none { it.kind == fromStatus }) out += PumpOverride(fromStatus, auto?.since, null)
        if (treatment != null) out += treatment.copy(kind = OverrideKind.Treatment)
        return out.sortedBy { it.kind.ordinal }
    }
}
