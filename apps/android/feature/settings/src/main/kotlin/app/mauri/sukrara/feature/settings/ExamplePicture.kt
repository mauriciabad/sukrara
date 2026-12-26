// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GraphConfig

/**
 * [picture] of the made-up day as the card draws it (the registered `settings-example` surface: [ExampleCard]), with the
 * person's settings [config], at the width [modifier] gives it, everything in proportion. [ground]: the colour it stands
 * on when that isn't the preview's. Decorative: what is around it says it in words.
 */
@Composable
internal fun ExamplePicture(
    picture: ExampleCard.Picture,
    config: GraphConfig,
    modifier: Modifier = Modifier,
    ground: Color? = null,
) {
    val resources = LocalResources.current
    val words = remember(resources) { CardWords.of(resources) }
    val quiet = LocalExampleQuiet.current
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val (w, h) = ExampleCard.size(picture)
    Canvas(modifier.aspectRatio(w / h)) {
        drawIntoCanvas {
            ExampleCard.draw(
                it.nativeCanvas,
                picture,
                size.width,
                size.height,
                size.width / w,
                config,
                words,
                dark,
                CardSurface.SETTINGS_EXAMPLE,
                quiet,
                ground?.toArgb(),
            )
        }
    }
}

/** One metric as the picture of its row: what the card draws, on the row. */
@Composable
internal fun MetricPicture(
    picture: ExampleCard.Picture,
    config: GraphConfig,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) = ExamplePicture(picture, config, modifier.size(size), MaterialTheme.colorScheme.surfaceBright)

/** The glucose and its metrics as the picture under an option's words; [share] of the row's width. */
@Composable
internal fun HeaderPicture(
    picture: ExampleCard.Header,
    config: GraphConfig,
    modifier: Modifier = Modifier,
    share: Float = 1f,
) = ExamplePicture(
    picture,
    config,
    modifier.fillMaxWidth(share).padding(top = 10.dp, bottom = 4.dp),
    MaterialTheme.colorScheme.surfaceBright,
)
