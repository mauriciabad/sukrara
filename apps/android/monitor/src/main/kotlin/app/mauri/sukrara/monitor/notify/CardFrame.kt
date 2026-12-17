// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.notify

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.MetricsCache
import app.mauri.sukrara.graph.stats.toPoint
import java.time.Instant

/**
 * What the custom card draws besides the content: the hub state, the treatments, the graph settings, the theme, and the
 * stored days before the live window ([stored], for the slots' 7–30-day windows).
 */
data class CardFrame(
    val state: GlucoseState,
    val treatments: List<Treatment>,
    val config: GraphConfig,
    val dark: Boolean,
    val stored: List<Reading> = emptyList(),
    /** The stored days before [stored] (up to 90): a metric set over more than 31 days counts them. */
    val older: List<GlucosePoint> = emptyList(),
    /** The pump hub's state (docs/54 G7): the card is a pump card; none = no pump. */
    val pump: PumpState = PumpState.None,
) {
    /** The card's pump input at [now] (old pump data struck by its own age); null = no pump. */
    fun pumpCard(now: Instant): PumpCard? = PumpCard.forCard(pump, now.epochSecond, treatments, config.pumpParams())

    /** The stored days as points, mapped once per frame (they change hourly; the live window is joined per call). */
    private val storedPoints by lazy { stored.map { it.toPoint() } }

    /** The slots' numbers over the stored days and the live window, as home and the widgets count them. */
    fun slots(now: Instant): MetricsCache {
        val start = state.recent.firstOrNull()?.t
        val older = if (start == null) storedPoints else storedPoints.filter { it.t < start.epochSecond }
        return MetricsCache(older + state.recent.map { it.toPoint() }, now.epochSecond, this.older)
    }
}
