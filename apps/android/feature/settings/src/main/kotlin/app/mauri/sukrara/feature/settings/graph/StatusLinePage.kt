// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.designsystem.dialog.Choice
import app.mauri.sukrara.designsystem.dialog.ChoiceDialog
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SplitSwitchRow
import app.mauri.sukrara.designsystem.rows.greyedReadOnly
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewNote
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SeeAlso
import app.mauri.sukrara.feature.settings.SeeAlsoLink
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.SettingsPreview
import app.mauri.sukrara.feature.settings.highContrast
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.FloorKind
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPart
import app.mauri.sukrara.graph.PumpPreview

/**
 * Graph › Pump status line: which statuses show on the line under the graph, each with its picture (its shading, its icon
 * and its line, by the renderer) and what it means; a tap on one chooses whether it also shades the graph above it.
 * Insulin stopped always shows; what the connected pump never sends is greyed under *On other pumps*; without a pump
 * [ChoosePumpRow] is first and everything is greyed. *See also*: the same statuses beside the glucose.
 */
@Composable
fun StatusLineContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) {
    var open by rememberSaveable { mutableStateOf<FloorKind?>(null) }
    val needs = pumpNeeds(pump, actions.openChoosePump)
    val words = PumpWords.of(pump.source?.model)
    val sent = pump.source?.let(::lineKinds)
    val row: @Composable (FloorKind, PumpWords) -> Unit = { k, w -> LineRow(k, w, c, actions, readOnly) { open = k } }
    SettingsPage(stringResource(R.string.st_line), onBack, modifier) {
        ChoosePumpRow(pump, actions)
        SettingsPreview(ExampleCard.Card(pump = true), c, preview, yoursGreyed = needs)
        GreyedBelow(needs) {
            PartSwitch(GraphPart.LINE, c, actions, readOnly)
            GreyedBelow(partShown(GraphPart.LINE, c)) {
                SettingsGroup(title = stringResource(R.string.st_part_shows)) {
                    StoppedRow(usable = needs == null) { open = FloorKind.STOPPED }
                    for (k in FIRST.filter { sent == null || it in sent }) row(k, words)
                    if (sent != null) for (k in REST.filter { it in sent }) row(k, words)
                }
                PreviewNote(stringResource(R.string.st_line_tap))
                val others = (FIRST + REST).filter { if (sent == null) it in REST else it !in sent }
                if (others.isNotEmpty()) {
                    SettingsGroup(
                        title = if (sent == null) null else stringResource(R.string.st_pstatus_others),
                        greyed = if (sent == null) null else Greyed(notSent(pump.source)),
                    ) {
                        // another pump's: the plain words, not this one's
                        for (k in others) row(k, if (sent == null) words else PumpWords.Plain)
                    }
                }
            }
            PartPlaces(GraphPart.LINE, c, actions)
        }
        SeeAlso(
            listOf(
                SeeAlsoLink(
                    stringResource(R.string.st_metrics_title),
                    stringResource(R.string.st_line_see),
                    Section.Metrics,
                    actions.openMetrics,
                ),
            ),
        )
    }
    open?.let { k -> ShadeDialog(k, words, c, actions, readOnly) { open = null } }
}

/** What every pump with an auto mode can say, then what only some send: the page's two groups without a pump. */
private val FIRST = listOf(FloorKind.PAUSED, FloorKind.HOLDING, FloorKind.LIMITED, FloorKind.MANUAL, FloorKind.LESS)
private val REST = listOf(FloorKind.MORE, FloorKind.SLEEP)

/** The line's statuses [source] can send: those beside the glucose, and *Basal at 0*, which Sukrara sees in its doses. */
private fun lineKinds(source: app.mauri.sukrara.core.model.pump.PumpSourceInfo): Set<FloorKind> =
    PumpWords.sends(source).mapNotNull { STATUS[it] }.toSet() + FloorKind.HOLDING

private val STATUS =
    mapOf(
        OverrideKind.Paused to FloorKind.PAUSED,
        OverrideKind.Limited to FloorKind.LIMITED,
        OverrideKind.Manual to FloorKind.MANUAL,
        OverrideKind.Less to FloorKind.LESS,
        OverrideKind.More to FloorKind.MORE,
        OverrideKind.Sleep to FloorKind.SLEEP,
    )

/**
 * *Insulin stopped*: always on the line and shaded. Its switch is on and locked, and its dialog shows what it looks like.
 * Why it is locked is said to someone it can show for ([usable]).
 */
@Composable
private fun StoppedRow(
    usable: Boolean,
    onOpen: () -> Unit,
) {
    val always = stringResource(R.string.st_pstatus_always)
    SplitSwitchRow(
        stringResource(R.string.st_pstatus_stopped),
        true,
        {},
        onOpen,
        summary = listOfNotNull(stringResource(R.string.st_pstatus_stopped_sub), always.takeIf { usable }).joinToString("\n"),
        switchGreyed = Greyed(always),
        leading = { StatusTile(FloorKind.STOPPED, shaded = true) },
    )
}

@Composable
private fun LineRow(
    kind: FloorKind,
    words: PumpWords,
    c: GraphConfig,
    actions: GraphActions,
    readOnly: Boolean,
    onOpen: () -> Unit,
) {
    val (title, sub) = lineWords(kind, words)
    SplitSwitchRow(
        title,
        kind in c.pump.line,
        { actions.lineKind(kind, it) },
        onOpen,
        summary = sub,
        switchGreyed = greyedReadOnly(readOnly),
        leading = { StatusTile(kind, shaded = kind in c.pump.bands) },
    )
}

/** [kind]'s name and what it means: the same as beside the glucose ([statusWords]), and *Basal at 0*, the line's alone. */
@Composable
private fun lineWords(
    kind: FloorKind,
    words: PumpWords,
): Pair<String, String> =
    when (kind) {
        FloorKind.STOPPED -> {
            stringResource(R.string.st_pstatus_stopped) to stringResource(R.string.st_pstatus_stopped_sub)
        }

        FloorKind.HOLDING -> {
            stringResource(R.string.st_line_zero) to stringResource(R.string.st_line_zero_sub, stringResource(words.auto))
        }

        else -> {
            statusWords(STATUS.entries.first { it.value == kind }.key, words)
        }
    }

/** *Line and shading* or *Only the line*, each with its picture. */
@Composable
private fun ShadeDialog(
    kind: FloorKind,
    words: PumpWords,
    c: GraphConfig,
    actions: GraphActions,
    readOnly: Boolean,
    onClose: () -> Unit,
) {
    val theirs = greyedReadOnly(readOnly)
    ChoiceDialog(
        lineWords(kind, words).first,
        listOf(
            Choice(
                stringResource(R.string.st_line_both),
                true,
                stringResource(R.string.st_line_both_sub),
                greyed = theirs,
                below = { StatusStretch(kind, shaded = true) },
            ),
            Choice(
                stringResource(R.string.st_line_only),
                false,
                greyed = if (kind == FloorKind.STOPPED) Greyed(stringResource(R.string.st_pstatus_always)) else theirs,
                below = { StatusStretch(kind, shaded = false) },
            ),
        ),
        kind in c.pump.bands,
        onClose,
    ) { actions.shade(kind, it) }
}

/** [kind]'s picture in its row, by the renderer ([PumpPreview.tile]); decorative. */
@Composable
internal fun StatusTile(
    kind: FloorKind,
    shaded: Boolean,
    modifier: Modifier = Modifier,
) {
    val ground = MaterialTheme.colorScheme.surfaceBright
    val contrast = highContrast()
    Canvas(modifier.size(40.dp)) {
        drawIntoCanvas {
            PumpPreview.tile(it.nativeCanvas, kind, shaded, size.width, ground.toArgb(), ground.luminance() < 0.5f, density, contrast)
        }
    }
}

/** [kind]'s icon alone, in its own colour, by the renderer ([PumpPreview.icon]): the status said, not a part of the graph. */
@Composable
internal fun StatusIcon(
    kind: FloorKind,
    modifier: Modifier = Modifier,
) {
    val dark = MaterialTheme.colorScheme.surfaceBright.luminance() < 0.5f
    Canvas(modifier) { drawIntoCanvas { PumpPreview.icon(it.nativeCanvas, kind, size.width, dark, density) } }
}

/** A wide piece of the graph with [kind] in its middle ([PumpPreview.stretch]), as wide as the dialog; decorative. */
@Composable
private fun StatusStretch(
    kind: FloorKind,
    shaded: Boolean,
) {
    val ground = MaterialTheme.colorScheme.surfaceContainerHigh
    Canvas(
        Modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .aspectRatio(PumpPreview.STRETCH_W / PumpPreview.STRETCH_H)
            .clip(RoundedCornerShape(8.dp)),
    ) {
        val d = size.width / PumpPreview.STRETCH_W
        drawIntoCanvas {
            PumpPreview.stretch(it.nativeCanvas, kind, shaded, size.width, size.height, ground.toArgb(), ground.luminance() < 0.5f, d)
        }
    }
}
