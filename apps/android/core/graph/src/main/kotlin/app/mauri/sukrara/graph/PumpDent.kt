// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The dent (docs/50 "The chart", the owner 2026-12-13; contracts/graph/place/place.json `dent`; the Mac's `PumpDent` the
 * same): the pump's badges stack on the sensor badge (bottom left) and take room only from the bottom part, the
 * active-insulin band, the marker lane and the hour row, each as far as the widest row beside it; the plot and its %
 * column keep their normal left edge. The rows are [GlucoseGraph.SENSOR_DP] + [GAP_DP] apart, bottom up from the sensor
 * badge (or from the hour row without one), as many as fit under the plot: three with the band, one without (the small
 * widget, the notification), the most urgent kept ([PumpBadges.pick]). Decided from the chart's geometry alone (a pump
 * card with badges keeps its marker lane), so the dent never jumps while data comes in. Widths are the [TextModel]'s
 * (the room the sensor badge keeps free, [GlucoseGraph.sensorWidth]), so both apps dent the same. [bandX], [laneX],
 * [hourX] = where each dented layer starts again (null = not dented); [room] = the rows the bottom part holds.
 */
internal data class PumpDent(
    val rows: List<Row>,
    val room: Int,
    val bandX: Float? = null,
    val laneX: Float? = null,
    val hourX: Float? = null,
) {
    /** A row drawn: its item and its top. */
    data class Row(
        val item: PumpBadges.Item,
        val y: Float,
    )

    /** Whether a marker at [px] stays clear of the marker lane's dent: one under it is left out with its label. */
    fun clearOfLane(
        px: Float,
        d: Float,
    ) = laneX?.let { px - 5.5f * d >= it } ?: true

    companion object {
        /** The space between two rows (dp). */
        const val GAP_DP = 3f

        /** How far past a row's room its layer starts again (dp), beyond the badge's erased outline. */
        const val MARGIN_DP = 3f

        /** How far the active-insulin area fades in from the band's dent edge (dp). */
        const val FADE_DP = 10f

        /**
         * The dent of a chart whose area ends at [maxY] (its left edge [minX]), with [lane1] of second label lane, the
         * pump's strip [under] the plot (null = none), and the sensor badge's [sensor] label (null = no badge in the hour row). [d] =
         * px per dp, [ts] = the chart's text scale.
         */
        fun of(
            items: List<PumpBadges.Item>,
            minX: Float,
            maxY: Float,
            lane1: Float,
            under: PumpArea.Strip?,
            sensor: String?,
            d: Float,
            ts: Float = 1f,
        ): PumpDent {
            val t = d * ts
            val h = GlucoseGraph.SENSOR_DP * t
            val pitch = h + GAP_DP * d
            val sensorY = GlucoseGraph.sensorTop(maxY, lane1, d, ts)
            val bottom = maxY - GlucoseGraph.TEXT_ROW_DP * t - lane1
            val laneTop = bottom - 12 * d
            val strip = (under?.dp ?: 0f) * d
            val plotBottom = laneTop - strip
            val above = max(0, floor((sensorY - (plotBottom + 2 * d) + 0.5f * d) / pitch).toInt())
            val hasSensor = sensor != null
            val room = min(if (hasSensor) above else above + 1, PumpBadges.MAX_ITEMS - if (hasSensor) 1 else 0)
            // the sensor badge dents the hour row on a pump card: a treatment label keeps clear of it
            var hourX = sensor?.let { minX + GlucoseGraph.sensorWidth(it, t) + GlucoseGraph.BADGE_CUT_DP * d }
            var bandX: Float? = null
            var laneX: Float? = null
            val rows = ArrayList<Row>()
            PumpBadges.pick(items, room).forEachIndexed { i, item ->
                val y = sensorY - (if (hasSensor) i + 1 else i) * pitch
                rows += Row(item, y)
                val x = minX + PumpBadges.room(item, h) + GlucoseGraph.BADGE_CUT_DP * d + MARGIN_DP * d

                fun beside(
                    a: Float,
                    b: Float,
                ) = min(y + h, b) - max(y, a) > 1 * d
                if (strip > 0 && beside(plotBottom, laneTop)) bandX = max(bandX ?: x, x)
                if (beside(laneTop, bottom)) laneX = max(laneX ?: x, x)
                if (beside(bottom, maxY)) hourX = max(hourX ?: x, x)
            }
            return PumpDent(rows, room, bandX, laneX, hourX)
        }
    }
}
