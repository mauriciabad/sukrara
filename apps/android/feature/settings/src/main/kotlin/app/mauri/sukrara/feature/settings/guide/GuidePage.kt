// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.guide

import android.content.res.Resources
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.highContrast
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.Guide
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * Settings › Graph and metrics (#303, contracts/guide/guide.json): what every mark on the card and the graph means, the rules
 * first. Each item is a made-up example drawn by the renderer itself (surface `guide`: [Guide]) in the person's unit,
 * ranges, arrow style and pump shape: a part of the card on the card's own ground with its one sentence, which TalkBack
 * reads, or a symbol in a row of its own, with the picture, the name and the words of its row in Settings › Graph
 * or Metrics. The pump's show only to a pump user ([pump]). Reached from Settings › Guides ([GuidesContent]), Help and feedback, the search and home's
 * *Graph and metrics* tip; Back leaves.
 */
@Composable
fun GuideContent(
    pump: Boolean,
    config: GraphConfig,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val words = CardWords.of(LocalContext.current.resources)
    SettingsPage(stringResource(DsR.string.ds_guide_title), onBack, modifier) {
        FooterText(stringResource(R.string.st_guide_intro))
        for (section in Guide.sections(pump)) {
            SettingsGroup(title = stringResource(sectionTitle(section.id))) {
                if (section.items.all { it.part.symbol }) {
                    for (item in section.items) SymbolRow(item, config, words)
                } else {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        for (item in section.items) GuideItem(item, config, words)
                    }
                }
            }
        }
    }
}

/** One symbol, as its row in settings shows it: its picture on the row, its name and what it means. */
@Composable
private fun SymbolRow(
    item: Guide.Item,
    config: GraphConfig,
    words: CardWords,
) {
    val resources = LocalResources.current
    val name = itemName(resources, item.id)
    val text = itemText(resources, item.id)
    if (item.row) {
        InfoRow(name, summary = text)
        CardRow { RowPicture(item, config, words) }
    } else {
        InfoRow(name, summary = text, leading = { SymbolPicture(item, config, words, 1f) })
    }
}

/** The rewards of a time in range ring (70 » 90 » 95 » 100 %), as the guide shows them: under the *Rewards* switch. */
@Composable
internal fun RewardExamples(config: GraphConfig) {
    RowPicture(Guide.ITEMS.first { it.id == "metric-rewards" }, config, CardWords.of(LocalResources.current))
}

/** An item's examples in a row, smaller when the room is narrower. Decorative: the row above says it in words. */
@Composable
private fun RowPicture(
    item: Guide.Item,
    config: GraphConfig,
    words: CardWords,
) = BoxWithConstraints(Modifier.fillMaxWidth().clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
    SymbolPicture(item, config, words, minOf(1f, maxWidth.value / Guide.size(item).first))
}

/** [item]'s example on the settings row's own ground, at [scale]. */
@Composable
private fun SymbolPicture(
    item: Guide.Item,
    config: GraphConfig,
    words: CardWords,
    scale: Float,
) {
    val ground = MaterialTheme.colorScheme.surfaceBright
    val contrast = highContrast()
    val (w, h) = Guide.size(item)
    Canvas(Modifier.size((w * scale).dp, (h * scale).dp)) {
        drawIntoCanvas {
            val dark = ground.luminance() < 0.5f
            Guide.draw(
                it.nativeCanvas,
                item,
                size.width,
                size.height,
                density * scale,
                config,
                words,
                dark,
                CardSurface.GUIDE,
                ground.toArgb(),
                contrast,
            )
        }
    }
}

/** One part of the card: its picture beside its sentence (under it when the picture is the graph), read as the sentence. */
@Composable
private fun GuideItem(
    item: Guide.Item,
    config: GraphConfig,
    words: CardWords,
) {
    val sentence = itemText(LocalResources.current, item.id).orEmpty()
    val text: @Composable (Modifier) -> Unit = { m ->
        Text(sentence, m, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
    val semantics = Modifier.clearAndSetSemantics { contentDescription = sentence }
    if (item.part.wide) {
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
        "chart" -> R.string.st_guide_chart
        "marks" -> R.string.st_marks_title
        "pump-chart" -> R.string.st_guide_pump_chart
        "states" -> R.string.st_pstatus
        "pump-marks" -> R.string.st_guide_pump_marks
        "left" -> R.string.st_graph_left
        else -> error("no title for guide section $id")
    }

/** A symbol's name, its row's in Settings › Graph or Metrics where it has one (guide.json's `name`, GuideStringsTest). */
internal fun itemName(
    res: Resources,
    id: String,
): String =
    res.getString(
        when (id) {
            "metric-tir" -> R.string.st_metric_kind_tir
            "metric-rewards" -> R.string.st_tir_rewards
            "metric-gmi" -> R.string.st_metric_kind_gmi
            "metric-average" -> R.string.st_metric_kind_average
            "metric-cv" -> R.string.st_metric_kind_cv
            "metric-iob" -> R.string.st_metric_kind_iob
            "metric-last" -> R.string.st_last
            "metric-bolus" -> R.string.st_pstatus_bolus
            "metric-extended" -> R.string.st_pstatus_extended
            "status-stopped" -> R.string.st_pstatus_stopped
            "status-paused" -> R.string.st_pstatus_paused
            "status-holding" -> R.string.st_line_zero
            "status-limited" -> R.string.st_pstatus_limited
            "status-manual" -> R.string.st_pstatus_manual
            "status-less" -> R.string.st_pump_mode_less
            "status-more" -> R.string.st_pump_mode_more
            "status-sleep" -> R.string.st_pstatus_sleep
            "mark-rapid" -> R.string.st_marks_rapid
            "mark-long" -> R.string.st_marks_long
            "mark-carbs" -> R.string.st_marks_carbs
            "mark-note" -> R.string.st_marks_note
            "mark-unconfirmed" -> R.string.st_guide_unconfirmed
            "mark-meal-usual" -> R.string.st_guide_meal
            "alarm-stopped" -> R.string.st_guide_alarm_stopped
            "alarm-signal" -> R.string.st_guide_alarm_signal
            "alarm-automation" -> R.string.st_guide_alarm_automation
            "left-sensor" -> R.string.st_left_sensor
            "left-set" -> R.string.st_set_title
            "left-reservoir" -> R.string.st_left_reservoir
            "left-battery" -> R.string.st_left_battery
            else -> error("no name for guide symbol $id")
        },
    )

/** An item's sentence, or what a symbol means (guide.json's `en` / `es`); null = its name says it all. */
internal fun itemText(
    res: Resources,
    id: String,
): String? {
    // no pump's own name here: the guide is the same for everyone
    val auto = res.getString(R.string.st_auto_mode)
    val text =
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
            "metric-tir" -> R.string.st_metric_kind_tir_summary
            "metric-rewards" -> R.string.st_tir_rewards_summary
            "metric-gmi" -> R.string.st_metric_kind_gmi_summary
            "metric-average" -> R.string.st_guide_average
            "metric-cv" -> R.string.st_metric_kind_cv_summary
            "metric-iob" -> R.string.st_metric_kind_iob_summary
            "metric-last" -> R.string.st_last_note
            "metric-bolus" -> R.string.st_pstatus_bolus_sub
            "metric-extended" -> R.string.st_pstatus_extended_sub
            "shape-rate" -> R.string.st_guide_shape_rate
            "shape-holding" -> R.string.st_guide_shape_holding
            "shape-stopped" -> R.string.st_guide_shape_stopped
            "shape-old" -> R.string.st_guide_shape_old
            "chart-readings" -> R.string.st_guide_chart_readings
            "chart-column" -> R.string.st_guide_chart_column
            "chart-treatments" -> R.string.st_guide_chart_treatments
            "chart-insulin" -> R.string.st_guide_chart_insulin
            "chart-floor" -> R.string.st_guide_chart_floor
            "chart-bands" -> R.string.st_guide_chart_bands
            "status-stopped" -> R.string.st_pstatus_stopped_sub
            "status-paused" -> R.string.st_pstatus_paused_sub
            "status-holding" -> return res.getString(R.string.st_line_zero_sub, auto)
            "status-limited" -> return res.getString(R.string.st_pstatus_limited_sub, auto)
            "status-manual" -> return res.getString(R.string.st_pstatus_manual_sub, auto)
            "status-less" -> R.string.st_pstatus_less_sub
            "status-more" -> R.string.st_pstatus_more_sub
            "status-sleep" -> R.string.st_pstatus_sleep_sub
            "mark-unconfirmed" -> R.string.st_guide_unconfirmed_sub
            "mark-meal-usual" -> R.string.st_guide_meal_sub
            "left-sensor" -> R.string.st_left_sensor_row
            "left-set" -> R.string.st_left_set_row
            "left-reservoir" -> R.string.st_left_reservoir_row
            "left-battery" -> R.string.st_left_battery_row
            else -> return null
        }
    return res.getString(text)
}
