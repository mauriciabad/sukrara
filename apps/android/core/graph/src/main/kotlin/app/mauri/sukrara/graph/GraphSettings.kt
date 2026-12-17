// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.data.readings.TrendReadings
import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.pump.PumpScale
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.TirRange
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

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

    /** *How the arrow looks* (schema option `arrowStyle`, [ArrowStyle]): the person's own; every surface draws [arrows]. */
    val Arrows =
        SchemaSettings.text("graph.arrowStyle", ArrowStyle.TURNING.key, SettingsSpec.OPTIONS.getValue("arrowStyle").toSet())

    /**
     * The look every surface draws the arrow with: the pump's or the sensor's app's while *Same as…* is on, else the
     * person's own. [pump]: the readings come from a pump that sends its own arrow ([app.mauri.sukrara.core.model.PumpArrows]).
     */
    fun arrows(
        settings: SettingsRepository,
        pump: Flow<Boolean>,
    ): Flow<ArrowStyle> =
        combine(TrendReadings.same(settings), settings.flow(Arrows), pump) { same, own, p ->
            if (same.isOn(p)) ArrowStyle.same(p) else ArrowStyle.of(own)
        }.distinctUntilChanged()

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

    /** The other parts of the graph ([GraphPart]; [SensorTime] is the sensor's): the app's switch and each place's own. */
    val Parts: Map<GraphPart, Setting<Boolean>> =
        GraphPart.entries.associateWith { if (it == GraphPart.SENSOR) SensorTime else SchemaSettings.bool(it.id, default = true) }
    val PartPlaces: Map<GraphPart, Map<GraphPlace, Setting<String>>> =
        GraphPart.entries.associateWith { k ->
            k.places.associateWith { p ->
                SchemaSettings.textAt("${k.id}.place", k.places.indexOf(p), PlaceOverride.SAME.key, PlaceOverride.keys)
            }
        }

    /** The pump's settings (schema `pump.*`): read into [PumpLook] by [pumpLook]. */
    object Pump {
        /** The pump used ([PumpSystem.id]; "" = not answered, [PumpSystem.NONE]): Settings › Source, setup. Not mirrored. */
        val System = SchemaSettings.text("source.pump", "", PumpSystem.entries.map { it.id }.toSet() + PumpSystem.NONE + "")

        /** The new-time-zone prompt (CareLink's pump clock against this phone's zone): the wearer's phone's own. */
        val ClockPrompt = SchemaSettings.bool("pump.clockPrompt", default = true)

        /** *Difference allowed*: from how many minutes between the two clocks it asks. */
        val ClockApart = SchemaSettings.number("pump.clockApartMin")
        val Shape = SchemaSettings.text("pump.shape", PumpShapeKind.DROP.id, SettingsSpec.OPTIONS.getValue("pumpShape").toSet())
        val Corrections = SchemaSettings.bool("pump.rateCorrections", default = PumpLook().corrections)
        val Window = SchemaSettings.number("pump.rateWindow")

        /** *Scale*: Automatic, then its six values ([PumpScale]). */
        val ScaleAuto = SchemaSettings.bool("pump.scaleAuto", default = PumpScale().auto)
        val ColourTimes = SchemaSettings.number("pump.colourTimes")
        val ColourDays = SchemaSettings.number("pump.colourDays")
        val ColourExtra = SchemaSettings.number("pump.colourExtra")
        val TipTimes = SchemaSettings.number("pump.tipTimes")
        val TipDays = SchemaSettings.number("pump.tipDays")
        val TipExtra = SchemaSettings.number("pump.tipExtra")
        val SCALE: List<Setting<Double>> = listOf(ColourTimes, ColourDays, ColourExtra, TipTimes, TipDays, TipExtra)

        val Reservoir = format("pump.reservoirFormat")
        val Battery = format("pump.batteryFormat")
        val ModeNames = SchemaSettings.text("pump.modeNames", "")

        /** The statuses on the line, and those that shade the graph too. */
        val Line = SchemaSettings.text("pump.lineKinds", PumpLook.kindsText(PumpLook.LINE))
        val Bands = SchemaSettings.text("pump.bands", PumpLook.bandsText(PumpBands.DEFAULTS))

        /** *What the text shows* in the chip and the status bar ([BarText]; each device's own). */
        val IobBeside = SchemaSettings.text("pump.iobBeside", BarText.GLUCOSE.key, SettingsSpec.OPTIONS.getValue("barText").toSet())

        private fun format(id: String) =
            SchemaSettings.text(id, BadgeFormat.BOTH.id, SettingsSpec.OPTIONS.getValue("pumpBadges").toSet())

        /** The mirrored rows (what a follower takes from the wearer; [System], [Shape] and [IobBeside] are each device's). */
        val MIRRORED: List<Setting<*>> = listOf(Corrections, Window, ScaleAuto) + SCALE + listOf(Reservoir, Battery, ModeNames, Line, Bands)
    }

    /** Whether the person uses a pump, also one Sukrara can't read. */
    fun usesPump(settings: SettingsRepository): Flow<Boolean> =
        settings.flow(Pump.System).map { PumpSystem.of(it) != null }.distinctUntilChanged()

    /**
     * The pump chosen (Settings › Source › *Choose pump*, setup; null = *No pump*). The first one sets the pump defaults:
     * every treatment's mute line off (the active-insulin area says the same, docs/50 "The chart"); none puts them back as
     * Sukrara starts them. The bands are on by default already.
     */
    suspend fun choosePump(
        settings: SettingsRepository,
        pump: PumpSystem?,
    ) {
        val had = PumpSystem.of(settings.flow(Pump.System).first()) != null
        settings.set(Pump.System, pump?.id ?: PumpSystem.NONE)
        if (had != (pump != null)) settings.update(Marks) { text -> pumpMarks(MarkShow.parse(text), pump != null).text }
    }

    /** [m] with every kind's mute line as a pump user ([pump]: off) or as Sukrara starts them. */
    fun pumpMarks(
        m: MarkShow,
        pump: Boolean,
    ): MarkShow =
        MarkShow.KINDS.filter { MarkShow.LINE in MarkShow.parts(it) }.fold(m) { acc, k ->
            acc.with(k, MarkShow.LINE, !pump && MarkShow.DEFAULT.has(k, MarkShow.LINE))
        }

    /** The pump's settings as the renderer and the pump logic read them, a new [PumpLook] on every change. */
    fun pumpLook(settings: SettingsRepository): Flow<PumpLook> {
        val scale =
            combine(settings.flow(Pump.ScaleAuto), combine(Pump.SCALE.map(settings::flow)) { it.toList() }) { auto, v ->
                PumpScale(auto, v[0], v[1].toInt(), v[2], v[3], v[4].toInt(), v[5])
            }
        val rate = combine(settings.flow(Pump.Corrections), settings.flow(Pump.Window), scale) { c, w, s -> Triple(c, w.toInt(), s) }
        val texts =
            combine(
                listOf(Pump.Shape, Pump.Reservoir, Pump.Battery, Pump.ModeNames, Pump.Line, Pump.Bands, PumpStatus).map(settings::flow),
            ) { it.toList() }
        return combine(rate, texts, MySetsSetting.flow(settings)) { (corrections, window, s), t, sets ->
            PumpLook(
                shape = PumpShapeKind.of(t[0]),
                corrections = corrections,
                windowMin = window,
                scale = s,
                reservoir = BadgeFormat.of(t[1]),
                battery = BadgeFormat.of(t[2]),
                modeNames = PumpLook.modeNames(t[3]),
                line = PumpLook.kinds(t[4]),
                bands = PumpLook.kinds(t[5]),
                statuses = PumpLook.statuses(t[6]),
                sets = sets,
            )
        }.distinctUntilChanged()
    }

    /** The graph's parts that aren't as they start, the sensor's aside. */
    private fun parts(settings: SettingsRepository): Flow<Map<GraphPart, PartShow>> =
        combine(
            GraphPart.entries.filter { it != GraphPart.SENSOR }.map { k ->
                val own = PartPlaces.getValue(k)
                combine(settings.flow(Parts.getValue(k)), combine(own.values.map(settings::flow)) { it.toList() }) { app, places ->
                    k to
                        PartShow(
                            app,
                            own.keys
                                .zip(places)
                                .mapNotNull { (p, o) -> PlaceOverride.of(o).on?.let { p to it } }
                                .toMap(),
                        )
                }
            },
        ) { all -> all.filter { it.second != PartShow() }.toMap() }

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
            combine(settings.flow(RingRange), settings.flow(LastRapidHours), settings.flow(LastCarbsHours), arrows(settings, pump)) {
                range,
                rapid,
                carbs,
                arrows,
                ->
                Triple(range, LastShown((rapid * 3600).toLong(), (carbs * 3600).toLong()), arrows)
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
        val sensor =
            combine(settings.flow(SensorTime), sensorOwn, settings.flow(SurfaceSettings.CountdownHours)) { app, own, last ->
                Triple(app, own, last.toInt())
            }
        val places = combine(hours, sensor, settings.flow(GlucoseUnitSetting)) { h, s, u -> Triple(h, s, GlucoseUnit.of(u)) }
        return combine(
            bands,
            numbers,
            switches,
            combine(enums, texts, metrics) { e, t, m -> Triple(e, t, m) },
            combine(places, pumpLook(settings), parts(settings), ::Triple),
        ) {
            b,
            (appHours, grid, last),
            (side, crown, marks),
            (e, t, m),
            (places, pump, parts),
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
                countdownHours = sensor.third,
                parts = parts,
                marks = MarkShow.parse(t[3]),
                unit = unit,
                arrows = e.third,
                pump = pump,
            )
        }.distinctUntilChanged()
    }

    private fun bandsOf(v: List<Int>) = Bands(v[0], v[1], v[2], v[3], v[4], v[5]).sane()
}
