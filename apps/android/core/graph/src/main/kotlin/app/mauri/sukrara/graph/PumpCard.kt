// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.core.model.pump.PumpFresh
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPeak
import app.mauri.sukrara.core.model.pump.PumpState

/**
 * The active-insulin shape's body (Settings › Pump › Shape, not mirrored): the same states and layers, only the outline
 * differs (docs/50 "The active-insulin shape"; the Mac's `PumpShapeKind`).
 */
enum class PumpShapeKind(
    val id: String,
) {
    DROP("drop"),
    COOKIE("cookie"),
    ;

    companion object {
        fun of(id: String?): PumpShapeKind = entries.firstOrNull { it.id == id } ?: DROP
    }
}

/**
 * What the card's active-insulin shape shows: the renderer's pump input, decided by the caller from the pump hub
 * ([of]), so the renderer reads no store (docs/54 G1; the Mac's `PumpCard` the same). [t] = the pump data's own time
 * (struck separately from glucose); [iob] = the pump's own active insulin (null = no data); [sendsIob] false = the
 * source sends none (iLet: no shape); [rate] = what goes in now, u/h (null = no live rate: the neutral form); [usual] =
 * her usual, u/h (null under a day); [peak] = her typical daily peak (the fill's scale); [states] = the states that
 * take a header slot, most important first, with their times and the mode's own words ([PumpSlots] draws them);
 * [alarm] = the pump's alarm while not cleared (the action pills, [StatusBadge.pump]); [stale] = the age (s) from
 * which it is old (struck, "22m ago": [PumpFresh.staleAfterS]); [lost] = the age from which the shape says "no data"
 * ([PumpFresh.lostAfterS]); [chart] = what the chart draws under its plot ([PumpChart]: the stored active insulin, the
 * floor line; null = none); [automation] = the automation level the source said (null = it says none) and
 * [automationT] its own time (null = [t]): while it is automatic and fresh the pump corrects highs itself, so the card
 * hides *Take insulin* ([StatusBadge.card]).
 */
data class PumpCard(
    val t: Long,
    val iob: Double?,
    val sendsIob: Boolean = true,
    val rate: Double?,
    val flow: PumpFlow = PumpFlow.Flowing,
    val usual: Double? = null,
    val peak: Double = PumpPeak.UNTIL_WEEK,
    val bolus: Bolus? = null,
    val extended: Extended? = null,
    val states: List<State> = emptyList(),
    val alarm: AlarmKind? = null,
    val stale: Long = PumpFresh.FLOOR_S,
    val lost: Long = PumpFresh.LOST_S,
    val chart: PumpChart? = null,
    val automation: Automation? = null,
    val automationT: Long? = null,
) {
    /** The kinds of [states], most important first. */
    val overrides: List<OverrideKind> get() = states.map { it.kind }

    /**
     * A state that takes a header slot ([app.mauri.sukrara.core.model.pump.PumpOverride]): since when, its set end
     * (an end: a ring; none: a square), and a mode's own words: its [name] as her system says it ("Temp Target",
     * "Boost"), its [target] (mg/dL) and its [percent] of normal insulin (70, 135).
     */
    data class State(
        val kind: OverrideKind,
        val since: Long? = null,
        val end: Long? = null,
        val name: String? = null,
        val target: Double? = null,
        val percent: Double? = null,
    )

    /** A bolus going in: delivered of programmed (units). */
    data class Bolus(
        val delivered: Double,
        val programmed: Double,
    )

    /**
     * An extended bolus's slow part still going in: its end (epoch s), its whole length (s) and its units (null =
     * unknown): what is still to come is the share of them its time left says.
     */
    data class Extended(
        val end: Long,
        val length: Long,
        val units: Double? = null,
    )

    companion object {
        /**
         * The card's pump input from the pump hub's [state] at [now] ([PumpState.now]: the rate and flow, her usual, her
         * typical peak, the overrides, the bolus now, the source's freshness); null = no pump source, or nothing heard.
         */
        fun of(
            state: PumpState,
            now: Long,
            params: PumpParams = PumpParams(),
        ): PumpCard? {
            val src = state.source ?: return null
            val st = state.status ?: return null
            val n = state.now(now, params) ?: return null
            val b = n.bolus
            val stale = PumpFresh.staleAfterS(src.everyS, src.delayS)
            // a dual wave's slow part hasn't started: its whole length to come, from its end when the source says it
            val slow = b?.extMinutes?.takeIf { (b.extUnits ?: 0.0) > 0 && it > 0 }?.let { it * 60L }
            val extended =
                when {
                    b == null || slow == null -> null
                    b.phase == BolusPhase.Extended -> b.end?.let { Extended(it, slow, b.extUnits) }
                    b.phase == BolusPhase.Starting || b.phase == BolusPhase.Delivering -> Extended(b.end ?: (now + slow), slow, b.extUnits)
                    else -> null
                }
            return PumpCard(
                t = st.t,
                iob = n.iob?.units,
                sendsIob = src.caps.sendsIob,
                rate = n.rate.uh,
                flow = n.rate.flow,
                usual = n.usual,
                peak = n.peak,
                bolus =
                    b?.takeIf { it.phase == BolusPhase.Starting || it.phase == BolusPhase.Delivering }?.let {
                        Bolus(it.delivered ?: 0.0, it.programmed ?: 0.0)
                    },
                extended = extended,
                states = n.overrides.map { o -> state(o.kind, o.since, o.end, n.modes, st.automation?.name) },
                alarm = n.alarm?.kind,
                stale = stale,
                lost = PumpFresh.lostAfterS(stale),
                chart = PumpFloor.chart(state, now),
                automation = st.automation?.state,
                automationT = st.automation?.t,
            )
        }

        /** A slot's state with the running mode's own words (its name, target, percent) when one of its kind runs. */
        private fun state(
            kind: OverrideKind,
            since: Long?,
            end: Long?,
            modes: List<PumpMode>,
            automation: String?,
        ): State {
            val mk =
                when (kind) {
                    OverrideKind.Limited -> ModeKind.Limited
                    OverrideKind.Manual -> ModeKind.Manual
                    OverrideKind.More -> ModeKind.More
                    OverrideKind.Less -> ModeKind.Less
                    OverrideKind.Sleep -> ModeKind.Sleep
                    else -> null
                }
            val m = mk?.let { k -> modes.lastOrNull { it.kind == k } }
            val name = m?.name ?: automation.takeIf { kind == OverrideKind.Limited }
            return State(kind, since, end, name, m?.target, m?.percent)
        }
    }
}
