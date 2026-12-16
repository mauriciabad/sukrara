// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.SetCatalog
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.OnOffPlaceDialog
import app.mauri.sukrara.designsystem.rows.PlaceSummary
import app.mauri.sukrara.designsystem.rows.PlaceValue
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SplitSwitchRow
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedBySwitch
import app.mauri.sukrara.designsystem.rows.greyedReadOnly
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.onOffText
import app.mauri.sukrara.designsystem.rows.placeSummary
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SeeAlso
import app.mauri.sukrara.feature.settings.SeeAlsoLink
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.SettingsPreview
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.graph.BadgeFormat
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.ExamplePartBadge
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPart
import app.mauri.sukrara.graph.GraphPlace
import app.mauri.sukrara.graph.PartShow
import app.mauri.sukrara.core.designsystem.R as DsR

/*
 * The parts of the graph with a switch and a page of their own (#315): what shows under it (the active insulin graph, the
 * pump status line: StatusLinePage.kt) and the time left beside it (the sensor, the set, the reservoir, the battery).
 * Each page: the preview, its main switch (the same setting as its row on Graph), what it shows, and its places.
 */

/** A part's words: its row on Graph ([row], [summary]) and its page ([title], [note]). */
internal enum class PartWords(
    val part: GraphPart,
    @param:StringRes val row: Int,
    @param:StringRes val summary: Int,
    @param:StringRes val title: Int,
    @param:StringRes val note: Int,
    @param:DrawableRes val icon: Int,
) {
    Iob(
        GraphPart.IOB,
        R.string.st_iobgraph,
        R.string.st_iobgraph_row,
        R.string.st_iobgraph,
        R.string.st_iobgraph_note,
        DsR.drawable.ds_ic_dia_active_insulin,
    ),
    Line(
        GraphPart.LINE,
        R.string.st_line,
        R.string.st_line_row,
        R.string.st_line,
        R.string.st_line_note,
        DsR.drawable.ds_ic_dia_pump_status,
    ),
    Sensor(
        GraphPart.SENSOR,
        R.string.st_left_sensor,
        R.string.st_left_sensor_row,
        R.string.st_left_sensor_title,
        R.string.st_left_sensor_note,
        DsR.drawable.ds_ic_dia_sensor_left,
    ),
    Set(
        GraphPart.SET,
        R.string.st_set_title,
        R.string.st_left_set_row,
        R.string.st_left_set_title,
        R.string.st_left_set_note,
        DsR.drawable.ds_ic_dia_set,
    ),
    Reservoir(
        GraphPart.RESERVOIR,
        R.string.st_left_reservoir,
        R.string.st_left_reservoir_row,
        R.string.st_left_reservoir,
        R.string.st_left_reservoir_note,
        DsR.drawable.ds_ic_dia_reservoir,
    ),
    Battery(
        GraphPart.BATTERY,
        R.string.st_left_battery,
        R.string.st_left_battery_row,
        R.string.st_left_battery,
        R.string.st_left_battery_note,
        DsR.drawable.ds_ic_dia_battery,
    ),
    ;

    companion object {
        fun of(part: GraphPart): PartWords = entries.first { it.part == part }
    }
}

/** Why [part] can't be used: what comes from a pump needs one; the set's days also work with a pump Sukrara can't read. */
@Composable
internal fun partNeeds(
    part: GraphPart,
    pump: PumpHere,
    actions: GraphActions,
): Greyed? =
    when (part) {
        GraphPart.SENSOR -> null
        GraphPart.SET -> if (pump.any) null else pumpNeeds(pump, actions.openChoosePump)
        else -> pumpNeeds(pump, actions.openChoosePump)
    }

/** "Off on widgets": the places of [part] that differ from the app; null = none. */
@Composable
private fun partPlaces(
    part: GraphPart,
    show: PartShow,
): String? {
    val on = onOffText(true)
    val off = onOffText(false)
    val places = part.places.map { PlaceValue(placeWhere(it), show.own[it]) }
    return when (val s = placeSummary(show.app, places, switchRow = true, text = { if (it) on else off }, words = placeWords())) {
        is PlaceSummary.Plain -> s.text
        is PlaceSummary.Differs -> s.oneLine ?: s.lines.joinToString("\n")
    }
}

/**
 * [part]'s row, on Graph (and the sensor's on Sensor end, with its page's name: [onItsPage]): its switch is the app's, the
 * text opens its page; the places that differ are named under what it is.
 */
@Composable
fun PartRow(
    part: GraphPart,
    show: PartShow,
    setApp: (Boolean) -> Unit,
    open: () -> Unit,
    greyed: Greyed? = null,
    readOnly: Boolean = false,
    onItsPage: Boolean = false,
) {
    val words = PartWords.of(part)
    SplitSwitchRow(
        stringResource(if (onItsPage) words.title else words.row),
        show.app,
        setApp,
        open,
        summary = listOfNotNull(stringResource(words.summary), partPlaces(part, show)).joinToString("\n"),
        icon = words.icon,
        greyed = greyed,
        switchGreyed = greyedReadOnly(readOnly),
    )
}

/**
 * [part]'s own places: each *Same as the app*, *On* or *Off*. A place that can't show it is greyed and says so, and
 * stays: the notification's graph has no room for what goes under the plot.
 */
@Composable
internal fun PartPlaces(
    part: GraphPart,
    c: GraphConfig,
    actions: GraphActions,
) {
    var open by rememberSaveable { mutableStateOf<GraphPlace?>(null) }
    val show = c.part(part)
    val same = stringResource(R.string.st_same_as_app)
    val noRoom = stringResource(R.string.st_part_no_room)
    PlacesGroup(widgetsOwn = part == GraphPart.SENSOR) { p ->
        ValueRow(
            placeName(p),
            show.own[p]?.let { onOffText(it) } ?: same,
            { open = p },
            icon = placeIcon(p),
            greyed = greyedUnless(p in part.places, noRoom),
        )
    }
    open?.let { p ->
        OnOffPlaceDialog(
            placeName(p),
            stringResource(R.string.st_same_as_app_value, onOffText(show.app).lowercase()),
            show.own[p],
            { open = null },
        ) { actions.partPlace(part, p, it) }
    }
}

/** Why what [part] shows is greyed: its switch is off and no place has its own on. */
@Composable
internal fun partShown(
    part: GraphPart,
    c: GraphConfig,
): Greyed? = greyedBySwitch(c.part(part).app || part.places.any { c.part(part).at(it) })

/** [part]'s page: the active insulin graph's, the status line's, or a time left's. */
@Composable
fun PartContent(
    part: GraphPart,
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) = when (part) {
    GraphPart.IOB -> IobGraphContent(c, actions, onBack, modifier, readOnly, pump, preview)
    GraphPart.LINE -> StatusLineContent(c, actions, onBack, modifier, readOnly, pump, preview)
    else -> TimeLeftContent(part, c, actions, onBack, modifier, readOnly, pump, preview)
}

/** Graph › Active insulin graph: the blue area under the plot; its switch, its places, the number beside the glucose. */
@Composable
fun IobGraphContent(
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) {
    val part = GraphPart.IOB
    val needs = pumpNeeds(pump, actions.openChoosePump)
    SettingsPage(stringResource(R.string.st_iobgraph), onBack, modifier) {
        ChoosePumpRow(pump, actions)
        SettingsPreview(ExampleCard.Card(pump = true), c, preview, yoursGreyed = needs)
        GreyedBelow(needs) {
            PartSwitch(part, c, actions, readOnly)
            PartPlaces(part, c, actions)
        }
        SeeAlso(
            listOf(
                SeeAlsoLink(
                    stringResource(R.string.st_metrics_title),
                    stringResource(R.string.st_iobgraph_see),
                    Section.Metrics,
                    actions.openMetrics,
                ),
            ),
        )
    }
}

/** A part's page's main switch: the app's, the same as its row on Graph. */
@Composable
internal fun PartSwitch(
    part: GraphPart,
    c: GraphConfig,
    actions: GraphActions,
    readOnly: Boolean = false,
) {
    val under = part == GraphPart.IOB || part == GraphPart.LINE
    MainSwitchRow(
        stringResource(if (under) R.string.st_part_under else R.string.st_part_beside),
        c.part(part).app,
        { actions.part(part, it) },
        readOnly = readOnly,
        note = stringResource(PartWords.of(part).note),
    )
}

/**
 * Graph › *Sensor on the graph*, *Set on the graph*, *Reservoir*, *Pump battery*: the time left at the graph's bottom
 * left. The reservoir and the battery also choose what they say, each choice with its picture. *See also*: where the
 * thing itself is looked after. The sensor needs no pump; the set works with a pump Sukrara can't read too.
 */
@Composable
fun TimeLeftContent(
    part: GraphPart,
    c: GraphConfig,
    actions: GraphActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
) {
    val needs = partNeeds(part, pump, actions)
    SettingsPage(stringResource(PartWords.of(part).title), onBack, modifier) {
        if (needs != null) ChoosePumpRow(pump, actions)
        SettingsPreview(ExampleCard.Card(pump = part != GraphPart.SENSOR || pump.sendsIob), c, preview, yoursGreyed = needs)
        GreyedBelow(needs) {
            PartSwitch(part, c, actions)
            if (part == GraphPart.RESERVOIR || part == GraphPart.BATTERY) Formats(part, c, actions, readOnly)
            PartPlaces(part, c, actions)
        }
        SeeAlso(listOf(seeFrom(part, pump, actions)))
    }
}

/** What the reservoir's or the battery's time left says: four choices, each as the card writes it. */
@Composable
private fun Formats(
    part: GraphPart,
    c: GraphConfig,
    actions: GraphActions,
    readOnly: Boolean,
) {
    val insulin = part == GraphPart.RESERVOIR
    val now = if (insulin) c.pump.reservoir else c.pump.battery
    SettingsGroup(
        Modifier.selectableGroup(),
        title = stringResource(R.string.st_part_shows),
        greyedAbove = partShown(part, c) ?: greyedReadOnly(readOnly),
    ) {
        for (f in BadgeFormat.entries) {
            RadioRow(
                stringResource(formatName(f, insulin)),
                now == f,
                { actions.format(part, f) },
                trailing = { ExamplePartBadge(if (insulin) PartKind.Insulin else PartKind.Battery, f) },
            )
        }
    }
}

@StringRes
internal fun formatName(
    format: BadgeFormat,
    insulin: Boolean,
): Int =
    when (format) {
        BadgeFormat.BOTH -> if (insulin) R.string.st_left_insulin_both else R.string.st_left_charge_both
        BadgeFormat.TIME_FIRST -> if (insulin) R.string.st_left_insulin_time_first else R.string.st_left_charge_time_first
        BadgeFormat.UNITS -> if (insulin) R.string.st_left_insulin_only else R.string.st_left_charge_only
        BadgeFormat.TIME -> R.string.st_left_time_only
    }

/** Where what [part] counts down is looked after. */
@Composable
private fun seeFrom(
    part: GraphPart,
    pump: PumpHere,
    actions: GraphActions,
): SeeAlsoLink =
    when (part) {
        GraphPart.SENSOR -> {
            SeeAlsoLink(
                stringResource(R.string.st_sensorend_title),
                stringResource(R.string.st_left_sensor_see),
                Section.SensorEnd,
                actions.openSensorEnd,
            )
        }

        GraphPart.SET -> {
            SeeAlsoLink(
                stringResource(R.string.st_set_title),
                stringResource(R.string.st_left_set_see),
                Section.InfusionSet,
                actions.openSet,
            )
        }

        else -> {
            val name = SetCatalog.PUMPS[pump.source?.model]
            SeeAlsoLink(
                stringResource(R.string.st_pump_title),
                name?.let { stringResource(R.string.st_left_pump_see, it) } ?: stringResource(R.string.st_left_pump_see_none),
                Section.Pump,
                actions.openPump,
            )
        }
    }
