// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.content.Context
import app.mauri.sukrara.core.model.GlucoseUnit

/**
 * What Android's Live Update chip says of a value, the one source of the posted notification and of the settings' picture
 * of it (#346): its icon ([mark], System UI draws it before the text always, so the glucose it belongs to comes first) and
 * its text ([fit]). [value] = the glucose, [insulin] = the active insulin after it; an old value ([late]) is its reading's
 * time [at], since a chip can't strike text through.
 */
data class ChipFace(
    val mark: BarParts.Mark,
    val value: String,
    val insulin: BarInsulin?,
    val unit: GlucoseUnit,
    val late: Boolean,
    /** The reading's time (epoch s). */
    val at: Long,
) {
    /**
     * The text as it fits ([ChipRoom]: System UI leaves out one too wide): the glucose alone when active insulin has no room
     * beside it at its widest (so it never comes and goes with a reading); a late reading's time without its day, then
     * without AM / PM. Null: not even that fits, the icon is the number then ([ChipRoom.icon]).
     */
    fun fit(
        context: Context,
        nowS: Long,
    ): String? {
        val forms =
            if (late) {
                val time = ClockText.time(at)
                listOfNotNull(Freshness.timeText(at, nowS), time, CLOCK_DIGITS.find(time)?.value)
            } else {
                val roomy = insulin == null || ChipRoom.fit(context, listOf(BarParts.chipWidest(unit, insulin))) != null
                listOfNotNull(BarParts.chip(value, insulin).takeIf { roomy }, value)
            }
        return ChipRoom.fit(context, forms.distinct())
    }

    companion object {
        /** A clock time without its AM / PM ("9:08 p. m." → "9:08"): the reading is minutes old, so it still says when. */
        private val CLOCK_DIGITS = Regex("\\d+\\D{1,3}\\d+")

        /** The chip for [look], a reading of [at], with the pump's [insulin] as [shows] asks; null without a value (no chip). */
        fun of(
            look: GlucoseLook,
            at: Long,
            insulin: BarInsulin?,
            shows: BarText,
            unit: GlucoseUnit,
        ): ChipFace? {
            if (!look.shown) return null
            return ChipFace(
                mark = if (look.trend == TrendMark.ARROW) BarParts.Mark.ARROW else BarParts.Mark.RING,
                value = look.text.orEmpty(),
                insulin = insulin.takeIf { shows.insulin && !look.strike },
                unit = unit,
                late = look.strike,
                at = at,
            )
        }
    }
}
