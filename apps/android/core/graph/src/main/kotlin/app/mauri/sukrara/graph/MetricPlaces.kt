// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.GlucoseUnit
import kotlin.math.floor
import kotlin.math.min

/**
 * Which metrics stand beside the glucose and in what order (contracts/graph/pump/slots.json; README "The metrics beside
 * the glucose"; the Mac's `MetricPlaces` the same): the one decision every card, the Live Update and TalkBack take.
 */
internal object MetricPlaces {
    /** One of the person's metrics that has something to show now; [insulin] = active insulin, which never gives way. */
    data class Metric(
        val insulin: Boolean = false,
    )

    /** One thing shown: the metric at [i] of the metrics given, or the temporary one at [i] of those given. */
    data class Place(
        val i: Int,
        val temporary: Boolean,
    )

    /** What shows, from the main end outwards; [main] = the main metric's index in [places] (-1 = no metric is left). */
    data class Choice(
        val places: List<Place>,
        val main: Int,
    )

    /**
     * At most [n] things: the first [n] [metrics] by rank, then every temporary one by its priority ([treatments]: is it
     * the last treatment?) in a free place, else in the place of the lowest-ranked metric still there. Active insulin
     * never gives way, and a treatment never takes the first metric's place. The main metric is the first still there;
     * the temporary ones follow it, or go before it ([before]), then the other metrics by rank.
     */
    fun of(
        metrics: List<Metric>,
        treatments: List<Boolean>,
        n: Int,
        before: Boolean,
    ): Choice {
        val places = n.coerceAtLeast(0)
        val there = metrics.indices.take(places).toMutableList()
        var free = places - there.size
        val shown = mutableListOf<Place>()
        treatments.forEachIndexed { i, treatment ->
            if (free > 0) {
                free--
            } else {
                val out = there.lastOrNull { !metrics[it].insulin && !(treatment && it == 0) } ?: return@forEachIndexed
                there -= out
            }
            shown += Place(i, temporary = true)
        }
        val left = there.map { Place(it, temporary = false) }
        return if (before) {
            Choice(shown + left, if (left.isEmpty()) -1 else shown.size)
        } else {
            Choice(left.take(1) + shown + left.drop(1), if (left.isEmpty()) -1 else 0)
        }
    }
}

/**
 * How many metrics fit beside the glucose and at what share of their size (contracts/graph/layout/rules.json `smaller`;
 * the Mac's `MetricRoom` the same).
 */
internal object MetricRoom {
    /** The metrics take at most this share of the row, the glucose the rest. */
    const val SHARE = 0.55f

    /** *Make them smaller* never goes under this share of the glucose's size: one fewer instead. */
    const val MIN = 0.72f

    /** A metric is never smaller than this (dp). */
    const val MIN_DP = 30f

    data class Room(
        val count: Int,
        val scale: Float,
    )

    /**
     * Room for at most [want] metrics of [size] px, [gap] px apart, in a row [w] × [h] px ([d] = px per dp) with the
     * glucose ([alone]: in a box of their own, without it), [share] of it theirs. [smaller] = *Make them smaller*;
     * [extra] = the laurels' room with n metrics, px at full size.
     */
    fun of(
        w: Float,
        h: Float,
        size: Float,
        gap: Float,
        d: Float,
        want: Int,
        alone: Boolean,
        smaller: Boolean,
        unit: GlucoseUnit = GlucoseUnit.MGDL,
        share: Float = SHARE,
        extra: (Int) -> Float = { 0f },
    ): Room {
        if (size < MIN_DP * d || want < 1) return Room(0, 1f)

        fun row(n: Int) = if (n == 0) 0f else n * size + (n - 1) * gap + extra(n)
        var fit = floor((w * (if (alone) 1f else share) + gap) / (size + gap)).toInt().coerceIn(0, want)
        // in a box of their own every one fits whole, the laurels' room included
        if (alone) while (fit > 0 && row(fit) > w + 0.5f) fit--
        if (!smaller || fit >= want) return Room(fit, 1f)
        // the glucose as wide as with fewer metrics, at most the widest number at the row's height
        val glucose = if (alone) 0f else min(natural(h, unit), w - fit * (size + gap) - extra(fit))
        for (n in want downTo fit + 1) {
            val s = min(1f, w / (glucose + row(n) + if (alone) 0f else gap))
            if (s >= MIN - 1e-4f && size * s >= MIN_DP * d) return Room(n, s)
        }
        return Room(fit, 1f)
    }

    /** The widest number with its trend's mark at the height [h] ([ValueFace]: the text 1.18 × the box). */
    private fun natural(
        h: Float,
        unit: GlucoseUnit,
    ) = h * 1.18f * (TextModel.width(if (unit == GlucoseUnit.MMOL) "88.8" else "888", 1f) + ValueGlyphs.MARK_BOX * 1.1f)
}
