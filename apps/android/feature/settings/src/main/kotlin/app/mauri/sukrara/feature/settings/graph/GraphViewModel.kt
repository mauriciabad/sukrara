// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.graph.BadgeFormat
import app.mauri.sukrara.graph.FloorKind
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPart
import app.mauri.sukrara.graph.GraphPlace
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.GraphText
import app.mauri.sukrara.graph.MarkShow
import app.mauri.sukrara.graph.PartShow
import app.mauri.sukrara.graph.PlaceOverride
import app.mauri.sukrara.graph.PumpLook
import app.mauri.sukrara.graph.PumpShapeKind
import app.mauri.sukrara.graph.RingSpec
import app.mauri.sukrara.graph.stats.Band
import app.mauri.sukrara.graph.stats.TirRange
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The Graph pages' edits: each writes one schema setting ([GraphSettings]), so every card surface (home, notification,
 * widgets) redraws from the same [GraphConfig]. The page shows [config]; null until the stored values have loaded.
 */
class GraphViewModel(
    private val settings: SettingsRepository,
) : ViewModel() {
    val config: StateFlow<GraphConfig?> =
        GraphSettings.config(settings).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun <T : Any> set(
        setting: Setting<T>,
        value: T,
    ) {
        viewModelScope.launch { settings.set(setting, value) }
    }

    fun lines(lines: List<Int>) = set(GraphSettings.Lines, GraphText.linesText(lines))

    fun slots(slots: List<RingSpec>) = set(GraphSettings.Slots, GraphText.slotsText(slots))

    fun lastOn(on: Boolean) = set(GraphSettings.Last, on)

    fun metricsShown(n: Int) = set(GraphSettings.MetricsCount, "$n")

    fun metricsSmaller(on: Boolean) = set(GraphSettings.MetricsFit, if (on) GraphSettings.FIT_SMALLER else GraphSettings.FIT_FEWER)

    /** A place's own *Metrics shown*; null = Same as the app. */
    fun metricsPlace(
        place: GraphPlace,
        n: Int?,
    ) = set(GraphSettings.MetricsCountPlace.getValue(place), n?.toString() ?: GraphSettings.SAME_AS_APP)

    fun mainLeft(on: Boolean) = set(GraphSettings.MetricsSide, if (on) GraphSettings.SIDE_LEFT else GraphSettings.SIDE_RIGHT)

    fun temporaryBefore(on: Boolean) =
        set(GraphSettings.TemporaryPlace, if (on) GraphSettings.TEMPORARY_BEFORE else GraphSettings.TEMPORARY_AFTER)

    /** [kind] beside the glucose or not: changed on the stored list, so two quick taps both hold. */
    fun pumpStatus(
        kind: OverrideKind,
        on: Boolean,
    ) {
        viewModelScope.launch {
            settings.update(GraphSettings.PumpStatus) { t ->
                PumpLook.statusesText(PumpLook.statuses(t).let { if (on) it + kind else it - kind })
            }
        }
    }

    fun ringRange(range: TirRange) = set(GraphSettings.RingRange, range.name)

    fun ringOrder(order: List<Band>) = set(GraphSettings.RingOrder, GraphText.ringOrderText(order))

    fun marks(marks: MarkShow) = set(GraphSettings.Marks, marks.text)

    fun placeHours(
        place: GraphPlace,
        hours: Double,
    ) = set(GraphSettings.PlaceHours.getValue(place), hours)

    /** A part of the graph in the app: every place follows it unless it has its own. */
    fun part(
        part: GraphPart,
        on: Boolean,
    ) = set(GraphSettings.Parts.getValue(part), on)

    /** A place's own; null = Same as the app. */
    fun partPlace(
        part: GraphPart,
        place: GraphPlace,
        own: Boolean?,
    ) = set(GraphSettings.PartPlaces.getValue(part).getValue(place), PlaceOverride.of(own).key)

    /** [kind] on the pump status line or not, and [shade]: whether it also shades the graph. On the stored lists. */
    fun lineKind(
        kind: FloorKind,
        on: Boolean,
    ) = update(GraphSettings.Pump.Line) { t -> PumpLook.kindsText(PumpLook.kinds(t).let { if (on) it + kind else it - kind }) }

    fun shade(
        kind: FloorKind,
        on: Boolean,
    ) = update(GraphSettings.Pump.Bands) { t -> PumpLook.bandsText(PumpLook.kinds(t).let { if (on) it + kind else it - kind }) }

    /** What the reservoir's or the battery's time left says. */
    fun format(
        part: GraphPart,
        format: BadgeFormat,
    ) = set(if (part == GraphPart.RESERVOIR) GraphSettings.Pump.Reservoir else GraphSettings.Pump.Battery, format.id)

    fun shape(kind: PumpShapeKind) = set(GraphSettings.Pump.Shape, kind.id)

    /** *Scale*'s Automatic: turned on, the six values below go back to the automatic ones, which is where off starts. */
    fun scaleAuto(on: Boolean) {
        viewModelScope.launch {
            if (on) GraphSettings.Pump.SCALE.forEach { settings.reset(it) }
            settings.set(GraphSettings.Pump.ScaleAuto, on)
        }
    }

    private fun update(
        setting: Setting<String>,
        change: (String) -> String,
    ) {
        viewModelScope.launch { settings.update(setting, change) }
    }

    /** Puts [section]'s settings back to their defaults; a pump user's ([pump]) mute lines stay off, as theirs start. */
    fun reset(
        section: GraphSection,
        pump: Boolean,
    ) {
        viewModelScope.launch {
            section.settings.forEach { settings.reset(it) }
            if (pump && GraphSettings.Marks in section.settings) settings.set(GraphSettings.Marks, GraphSection.marks(true).text)
        }
    }
}

/**
 * The groups of the Graph and Metrics pages, each with its own Reset; [All] = everything the Graph page shows (not the
 * ranges, not the metrics), [Metrics] = everything the Metrics page and its pages show.
 */
enum class GraphSection(
    val settings: List<Setting<*>>,
) {
    Ranges(GraphSettings.Bands),
    Lines(listOf(GraphSettings.Lines, GraphSettings.GridHours)),
    Time(listOf(GraphSettings.Hours) + GraphSettings.PlaceHours.values),

    /** The three metrics, how many show and in which order, the pump's statuses and the last treatment. */
    Beside(
        listOf(
            GraphSettings.Slots,
            GraphSettings.MetricsCount,
            GraphSettings.MetricsFit,
            GraphSettings.MetricsSide,
            GraphSettings.TemporaryPlace,
            GraphSettings.PumpStatus,
            GraphSettings.Last,
            GraphSettings.LastRapidHours,
            GraphSettings.LastCarbsHours,
        ) + GraphSettings.MetricsCountPlace.values,
    ),

    /** How a time-in-range ring looks: its number, its rewards. */
    TirRings(listOf(GraphSettings.RingRange, GraphSettings.RingMarks)),
    RingOrder(listOf(GraphSettings.RingOrder)),
    BesideGraph(listOf(GraphSettings.Side, GraphSettings.ColumnCrown)),
    Marks(listOf(GraphSettings.Marks)),

    /** What shows under and beside the graph in each place, and how: the line's statuses, the time left's formats. */
    Parts(
        GraphSettings.Parts.values.toList() + GraphSettings.PartPlaces.values.flatMap { it.values } +
            listOf(GraphSettings.Pump.Line, GraphSettings.Pump.Bands, GraphSettings.Pump.Reservoir, GraphSettings.Pump.Battery),
    ),
    All(
        listOf(Lines, Time, BesideGraph, Marks, Parts).flatMap { it.settings },
    ),
    Metrics(
        listOf(Beside, TirRings, RingOrder).flatMap { it.settings },
    ),
    ;

    /** Whether [c] differs from the defaults in this section ([pump]: a pump user's). */
    fun changed(
        c: GraphConfig,
        pump: Boolean = false,
    ): Boolean {
        val d = GraphConfig()
        return when (this) {
            Ranges -> {
                c.bands != d.bands
            }

            Lines -> {
                c.lines != d.lines || c.gridHours != d.gridHours
            }

            Time -> {
                c.appHours != d.appHours || c.placeHours.isNotEmpty()
            }

            Beside -> {
                c.copy(
                    slots = d.slots,
                    appMetrics = d.appMetrics,
                    placeMetrics = d.placeMetrics,
                    metricsSmaller = d.metricsSmaller,
                    mainLeft = d.mainLeft,
                    temporaryBefore = d.temporaryBefore,
                    lastOn = d.lastOn,
                    lastShown = d.lastShown,
                    pump = c.pump.copy(statuses = d.pump.statuses),
                ) != c
            }

            TirRings -> {
                c.ringRange != d.ringRange || c.ringMarks != d.ringMarks
            }

            RingOrder -> {
                c.ringOrder != d.ringOrder
            }

            BesideGraph -> {
                c.side != d.side || c.columnCrown != d.columnCrown
            }

            Marks -> {
                c.marks != marks(pump)
            }

            Parts -> {
                GraphPart.entries.any { c.part(it) != PartShow() } ||
                    c.pump.line != d.pump.line ||
                    c.pump.bands != d.pump.bands ||
                    c.pump.reservoir != d.pump.reservoir ||
                    c.pump.battery != d.pump.battery
            }

            All -> {
                listOf(Lines, Time, BesideGraph, Marks, Parts).any { it.changed(c, pump) }
            }

            Metrics -> {
                Beside.changed(c) || TirRings.changed(c) || RingOrder.changed(c)
            }
        }
    }

    companion object {
        /** The treatments' marks as Sukrara starts them, with or without a [pump]. */
        fun marks(pump: Boolean) = GraphSettings.pumpMarks(MarkShow.DEFAULT, pump)
    }
}

@Suppress("UNCHECKED_CAST")
private suspend fun SettingsRepository.reset(s: Setting<*>) {
    val setting = s as Setting<Any>
    set(setting, setting.default)
}
