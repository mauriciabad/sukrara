// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucosePoint
import java.time.Instant
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.sin

/**
 * The card guide (#303, contracts/guide/guide.json): every mark of the card and chart, each drawn by the renderer
 * itself (surface `guide`) from a made-up example, in the person's unit, ranges, arrow style and pump shape, so the
 * picture is exactly what their card draws: a part of the card, or one symbol alone ([Part.symbol]), as its row in
 * Settings › Graph or Metrics shows it. The sections and items are guide.json's (GuideContractTest); the words are
 * the screen's. The Mac's `Guide` the same.
 */
object Guide {
    /** What a picture draws: a [card] part, or one [symbol] alone, which has a name and a row of its own. */
    enum class Part(
        internal val card: CardPart?,
        val symbol: Boolean = false,
    ) {
        VALUE(CardPart.VALUE),
        SLOTS(CardPart.SLOTS),
        GRAPH(CardPart.GRAPH),

        /** One metric beside the glucose. */
        METRIC(CardPart.SLOTS, symbol = true),

        /** A pump status's tile: its icon, its shading and its line. */
        STATUS(null, symbol = true),

        /** A treatment's mark on the graph. */
        MARK(null, symbol = true),

        /** A pump alarm's icon on the graph. */
        ALARM(null, symbol = true),

        /** A time left beside the graph. */
        LEFT(null, symbol = true),
        ;

        /** As wide as the page: its words go under it. */
        val wide: Boolean get() = this == GRAPH
    }

    /** One picture and its words: [id] is guide.json's, [part] what it draws, [pump] = about a pump. */
    data class Item(
        val id: String,
        val part: Part,
        /** How many slots the picture holds (its width); 0 = the part's own width. A symbol's: its examples ([row]). */
        val slots: Int = 0,
        val pump: Boolean = false,
    ) {
        /** A symbol of several examples in a row, under its words (the rewards). */
        val row: Boolean get() = part.symbol && slots > 0

        /** Which symbol: what its id says after its part ("status-paused": *paused*). */
        internal val key: String get() = id.substringAfter('-')
    }

    data class Section(
        val id: String,
        val items: List<Item>,
    ) {
        /** Every item is about a pump. */
        val pump: Boolean get() = items.all { it.pump }
    }

    /** The shares of the rewards' rings: no reward yet, the laurel, the flowers, the crown ([TirMark]). */
    val REWARDS = listOf(70, 90, 95, 100)

    /** The guide, in reading order: the rules first, then what the person sees from the value down. */
    val SECTIONS: List<Section> =
        listOf(
            Section(
                "rules",
                listOf(
                    Item("rule-pill", Part.VALUE),
                    Item("rule-colour", Part.VALUE),
                    Item("rule-ring", Part.SLOTS, slots = 3, pump = true),
                    Item("rule-fill", Part.SLOTS, slots = 1, pump = true),
                    Item("rule-octagon", Part.SLOTS, slots = 2, pump = true),
                ),
            ),
            Section(
                "value",
                listOf(
                    Item("value", Part.VALUE),
                    Item("arrow", Part.VALUE),
                    Item("late", Part.VALUE),
                    Item("old", Part.VALUE),
                    Item("no-readings", Part.VALUE),
                ),
            ),
            Section(
                "slots",
                listOf(
                    Item("metric-tir", Part.METRIC),
                    Item("metric-rewards", Part.METRIC, slots = REWARDS.size),
                    Item("metric-gmi", Part.METRIC),
                    Item("metric-average", Part.METRIC),
                    Item("metric-cv", Part.METRIC),
                    Item("metric-iob", Part.METRIC, pump = true),
                    Item("metric-last", Part.METRIC),
                ),
            ),
            Section(
                "shape",
                listOf(
                    Item("shape-rate", Part.SLOTS, slots = 1, pump = true),
                    Item("shape-holding", Part.SLOTS, slots = 1, pump = true),
                    Item("shape-stopped", Part.VALUE, pump = true),
                    Item("shape-old", Part.SLOTS, slots = 1, pump = true),
                ),
            ),
            Section(
                "chart",
                listOf(
                    Item("chart-readings", Part.GRAPH),
                    Item("chart-column", Part.GRAPH),
                    Item("chart-treatments", Part.GRAPH),
                ),
            ),
            Section(
                "marks",
                listOf(
                    Item("mark-rapid", Part.MARK),
                    Item("mark-long", Part.MARK),
                    Item("mark-carbs", Part.MARK),
                    Item("mark-note", Part.MARK),
                ),
            ),
            Section(
                "pump-chart",
                listOf(
                    Item("chart-insulin", Part.GRAPH, pump = true),
                    Item("chart-floor", Part.GRAPH, pump = true),
                    Item("chart-bands", Part.GRAPH, pump = true),
                ),
            ),
            Section(
                "states",
                listOf(
                    Item("status-stopped", Part.STATUS, pump = true),
                    Item("status-paused", Part.STATUS, pump = true),
                    Item("status-holding", Part.STATUS, pump = true),
                    Item("status-limited", Part.STATUS, pump = true),
                    Item("status-manual", Part.STATUS, pump = true),
                    Item("status-less", Part.STATUS, pump = true),
                    Item("status-more", Part.STATUS, pump = true),
                    Item("status-sleep", Part.STATUS, pump = true),
                    Item("metric-bolus", Part.METRIC, pump = true),
                    Item("metric-extended", Part.METRIC, pump = true),
                ),
            ),
            Section(
                "pump-marks",
                listOf(
                    Item("mark-unconfirmed", Part.MARK, pump = true),
                    Item("mark-meal-usual", Part.MARK, pump = true),
                    Item("alarm-stopped", Part.ALARM, pump = true),
                    Item("alarm-signal", Part.ALARM, pump = true),
                    Item("alarm-automation", Part.ALARM, pump = true),
                ),
            ),
            Section(
                "left",
                listOf(
                    Item("left-sensor", Part.LEFT),
                    Item("left-set", Part.LEFT, pump = true),
                    Item("left-reservoir", Part.LEFT, pump = true),
                    Item("left-battery", Part.LEFT, pump = true),
                ),
            ),
        )

    /** Every item, in order. */
    val ITEMS: List<Item> get() = SECTIONS.flatMap { it.items }

    /** The sections a build shows: the pump's only where it offers the pump ([pump]). */
    fun sections(pump: Boolean): List<Section> =
        SECTIONS.mapNotNull { s -> s.copy(items = s.items.filter { pump || !it.pump }).takeIf { it.items.isNotEmpty() } }

    /**
     * A picture's size in dp (surfaces.json `guide`): the value, the slots (as wide as [Item.slots] slots), the chart; a
     * symbol is a square the size of a settings row's picture, the rewards a row of rings.
     */
    fun size(item: Item): Pair<Float, Float> =
        when (item.part) {
            Part.VALUE -> VALUE_W to VALUE_H
            Part.SLOTS -> slotsWidth(item.slots) to SLOTS_H
            Part.GRAPH -> WIDE_W to GRAPH_H
            else -> if (item.row) REWARD_W * item.slots + REWARD_GAP * (item.slots - 1) to REWARD_H else SYMBOL to SYMBOL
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
    private const val SYMBOL = 40f

    /** A ring of the rewards with its laurel's room, and the arrow between two, dp. */
    private const val REWARD_W = 60f
    private const val REWARD_H = 50f
    private const val REWARD_GAP = 12f

    /** A mark's half-size, an alarm's icon and a time left's height in a [SYMBOL], dp. */
    private const val MARK_R = 8f
    private const val ALARM = 18f
    private const val LEFT_H = 14f

    /**
     * Draws [item]'s example on [cv] ([w] × [h] px, [d] px per dp) in the [dark] or light palette, with [config]'s unit,
     * ranges, arrow style and pump shape, for [surface] (the guide's: the surface names itself); the clock is [NOW].
     * [ground] = the colour it stands on when that isn't the card's own (a settings row), [contrast] = the phone's high
     * contrast. The card's layout; null for a symbol the renderer draws without a card.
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
        ground: Int? = null,
        contrast: Boolean = false,
    ): CardLayout? {
        val part = item.part.card
        if (part == null) {
            symbol(cv, item, w, h, d, words, dark, ground ?: GraphPalette.of(dark).bg, contrast)
            return null
        }
        val base = GraphConfig(bands = config.bands, unit = config.unit, arrows = config.arrows)
        val st0 = base.appPanelStyle().copy(pumpShape = config.pump.shape, ground = ground)
        val pal = ExampleCard.palette(dark, ground)
        if (item.row) return rewards(cv, h, d, words, st0, base, pal, surface)
        val ex = example(item.id, words)
        val st = ex.style(st0, base)
        if (!item.part.symbol) return GlucoseCard.draw(cv, w, h, ex.model, st, pal, d, surface, part)
        // a metric is the card's own slot, all of it in the symbol's square
        val k = SYMBOL / SLOT_W
        val saved = cv.save()
        cv.translate(0f, (h - SLOTS_H * k * d) / 2)
        val laid = GlucoseCard.draw(cv, w, SLOTS_H * k * d, ex.model, st, pal, d * k, surface, part)
        cv.restoreToCount(saved)
        return laid
    }

    /** [REWARDS], each a time in range ring as the card draws it, an arrow from one to the next; the last one's layout. */
    private fun rewards(
        cv: Canvas,
        h: Float,
        d: Float,
        words: CardWords,
        st0: CardStyle,
        base: GraphConfig,
        pal: GraphPalette,
        surface: CardSurface,
    ): CardLayout? {
        val st = slotsOnly(listOf(RingSpec(86_400)))(st0, base)
        val k = REWARD_W / (SLOT_W + LAUREL_ROOM)
        val arrow =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.inkSoft
                style = Paint.Style.STROKE
                strokeWidth = 1.5f * d
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
        var laid: CardLayout? = null
        REWARDS.forEachIndexed { i, share ->
            // a ring without a laurel needs no room for one: in the middle of its place
            val laurel = share >= LAUREL_FROM
            val room = SLOT_W + if (laurel) LAUREL_ROOM else 0f
            val shift = if (laurel) LAUREL_SHIFT else 0f
            val x = (REWARD_W + REWARD_GAP) * i
            val saved = cv.save()
            cv.translate((x + (REWARD_W - room * k) / 2 - shift * k) * d, (h - SLOTS_H * k * d) / 2)
            laid =
                GlucoseCard.draw(
                    cv,
                    room * k * d,
                    SLOTS_H * k * d,
                    card(shared(share, base.bands), words),
                    st,
                    pal,
                    d * k,
                    surface,
                    CardPart.SLOTS,
                )
            cv.restoreToCount(saved)
            if (i > 0) {
                val cx = (x - REWARD_GAP / 2) * d
                val path =
                    Path().apply {
                        moveTo(cx - 2 * d, h / 2 - 4 * d)
                        lineTo(cx + 2 * d, h / 2)
                        lineTo(cx - 2 * d, h / 2 + 4 * d)
                    }
                cv.drawPath(path, arrow)
            }
        }
        return laid
    }

    private const val LAUREL_FROM = 90

    /** How far right of the middle of its room a ring with a laurel stands. */
    private const val LAUREL_SHIFT = 7f

    /** Readings every 5 min for 8 days, [share] % of each day in [bands]' range, the rest above it but for a few below. */
    private fun shared(
        share: Int,
        bands: Bands,
    ): List<GlucosePoint> {
        val day = 288
        val out = day * (100 - share) / 100
        val mid = (bands.low + bands.high) / 2.0
        val amp = (bands.high - bands.low) * 0.4
        return (8 * day downTo 0).map { back ->
            val i = back % day - 40
            val v =
                when (i) {
                    in 0 until out / 6 -> bands.low - 4.0
                    in out / 6 until out -> bands.high + 20.0
                    else -> mid + amp * sin(2 * PI * back / 72)
                }
            GlucosePoint(ago(60 + back * 300L), Math.round(v).toInt(), if (back == 0) 0.2 else null)
        }
    }

    /** A symbol drawn as its row in Graph settings draws it, or as the graph does: centred in [w] × [h] px. */
    private fun symbol(
        cv: Canvas,
        item: Item,
        w: Float,
        h: Float,
        d: Float,
        words: CardWords,
        dark: Boolean,
        ground: Int,
        contrast: Boolean,
    ) {
        val pal = GraphPalette.of(dark)
        when (item.part) {
            Part.STATUS -> {
                PumpPreview.tile(cv, FloorKind.entries.first { it.id == item.key }, true, w, ground, dark, d, contrast)
            }

            Part.MARK -> {
                val color = TreatmentMarks.color(TreatmentMarks.palette(dark), item.key)
                TreatmentMarks.marker(cv, item.key, w / 2, h / 2, MARK_R * d, color)
            }

            // an icon cuts what is under it: in a layer of its own
            Part.ALARM -> {
                val layer = cv.saveLayer(0f, 0f, w, h, null)
                val icon = AlarmIcon.entries.first { it.id == item.key }
                PumpMarks.draw(cv, listOf(PumpMarks.Placed(w / 2, icon)), h / 2, pal, ALARM / PumpMarks.ICON_DP * d)
                cv.restoreToCount(layer)
            }

            else -> {
                left(cv, item.key, w, h, d, words, pal, ground)
            }
        }
    }

    /** A time left as the card's bottom left writes it, the amount alone for the reservoir and the battery. */
    private fun left(
        cv: Canvas,
        key: String,
        w: Float,
        h: Float,
        d: Float,
        words: CardWords,
        pal: GraphPalette,
        ground: Int,
    ) {
        val tall = LEFT_H * d

        // smaller when its words are longer than the square
        fun fit(width: (Float) -> Float) = (tall * w / width(tall)).coerceAtMost(tall)
        if (key == "sensor") {
            val look = SensorBadge.look(SensorInfo(ago(2 * 86_400), NOW + 12 * 86_400 + 3600), NOW, NOW, words)!!
            val s = fit { SensorBadge.width(look, it) }
            SensorBadge.draw(cv, (w - SensorBadge.width(look, s)) / 2, (h - s) / 2, s, look, pal)
        } else {
            val kind = PARTS_LEFT.getValue(key)
            val parts = ExampleCard.PARTS.filter { it.kind == kind }
            val item = PumpBadges.items(parts, words, BadgeFormat.UNITS, BadgeFormat.UNITS).single()
            val s = fit { PumpBadges.width(item, it) }
            PumpBadges.draw(cv, item, (w - PumpBadges.width(item, s)) / 2, (h - s) / 2, s, pal, PumpRgb.of(ground))
        }
    }

    private val PARTS_LEFT = mapOf("set" to PartKind.Site, "reservoir" to PartKind.Insulin, "battery" to PartKind.Battery)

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

    /** [pump]'s status without its active insulin: a symbol is one thing. */
    private fun alone(pump: PumpCard) = pump.copy(sendsIob = false)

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
            "metric-tir" -> {
                Example(card(readings(132, lo = 60, hi = 215), w), slotsOnly(listOf(RingSpec(86_400, marks = false))))
            }

            "metric-gmi" -> {
                Example(
                    card(readings(132, days = 15, lo = 80, hi = 215), w),
                    slotsOnly(listOf(RingSpec(14 * 86_400L, kind = SlotKind.GMI))),
                )
            }

            "metric-average" -> {
                Example(card(readings(132, lo = 80, hi = 215), w), slotsOnly(listOf(RingSpec(86_400, kind = SlotKind.AVERAGE))))
            }

            "metric-cv" -> {
                Example(card(readings(132, lo = 80, hi = 215), w), slotsOnly(listOf(RingSpec(86_400, kind = SlotKind.CV))))
            }

            "metric-iob" -> {
                Example(card(readings(124), w, pump = pump(iob = 2.4, rate = 0.6)), slotsOnly())
            }

            "metric-last" -> {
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
            "shape-rate" -> {
                Example(card(readings(124), w, pump = pump(iob = 1.1, rate = 1.6)), slotsOnly())
            }

            "shape-holding" -> {
                Example(card(readings(88, -0.6), w, pump = pump(iob = 0.7, rate = 0.0, flow = PumpFlow.Holding)), slotsOnly())
            }

            "metric-bolus" -> {
                Example(
                    card(
                        readings(150),
                        w,
                        pump = alone(pump(states = listOf(state(OverrideKind.Bolus)), bolus = PumpCard.Bolus(3.0, 6.5))),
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

            // what the pump is giving, alone beside the glucose
            "metric-extended" -> {
                Example(
                    card(
                        readings(150),
                        w,
                        pump =
                            alone(
                                pump(
                                    states = listOf(state(OverrideKind.Extended, endS = 3720)),
                                    extended = PumpCard.Extended(NOW + 3720, 7200, 1.6),
                                ),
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

            else -> {
                error("no guide example $id")
            }
        }
}
