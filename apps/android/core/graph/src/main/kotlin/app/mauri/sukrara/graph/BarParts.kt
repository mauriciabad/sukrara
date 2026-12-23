// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.pump.PumpState
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

/**
 * *What the text shows* (Settings › Status bar, `pump.iobBeside`, each device's own): the glucose, or active insulin too,
 * after it or first. The chip's arrow is its icon, always first: there [INSULIN_FIRST] is [WITH_INSULIN].
 */
enum class BarText(
    val key: String,
) {
    GLUCOSE("no"),
    WITH_INSULIN("after"),
    INSULIN_FIRST("first"),
    ;

    val insulin: Boolean get() = this != GLUCOSE

    companion object {
        /** A stored value; anything else reads as the default. */
        fun of(key: String?): BarText = entries.firstOrNull { it.key == key } ?: GLUCOSE
    }
}

/** A pump's active insulin for the status bar: [units] null = no data from it now, [old] = struck where a place can. */
data class BarInsulin(
    val units: Double?,
    val old: Boolean = false,
) {
    companion object {
        /** Of the pump hub's [state] at [now] (epoch s), as fresh as the card judges it; null = no pump sends it. */
        fun of(
            state: PumpState,
            now: Long,
        ): BarInsulin? {
            if (state.source?.caps?.sendsIob != true) return null
            val card = PumpCard.forCard(state, now, emptyList())
            return when (card?.let { PumpGlance.fresh(it, now) }) {
                PumpGlance.Fresh.LIVE -> BarInsulin(card.iob)
                PumpGlance.Fresh.OLD -> BarInsulin(card.iob, old = true)
                PumpGlance.Fresh.NONE, null -> BarInsulin(null)
            }
        }
    }
}

/**
 * What the status bar says, the one source of the Live Update chip's text, of the text the System UI module writes and of
 * the settings' picture of both (#315): the words in their order, standing as close as in plain text ([text], [pieces]).
 * Nothing beside them moves with a reading: active insulin always has one decimal, so a number changes its width only when
 * it gets another digit, and the module's view is as wide as the widest text ([widest]).
 */
data class BarParts(
    val parts: List<Part>,
) {
    /** What stands after the glucose, or in its place: drawn in a square as high as the text. */
    enum class Mark { ARROW, RING, NO_READINGS, ENDED }

    sealed interface Part

    /** A number or a state's words. */
    data class Word(
        val text: String,
        val struck: Boolean = false,
        val insulin: Boolean = false,
    ) : Part

    data class Sign(
        val mark: Mark,
    ) : Part

    /** One stretch of the text: a [part], or what separates two (null). */
    data class Piece(
        val text: String,
        val part: Part?,
    )

    /** The text in stretches: the arrow a hair space from its glucose, the rest a space apart; a sign is [SIGN]. */
    fun pieces(): List<Piece> =
        buildList {
            parts.forEachIndexed { i, p ->
                if (i > 0) {
                    val before = parts[i - 1]
                    val arrow = p is Sign && before is Word && !before.insulin
                    add(Piece(if (arrow) HAIR else " ", null))
                }
                add(Piece(if (p is Word) p.text else SIGN, p))
            }
        }

    val text: String get() = pieces().joinToString("") { it.text }

    companion object {
        /** Where a sign is drawn (the character Android's image spans take). */
        const val SIGN = "\uFFFC"
        private const val HAIR = "\u200A"

        /** No data from the pump now. */
        const val NO_DATA = "–"

        /**
         * The text for [look] with the pump's [insulin] (null = none, or not chosen) as [show] orders them. No readings
         * or an ended sensor: their sign in the glucose's place, the rest right after it. [arrows]: a number of arrows has
         * none when steady, so nothing stands there.
         */
        fun of(
            look: GlucoseLook,
            insulin: BarInsulin?,
            show: BarText,
            arrows: ArrowStyle = ArrowStyle.TURNING,
            locale: Locale = Locale.getDefault(),
        ): BarParts {
            val glucose =
                when (look.state) {
                    GlucoseLook.State.VALUE -> {
                        val arrow = look.trend == TrendMark.ARROW
                        val steady = arrow && arrows == ArrowStyle.STACKED && look.band == 0
                        listOfNotNull(
                            Word(look.text.orEmpty(), look.strike),
                            Sign(if (arrow) Mark.ARROW else Mark.RING).takeUnless { steady },
                        )
                    }

                    GlucoseLook.State.WARMING_UP -> {
                        // no time to show: as without readings
                        listOf(look.warmup?.let { Word(it) } ?: Sign(Mark.NO_READINGS))
                    }

                    GlucoseLook.State.ENDED -> {
                        listOf(Sign(Mark.ENDED))
                    }

                    GlucoseLook.State.NO_READINGS, GlucoseLook.State.NONE -> {
                        listOf(Sign(Mark.NO_READINGS))
                    }
                }
            return ordered(glucose, insulin?.let { Word(units(it.units, locale), it.old && it.units != null, insulin = true) }, show)
        }

        /** The widest text a reading brings: three digits, the arrow and, with [insulin], two digits and a decimal (a minus and one while below zero). */
        fun widest(
            unit: GlucoseUnit,
            insulin: BarInsulin?,
            show: BarText,
            locale: Locale = Locale.getDefault(),
        ): BarParts =
            ordered(
                listOf(Word(widestGlucose(unit, locale)), Sign(Mark.ARROW)),
                insulin?.let { Word(widestInsulin(it, locale), insulin = true) },
                show,
            )

        private fun ordered(
            glucose: List<Part>,
            insulin: Word?,
            show: BarText,
        ): BarParts =
            BarParts(
                when {
                    insulin == null || !show.insulin -> glucose
                    show == BarText.INSULIN_FIRST -> listOf(insulin) + glucose
                    else -> glucose + insulin
                },
            )

        /**
         * The chip's text for the glucose [glucose]: "124", or "124 2.4u" ("124 –" with no data, or with an old one: a
         * chip can't strike it). Its arrow is its icon.
         */
        fun chip(
            glucose: String,
            insulin: BarInsulin?,
            locale: Locale = Locale.getDefault(),
        ): String = if (insulin == null) glucose else "$glucose ${units(insulin.units.takeUnless { insulin.old }, locale)}"

        /** The widest [chip] with active insulin ("888 88.8u"): where it has no room, the chip says the glucose alone ([ChipRoom]). */
        fun chipWidest(
            unit: GlucoseUnit,
            insulin: BarInsulin,
            locale: Locale = Locale.getDefault(),
        ): String = "${widestGlucose(unit, locale)} ${widestInsulin(insulin, locale)}"

        /** Active insulin with one decimal always ("0.0u", "2.4u", "−0.3u"); [NO_DATA] for null. */
        fun units(
            units: Double?,
            locale: Locale = Locale.getDefault(),
        ): String = units?.let { amount(it, locale) + "u" } ?: NO_DATA

        /** [units]' number alone (the notification's icon). */
        fun amount(
            units: Double,
            locale: Locale = Locale.getDefault(),
        ): String {
            val n = "%.1f".format(Locale.ROOT, abs(units))
            val sign = if (units < 0 && n != "0.0") "−" else ""
            return sign + n.replace('.', separator(locale))
        }

        private fun widestGlucose(
            unit: GlucoseUnit,
            locale: Locale,
        ) = if (unit == GlucoseUnit.MGDL) "888" else "88${separator(locale)}8"

        private fun widestInsulin(
            insulin: BarInsulin,
            locale: Locale,
        ) = (if ((insulin.units ?: 0.0) < 0) "−8" else "88") + "${separator(locale)}8u"

        private fun separator(locale: Locale) = DecimalFormatSymbols.getInstance(locale).decimalSeparator
    }
}
