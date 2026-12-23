// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.alarm

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.feature.home.panelMotion
import app.mauri.sukrara.graph.A11y
import app.mauri.sukrara.graph.CardPart
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.SlotTrack
import app.mauri.sukrara.graph.alarmCardStyle
import app.mauri.sukrara.graph.cardModelOf
import java.time.Instant

/**
 * The glucose card of an alarm's page: the registered `alarm` surface (contracts/graph/surfaces/surfaces.json). It only
 * chooses its size and style; the renderer (`GlucoseCard`) lays out and draws the value, its arrow, what to do and the
 * chart, moving to a new reading as home's card does. TalkBack reads the renderer's sentence.
 */
@Composable
internal fun AlarmCard(
    glucose: GlucoseState,
    treatments: List<Treatment>,
    now: Instant,
    config: GraphConfig,
    modifier: Modifier = Modifier,
    rangeSaid: Boolean = false,
) {
    val resources = LocalContext.current.resources
    val words = remember(resources) { CardWords.of(resources) }
    val palette = GraphPalette.of(MaterialTheme.colorScheme.background.luminance() < 0.5f)
    val model = remember(glucose, treatments, now, words) { cardModelOf(glucose, treatments, now, words) }
    val style = remember(config, rangeSaid) { alarmCardStyle(config, rangeSaid) }
    val spoken = remember(model, style) { A11y.card(model, style, CardSurface.ALARM) }
    val track = remember { SlotTrack() }
    val motion = panelMotion(glucose, now, config, palette, LocalReducedMotion.current, pump = null, track) { 0L }
    val fontScale = LocalDensity.current.fontScale
    Canvas(modifier.testTag("alarm-card").clearAndSetSemantics { contentDescription = spoken }) {
        drawIntoCanvas { canvas ->
            GlucoseCard.draw(
                canvas.nativeCanvas,
                size.width,
                size.height,
                model,
                style,
                palette,
                density,
                CardSurface.ALARM,
                CardPart.ALL,
                motion(),
                fontScale = fontScale,
            )
        }
    }
}
