// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import android.icu.text.ListFormatter
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.AmountText
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.designsystem.dialog.Choice
import app.mauri.sukrara.designsystem.dialog.ChoiceDialog
import app.mauri.sukrara.designsystem.dialog.LocalGlucoseUnit
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.rows.ActionRow
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.DangerRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.ONE_LINE_SEPARATOR
import app.mauri.sukrara.designsystem.rows.OnOffPlaceDialog
import app.mauri.sukrara.designsystem.rows.PlaceSummary
import app.mauri.sukrara.designsystem.rows.PlaceValue
import app.mauri.sukrara.designsystem.rows.PlaceWords
import app.mauri.sukrara.designsystem.rows.PlacesRow
import app.mauri.sukrara.designsystem.rows.PlacesSwitchRow
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedBySwitch
import app.mauri.sukrara.designsystem.rows.greyedReadOnly
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.onOffText
import app.mauri.sukrara.designsystem.rows.placeSummary
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewNote
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SeeAlso
import app.mauri.sukrara.feature.settings.SeeAlsoLink
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.SettingsPreview
import app.mauri.sukrara.feature.settings.glucoseLabeler
import app.mauri.sukrara.feature.settings.numberLabeler
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.graph.BadgeFormat
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.FloorKind
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.GraphPart
import app.mauri.sukrara.graph.GraphPlace
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.MarkShow
import app.mauri.sukrara.graph.PumpShapeKind
import app.mauri.sukrara.graph.RingSpec
import app.mauri.sukrara.graph.SlotKind
import app.mauri.sukrara.graph.TreatmentKindMark
import app.mauri.sukrara.graph.stats.Band
import app.mauri.sukrara.graph.stats.TirRange
import app.mauri.sukrara.settings.NumberSpec
import app.mauri.sukrara.settings.SettingsSpec
import app.mauri.sukrara.core.designsystem.R as DsR

/** What the Graph pages can do (the ViewModel's edits; no-ops in screenshots). */
class GraphActions(
    val number: (app.mauri.sukrara.core.data.settings.Setting<Double>, Double) -> Unit = { _, _ -> },
    val bool: (app.mauri.sukrara.core.data.settings.Setting<Boolean>, Boolean) -> Unit = { _, _ -> },
    val lines: (List<Int>) -> Unit = {},
    /** The main, second and third metric (its kind, period and dimmed). */
    val slots: (List<RingSpec>) -> Unit = {},
    val lastOn: (Boolean) -> Unit = {},
    val ringRange: (TirRange) -> Unit = {},
    val ringOrder: (List<Band>) -> Unit = {},
    val marks: (MarkShow) -> Unit = {},
    /** A place's own time shown (0 = Same as the app). */
    val placeHours: (GraphPlace, Double) -> Unit = { _, _ -> },
    /** A part of the graph: the app's switch, and a place's own (null = Same as the app). */
    val part: (GraphPart, Boolean) -> Unit = { _, _ -> },
    val partPlace: (GraphPart, GraphPlace, Boolean?) -> Unit = { _, _, _ -> },
    val openPart: (GraphPart) -> Unit = {},
    val openTime: () -> Unit = {},
    /** A status on the pump status line or not, and whether it also shades the graph. */
    val lineKind: (FloorKind, Boolean) -> Unit = { _, _ -> },
    val shade: (FloorKind, Boolean) -> Unit = { _, _ -> },
    /** What the reservoir's or the battery's time left says. */
    val format: (GraphPart, BadgeFormat) -> Unit = { _, _ -> },
    /** The active insulin's shape, and its scale set by Sukrara or by the person. */
    val shape: (PumpShapeKind) -> Unit = {},
    val scaleAuto: (Boolean) -> Unit = {},
    val openScale: () -> Unit = {},
    val reset: (GraphSection) -> Unit = {},
    val openMarks: () -> Unit = {},
    /** Settings › Readings (the ranges: Graph's *Ranges* row, Time in range ring's *See also*). */
    val openReadings: () -> Unit = {},
    /** Metrics' pages: a metric's, the last treatment's, the time in range ring's. */
    val openMetric: (MetricSlot) -> Unit = {},
    val openLast: () -> Unit = {},
    val openRings: () -> Unit = {},
    /** *Metrics shown*: in the app, when they don't fit, and a place's own (null = Same as the app). */
    val metricsShown: (Int) -> Unit = {},
    val metricsSmaller: (Boolean) -> Unit = {},
    val metricsPlace: (GraphPlace, Int?) -> Unit = { _, _ -> },
    /** *Metrics order*: the main metric on the left, the temporary ones before it. */
    val mainLeft: (Boolean) -> Unit = {},
    val temporaryBefore: (Boolean) -> Unit = {},
    /** One of the pump's statuses shows beside the glucose or not. */
    val pumpStatus: (OverrideKind, Boolean) -> Unit = { _, _ -> },
    val openShown: () -> Unit = {},
    val openOrder: () -> Unit = {},
    val openPumpStatus: () -> Unit = {},
    /** Settings › Source's *Choose pump*, and Source itself (the pump's row of a page that needs its data). */
    val openChoosePump: () -> Unit = {},
    val openSource: () -> Unit = {},
    /** Settings › Insulin pump, Infusion set, Sensor end and Metrics, and the active insulin's shape. */
    val openPump: () -> Unit = {},
    val openSet: () -> Unit = {},
    val openSensorEnd: () -> Unit = {},
    val openMetrics: () -> Unit = {},
    val openGraph: () -> Unit = {},
    val openShape: () -> Unit = {},
    /** Settings › Android Auto: its cover has its own *Metrics shown*. */
    val openAndroidAuto: () -> Unit = {},
)

/** The page's open dialog (one at a time), saved across rotation. */
private sealed interface GraphDialog : java.io.Serializable {
    data object AddLine : GraphDialog

    data object Grid : GraphDialog

    data object AppHours : GraphDialog

    data class PlaceHours(val place: GraphPlace) : GraphDialog
}

/** A section's Reset icon beside its title, shown only while the section differs from the defaults. */
@Composable
fun ResetIcon(
    section: GraphSection,
    config: GraphConfig,
    title: String,
    onReset: (GraphSection) -> Unit,
    modifier: Modifier = Modifier,
    pump: Boolean = false,
) {
    if (!section.changed(config, pump)) return
    IconButton(onClick = { onReset(section) }, modifier) {
        Icon(painterResource(DsR.drawable.ds_ic_restart_alt), contentDescription = stringResource(R.string.st_reset_section, title))
    }
}

/** The live card on top of a graph page: the app's own panel, drawn by the app (empty in tests without one). */
@Composable
fun PreviewCard(
    preview: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().padding(vertical = 8.dp)) { preview() }
}

/** A metric's period in words: "12 h", "1 day", "7 days". */
@Composable
fun periodLabeler(): (Double) -> String {
    val h = stringResource(DsR.string.ds_unit_h)
    val res = LocalResources.current
    return { s ->
        val sec = s.toLong()
        val days = (sec / 86_400L).toInt()
        if (sec % 86_400L == 0L) res.getQuantityString(DsR.plurals.ds_days, days, days) else "${sec / 3_600L} $h"
    }
}

@Composable
fun placeName(p: GraphPlace): String =
    stringResource(
        when (p) {
            GraphPlace.APP -> R.string.st_place_app
            GraphPlace.NOTIFICATION -> R.string.st_place_notification
            GraphPlace.WIDGETS -> R.string.st_place_widgets
        },
    )

/** Where a value applies, as a summary line says it: "in the app", "in the notification", "on widgets". */
@Composable
internal fun placeWhere(p: GraphPlace): String =
    stringResource(
        when (p) {
            GraphPlace.APP -> R.string.st_where_app
            GraphPlace.NOTIFICATION -> R.string.st_where_notification
            GraphPlace.WIDGETS -> R.string.st_where_widgets
        },
    )

/** Where a per-place setting applies: the app, the notification, the widgets. */
@DrawableRes
fun placeIcon(p: GraphPlace): Int =
    when (p) {
        GraphPlace.APP -> DsR.drawable.ds_ic_smartphone
        GraphPlace.NOTIFICATION -> DsR.drawable.ds_ic_notifications
        GraphPlace.WIDGETS -> DsR.drawable.ds_ic_widgets
    }

/** How the places' summaries say things in this locale (the platform's list formatter joins places). */
@Composable
internal fun placeWords(separator: String = ONE_LINE_SEPARATOR): PlaceWords {
    val locale = LocalConfiguration.current.locales[0]
    val valueWhere = stringResource(R.string.st_value_where)
    return PlaceWords(
        app = stringResource(R.string.st_where_app),
        join = { ListFormatter.getInstance(locale).format(it) },
        valueWhere = { v, w -> String.format(locale, valueWhere, v, w) },
        separator = separator,
    )
}

/** Time shown's summary (#209): the app's value and only the places that differ ([spoken]: hours in full, for TalkBack). */
@Composable
private fun hoursSummary(
    c: GraphConfig,
    spoken: Boolean,
): PlaceSummary {
    val label = numberLabeler()
    val res = LocalResources.current
    // nothing differs: the app's alone, as a sentence
    if (GraphPlace.OWN.all { (c.placeHours[it] ?: c.appHours) == c.appHours }) {
        return PlaceSummary.Plain(stringResource(R.string.st_hours_last, label(SettingsSpec.GRAPH_HOURS, c.appHours.toDouble())))
    }
    val text: (Int) -> String =
        if (spoken) {
            { h -> res.getQuantityString(R.plurals.st_hours_spoken, h, h) }
        } else {
            { h -> label(SettingsSpec.GRAPH_HOURS, h.toDouble()) }
        }
    val places = GraphPlace.OWN.map { PlaceValue(placeWhere(it), c.placeHours[it]) }
    return placeSummary(c.appHours, places, switchRow = false, text = text, words = placeWords(if (spoken) ", " else ONE_LINE_SEPARATOR))
}

/** A range's name with its span, a limit in the range beyond it ("High · 180–249"), as the ring-order list says it. */
@Composable
fun bandName(
    band: Band,
    c: GraphConfig,
): String {
    val b = c.bands
    return when (band) {
        Band.VERY_LOW -> stringResource(R.string.st_ring_very_low, b.veryLow)
        Band.LOW -> b.span(band).let { (lo, hi) -> stringResource(R.string.st_ring_low, lo!!, hi!!) }
        Band.TIGHT -> b.span(band).let { (lo, hi) -> stringResource(R.string.st_ring_tight, lo!!, hi!!) }
        Band.TARGET -> b.span(band).let { (lo, hi) -> stringResource(R.string.st_ring_target, lo!!, hi!!) }
        Band.HIGH -> b.span(band).let { (lo, hi) -> stringResource(R.string.st_ring_high, lo!!, hi!!) }
        Band.VERY_HIGH -> stringResource(R.string.st_ring_very_high, b.veryHigh)
    }
}

/**
 * Settings › Graph (#315, docs/35): the preview, then *Glucose graph*: the ranges (set in Readings: they colour the graph)
 * and the time shown; *Under the graph* (the active insulin graph, the pump status line, the treatments' marks) and *Time
 * left* (the sensor, the set, the reservoir, the battery), their parts each a switch and a page of its own; *Beside the
 * graph*; the lines across it; Reset all once something differs. Without a pump what needs one is greyed and still opens. [readOnly] = a
 * follower not in Custom (*Settings from*): the mirrored rows show the values in use; the places and the time left stay
 * this phone's own.
 */
@Composable
fun GraphContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) {
    var dialog by rememberSaveable { mutableStateOf<GraphDialog?>(null) }
    // a mirrored section's Reset only where this phone's own values are in use
    val resetIcon: @Composable (GraphSection, String) -> Unit = { section, title ->
        if (!readOnly) ResetIcon(section, c, title, actions.reset)
    }
    val label = numberLabeler()
    val glucose = glucoseLabeler()
    val row: @Composable (GraphPart, Greyed?, Boolean) -> Unit = { k, why, theirs ->
        PartRow(k, c.part(k), { actions.part(k, it) }, { actions.openPart(k) }, why, theirs)
    }
    SettingsPage(stringResource(R.string.st_graph_title), onBack, modifier) {
        // without a pump, with a treatment just logged: what the graph shows of one
        val moment = if (pump.sendsIob) ExampleCard.Moment.CALM else ExampleCard.Moment.TREATED
        SettingsPreview(ExampleCard.Card(pump.sendsIob, moment), c, preview)
        SettingsGroup(title = stringResource(R.string.st_graph_main)) {
            NavigationRow(
                stringResource(R.string.st_ranges_title),
                actions.openReadings,
                summary = rangesSummary(c),
                icon = DsR.drawable.ds_ic_dia_range,
            )
            // the app's value and only the places that differ (docs/38)
            PlacesRow(
                stringResource(R.string.st_graph_hours),
                hoursSummary(c, spoken = false),
                hoursSummary(c, spoken = true),
                actions.openTime,
                icon = DsR.drawable.ds_ic_schedule,
            )
        }
        // only its first two rows are about a pump: each says so
        SettingsGroup(title = stringResource(R.string.st_graph_under)) {
            row(GraphPart.IOB, partNeeds(GraphPart.IOB, pump, actions), readOnly)
            row(GraphPart.LINE, partNeeds(GraphPart.LINE, pump, actions), readOnly)
            NavigationRow(
                stringResource(R.string.st_marks_title),
                actions.openMarks,
                summary = stringResource(R.string.st_marks_row),
                icon = DsR.drawable.ds_ic_dia_insulin_rapid,
            )
        }
        SettingsGroup(title = stringResource(R.string.st_graph_left)) {
            for (k in listOf(GraphPart.SENSOR, GraphPart.SET, GraphPart.RESERVOIR, GraphPart.BATTERY)) {
                row(k, partNeeds(k, pump, actions), false)
            }
        }
        val besideTitle = stringResource(R.string.st_graph_beside_graph)
        SettingsGroup(title = besideTitle, titleAction = { resetIcon(GraphSection.BesideGraph, besideTitle) }) {
            SwitchRow(
                stringResource(R.string.st_graph_side),
                c.side,
                { actions.bool(GraphSettings.Side, it) },
                summary = stringResource(R.string.st_graph_side_summary),
                icon = DsR.drawable.ds_ic_range_column,
                readOnly = readOnly,
            )
            SwitchRow(
                stringResource(R.string.st_graph_crown),
                c.columnCrown,
                { actions.bool(GraphSettings.ColumnCrown, it) },
                summary = stringResource(R.string.st_graph_crown_summary),
                greyed = greyedBySwitch(c.side),
                icon = DsR.drawable.ds_ic_crown,
                readOnly = readOnly,
            )
        }
        val linesTitle = stringResource(R.string.st_graph_lines)
        SettingsGroup(title = linesTitle, titleAction = { resetIcon(GraphSection.Lines, linesTitle) }) {
            if (c.lines.isNotEmpty()) {
                CardRow { LineChips(c.lines, glucose, greyedReadOnly(readOnly)) { actions.lines(c.lines - it) } }
            }
            val max = SettingsSpec.LINE.maxItems
            ValueRow(
                stringResource(R.string.st_graph_line_add),
                stringResource(R.string.st_graph_line_add_summary, max),
                { dialog = GraphDialog.AddLine },
                icon = DsR.drawable.ds_ic_add,
                greyed = greyedUnless(c.lines.size < max, stringResource(R.string.st_needs_line)),
                readOnly = readOnly,
            )
            ValueRow(
                stringResource(R.string.st_graph_grid),
                gridText(c.gridHours),
                { dialog = GraphDialog.Grid },
                icon = DsR.drawable.ds_ic_vertical_lines,
                readOnly = readOnly,
                description = stringResource(R.string.st_graph_grid_summary),
            )
        }
        if (GraphSection.All.changed(c, pump.any) && !readOnly) {
            SettingsGroup {
                DangerRow(
                    stringResource(R.string.st_graph_reset_all),
                    stringResource(R.string.st_graph_reset_all_title),
                    stringResource(R.string.st_graph_reset_all_text),
                    stringResource(R.string.st_reset),
                    { actions.reset(GraphSection.All) },
                    icon = DsR.drawable.ds_ic_restart_alt,
                )
            }
        }
    }
    GraphDialogs(dialog, c, actions, label) { dialog = null }
}

/** *Vertical lines* in words: "Every 2 h", "None". */
@Composable
private fun gridText(hours: Int): String =
    if (hours == 0) {
        stringResource(R.string.st_graph_grid_none)
    } else {
        pluralStringResource(R.plurals.st_grid_every, hours, hours)
    }

/** The places' group of a setting's page: each place's own value or *Same as the app*, and where else to change it ([widgetsOwn]: one widget can have its own too). */
@Composable
internal fun PlacesGroup(
    modifier: Modifier = Modifier,
    widgetsOwn: Boolean = true,
    row: @Composable (GraphPlace) -> Unit,
) {
    SettingsGroup(modifier, title = stringResource(R.string.st_places_group)) {
        for (p in GraphPlace.OWN) row(p)
    }
    if (widgetsOwn) FooterText(stringResource(R.string.st_places_footer))
}

/**
 * Settings › Graph › Time shown (docs/38): the live card, the app's time shown as one-tap choices (*Custom…* types one;
 * a custom value is the selected Custom with the value under it), then the notification and the widgets, each its own
 * value or *Same as the app* (the app's value is the selected choice above). [readOnly] = a follower not in Custom: the
 * app's value is the wearer's; the places are this phone's own and stay editable.
 */
@Composable
fun TimeShownContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) {
    var dialog by rememberSaveable { mutableStateOf<GraphDialog?>(null) }
    val label = numberLabeler()
    val same = stringResource(R.string.st_same_as_app)
    SettingsPage(stringResource(R.string.st_graph_hours), onBack, modifier) {
        SettingsPreview(ExampleCard.Card(pump.sendsIob), c, preview)
        SettingsGroup(Modifier.selectableGroup(), title = stringResource(R.string.st_place_app), greyedAbove = greyedReadOnly(readOnly)) {
            val presets = SettingsSpec.GRAPH_HOURS.presets
            for (h in presets) {
                RadioRow(label(SettingsSpec.GRAPH_HOURS, h), c.appHours.toDouble() == h, {
                    actions.number(GraphSettings.Hours, h)
                })
            }
            val custom = c.appHours.toDouble() !in presets
            RadioRow(
                stringResource(DsR.string.ds_custom),
                custom,
                { dialog = GraphDialog.AppHours },
                summary = if (custom) label(SettingsSpec.GRAPH_HOURS, c.appHours.toDouble()) else null,
            )
        }
        PlacesGroup { p ->
            ValueRow(
                placeName(p),
                c.placeHours[p]?.let { label(SettingsSpec.PLACE_HOURS, it.toDouble()) } ?: same,
                { dialog = GraphDialog.PlaceHours(p) },
                icon = placeIcon(p),
            )
        }
    }
    GraphDialogs(dialog, c, actions, label) { dialog = null }
}

/** "In range 70–179 mg/dL · in Readings": the target range the graph colours with, and where it is set. */
@Composable
private fun rangesSummary(c: GraphConfig): String {
    val unit = LocalGlucoseUnit.current
    val locale = LocalConfiguration.current.locales[0]
    return stringResource(
        R.string.st_graph_ranges_summary,
        unit.text(c.bands.low, locale),
        unit.text(c.bands.high - 1, locale),
        unit.symbol,
    )
}

@Composable
private fun GraphDialogs(
    dialog: GraphDialog?,
    c: GraphConfig,
    actions: GraphActions,
    label: (NumberSpec, Double) -> String,
    close: () -> Unit,
) {
    fun number(spec: NumberSpec) = { v: Double -> label(spec, v) }
    when (dialog) {
        null -> {
            Unit
        }

        GraphDialog.AddLine -> {
            val spec = SettingsSpec.LINE
            val exists = stringResource(R.string.st_graph_line_exists)
            NumberDialog(
                stringResource(R.string.st_graph_line_new),
                NumberInput(spec, keep = { it.toInt() !in c.lines }, reject = { v -> exists.takeIf { v.toInt() in c.lines } }),
                spec.presets.firstOrNull { it.toInt() !in c.lines } ?: spec.default,
                number(spec),
                close,
            ) { v -> actions.lines((c.lines + v.toInt()).distinct().sorted()) }
        }

        GraphDialog.Grid -> {
            val grid = (SettingsSpec.GRID_HOURS.presets.map { it.toInt() } + c.gridHours).associateWith { gridText(it) }
            NumberDialog(
                stringResource(R.string.st_graph_grid),
                NumberInput(SettingsSpec.GRID_HOURS),
                c.gridHours.toDouble(),
                { v -> grid.getValue(v.toInt()) },
                close,
            ) { actions.number(GraphSettings.GridHours, it) }
        }

        // Time shown's Custom…: the number field alone (the presets are the page's own choices)
        GraphDialog.AppHours -> {
            NumberDialog(
                stringResource(R.string.st_graph_hours),
                NumberInput(SettingsSpec.GRAPH_HOURS, presets = emptyList()),
                c.appHours.toDouble(),
                number(SettingsSpec.GRAPH_HOURS),
                close,
            ) { actions.number(GraphSettings.Hours, it) }
        }

        is GraphDialog.PlaceHours -> {
            // 0 = Same as the app, the first choice, with the app's value (docs/38)
            val same = stringResource(R.string.st_same_as_app_value, label(SettingsSpec.GRAPH_HOURS, c.appHours.toDouble()))
            NumberDialog(
                stringResource(if (dialog.place == GraphPlace.NOTIFICATION) R.string.st_hours_notification else R.string.st_hours_widgets),
                NumberInput(SettingsSpec.PLACE_HOURS),
                (c.placeHours[dialog.place] ?: 0).toDouble(),
                { v -> if (v == 0.0) same else label(SettingsSpec.PLACE_HOURS, v) },
                close,
            ) { actions.placeHours(dialog.place, it) }
        }
    }
}

/** The extra lines as input chips; a tap removes one (its × says so to TalkBack). */
@Composable
private fun LineChips(
    lines: List<Int>,
    glucose: (Int) -> String,
    greyed: Greyed?,
    onRemove: (Int) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (l in lines) {
            val remove = stringResource(R.string.st_graph_line_remove, glucose(l))
            Greyable(greyed) { usable ->
                InputChip(
                    selected = false,
                    onClick = { onRemove(l) },
                    label = { Text(glucose(l)) },
                    enabled = usable,
                    trailingIcon =
                        if (usable) {
                            {
                                Icon(
                                    painterResource(R.drawable.st_ic_close),
                                    contentDescription = remove,
                                    Modifier.size(InputChipDefaults.AvatarSize),
                                )
                            }
                        } else {
                            null
                        },
                )
            }
        }
    }
}

@Composable
private fun markKindName(k: String): String =
    stringResource(
        when (k) {
            "rapid" -> R.string.st_marks_rapid
            "long" -> R.string.st_marks_long
            "carbs" -> R.string.st_marks_carbs
            else -> R.string.st_marks_note
        },
    )

/** A watch's treatments in words: "Everything", "Carbs: point only" (the default) or "Custom for each kind". */
@Composable
fun marksSummary(m: MarkShow): String {
    val pointOnly =
        MarkShow.KINDS.filter { k ->
            MarkShow.parts(k).size > 1 && MarkShow.parts(k).all { m.has(k, it) == (it == MarkShow.POINT) }
        }
    val full = MarkShow.KINDS.filter { k -> MarkShow.parts(k).all { m.has(k, it) } }
    return when {
        full.size == MarkShow.KINDS.size -> {
            stringResource(R.string.st_marks_summary_all)
        }

        (full + pointOnly).toSet().size == MarkShow.KINDS.size && pointOnly.isNotEmpty() -> {
            stringResource(R.string.st_marks_summary_point, pointOnly.map { markKindName(it) }.joinToString(", "))
        }

        else -> {
            stringResource(R.string.st_marks_summary_custom)
        }
    }
}

/**
 * Settings › Graph › Treatments: a group per kind, a switch per part that kind has (its mark, mute line, amount, how long
 * ago), each with what it says of the example's own treatment. One setting for every graph. Reset keeps a pump user's
 * mute lines off. [watch] = a watch's own: its *Same as the app* switch in the preview's place.
 */
@Composable
fun GraphMarksContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
    watch: (@Composable () -> Unit)? = null,
) {
    SettingsPage(stringResource(R.string.st_marks_title), onBack, modifier) {
        if (watch != null) {
            PreviewCard(watch)
        } else {
            SettingsPreview(ExampleCard.Card(pump.sendsIob, ExampleCard.Moment.MARKS), c, preview)
        }
        PreviewNote(stringResource(R.string.st_marks_intro))
        GreyedBelow(if (watch != null) greyedReadOnly(readOnly) else null) { MarkGroups(c, actions, readOnly && watch == null) }
        if (GraphSection.Marks.changed(c, pump.any) && !readOnly) {
            SettingsGroup {
                ActionRow(
                    stringResource(R.string.st_marks_reset),
                    { actions.reset(GraphSection.Marks) },
                    icon = DsR.drawable.ds_ic_restart_alt,
                )
            }
        }
        FooterText(stringResource(R.string.st_marks_footer))
    }
}

@Composable
private fun MarkGroups(
    c: GraphConfig,
    actions: GraphActions,
    readOnly: Boolean,
) {
    val resources = LocalResources.current
    val words = remember(resources) { CardWords.of(resources) }
    for (k in MarkShow.KINDS) {
        val example = ExampleCard.MARKS.getValue(k)
        val note = example.kind == TreatmentKind.Note
        SettingsGroup(title = markKindName(k)) {
            for (p in MarkShow.parts(k)) {
                val (name, summary) =
                    when (p) {
                        MarkShow.POINT -> {
                            R.string.st_marks_point to stringResource(R.string.st_marks_point_summary)
                        }

                        MarkShow.LINE -> {
                            R.string.st_marks_line to stringResource(R.string.st_marks_line_summary)
                        }

                        MarkShow.AMOUNT -> {
                            if (note) {
                                R.string.st_marks_text to stringResource(R.string.st_marks_text_example)
                            } else {
                                val unit = if (example.kind == TreatmentKind.Carbs) "g" else "u"
                                R.string.st_marks_amount to AmountText.of(example.amount, words.locale) + unit
                            }
                        }

                        else -> {
                            R.string.st_marks_time to words.shortDuration(example.agoS)
                        }
                    }
                SwitchRow(
                    stringResource(name),
                    c.marks.has(k, p),
                    { on -> actions.marks(c.marks.with(k, p, on)) },
                    summary = summary,
                    readOnly = readOnly,
                    // the mark as the graph draws it; the other parts line up with it
                    leading = { if (p == MarkShow.POINT) TreatmentKindMark(k, size = 16.dp) else Spacer(Modifier.size(16.dp)) },
                )
            }
        }
    }
}
