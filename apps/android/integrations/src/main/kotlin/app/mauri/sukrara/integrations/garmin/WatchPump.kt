// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.pumpStateWord

/**
 * The pump as the watch gets it (contracts/watchface/payload `pump`, docs/54 P3): the pump data's own time [t], when it
 * turns old ([old]: struck, as the card's "22m ago") and when it is lost ([lost]: the card's "no data"), the pump's
 * active insulin ([iob], units; null = its source sends none), and its most important state while fresh ([mode]).
 * Absolute epoch seconds, so the watch strikes it on time with the phone away.
 */
data class WatchPump(
    val t: Long,
    val old: Long,
    val lost: Long,
    val iob: Double?,
    val mode: Mode? = null,
    /** The pump's source sends active insulin (not in the payload: the metrics not chosen start with it then). */
    val sendsIob: Boolean = iob != null,
) {
    /** A state as the card's slot says it: its kind's id, its word or value, its set end (null = none). */
    data class Mode(
        val k: String,
        val w: String,
        val until: Long? = null,
    )

    companion object {
        /**
         * The watch's pump from the card's [card] at [now] (null = no pump card: no pump source, nothing heard): its
         * state's word in the phone's language ([words]) with her own mode names ([names]), the value in her [unit].
         */
        fun of(
            card: PumpCard?,
            now: Long,
            unit: GlucoseUnit,
            words: CardWords,
            names: Map<app.mauri.sukrara.core.model.pump.OverrideKind, String> = emptyMap(),
        ): WatchPump? {
            card ?: return null
            val m = pumpStateWord(card, now, unit, words, names)
            return WatchPump(
                t = card.numberT,
                old = card.numberT + card.stale,
                lost = card.numberT + card.lost,
                iob = card.iob?.takeIf { card.sendsIob },
                sendsIob = card.sendsIob,
                mode = m?.let { Mode(it.kind.id, it.word, it.end) },
            )
        }
    }
}
