// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph.stats

import app.mauri.sukrara.graph.RingSpec

/**
 * The slots' report numbers over [history] (oldest first) up to [nowS], each window computed once: a card model
 * built per reading (home) or per widget frame hands this to [app.mauri.sukrara.graph.CardModel.metricsOf], so a redraw
 * (a scrolled frame, another widget or size of the same frame) never counts a month again. A window that reaches
 * before [history] also counts the [older] stored days (oldest first: the phone keeps 90, the card holds 31;
 * contracts/graph/metrics/stored.json), joined once and only for such a window.
 */
class MetricsCache(
    private val history: List<GlucosePoint>,
    private val nowS: Long,
    private val older: List<GlucosePoint> = emptyList(),
) : (RingSpec, Bands) -> GlucoseMetrics {
    private val computed = HashMap<Pair<Long, Bands>, GlucoseMetrics>()

    /** [older] up to where [history] starts, then [history]. */
    private val all: List<GlucosePoint> by lazy {
        val start = history.firstOrNull()?.t ?: Long.MAX_VALUE
        val before = older.indexOfFirst { it.t >= start }.let { if (it < 0) older.size else it }
        ArrayList<GlucosePoint>(before + history.size).apply {
            addAll(older.subList(0, before))
            addAll(history)
        }
    }

    @Synchronized
    override fun invoke(
        spec: RingSpec,
        bands: Bands,
    ): GlucoseMetrics =
        computed.getOrPut(spec.windowS to bands) {
            val from = nowS - spec.windowS
            val reachesOlder =
                older.isNotEmpty() && older.first().t < (history.firstOrNull()?.t ?: Long.MAX_VALUE) &&
                    from < (history.firstOrNull()?.t ?: Long.MAX_VALUE)
            GlucoseMetrics.of(if (reachesOlder) all else history, from, nowS, bands)
        }
}
