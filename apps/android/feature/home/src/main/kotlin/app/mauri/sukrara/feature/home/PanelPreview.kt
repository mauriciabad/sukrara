// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mauri.sukrara.graph.PumpCard

/**
 * Home's panel as a live preview on the graph settings pages: the same card, the same readings and the same settings
 * flow, so a change on the page shows here at once (and on every other surface that reads the graph settings). No pill
 * actions: the preview only shows. [sides]: the room around it on the page; none on a preview's own ground. [all]: only its
 * header, with room for every metric and a temporary one (*Metrics order*, [AllMetrics]).
 */
@Composable
fun PanelPreview(
    viewModel: HomeViewModel,
    modifier: Modifier = Modifier,
    sides: Dp = 16.dp,
    all: Boolean = false,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pump by viewModel.pump.collectAsStateWithLifecycle()
    val resources = LocalContext.current.resources
    // the pump's shape and chart too: Settings › Insulin pump's changes show here at once
    val card =
        remember(pump, state.now, state.chartTreatments, state.config) {
            PumpCard.forCard(pump, state.now.epochSecond, state.chartTreatments, state.config.pumpParams())
        }
    if (all) {
        AllMetrics(state.glucose, state.history, state.chartTreatments, state.now, state.config, card, modifier.padding(horizontal = sides))
        return
    }
    PanelCard(
        glucose = state.glucose,
        pump = card,
        history = state.history,
        treatments = state.chartTreatments,
        now = state.now,
        config = state.config,
        modifier = modifier.padding(horizontal = sides),
        pill = pillAction(state),
        pillWords = pillWords(state, resources),
    )
}
