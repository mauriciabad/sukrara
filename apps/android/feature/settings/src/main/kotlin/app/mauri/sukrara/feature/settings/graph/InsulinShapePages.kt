// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.core.model.pump.PumpAmount
import app.mauri.sukrara.core.model.pump.PumpScale
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.PreviewTile
import app.mauri.sukrara.designsystem.rows.PreviewTiles
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsHeader
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedBySwitch
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewFrame
import app.mauri.sukrara.feature.settings.PreviewGround
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.SettingsPreview
import app.mauri.sukrara.feature.settings.numberLabeler
import app.mauri.sukrara.feature.settings.previewGround
import app.mauri.sukrara.feature.settings.showsYours
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.PumpPreview
import app.mauri.sukrara.graph.PumpShapeKind
import app.mauri.sukrara.settings.NumberSpec
import app.mauri.sukrara.settings.SettingsSpec
import java.util.Locale
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * What the shape's pages draw and count with: active insulin and what goes in now (null = not sent), her average insulin
 * rate (u/h; null under a day of data) and her typical daily peak of active insulin, both over the days her scale counts.
 */
data class ShapeData(
    val iob: Double?,
    val rate: Double?,
    val usual: Double?,
    val typical: Double,
) {
    internal fun card(
        iob: Double? = this.iob,
        rate: Double? = this.rate,
    ) = PumpPreview.card(NOW, iob, rate, usual ?: EXAMPLE_USUAL).copy(peak = typical)

    companion object {
        private const val EXAMPLE_USUAL = ExampleCard.RATE

        /** The pictures' clock: the shape draws no time. */
        internal const val NOW = 1_800_000_000L

        val EXAMPLE = ShapeData(ExampleCard.IOB, ExampleCard.RATE, EXAMPLE_USUAL, ExampleCard.PEAK)

        /** [card]'s, as the card shows it now; null = no pump data. */
        fun of(card: PumpCard?): ShapeData? = card?.let { ShapeData(it.iob, it.rate, it.usual, it.peak) }
    }
}

/** The connected pump's own numbers, the example's while there are none. */
private fun PumpHere.shapeOrExample(): ShapeData = shape ?: ShapeData.EXAMPLE

/** [card]'s shape in [kind] as the card draws it, centred in a [size] box on [ground]; decorative. */
@Composable
internal fun ShapePicture(
    card: PumpCard,
    kind: PumpShapeKind,
    scale: PumpScale,
    ground: Color,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val words = remember(resources) { CardWords.of(resources) }
    Canvas(modifier.size(size)) {
        drawIntoCanvas {
            PumpPreview.draw(
                it.nativeCanvas,
                card,
                kind,
                scale,
                ShapeData.NOW,
                words,
                this.size.width / 2,
                this.size.height / 2,
                this.size.minDimension * 0.42f,
                density,
                ground.toArgb(),
                ground.luminance() < 0.5f,
            )
        }
    }
}

/**
 * Active insulin shape (from a metric that shows it, and from Insulin pump): drop or cookie, each as the card draws it
 * now; *How to read it*, the shape across active insulin and the insulin rate; its *Scale*; and the insulin rate under
 * the number: the time it averages and whether automatic corrections count. The shape is each device's own, the rest the
 * wearer's.
 */
@Composable
fun InsulinShapeContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) {
    var averaging by rememberSaveable { mutableStateOf(false) }
    val needs = insulinNeeds(pump, actions.openPump)
    val data = if (preview.showsYours(needs)) pump.shapeOrExample() else ShapeData.EXAMPLE
    val look = c.pump
    val label = numberLabeler()
    val drop = look.shape == PumpShapeKind.DROP
    SettingsPage(stringResource(R.string.st_iob_shape), onBack, modifier) {
        ChoosePumpRow(pump, actions.openPump)
        SettingsPreview(ExampleCard.Header(pump = true, all = false), c, preview, yoursGreyed = needs)
        GreyedBelow(needs) {
            SettingsGroup(title = stringResource(R.string.st_shape)) {
                PreviewTiles(
                    PumpShapeKind.entries.map { k ->
                        PreviewTile(stringResource(shapeName(k))) { ground ->
                            ShapePicture(data.card(), k, look.scale, ground, 88.dp)
                        }
                    },
                    PumpShapeKind.entries.indexOf(look.shape),
                    { actions.shape(PumpShapeKind.entries[it]) },
                )
            }
        }
        SettingsHeader(stringResource(R.string.st_shape_how), Modifier.padding(horizontal = 16.dp))
        PreviewGround(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            ShapeGrid(look.shape, look.scale, data, Modifier.padding(16.dp))
        }
        GreyedBelow(needs) {
            SettingsGroup {
                ValueRow(
                    stringResource(R.string.st_scale),
                    stringResource(if (look.scale.auto) R.string.st_scale_auto else R.string.st_scale_own),
                    actions.openScale,
                    icon = DsR.drawable.ds_ic_scale,
                    description = stringResource(if (drop) R.string.st_scale_sub_drop else R.string.st_scale_sub_cookie),
                )
            }
            SettingsGroup(title = stringResource(R.string.st_shape_rate_group)) {
                ValueRow(
                    stringResource(R.string.st_pump_window),
                    label(SettingsSpec.RATE_WINDOW, look.windowMin.toDouble()),
                    { averaging = true },
                    icon = DsR.drawable.ds_ic_schedule,
                    readOnly = readOnly,
                    description = stringResource(R.string.st_shape_window_sub),
                )
                val told = pump.source?.caps?.separatesAutoBoluses != false
                SwitchRow(
                    stringResource(R.string.st_pump_corrections),
                    look.corrections,
                    { actions.bool(GraphSettings.Pump.Corrections, it) },
                    summary = stringResource(R.string.st_shape_corrections_sub),
                    icon = DsR.drawable.ds_ic_dia_insulin_rapid,
                    greyed = greyedUnless(told, stringResource(R.string.st_pump_not_sent)),
                    readOnly = readOnly && told,
                )
            }
        }
    }
    if (averaging) {
        NumberDialog(
            stringResource(R.string.st_pump_window),
            NumberInput(SettingsSpec.RATE_WINDOW),
            look.windowMin.toDouble(),
            { label(SettingsSpec.RATE_WINDOW, it) },
            { averaging = false },
        ) { actions.number(GraphSettings.Pump.Window, it) }
    }
}

internal fun shapeName(k: PumpShapeKind): Int = if (k == PumpShapeKind.DROP) R.string.st_shape_drop else R.string.st_shape_cookie

private val LABEL_W = 96.dp
private val CELL = 50.dp

/**
 * *How to read it*: [kind] across active insulin (the colour, up to the darkest) and down the insulin rate (the tip or
 * the waves: none, her average, the longest), by the renderer with [scale] and [data]; one sentence for TalkBack.
 */
@Composable
internal fun ShapeGrid(
    kind: PumpShapeKind,
    scale: PumpScale,
    data: ShapeData,
    modifier: Modifier = Modifier,
) {
    val drop = kind == PumpShapeKind.DROP
    val spoken = stringResource(if (drop) R.string.st_shape_how_drop_a11y else R.string.st_shape_how_cookie_a11y)
    val locale = LocalConfiguration.current.locales[0]
    val ground = previewGround()
    val type = MaterialTheme.typography
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val columns = PumpPreview.columns(scale.colour(data.typical))
    val usual = data.usual ?: ShapeData.EXAMPLE.usual!!
    val longest = scale.tip(usual) ?: (2 * usual)
    val rows =
        listOf(
            0.0 to R.string.st_shape_none,
            usual to R.string.st_shape_average,
            longest to R.string.st_shape_maximum,
        ).sortedBy { it.first }
    Column(
        modifier.clearAndSetSemantics { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.width(LABEL_W)) {
                Text(stringResource(if (drop) R.string.st_shape_tip else R.string.st_shape_waves), style = type.labelLarge, color = ink)
                Text(stringResource(R.string.st_shape_rate), style = type.labelMedium, color = soft)
            }
            Column(Modifier.weight(1f)) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.st_shape_colour), style = type.labelLarge, color = ink)
                    Text(stringResource(R.string.st_shape_iob), style = type.labelMedium, color = soft)
                }
                Row {
                    for (v in columns) {
                        Text(
                            PumpAmount.units(v, locale),
                            Modifier.weight(1f),
                            style = type.labelMedium,
                            color = soft,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        for ((rate, word) in rows) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(LABEL_W)) {
                    Text(tipText(rate, locale) + "u/h", style = type.labelMedium, color = ink)
                    Text(stringResource(word), style = type.labelSmall, color = soft)
                }
                for (v in columns) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        ShapePicture(data.copy(usual = usual).card(v, rate), kind, scale, ground, CELL)
                    }
                }
            }
        }
    }
}

/** An insulin rate as these pages write it, to the cent: "1.14". */
private fun tipText(
    uh: Double,
    locale: Locale,
): String =
    String
        .format(locale, "%.2f", uh)
        .let { if (it.any { c -> !c.isDigit() }) it.trimEnd('0').trimEnd('.', ',') else it }

/** One of the two highest values: its settings with their formats, and its words. */
private enum class Top(
    val times: Setting<Double>,
    val timesSpec: NumberSpec,
    val days: Setting<Double>,
    val extra: Setting<Double>,
    val extraSpec: NumberSpec,
    val unit: String,
    val least: Double,
    val value: Int,
    val made: Int,
    val madeExtra: Int,
    val timesSub: Int,
) {
    Colour(
        GraphSettings.Pump.ColourTimes,
        SettingsSpec.COLOUR_TIMES,
        GraphSettings.Pump.ColourDays,
        GraphSettings.Pump.ColourExtra,
        SettingsSpec.COLOUR_EXTRA,
        "u",
        PumpScale.COLOUR_LEAST,
        R.string.st_scale_colour_is,
        R.string.st_scale_colour_made,
        R.string.st_scale_colour_made_extra,
        R.string.st_scale_colour_times_sub,
    ),
    Tip(
        GraphSettings.Pump.TipTimes,
        SettingsSpec.TIP_TIMES,
        GraphSettings.Pump.TipDays,
        GraphSettings.Pump.TipExtra,
        SettingsSpec.TIP_EXTRA,
        "u/h",
        PumpScale.TIP_LEAST,
        R.string.st_scale_tip_is,
        R.string.st_scale_tip_made,
        R.string.st_scale_tip_made_extra,
        R.string.st_scale_tip_times_sub,
    ),
    ;

    fun times(s: PumpScale) = if (this == Colour) s.colourTimes else s.tipTimes

    fun days(s: PumpScale) = if (this == Colour) s.colourDays else s.tipDays

    fun extra(s: PumpScale) = if (this == Colour) s.colourExtra else s.tipExtra

    /** What the multiplier counts: her typical daily peak, her average insulin rate (null = not known yet). */
    fun typical(d: ShapeData): Double? = if (this == Colour) d.typical else d.usual

    fun text(
        v: Double,
        locale: Locale,
    ): String = if (this == Colour) PumpAmount.of(v, locale) else tipText(v, locale)
}

/** The Scale page's open dialog: which of the three numbers of which highest value. */
private enum class ScaleDialog(
    val top: Top,
    val number: Int,
) {
    ColourTimes(Top.Colour, 0),
    ColourDays(Top.Colour, 1),
    ColourExtra(Top.Colour, 2),
    TipTimes(Top.Tip, 0),
    TipDays(Top.Tip, 1),
    TipExtra(Top.Tip, 2),
}

/**
 * Active insulin shape › Scale: what its darkest colour and its longest tip (the cookie's deepest waves) mean. The
 * preview is *How to read it* with the scale in use; *Automatic* (the main switch) adapts both to the last 7 days; off,
 * each is a multiplier of what is typical for the person over some days, plus an extra. Every group says its value now
 * and how it is made; a number that would make it too low is refused.
 */
@Composable
fun ScaleContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) {
    var open by rememberSaveable { mutableStateOf<ScaleDialog?>(null) }
    val needs = insulinNeeds(pump, actions.openPump)
    val scale = c.pump.scale
    val mine = pump.shapeOrExample()
    val drop = c.pump.shape == PumpShapeKind.DROP
    SettingsPage(stringResource(R.string.st_scale), onBack, modifier) {
        ChoosePumpRow(pump, actions.openPump)
        PreviewFrame(preview, yoursGreyed = needs) { yours -> ShapeGrid(c.pump.shape, scale, if (yours) mine else ShapeData.EXAMPLE) }
        GreyedBelow(needs) {
            MainSwitchRow(
                stringResource(R.string.st_scale_auto),
                scale.auto,
                actions.scaleAuto,
                readOnly = readOnly,
                note =
                    stringResource(
                        when {
                            needs != null || readOnly -> R.string.st_scale_auto_note
                            scale.auto -> R.string.st_scale_auto_on
                            else -> R.string.st_scale_auto_off
                        },
                    ),
            )
            GreyedBelow(greyedBySwitch(!scale.auto)) {
                TopGroup(Top.Colour, R.string.st_scale_colour, scale, mine, readOnly, example = needs != null) { open = it }
                val tip = if (drop) R.string.st_scale_tip else R.string.st_scale_waves
                TopGroup(Top.Tip, tip, scale, mine, readOnly, example = needs != null) { open = it }
            }
        }
    }
    open?.let { ScaleNumber(it, c.pump.shape, scale, mine, actions) { open = null } }
}

/** One highest value: what it is now and how it is made, then its three numbers. [example] = not theirs: greyed too. */
@Composable
private fun TopGroup(
    top: Top,
    title: Int,
    scale: PumpScale,
    data: ShapeData,
    readOnly: Boolean,
    example: Boolean,
    onOpen: (ScaleDialog) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val label = numberLabeler()
    val used = scale.used
    val typical = top.typical(data)
    val value = if (top == Top.Colour) scale.colour(data.typical) else scale.tip(data.usual)
    val fixed = top.times(used) <= 0
    val (times, days, extra) = ScaleDialog.entries.filter { it.top == top }
    val says = if (value != null) stringResource(top.value, top.text(value, locale)) else stringResource(R.string.st_scale_unknown)
    val made =
        when {
            fixed -> {
                stringResource(R.string.st_scale_fixed)
            }

            typical == null -> {
                null
            }

            top.extra(used) > 0 -> {
                stringResource(
                    top.madeExtra,
                    top.times(used).plain(locale),
                    top.text(typical, locale),
                    top.extra(used).plain(locale),
                )
            }

            else -> {
                stringResource(top.made, top.times(used).plain(locale), top.text(typical, locale))
            }
        }
    SettingsGroup(title = stringResource(title)) {
        if (example) ValueRow(says, made.orEmpty(), {}) else InfoRow(says, summary = made)
        ValueRow(
            stringResource(R.string.st_scale_times),
            top.times(used).plain(locale) + " ×",
            { onOpen(times) },
            readOnly = readOnly,
            description = stringResource(top.timesSub),
        )
        ValueRow(
            stringResource(R.string.st_scale_days),
            periodLabeler()(top.days(used) * 86_400.0),
            { onOpen(days) },
            greyed = greyedUnless(!fixed, stringResource(R.string.st_scale_days_unused)),
            readOnly = readOnly && !fixed,
            description = stringResource(R.string.st_scale_days_sub),
        )
        ValueRow(
            stringResource(R.string.st_scale_extra),
            extraText(top, top.extra(used), locale),
            { onOpen(extra) },
            readOnly = readOnly,
            description = stringResource(R.string.st_scale_extra_sub),
        )
    }
}

/** "0u", "+ 2u". */
private fun extraText(
    top: Top,
    v: Double,
    locale: Locale,
): String = (if (v > 0) "+ " else "") + v.plain(locale) + top.unit

/** A typed number without trailing zeros: "2.5", "3", "0.35". */
private fun Double.plain(locale: Locale): String = tipText(this, locale)

/** The dialog of one of the six numbers: the highest value it would make under it; one too low is refused. */
@Composable
private fun ScaleNumber(
    which: ScaleDialog,
    kind: PumpShapeKind,
    scale: PumpScale,
    data: ShapeData,
    actions: GraphActions,
    onClose: () -> Unit,
) {
    val top = which.top
    val locale = LocalConfiguration.current.locales[0]
    val days = periodLabeler()
    val least = stringResource(R.string.st_scale_least, top.text(top.least, locale) + top.unit)
    val typical = top.typical(data) ?: ShapeData.EXAMPLE.usual!!
    val (title, spec, setting) =
        when (which.number) {
            0 -> Triple(R.string.st_scale_times, top.timesSpec, top.times)
            1 -> Triple(R.string.st_scale_days, SettingsSpec.SCALE_DAYS, top.days)
            else -> Triple(R.string.st_scale_extra, top.extraSpec, top.extra)
        }
    val now =
        when (which.number) {
            0 -> top.times(scale)
            1 -> top.days(scale).toDouble()
            else -> top.extra(scale)
        }

    fun made(v: Double): Double =
        when (which.number) {
            0 -> v * typical + top.extra(scale)
            1 -> top.least
            else -> top.times(scale) * typical + v
        }
    val drop = kind == PumpShapeKind.DROP
    val called =
        stringResource(
            when {
                top == Top.Colour -> R.string.st_scale_colour
                drop -> R.string.st_scale_tip
                else -> R.string.st_scale_waves
            },
        )
    NumberDialog(
        stringResource(title),
        NumberInput(spec),
        now,
        { v ->
            when (which.number) {
                0 -> v.plain(locale) + " ×"
                1 -> days(v * 86_400.0)
                else -> extraText(top, v, locale)
            }
        },
        onClose,
        // what the two that change it now would make of it
        live = { v -> "$called: ${top.text(made(v), locale)}${top.unit}".takeIf { which.number != 1 } },
        refuse = { v -> least.takeIf { made(v) < top.least - 1e-9 } },
    ) { v -> actions.number(setting, v) }
}
