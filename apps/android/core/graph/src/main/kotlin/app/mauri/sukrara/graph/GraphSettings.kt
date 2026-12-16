// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.TirRange
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf

/**
 * THE source of [GraphConfig]: the `graph.*` settings of the schema, read by schema id (store and key from the
 * generated `SettingsSpec`). Home, widgets and every other card surface draw from [config]; the settings pages write
 * these same [Setting]s. The structured ones are stored in their wire text form ([GraphText]); a stored value that
 * doesn't parse reads as the default.
 */
object GraphSettings {
    /** The six ranges, lowest first (veryLow, low, tight, high, veryHigh, extremelyHigh). */
    val Bands: List<Setting<Double>> =
        listOf("veryLow", "low", "tight", "high", "veryHigh", "extremelyHigh").map { SchemaSettings.number("graph.band.$it") }

    val Hours = SchemaSettings.number("graph.hours")
    val GridHours = SchemaSettings.number("graph.gridHours")
    val Side = SchemaSettings.bool("graph.side", default = GraphConfig().side)
    val ColumnCrown = SchemaSettings.bool("graph.columnCrown", default = GraphConfig().columnCrown)
    val RingMarks = SchemaSettings.bool("graph.ringMarks", default = GraphConfig().ringMarks)
    val RingRange = SchemaSettings.text("graph.ringRange", GraphConfig().ringRange.name, TirRange.entries.map { it.name }.toSet())

    /** *Arrow style* (schema option `arrowStyle`): like the pump, Sukrara's turning arrow, stacked arrows or in steps ([ArrowStyle]). */
    val Arrows =
        SchemaSettings.text("graph.arrowStyle", ArrowStyle.PUMP.key, SettingsSpec.OPTIONS.getValue("arrowStyle").toSet())

    /** The last treatment beside the glucose, and how long each kind shows (hours). */
    val Last = SchemaSettings.bool("graph.last", default = GraphConfig().lastOn)
    val LastRapidHours = SchemaSettings.number("graph.lastRapidHours")
    val LastCarbsHours = SchemaSettings.number("graph.lastCarbsHours")

    /** The main, second and third metric (what, period, dimmed), [GraphText.slotsText]; "" = by the pump. */
    val Slots = SchemaSettings.text("graph.slots", "")

    /** *Metrics shown* in the app, and each place's own ([SAME_AS_APP] follows it). */
    val MetricsCount = option("graph.metricsCount", "metricsCount", "${GraphConfig().appMetrics}")
    val MetricsCountPlace: Map<GraphPlace, Setting<String>> =
        GraphPlace.OWN.associateWith {
            SchemaSettings.textAt(
                "graph.metricsCount.place",
                placeIndex(it),
                SAME_AS_APP,
                SettingsSpec.OPTIONS.getValue("metricsCount").toSet() + SAME_AS_APP,
            )
        }

    /** *When they don't fit*, *Main metric* and *Temporary metrics* (Settings › Metrics). */
    val MetricsFit = option("graph.metricsFit", "metricsFit", FIT_FEWER)
    val MetricsSide = option("graph.metricsSide", "metricsSide", SIDE_RIGHT)
    val TemporaryPlace = option("graph.temporaryPlace", "temporaryPlace", TEMPORARY_AFTER)

    /** The pump's statuses that show beside the glucose, [PumpLook.statusesText]. */
    val PumpStatus = SchemaSettings.text("pump.statusMetrics", PumpLook.statusesText(PumpLook.STATUSES.toSet()))

    const val SAME_AS_APP = "same"
    const val FIT_FEWER = "fewer"
    const val FIT_SMALLER = "smaller"
    const val SIDE_RIGHT = "right"
    const val SIDE_LEFT = "left"
    const val TEMPORARY_AFTER = "after"
    const val TEMPORARY_BEFORE = "before"

    private fun option(
        id: String,
        name: String,
        default: String,
    ) = SchemaSettings.text(id, default, SettingsSpec.OPTIONS.getValue(name).toSet())

    /** The ring's segments clockwise from 12 o'clock, [GraphText.ringOrderText]. */
    val RingOrder = SchemaSettings.text("graph.ringOrder", GraphText.ringOrderText(RingSpec.DEFAULT_RING_ORDER))

    /** The extra lines across the chart (mg/dL), [GraphText.linesText]. */
    val Lines = SchemaSettings.text("graph.lines", GraphText.linesText(GraphConfig.DEFAULT_LINES))

    /** Treatments on the graph, [MarkShow.text]. */
    val Marks = SchemaSettings.text("graph.marks", MarkShow.DEFAULT.text)

    /** The glucose unit every number is written in (`general.unit`, schema option `unit`). */
    val GlucoseUnitSetting =
        SchemaSettings.text(
            "general.unit",
            GlucoseUnit.MGDL.key,
            SettingsSpec.OPTIONS.getValue("unit").toSet(),
        )

    /** Each place's own window in hours (0 = the app's, [Hours]); only the places that can differ ([GraphPlace.OWN]). */
    val PlaceHours: Map<GraphPlace, Setting<Double>> =
        GraphPlace.OWN.associateWith { SchemaSettings.numberAt("graph.hours.place", placeIndex(it)) }

    /** Whether the app's card shows the sensor's time left: every place follows it unless it has its own. */
    val SensorTime = SchemaSettings.bool("graph.sensorTime", default = GraphConfig().appSensorTime)

    /** Each place's own sensor time left ([PlaceOverride]: Same follows [SensorTime]). */
    val SensorTimePlace: Map<GraphPlace, Setting<String>> =
        GraphPlace.OWN.associateWith {
            SchemaSettings.textAt("graph.sensorTime.place", placeIndex(it), PlaceOverride.SAME.key, PlaceOverride.keys)
        }

    /** Settings › Pump (schema section `pump`): read into [PumpLook] by [pumpLook]. */
    object Pump {
        /** She uses an insulin pump (the first-run question, Settings › Pump's switch): not mirrored. */
        val User = SchemaSettings.bool("pump.user", default = false)

        /** The new-time-zone prompt (CareLink's pump clock against this phone's zone): the wearer's phone's own. */
        val ClockPrompt = SchemaSettings.bool("pump.clockPrompt", default = true)
        val Shape = SchemaSettings.text("pump.shape", PumpShapeKind.DROP.id, SettingsSpec.OPTIONS.getValue("pumpShape").toSet())
        val Corrections = SchemaSettings.bool("pump.rateCorrections", default = PumpLook().corrections)
        val Window = SchemaSettings.number("pump.rateWindow")
        val Full = SchemaSettings.text("pump.rateFull", FULL_USUAL, SettingsSpec.OPTIONS.getValue("pumpFull").toSet())
        val Fixed = SchemaSettings.number("pump.rateFixed")
        val Badges = SchemaSettings.text("pump.badgeFormat", BadgeFormat.BOTH.id, SettingsSpec.OPTIONS.getValue("pumpBadges").toSet())
        val ModeNames = SchemaSettings.text("pump.modeNames", "")
        val Icons = SchemaSettings.bool("pump.lineIcons", default = true)
        val IconKinds = SchemaSettings.text("pump.lineIconKinds", PumpLook.kindsText(PumpLook.ICONS))
        val Bands = SchemaSettings.text("pump.bands", PumpLook.bandsText(PumpBands.DEFAULTS))
        val Flow = SchemaSettings.bool("pump.flow", default = PumpLook().flow)

        /** Active insulin beside the glucose in the chip and the status bar (S5 shows it; each device's own). */
        val IobBeside = SchemaSettings.bool("pump.iobBeside", default = false)

        const val FULL_USUAL = "usual"
        const val FULL_FIXED = "fixed"

        /** The mirrored rows (what a follower takes from the wearer; [User], [Shape] and [IobBeside] are each device's). */
        val MIRRORED: List<Setting<*>> = listOf(Corrections, Window, Full, Fixed, Badges, ModeNames, Icons, IconKinds, Bands, Flow)
    }

    /**
     * *Do you use an insulin pump?* (setup) or Settings › Pump's switch: stores the answer and sets the pump defaults.
     * Yes takes every treatment's mute line off (the active-insulin area says the same, docs/50 "The chart"); no puts
     * them back as Sukrara starts them. The bands are on by default already.
     */
    suspend fun usePump(
        settings: SettingsRepository,
        on: Boolean,
    ) {
        settings.set(Pump.User, on)
        settings.update(Marks) { text -> pumpMarks(MarkShow.parse(text), on).text }
    }

    /** [m] with every kind's mute line as a pump user ([pump]: off) or as Sukrara starts them. */
    fun pumpMarks(
        m: MarkShow,
        pump: Boolean,
    ): MarkShow =
        MarkShow.KINDS.filter { MarkShow.LINE in MarkShow.parts(it) }.fold(m) { acc, k ->
            acc.with(k, MarkShow.LINE, !pump && MarkShow.DEFAULT.has(k, MarkShow.LINE))
        }

    /**
     * The mirrored rows sharing format 5 carries for #315's next steps (the graph's and the trend arrow's pages): stored
     * and passed on already, so the phones exchange one version; each step makes its own rows do something.
     */
    val NEXT: List<Setting<*>> =
        listOf(
            SchemaSettings.text("glucose.trendSame", "auto", SettingsSpec.OPTIONS.getValue("trendSame").toSet()),
            SchemaSettings.bool("graph.iob", default = true),
            SchemaSettings.bool("pump.line", default = true),
            SchemaSettings.text("pump.lineKinds", "paused,limited,manual,less,more,sleep"),
            SchemaSettings.text("pump.reservoirFormat", BadgeFormat.BOTH.id, SettingsSpec.OPTIONS.getValue("pumpBadges").toSet()),
            SchemaSettings.text("pump.batteryFormat", BadgeFormat.BOTH.id, SettingsSpec.OPTIONS.getValue("pumpBadges").toSet()),
            SchemaSettings.bool("pump.scaleAuto", default = true),
            SchemaSettings.number("pump.colourTimes"),
            SchemaSettings.number("pump.colourDays"),
            SchemaSettings.number("pump.colourExtra"),
            SchemaSettings.number("pump.tipTimes"),
            SchemaSettings.number("pump.tipDays"),
            SchemaSettings.number("pump.tipExtra"),
        )

    /** Settings › Pump as the renderer and the pump logic read it, a new [PumpLook] on every change. */
    fun pumpLook(settings: SettingsRepository): Flow<PumpLook> {
        val rate =
            combine(settings.flow(Pump.Corrections), settings.flow(Pump.Window), settings.flow(Pump.Full), settings.flow(Pump.Fixed)) {
                corrections,
                window,
                full,
                fixed,
                ->
                Triple(corrections, window.toInt(), if (full == Pump.FULL_FIXED) fixed else null)
            }
        val look =
            combine(settings.flow(Pump.Shape), settings.flow(Pump.Badges), settings.flow(Pump.ModeNames)) { shape, badges, names ->
                Triple(PumpShapeKind.of(shape), BadgeFormat.of(badges), PumpLook.modeNames(names))
            }
        val chart =
            combine(settings.flow(Pump.Icons), settings.flow(Pump.IconKinds), settings.flow(Pump.Bands), settings.flow(Pump.Flow)) {
                icons,
                kinds,
                bands,
                flow,
                ->
                Triple(if (icons) PumpLook.kinds(kinds) else emptySet(), PumpLook.bands(bands), flow)
            }
        return combine(
            rate,
            look,
            chart,
            MySetsSetting.flow(settings),
            settings.flow(PumpStatus),
        ) { (corrections, window, fixed), (shape, badges, names), (icons, bands, flow), set, status ->
            PumpLook(shape, corrections, window, fixed, badges, names, icons, bands, flow, PumpLook.statuses(status), set)
        }.distinctUntilChanged()
    }

    /** A place's key in a per-place setting's comma list: its position in the schema's `places.android`, by name. */
    private fun placeIndex(p: GraphPlace): Int = GraphPlace.OWN_NAMES.indexOf(p.name).also { require(it >= 0) { "$p has no own value" } }

    /** The person's graph settings, a new [GraphConfig] on every change (ranges always in order: [Bands.sane]). */
    fun config(
        settings: SettingsRepository,
        pump: Flow<Boolean> = flowOf(false),
    ): Flow<GraphConfig> {
        val bands = combine(Bands.map(settings::flow)) { v -> bandsOf(v.map(Double::toInt)) }
        val numbers =
            combine(settings.flow(Hours), settings.flow(GridHours), settings.flow(Last)) { h, g, last ->
                Triple(h.toInt(), g.toInt(), last)
            }
        val switches =
            combine(settings.flow(Side), settings.flow(ColumnCrown), settings.flow(RingMarks)) { side, crown, marks ->
                Triple(side, crown, marks)
            }
        val enums =
            combine(settings.flow(RingRange), settings.flow(LastRapidHours), settings.flow(LastCarbsHours), settings.flow(Arrows), pump) {
                range,
                rapid,
                carbs,
                arrows,
                p,
                ->
                Triple(range, LastShown((rapid * 3600).toLong(), (carbs * 3600).toLong()), ArrowStyle.of(arrows).drawn(p))
            }
        val texts = combine(listOf(Slots, RingOrder, Lines, Marks).map(settings::flow)) { it.toList() }
        val own = GraphPlace.OWN
        val metrics =
            combine(
                listOf(MetricsCount, MetricsFit, MetricsSide, TemporaryPlace).plus(own.map { MetricsCountPlace.getValue(it) }).map(
                    settings::flow,
                ),
            ) { it.toList() }
        val hours =
            combine(GraphPlace.OWN.map { settings.flow(PlaceHours.getValue(it)) }) { v ->
                GraphPlace.OWN
                    .zip(v.map(Double::toInt))
                    .filter { it.second > 0 }
                    .toMap()
            }
        val sensorOwn =
            combine(GraphPlace.OWN.map { settings.flow(SensorTimePlace.getValue(it)) }) { v ->
                GraphPlace.OWN
                    .zip(v)
                    .mapNotNull { (p, o) -> PlaceOverride.of(o).on?.let { p to it } }
                    .toMap()
            }
        val sensor = combine(settings.flow(SensorTime), sensorOwn) { app, own -> app to own }
        val places = combine(hours, sensor, settings.flow(GlucoseUnitSetting)) { h, s, u -> Triple(h, s, GlucoseUnit.of(u)) }
        return combine(
            bands,
            numbers,
            switches,
            combine(enums, texts, metrics) { e, t, m -> Triple(e, t, m) },
            combine(places, pumpLook(settings)) { p, l ->
                p to
                    l
            },
        ) {
            b,
            (appHours, grid, last),
            (side, crown, marks),
            (e, t, m),
            (places, pump),
            ->
            val (placeHours, sensor, unit) = places
            GraphConfig(
                bands = b,
                appHours = appHours,
                placeHours = placeHours,
                gridHours = grid,
                slots = GraphText.parseSlots(t[0]),
                appMetrics = m[0].toInt(),
                metricsSmaller = m[1] == FIT_SMALLER,
                mainLeft = m[2] == SIDE_LEFT,
                temporaryBefore = m[3] == TEMPORARY_BEFORE,
                placeMetrics = own.zip(m.drop(4)).mapNotNull { (p, n) -> n.toIntOrNull()?.let { p to it } }.toMap(),
                ringOrder = GraphText.parseRingOrder(t[1]) ?: RingSpec.DEFAULT_RING_ORDER,
                side = side,
                columnCrown = crown,
                ringMarks = marks,
                lines = GraphText.parseLines(t[2]),
                ringRange = TirRange.valueOf(e.first),
                lastOn = last,
                lastShown = e.second,
                appSensorTime = sensor.first,
                sensorPlace = sensor.second,
                marks = MarkShow.parse(t[3]),
                unit = unit,
                arrows = e.third,
                pump = pump,
            )
        }.distinctUntilChanged()
    }

    private fun bandsOf(v: List<Int>) = Bands(v[0], v[1], v[2], v[3], v[4], v[5]).sane()
}
