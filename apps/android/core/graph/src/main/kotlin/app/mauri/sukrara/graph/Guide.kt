// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Canvas
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.graph.stats.GlucosePoint
import java.time.Instant
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.sin

/**
 * The card guide (#303, contracts/guide/guide.json): every mark of the card and chart, each drawn by the renderer
 * itself (surface `guide`) from a made-up example, in the person's unit, ranges, arrow style and pump shape, so the
 * picture is exactly what their card draws. The sections and items are guide.json's (GuideContractTest); the words are
 * the screen's. The Mac's `Guide` the same.
 */
object Guide {
    /** One picture and its sentence: [id] is guide.json's, [part] the card part it draws, [pump] = only for pump users. */
    data class Item(
        val id: String,
        val part: CardPart,
        /** How many slots the picture holds (its width); 0 = the part's own width. */
        val slots: Int = 0,
        val pump: Boolean = false,
    )

    data class Section(
        val id: String,
        val items: List<Item>,
    ) {
        /** Every item is for pump users: the section shows only to them. */
        val pump: Boolean get() = items.all { it.pump }
    }

    /** The guide, in reading order: the rules first, then what the person sees from the value down. */
    val SECTIONS: List<Section> =
        listOf(
            Section(
                "rules",
                listOf(
                    Item("rule-pill", CardPart.VALUE),
                    Item("rule-colour", CardPart.VALUE),
                    Item("rule-ring", CardPart.SLOTS, slots = 3, pump = true),
                    Item("rule-fill", CardPart.SLOTS, slots = 1, pump = true),
                    Item("rule-octagon", CardPart.SLOTS, slots = 2, pump = true),
                ),
            ),
            Section(
                "value",
                listOf(
                    Item("value", CardPart.VALUE),
                    Item("arrow", CardPart.VALUE),
                    Item("late", CardPart.VALUE),
                    Item("old", CardPart.VALUE),
                    Item("no-readings", CardPart.VALUE),
                ),
            ),
            Section(
                "slots",
                listOf(
                    Item("tir", CardPart.SLOTS, slots = 2),
                    Item("rewards", CardPart.SLOTS, slots = 1),
                    Item("last", CardPart.SLOTS, slots = 1),
                ),
            ),
            Section(
                "shape",
                listOf(
                    Item("shape", CardPart.SLOTS, slots = 1, pump = true),
                    Item("shape-rate", CardPart.SLOTS, slots = 1, pump = true),
                    Item("shape-holding", CardPart.SLOTS, slots = 1, pump = true),
                    Item("shape-bolus", CardPart.SLOTS, slots = 2, pump = true),
                    Item("shape-stopped", CardPart.VALUE, pump = true),
                    Item("shape-old", CardPart.SLOTS, slots = 1, pump = true),
                ),
            ),
            Section(
                "states",
                listOf(
                    Item("state-less", CardPart.SLOTS, slots = 2, pump = true),
                    Item("state-more", CardPart.SLOTS, slots = 2, pump = true),
                    Item("state-sleep", CardPart.SLOTS, slots = 2, pump = true),
                    Item("state-limited", CardPart.SLOTS, slots = 2, pump = true),
                    Item("state-manual", CardPart.SLOTS, slots = 2, pump = true),
                    Item("state-extended", CardPart.SLOTS, slots = 2, pump = true),
                ),
            ),
            Section(
                "chart",
                listOf(
                    Item("chart-readings", CardPart.GRAPH),
                    Item("chart-column", CardPart.GRAPH),
                    Item("chart-treatments", CardPart.GRAPH),
                    Item("chart-sensor", CardPart.GRAPH),
                ),
            ),
            Section(
                "pump-chart",
                listOf(
                    Item("chart-insulin", CardPart.GRAPH, pump = true),
                    Item("chart-floor", CardPart.GRAPH, pump = true),
                    Item("chart-bands", CardPart.GRAPH, pump = true),
                    Item("chart-pump-marks", CardPart.GRAPH, pump = true),
                    Item("chart-parts", CardPart.GRAPH, pump = true),
                ),
            ),
        )

    /** Every item, in order. */
    val ITEMS: List<Item> get() = SECTIONS.flatMap { it.items }

    /** The sections a person sees: the pump's only with a pump ([pump]). */
    fun sections(pump: Boolean): List<Section> =
        SECTIONS.mapNotNull { s -> s.copy(items = s.items.filter { pump || !it.pump }).takeIf { it.items.isNotEmpty() } }

    /**
     * A picture's size in dp (surfaces.json `guide`): the value, the slots (as wide as [Item.slots] slots, a laurel's
     * room around a ring that wears one), the chart.
     */
    fun size(item: Item): Pair<Float, Float> =
        when (item.part) {
            CardPart.VALUE -> VALUE_W to VALUE_H
            CardPart.SLOTS -> slotsWidth(item.slots) + (if (item.id == "rewards") LAUREL_ROOM else 0f) to SLOTS_H
            else -> WIDE_W to GRAPH_H
        }

    /** [n] slots side by side: 64 dp each, 9 dp apart (the renderer's slot and gap at [SLOTS_H]). */
    fun slotsWidth(n: Int): Float = SLOT_W * n + SLOT_GAP * (n - 1).coerceAtLeast(0)

    const val VALUE_W = 176f
    const val VALUE_H = 64f
    const val SLOTS_H = 64f
    const val SLOT_W = 64f
    const val SLOT_GAP = 9f
    const val LAUREL_ROOM = 30f
    const val WIDE_W = 328f
    const val GRAPH_H = 132f

    /**
     * Draws [item]'s example on [cv] ([w] × [h] px, [d] px per dp) in the [dark] or light palette, with [config]'s unit,
     * ranges, arrow style and pump shape, for [surface] (the guide's: the surface names itself); the clock is [NOW].
     */
    fun draw(
        cv: Canvas,
        item: Item,
        w: Float,
        h: Float,
        d: Float,
        config: GraphConfig,
        words: CardWords,
        dark: Boolean,
        surface: CardSurface,
    ): CardLayout {
        val ex = example(item.id, words)
        val base = GraphConfig(bands = config.bands, unit = config.unit, arrows = config.arrows)
        val st0 = base.appPanelStyle().copy(pumpShape = config.pump.shape)
        val st = ex.style(st0, base)
        return GlucoseCard.draw(cv, w, h, ex.model, st, GraphPalette.of(dark), d, surface, item.part)
    }

    /** What TalkBack would read of [item]'s picture on a card (the screen reads the guide's sentence instead). */
    fun model(
        item: Item,
        words: CardWords,
    ): CardModel = example(item.id, words).model

    /** The clock of every example: 2027-01-15 08:00 UTC. */
    const val NOW = 1_800_000_000L

    private class Example(
        val model: CardModel,
        val style: (CardStyle, GraphConfig) -> CardStyle = { s, _ -> s },
    )

    /** Rapid insulin quiets highs for 3 h (the default), carbs quiet lows for their keep time. */
    private val mutes = MuteRule { t -> if (t.kind == TreatmentKind.RapidInsulin) t.at.epochSecond + 3 * 3600 else null }

    private fun ago(s: Long) = NOW - s

    private fun treatment(
        id: String,
        kind: TreatmentKind,
        amount: Double,
        agoS: Long,
    ) = Treatment(
        id,
        kind,
        amount,
        Instant.ofEpochSecond(ago(agoS)),
        modifiedAt = Instant.ofEpochSecond(ago(agoS)),
        origin = TreatmentOrigin.Phone,
    )

    /**
     * Readings every 5 min for [days], a wave between [lo] and [hi] over [periodH] hours that meets [last] at now − [ageS]
     * (rising when [rate] > 0), the newest one with [rate] (mg/dL per min).
     */
    private fun readings(
        last: Int,
        rate: Double? = 0.2,
        ageS: Long = 60,
        days: Int = 8,
        lo: Int = 85,
        hi: Int = 175,
        periodH: Double = 6.0,
    ): List<GlucosePoint> {
        val mid = (lo + hi) / 2.0
        val amp = (hi - lo) / 2.0
        val s = ((last - mid) / amp).coerceIn(-1.0, 1.0)
        val phase = if ((rate ?: 0.0) >= 0) asin(s) else PI - asin(s)
        val period = periodH * 3600
        val end = ago(ageS)
        val n = days * 288
        return (0..n).map { i ->
            val t = end - (n - i) * 300L
            val v = mid + amp * sin(phase + 2 * PI * (t - end) / period)
            if (i == n) GlucosePoint(t, last, rate) else GlucosePoint(t, Math.round(v).toInt(), null)
        }
    }

    private fun card(
        readings: List<GlucosePoint>,
        words: CardWords,
        treatments: List<Treatment> = emptyList(),
        status: CardStatus = CardStatus.None,
        sensor: SensorInfo? = null,
        pump: PumpCard? = null,
    ) = CardModel(
        readings = readings,
        treatments = treatments,
        nowS = NOW,
        words = words,
        status = status,
        muteRule = mutes,
        sensor = sensor,
        pump = pump,
    )

    /** A pump at [iob] u giving [rate] u/h against her usual 0.6 u/h, with [states]. */
    private fun pump(
        iob: Double? = 2.4,
        rate: Double? = 0.8,
        flow: PumpFlow = PumpFlow.Flowing,
        states: List<PumpCard.State> = emptyList(),
        ageS: Long = 60,
        bolus: PumpCard.Bolus? = null,
        extended: PumpCard.Extended? = null,
        alarm: AlarmKind? = null,
        chart: PumpChart? = null,
        parts: List<PumpCard.Part> = emptyList(),
    ) = PumpCard(
        t = ago(ageS),
        iob = iob,
        rate = rate,
        flow = flow,
        usual = USUAL,
        bolus = bolus,
        extended = extended,
        states = states,
        alarm = alarm,
        automation = Automation.Automatic,
        chart = chart,
        parts = parts,
    )

    private const val USUAL = 0.6

    private fun state(
        kind: OverrideKind,
        sinceS: Long? = null,
        endS: Long? = null,
        name: String? = null,
        target: Double? = null,
    ) = PumpCard.State(kind, sinceS?.let(::ago), endS?.let { NOW + it }, name, target)

    /** The slots only: a pump's active insulin and statuses, no last treatment, no other metric unless [rings]. */
    private fun slotsOnly(rings: List<RingSpec> = emptyList()): (CardStyle, GraphConfig) -> CardStyle =
        { s, _ -> s.copy(rings = rings, last = null) }

    /**
     * A chart of [hours] with the % column only when [side]; a [pump] user's treatments without their mute lines. The
     * guide shows what the graph can say, also what her settings leave out.
     */
    private fun chart(
        hours: Int,
        side: Boolean = false,
        pump: Boolean = false,
    ): (CardStyle, GraphConfig) -> CardStyle =
        { s, c ->
            val all =
                c.copy(
                    side = side,
                    marks = GraphSettings.pumpMarks(c.marks, pump),
                    parts = emptyMap(),
                    pump = c.pump.copy(line = PumpLook.LINE + FloorKind.HOLDING, bands = PumpBands.DEFAULTS),
                )
            s.copy(graph = all.graphStyle(hours, GraphPlace.APP))
        }

    /** Active insulin every 5 min over the last [hours]: a bolus's rise and fall over a low automatic floor. */
    private fun iob(hours: Int): List<IobPoint> =
        (0..hours * 12).map { i ->
            val t = ago((hours * 12 - i) * 300L)
            val since = (t - ago(150 * 60)).coerceAtLeast(0) / 3600.0
            val bolus = if (t >= ago(150 * 60)) 4.0 * since * kotlin.math.exp(1 - since * 1.4) * 0.9 else 0.0
            IobPoint(t, 0.6 + 0.3 * sin(i / 7.0) + bolus)
        }

    private fun example(
        id: String,
        w: CardWords,
    ): Example =
        when (id) {
            // the rules
            "rule-pill" -> {
                Example(card(readings(64, -1.2), w, status = CardStatus.Needed(lowSide = true)))
            }

            "rule-colour" -> {
                Example(card(readings(212, 1.1), w))
            }

            "rule-ring" -> {
                Example(
                    card(
                        readings(124),
                        w,
                        pump = pump(states = listOf(state(OverrideKind.Less, 1800, 3600, "Exercise"), state(OverrideKind.Limited, 2100))),
                    ),
                    slotsOnly(),
                )
            }

            "rule-fill" -> {
                Example(card(readings(124), w, pump = pump(iob = 6.2, rate = 1.1)), slotsOnly())
            }

            "rule-octagon" -> {
                Example(
                    card(
                        readings(124),
                        w,
                        pump = pump(iob = 0.9, rate = 0.0, flow = PumpFlow.Paused, states = listOf(state(OverrideKind.Paused, 900, 2700))),
                    ),
                    slotsOnly(),
                )
            }

            // the value and its arrow
            "value" -> {
                Example(card(readings(118, 0.1), w))
            }

            "arrow" -> {
                Example(card(readings(168, 2.4), w))
            }

            "late" -> {
                Example(card(readings(142, -0.6, ageS = 180), w))
            }

            "old" -> {
                Example(card(readings(131, -0.4, ageS = 540), w))
            }

            "no-readings" -> {
                Example(card(readings(126, 0.0, ageS = 1800), w))
            }

            // beside the value
            "tir" -> {
                Example(card(readings(132, lo = 60, hi = 215), w), slotsOnly(GraphConfig.DEFAULT_SLOTS.take(2)))
            }

            "rewards" -> {
                Example(card(readings(132, lo = 92, hi = 176, periodH = 5.0), w), slotsOnly(GraphConfig.DEFAULT_SLOTS.take(1)))
            }

            "last" -> {
                Example(
                    card(
                        readings(146, -0.8),
                        w,
                        treatments =
                            listOf(
                                treatment("i", TreatmentKind.RapidInsulin, 4.5, 2400),
                                treatment("c", TreatmentKind.Carbs, 45.0, 2400),
                            ),
                    ),
                    { s, _ -> s.copy(rings = emptyList(), last = LastShown()) },
                )
            }

            // the active-insulin shape
            "shape" -> {
                Example(card(readings(124), w, pump = pump(iob = 2.4, rate = 0.6)), slotsOnly())
            }

            "shape-rate" -> {
                Example(card(readings(124), w, pump = pump(iob = 1.1, rate = 1.6)), slotsOnly())
            }

            "shape-holding" -> {
                Example(card(readings(88, -0.6), w, pump = pump(iob = 0.7, rate = 0.0, flow = PumpFlow.Holding)), slotsOnly())
            }

            "shape-bolus" -> {
                Example(
                    card(
                        readings(150),
                        w,
                        pump = pump(iob = 2.0, rate = 0.6, states = listOf(state(OverrideKind.Bolus)), bolus = PumpCard.Bolus(3.0, 6.5)),
                    ),
                    slotsOnly(),
                )
            }

            "shape-stopped" -> {
                Example(
                    card(
                        readings(158, 0.6),
                        w,
                        pump =
                            pump(
                                iob = 1.8,
                                rate = 0.0,
                                flow = PumpFlow.Stopped,
                                states = listOf(state(OverrideKind.Stopped, 900)),
                                alarm = AlarmKind.Occlusion,
                            ),
                    ),
                    slotsOnly(),
                )
            }

            "shape-old" -> {
                Example(card(readings(124), w, pump = pump(ageS = 1320)), slotsOnly())
            }

            // the pump's states beside the shape
            "state-less" -> {
                Example(
                    card(readings(124), w, pump = pump(states = listOf(state(OverrideKind.Less, 1800, 3600, "Temp Target", 150.0)))),
                    slotsOnly(),
                )
            }

            "state-more" -> {
                Example(
                    card(readings(196, 1.0), w, pump = pump(rate = 1.4, states = listOf(state(OverrideKind.More, 600, 6600, "Boost")))),
                    slotsOnly(),
                )
            }

            "state-sleep" -> {
                Example(
                    card(
                        readings(112),
                        w,
                        pump = pump(iob = 0.8, rate = 0.5, states = listOf(state(OverrideKind.Sleep, 7200, 14400, "Sleep"))),
                    ),
                    slotsOnly(),
                )
            }

            "state-limited" -> {
                Example(card(readings(124), w, pump = pump(rate = 0.6, states = listOf(state(OverrideKind.Limited, 2100)))), slotsOnly())
            }

            "state-manual" -> {
                Example(card(readings(124), w, pump = pump(rate = 0.6, states = listOf(state(OverrideKind.Manual, 5400)))), slotsOnly())
            }

            "state-extended" -> {
                Example(
                    card(
                        readings(150),
                        w,
                        pump =
                            pump(
                                states = listOf(state(OverrideKind.Extended, endS = 3720)),
                                extended = PumpCard.Extended(NOW + 3720, 7200, 1.6),
                            ),
                    ),
                    slotsOnly(),
                )
            }

            // the chart
            "chart-readings" -> {
                Example(card(readings(142, 0.3, lo = 62, hi = 205), w), chart(6))
            }

            "chart-column" -> {
                Example(card(readings(142, 0.3, lo = 62, hi = 205), w), chart(6, side = true))
            }

            "chart-treatments" -> {
                Example(
                    card(
                        readings(176, 0.4, lo = 95, hi = 190, periodH = 4.0),
                        w,
                        treatments =
                            listOf(
                                treatment("i", TreatmentKind.RapidInsulin, 4.5, 5400),
                                treatment("c", TreatmentKind.Carbs, 45.0, 5100),
                                treatment("l", TreatmentKind.LongInsulin, 14.0, 9000),
                            ),
                    ),
                    chart(3),
                )
            }

            "chart-sensor" -> {
                Example(
                    card(readings(128, lo = 90, hi = 160), w, sensor = SensorInfo(ago(2 * 86_400), NOW + 12 * 86_400 + 3600)),
                    chart(3),
                )
            }

            // the pump on the chart
            "chart-insulin" -> {
                Example(
                    card(
                        readings(150, -0.6, lo = 100, hi = 190, periodH = 5.0),
                        w,
                        treatments = listOf(treatment("i", TreatmentKind.RapidInsulin, 5.0, 9000)),
                        pump = pump(iob = 2.1, chart = PumpChart(iob = iob(4))),
                    ),
                    chart(4, pump = true),
                )
            }

            "chart-floor" -> {
                Example(
                    card(
                        readings(96, -0.4, lo = 70, hi = 150, periodH = 5.0),
                        w,
                        pump =
                            pump(
                                iob = 0.6,
                                rate = 0.0,
                                flow = PumpFlow.Holding,
                                chart =
                                    PumpChart(
                                        iob = iob(4),
                                        floor =
                                            listOf(
                                                FloorSegment(FloorKind.PAUSED, ago(13_200), ago(11_400), icon = true),
                                                FloorSegment(FloorKind.HOLDING, ago(7_800), ago(6_000), icon = true),
                                                FloorSegment(FloorKind.LESS, ago(4_200), ago(1_500), icon = true),
                                            ),
                                    ),
                            ),
                    ),
                    chart(4, pump = true),
                )
            }

            "chart-bands" -> {
                Example(
                    card(
                        readings(132, 0.2, lo = 80, hi = 170, periodH = 5.0),
                        w,
                        pump =
                            pump(
                                chart =
                                    PumpChart(
                                        iob = iob(4),
                                        floor =
                                            listOf(
                                                FloorSegment(FloorKind.PAUSED, ago(12_600), ago(10_200), icon = true),
                                                FloorSegment(FloorKind.LESS, ago(6_000), ago(2_400), icon = true),
                                            ),
                                        states =
                                            listOf(
                                                StateSpan(FloorKind.PAUSED, ago(12_600), ago(10_200)),
                                                StateSpan(FloorKind.LESS, ago(6_000), ago(2_400)),
                                            ),
                                    ),
                            ),
                    ),
                    chart(4, pump = true),
                )
            }

            "chart-pump-marks" -> {
                Example(
                    card(
                        readings(138, 0.3, lo = 90, hi = 180, periodH = 4.0),
                        w,
                        pump =
                            pump(
                                chart =
                                    PumpChart(
                                        iob = iob(4),
                                        entries =
                                            listOf(
                                                PumpEntry("u", ago(10_800), MarkLook.UNCONFIRMED, 1.5),
                                                PumpEntry("m1", ago(6_600), MarkLook.MEAL_LESS),
                                                PumpEntry("m2", ago(3_600), MarkLook.MEAL_MORE),
                                            ),
                                        alarms = listOf(ChartAlarm(ago(1_200), AlarmIcon.SIGNAL)),
                                    ),
                            ),
                    ),
                    chart(4, pump = true),
                )
            }

            "chart-parts" -> {
                Example(
                    card(
                        readings(128, lo = 90, hi = 160),
                        w,
                        sensor = SensorInfo(ago(5 * 86_400), NOW + 9 * 86_400 + 3600),
                        pump =
                            pump(
                                chart = PumpChart(iob = iob(4)),
                                parts =
                                    listOf(
                                        PumpCard.Part(PartKind.Site, look = SiteLook.Set, days = 1),
                                        PumpCard.Part(PartKind.Insulin, units = 112.0, leftS = 172_800),
                                        PumpCard.Part(PartKind.Battery, pct = 80.0, leftS = 19 * 86_400L),
                                    ),
                            ),
                    ),
                    chart(4, pump = true),
                )
            }

            else -> {
                error("no guide example $id")
            }
        }
}
