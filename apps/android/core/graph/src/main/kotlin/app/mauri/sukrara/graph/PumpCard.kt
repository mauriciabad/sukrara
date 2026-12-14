// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.core.model.pump.PumpFresh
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
 * her usual, u/h (null under a day); [peak] = her typical daily peak (the fill's scale); [overrides] = the states that
 * take a header slot, most important first; [stale] = the age (s) from which it is old (struck, "22m ago":
 * [PumpFresh.staleAfterS]); [lost] = the age from which the shape says "no data" ([PumpFresh.lostAfterS]).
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
    val overrides: List<OverrideKind> = emptyList(),
    val stale: Long = PumpFresh.FLOOR_S,
    val lost: Long = PumpFresh.LOST_S,
) {
    /** A bolus going in: delivered of programmed (units). */
    data class Bolus(
        val delivered: Double,
        val programmed: Double,
    )

    /** An extended bolus's slow part still going in: its end (epoch s) and its whole length (s). */
    data class Extended(
        val end: Long,
        val length: Long,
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
                extended =
                    b?.takeIf { it.phase == BolusPhase.Extended }?.end?.let { Extended(it, (b.extMinutes ?: 0) * 60L) },
                overrides = n.overrides.map { it.kind },
                stale = stale,
                lost = PumpFresh.lostAfterS(stale),
            )
        }
    }
}
