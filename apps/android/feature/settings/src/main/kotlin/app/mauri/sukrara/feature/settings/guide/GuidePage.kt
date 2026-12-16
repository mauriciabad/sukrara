// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.guide

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.graph.CardPart
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.Guide

/**
 * Settings › What the symbols mean (#303, contracts/guide/guide.json): what every mark on the card and the graph means, the rules
 * first. Each item is a made-up example drawn by the renderer itself (surface `guide`: [Guide]) in the person's unit,
 * ranges, arrow style and pump shape, on the card's own ground in the theme's light or dark, with its one sentence;
 * TalkBack reads the item as that sentence. The pump's items show only to a pump user ([pump]). Reached from the
 * settings overview, its search and home's *What the symbols mean* tip; Back leaves.
 */
@Composable
fun GuideContent(
    pump: Boolean,
    config: GraphConfig,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val words = CardWords.of(LocalContext.current.resources)
    SettingsPage(stringResource(R.string.st_guide_title), onBack, modifier) {
        FooterText(stringResource(R.string.st_guide_intro))
        for (section in Guide.sections(pump)) {
            SettingsGroup(title = stringResource(sectionTitle(section.id))) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    for (item in section.items) GuideItem(item, config, words)
                }
            }
        }
    }
}

/** One mark: its picture beside its sentence (under it when the picture is the graph), read as the sentence. */
@Composable
private fun GuideItem(
    item: Guide.Item,
    config: GraphConfig,
    words: CardWords,
) {
    val sentence = stringResource(itemText(item.id))
    val text: @Composable (Modifier) -> Unit = { m ->
        Text(sentence, m, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
    val semantics = Modifier.clearAndSetSemantics { contentDescription = sentence }
    if (item.part == CardPart.GRAPH) {
        Column(semantics.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GuidePicture(item, config, words, Modifier.fillMaxWidth())
            text(Modifier)
        }
    } else {
        Row(semantics.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            GuidePicture(item, config, words, Modifier.fillMaxWidth(PICTURE_SHARE))
            text(Modifier.weight(1f))
        }
    }
}

/** The share of an item's width a picture beside its sentence takes at most. */
private const val PICTURE_SHARE = 0.55f

/**
 * [item]'s example as the card draws it (the registered `guide` surface): at its own size, smaller when the room is
 * narrower (the same picture scaled), on the card's ground with rounded corners. It settles in the first time it shows
 * (a short scale and fade; none with reduced motion). Decorative: its item says it in words.
 */
@Composable
private fun GuidePicture(
    item: Guide.Item,
    config: GraphConfig,
    words: CardWords,
    modifier: Modifier = Modifier,
) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val ground = Color(GraphPalette.of(dark).bg)
    val (w, h) = Guide.size(item)
    val reduced = LocalReducedMotion.current
    val appear = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, Motion.defaultSpatial(reduced)) }
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        val pad = 8f
        val scale = minOf(1f, maxWidth.value / (w + 2 * pad))
        Canvas(
            Modifier
                .size(((w + 2 * pad) * scale).dp, ((h + 2 * pad) * scale).dp)
                .graphicsLayer {
                    alpha = appear.value.coerceIn(0f, 1f)
                    scaleX = 0.94f + 0.06f * appear.value
                    scaleY = 0.94f + 0.06f * appear.value
                }.clip(RoundedCornerShape(12.dp))
                .background(ground),
        ) {
            val d = density * scale
            drawIntoCanvas { cv ->
                cv.nativeCanvas.save()
                cv.nativeCanvas.translate(pad * d, pad * d)
                Guide.draw(cv.nativeCanvas, item, w * d, h * d, d, config, words, dark, CardSurface.GUIDE)
                cv.nativeCanvas.restore()
            }
        }
    }
}

@StringRes
internal fun sectionTitle(id: String): Int =
    when (id) {
        "rules" -> R.string.st_guide_rules
        "value" -> R.string.st_guide_value_title
        "slots" -> R.string.st_guide_slots
        "shape" -> R.string.st_guide_shape_title
        "states" -> R.string.st_guide_states
        "chart" -> R.string.st_guide_chart
        else -> R.string.st_guide_pump_chart
    }

/** An item's sentence: `st_guide_<id>` (dashes as underscores; guide.json's `en` / `es`, GuideStringsTest). */
@StringRes
internal fun itemText(id: String): Int =
    when (id) {
        "rule-pill" -> R.string.st_guide_rule_pill
        "rule-colour" -> R.string.st_guide_rule_colour
        "rule-ring" -> R.string.st_guide_rule_ring
        "rule-fill" -> R.string.st_guide_rule_fill
        "rule-octagon" -> R.string.st_guide_rule_octagon
        "value" -> R.string.st_guide_value
        "arrow" -> R.string.st_guide_arrow
        "late" -> R.string.st_guide_late
        "old" -> R.string.st_guide_old
        "no-readings" -> R.string.st_guide_no_readings
        "tir" -> R.string.st_guide_tir
        "rewards" -> R.string.st_guide_rewards
        "last" -> R.string.st_guide_last
        "shape" -> R.string.st_guide_shape
        "shape-rate" -> R.string.st_guide_shape_rate
        "shape-holding" -> R.string.st_guide_shape_holding
        "shape-bolus" -> R.string.st_guide_shape_bolus
        "shape-stopped" -> R.string.st_guide_shape_stopped
        "shape-old" -> R.string.st_guide_shape_old
        "state-less" -> R.string.st_guide_state_less
        "state-more" -> R.string.st_guide_state_more
        "state-sleep" -> R.string.st_guide_state_sleep
        "state-limited" -> R.string.st_guide_state_limited
        "state-manual" -> R.string.st_guide_state_manual
        "state-extended" -> R.string.st_guide_state_extended
        "chart-readings" -> R.string.st_guide_chart_readings
        "chart-column" -> R.string.st_guide_chart_column
        "chart-treatments" -> R.string.st_guide_chart_treatments
        "chart-sensor" -> R.string.st_guide_chart_sensor
        "chart-insulin" -> R.string.st_guide_chart_insulin
        "chart-floor" -> R.string.st_guide_chart_floor
        "chart-bands" -> R.string.st_guide_chart_bands
        "chart-pump-marks" -> R.string.st_guide_chart_pump_marks
        "chart-parts" -> R.string.st_guide_chart_parts
        else -> error("no sentence for guide item $id")
    }
