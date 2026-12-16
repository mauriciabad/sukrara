// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.graph.stats.Band
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.TirRange
import app.mauri.sukrara.settings.SettingsSpec

/**
 * Where a chart is shown. The app's own values are the shared ones ([GraphConfig.appHours], [GraphConfig.appSensorTime]);
 * only the places in [OWN] can have their own (docs/38).
 */
enum class GraphPlace {
    APP,
    NOTIFICATION,
    WIDGETS,
    ;

    companion object {
        /**
         * The places that can differ from the app, in page order: the schema's `places.android` of `graph.hours.place`
         * and `graph.sensorTime.place` (GraphSettingsTest reads it), whose comma list of keys holds one per place.
         */
        val OWN_NAMES = listOf("NOTIFICATION", "WIDGETS")

        val OWN: List<GraphPlace> = OWN_NAMES.map(::valueOf)
    }
}

/**
 * A place's own value of a switch the app sets (schema option `placeOverride`, docs/38): [SAME] follows the app,
 * [ON] / [OFF] are the place's own. [on] = the place's own value, null = the app's.
 */
enum class PlaceOverride(
    val key: String,
    val on: Boolean?,
) {
    SAME("same", null),
    ON("on", true),
    OFF("off", false),
    ;

    companion object {
        val keys: Set<String> = entries.map { it.key }.toSet()

        /** A stored name; unknown = [SAME]. */
        fun of(key: String): PlaceOverride = entries.firstOrNull { it.key == key } ?: SAME

        /** A place's own value (null = the app's) as stored. */
        fun of(on: Boolean?): PlaceOverride = entries.first { it.on == on }
    }
}

/**
 * Everything the graph and slot settings decide (contracts/settings/settings.json `graph.*`), with the schema's
 * defaults. The settings repository stores each field under its own schema key and builds this; the renderer only
 * reads it ([metrics], [graphStyle]).
 */
data class GraphConfig(
    val bands: Bands = Bands(),
    /** The app's time shown (`graph.hours`): the shared one, every place without its own follows it. */
    val appHours: Int = SettingsSpec.GRAPH_HOURS.default.toInt(),
    /** The places in [GraphPlace.OWN] with their own time shown (`graph.hours.place`); absent = [appHours]. */
    val placeHours: Map<GraphPlace, Int> = emptyMap(),
    /** The main, second and third metric (`graph.slots`); null = not chosen: by the pump ([metrics]). */
    val slots: List<RingSpec>? = null,
    /** *Metrics shown* in the app, 0 to 3 (`graph.metricsCount`): every place without its own follows it. */
    val appMetrics: Int = Slots.MAX,
    /** The places in [GraphPlace.OWN] with their own *Metrics shown* (`graph.metricsCount.place`); absent = [appMetrics]. */
    val placeMetrics: Map<GraphPlace, Int> = emptyMap(),
    /** *Make them smaller* when the metrics don't fit (`graph.metricsFit`); this device's own. */
    val metricsSmaller: Boolean = false,
    /** The main metric beside the glucose, the others to its right (`graph.metricsSide`). */
    val mainLeft: Boolean = false,
    /** The temporary metrics before the main one (`graph.temporaryPlace`). */
    val temporaryBefore: Boolean = false,
    val ringRange: TirRange = TirRange.IN_RANGE,
    val ringOrder: List<Band> = RingSpec.DEFAULT_RING_ORDER,
    /** The distribution and % column beside the chart. */
    val side: Boolean = true,
    val columnCrown: Boolean = true,
    /** The rings' rewards: laurel from 90 %, flowers from 95 %, crown at 100 % ([TirMark]). */
    val ringMarks: Boolean = true,
    val lines: List<Int> = DEFAULT_LINES,
    val gridHours: Int = SettingsSpec.GRID_HOURS.default.toInt(),
    /** The last treatment beside the glucose (`graph.last`), and how long it shows while on ([LastShown]). */
    val lastOn: Boolean = true,
    val lastShown: LastShown = LastShown(),
    /** Whether the app's card shows the sensor's time left (`graph.sensorTime`): every place without its own follows it. */
    val appSensorTime: Boolean = true,
    /** The places in [GraphPlace.OWN] with their own (`graph.sensorTime.place` On / Off); absent = [appSensorTime]. */
    val sensorPlace: Map<GraphPlace, Boolean> = emptyMap(),
    val marks: MarkShow = MarkShow.DEFAULT,
    /**
     * The glucose unit every number is written in (`general.unit`, not mirrored: each device keeps its own;
     * contracts/settings/units.json). Not a `graph.*` setting, but every card surface draws from this config.
     */
    val unit: GlucoseUnit = GlucoseUnit.MGDL,
    /**
     * *Arrow style* (`graph.arrowStyle`, mirrored, #295): how every surface draws the trend arrow; only the look. The look
     * drawn: *As on the pump* is already the pump's or Sukrara's here ([ArrowStyle.drawn], #289).
     */
    val arrows: ArrowStyle = ArrowStyle.TURNING,
    /** Settings › Pump (schema section `pump`): the shape, the rate, the badges, the mode names, the chart's marks. */
    val pump: PumpLook = PumpLook(),
    /**
     * When a day starts, minutes after midnight (`alerts.night.to`, THE night window's end): the pump's set days and her
     * typical peak count from it. Not a graph setting: the app puts the alert settings' value here.
     */
    val dayStartMin: Int = DAY_START_MIN,
) {
    /** The pump logic's settings ([PumpLook.params]) with this config's day start. */
    fun pumpParams() = pump.params(dayStartMin)

    fun sensorTime(p: GraphPlace) = sensorPlace[p] ?: appSensorTime

    /** The place's window; 0 in the schema means "same as the app". */
    fun hours(p: GraphPlace) = placeHours[p]?.takeIf { it > 0 } ?: appHours

    /** How many metrics [p] shows at most. */
    fun metricsShown(p: GraphPlace) = placeMetrics[p] ?: appMetrics

    /** The three metrics by rank: the person's, else the defaults with or without a pump that sends active insulin. */
    fun metrics(sendsIob: Boolean): List<RingSpec> = slots ?: if (sendsIob) PUMP_SLOTS else DEFAULT_SLOTS

    /** The metrics of a place without active insulin among them (the watch, [WatchDisplay.applyTo]), the ring settings applied. */
    fun ringsOnly(): List<RingSpec> =
        metrics(
            sendsIob = false,
        ).filter { it.kind != SlotKind.IOB }.map { it.copy(range = ringRange, order = ringOrder, marks = ringMarks) }

    /** [card] with this config's metrics at [p], the ring settings applied ([range], [shown]: a widget's own). */
    internal fun beside(
        card: CardStyle,
        p: GraphPlace,
        range: TirRange = ringRange,
        shown: Int? = null,
    ) = card.copy(
        rings = (slots ?: DEFAULT_SLOTS).map { it.copy(range = range, order = ringOrder, marks = ringMarks) },
        byPump = slots == null,
        last = lastShown.takeIf { lastOn },
        maxSlots = (shown ?: metricsShown(p)).coerceIn(0, Slots.MAX),
        smaller = metricsSmaller,
        mainLeft = mainLeft,
        temporaryBefore = temporaryBefore,
        pumpStatuses = pump.statuses,
    )

    fun graphStyle(hours: Int) =
        GraphStyle(
            windowS = hours * 3600L,
            bands = bands,
            side = side,
            lines = lines,
            gridHours = gridHours,
            crown = columnCrown,
            marks = marks,
            unit = unit,
            pumpFlow = pump.flow,
            pumpBands = pump.bands,
            pumpIcons = pump.icons,
            pumpBadges = pump.badges,
        )

    /** The app's home panel: the app's window, sensor time and metrics. */
    fun appPanelStyle() =
        beside(
            CardStyle(
                graph = graphStyle(appHours),
                sensorTime = appSensorTime,
                bands = bands,
                unit = unit,
                arrows = arrows,
                pumpShape = pump.shape,
                pumpFullFixed = pump.fullFixed,
                pumpModeNames = pump.modeNames,
            ),
            GraphPlace.APP,
        )

    companion object {
        /** THE night window's default end (alerts SPEC §3 `night.to`, 07:00). */
        const val DAY_START_MIN = 420

        /** The chart's extra lines: 100 mg/dL unless the user changes them. */
        val DEFAULT_LINES = listOf(SettingsSpec.LINE.default.toInt())

        /** Without a pump that sends active insulin: the last week, month and day as time in range (#282, #315). */
        val DEFAULT_SLOTS = listOf(RingSpec(7 * 86_400L, faded = false), RingSpec(30 * 86_400L), RingSpec(86_400L))

        /** With one: active insulin, the last week and month ([CardStyle.metrics] makes the same list). */
        val PUMP_SLOTS = listOf(RingSpec.INSULIN) + DEFAULT_SLOTS.take(2)
    }
}
