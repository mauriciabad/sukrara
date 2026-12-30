// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import app.mauri.sukrara.core.graph.R
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.LockLook
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.TreatmentQuiet
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.graph.stats.GlucosePoint
import java.time.Instant
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The settings pages' example (#315, docs/SETTINGS.md "Previews are real"): a made-up day drawn by the renderer itself
 * (surface `settings-example`) with the person's own settings, so a page shows what each of its choices does whatever
 * their card has now: every pump status once in the last 12 h, a sensor, a set, the reservoir and the battery. Its
 * treatments quiet the alerts as long as the person's own do (`quiet`: no default, so no picture can forget it).
 */
object ExampleCard {
    /** What the day ends with. */
    enum class Moment {
        /** Nothing temporary. */
        CALM,

        /** The pump's insulin suspended 20 min ago. */
        SUSPENDED,

        /** A treatment logged 38 min ago: insulin and carbs, or carbs alone for a pump user. */
        TREATED,

        /** Every kind of treatment along the day ([MARKS]). */
        MARKS,

        /** Nothing temporary, glucose rising ([RISING_RATE]): the trend arrow's page. */
        RISING,

        /** Nothing temporary, glucose high and rising: the status bar's page, where every colour is seen. */
        HIGH,

        /** The sensor's last hours: it ends in 2 h, so its countdown ring shows. */
        SENSOR_ENDS,
    }

    /** [Moment.RISING]'s trend, mg/dL/min: between ↗ and ↑, so each look of the arrow is told from the others. */
    const val RISING_RATE = 2.4

    /** [Moment.HIGH]'s glucose, trend and the pump's active insulin. */
    const val HIGH_MGDL = 212
    private const val HIGH_RATE = 1.5
    const val INSULIN = 6.2

    /** [Moment.HIGH]'s glucose as a place that writes it shows it ([surface], in [unit]). */
    fun highLook(
        surface: CardSurface,
        unit: GlucoseUnit,
    ): GlucoseLook = GlucoseCard.face(GlucosePoint(NOW - MIN, HIGH_MGDL, HIGH_RATE, TrendAngle.step(HIGH_RATE)), NOW, null, surface, unit)

    /** The glucose notification of [Moment.HIGH] ([NotificationCard]), [wDp] wide; [colour] = *Coloured background*. */
    fun notification(
        context: Context,
        pump: Boolean,
        config: GraphConfig,
        colour: Boolean,
        dark: Boolean,
        wDp: Float,
        quiet: TreatmentQuiet,
    ): NotificationPicture =
        NotificationCard.picture(
            context,
            model(Card(pump, Moment.HIGH), CardWords.of(context.resources), quiet),
            config,
            colour,
            dark,
            wDp,
        )

    /** One picture of the example. [pump]: with a pump that sends its active insulin. */
    sealed interface Picture

    /** The whole card, as the app shows it. */
    data class Card(
        val pump: Boolean,
        val moment: Moment = Moment.CALM,
    ) : Picture

    /** The glucose and what stands beside it; [all]: with room for every metric, else as a phone's card. */
    data class Header(
        val pump: Boolean,
        val moment: Moment = Moment.CALM,
        val all: Boolean = true,
    ) : Picture

    /** One metric alone; [rank] (0 = the main one): drawn as dimmed as the card dims it there. */
    data class Metric(
        val spec: RingSpec,
        val rank: Int = 0,
    ) : Picture

    /** One of the pump's statuses alone; [name] = the pump's word for it. */
    data class Status(
        val kind: OverrideKind,
        val name: String? = null,
    ) : Picture

    /** The last treatment alone; [pump]: carbs, else insulin and carbs. */
    data class LastLogged(
        val pump: Boolean,
    ) : Picture

    /** A picture's own size, dp: the page draws it at the width it has, everything in proportion. */
    fun size(p: Picture): Pair<Float, Float> =
        when (p) {
            is Card -> CARD_W to CARD_H
            is Header -> if (p.all) ALL_W to ALL_H else CARD_W to HEADER_H
            is Metric, is Status, is LastLogged -> ONE to ONE
        }

    private const val CARD_W = 379f
    private const val CARD_H = 300f
    private const val HEADER_H = 84f
    private const val ALL_W = 500f
    private const val ALL_H = 74f
    private const val ONE = 64f

    /** [st] with room for every metric and a temporary one beside the glucose ([Header.all]; *Metrics order*'s own). */
    fun roomForAll(st: CardStyle) = st.copy(slotShare = 0.7f, maxSlots = st.maxSlots + 1)

    /**
     * Draws [p] on [cv] ([w] × [h] px, [d] px per dp) with [config]'s settings, for [surface] (the settings': the
     * surface names itself). [ground] = the colour it stands on when that isn't the card's own (a settings row).
     */
    fun draw(
        cv: Canvas,
        p: Picture,
        w: Float,
        h: Float,
        d: Float,
        config: GraphConfig,
        words: CardWords,
        dark: Boolean,
        surface: CardSurface,
        quiet: TreatmentQuiet,
        ground: Int? = null,
    ): CardLayout {
        val pal = palette(dark, ground)
        val st = style(p, config).copy(ground = ground)
        val part =
            when (p) {
                is Card -> CardPart.ALL
                is Header -> CardPart.HEADER
                is Metric, is Status, is LastLogged -> CardPart.SLOTS
            }
        val dim = (p as? Metric)?.let { Slots.emphasis(it.rank, it.spec) } ?: 1f
        val saved = if (dim < 1f) cv.saveLayerAlpha(RectF(0f, 0f, w, h), (255 * dim).roundToInt()) else cv.save()
        return try {
            GlucoseCard.draw(cv, w, h, model(p, words, quiet), st, pal, d, surface, part)
        } finally {
            cv.restoreToCount(saved)
        }
    }

    /** The card's colours on [ground] (null = the card's own). */
    internal fun palette(
        dark: Boolean,
        ground: Int?,
    ): GraphPalette {
        val card = GraphPalette.of(dark)
        // a row in the dark is lighter than the card, whose tracks would vanish on it
        return if (ground != null && dark) card.copy(grid = ROW_GRID) else card
    }

    /** What TalkBack says of [p]'s card. */
    fun describe(
        p: Picture,
        config: GraphConfig,
        words: CardWords,
        surface: CardSurface,
        quiet: TreatmentQuiet,
    ): String = A11y.card(model(p, words, quiet), style(p, config), surface)

    /**
     * The lock-screen widget with the example's day in [look] ([LockWidgetArt]), [LOCK_W] × [LOCK_H] dp at [d] px per dp
     * around a centred lock icon; what is behind it ([LockWidgetArt.card]…) is the caller's.
     */
    fun lockWidget(
        d: Float,
        pump: Boolean,
        look: LockLook,
        dark: Boolean,
        config: GraphConfig,
        words: CardWords,
        surface: CardSurface,
        quiet: TreatmentQuiet,
    ): Bitmap =
        LockWidgetArt.image(
            (LOCK_W * d).roundToInt().coerceAtLeast(16),
            (LOCK_H * d).roundToInt().coerceAtLeast(16),
            d,
            LockHole.centred(LOCK_W),
            model(Card(pump), words, quiet),
            lockWidgetCardStyle(config),
            look,
            dark,
            surface,
        )

    /** The same example for both Android Auto displays and the song cover in Settings. */
    fun carModel(
        pump: Boolean,
        words: CardWords,
        quiet: TreatmentQuiet,
    ): CardModel = model(Card(pump), words, quiet)

    /** The song's cover [art] with the example's glucose on it ([GlucoseCover]), [width] px wide. */
    fun cover(
        art: Bitmap?,
        pump: Boolean,
        options: CoverOptions,
        shape: CoverShape,
        width: Int,
        config: GraphConfig,
        words: CardWords,
        surface: CardSurface,
        quiet: TreatmentQuiet,
    ): Bitmap = GlucoseCover.image(art, carModel(pump, words, quiet), config, options, shape, width, surface)

    /** What the car gives its play button beside [cover] ([GlucoseCover.accent]). */
    fun coverAccent(
        pump: Boolean,
        config: GraphConfig,
        words: CardWords,
        quiet: TreatmentQuiet,
    ): Int? = GlucoseCover.accent(carModel(pump, words, quiet), config)

    /** The widget's size on a phone 411 dp wide (contracts/graph/surfaces `lock-widget`). */
    const val LOCK_W = 380f
    const val LOCK_H = 200f

    /** How many of [config]'s three metrics the app's card shows in a window [widthDp] wide, *Metrics shown* aside. */
    fun fits(
        widthDp: Float,
        config: GraphConfig,
        words: CardWords,
        pump: Boolean,
    ): Int {
        val d = 1f
        val st = config.copy(appMetrics = Slots.MAX).appPanelStyle()
        val none = Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
        // the app panel's header row: 80 dp of its 300
        val laid =
            GlucoseCard.draw(
                none,
                widthDp,
                80f,
                // how many metrics fit: no treatment shows here
                model(Header(pump), words, TreatmentQuiet()),
                st,
                GraphPalette.of(false),
                d,
                CardSurface.SETTINGS_EXAMPLE,
                CardPart.HEADER,
            )
        return laid.all("slot").size
    }

    private fun style(
        p: Picture,
        config: GraphConfig,
    ): CardStyle {
        val st = config.appPanelStyle()
        return when (p) {
            is Card -> {
                st
            }

            // in a picture about order and number the rewards only take room
            is Header -> {
                val plain = st.copy(rings = st.rings.map { it.copy(marks = false) })
                if (p.all) {
                    val everything = plain.copy(pumpStatuses = PumpLook.STATUSES.toSet(), last = LastShown())
                    if (p.moment == Moment.CALM ||
                        p.moment == Moment.RISING
                    ) {
                        everything.copy(slotShare = ALL_SHARE)
                    } else {
                        roomForAll(everything)
                    }
                } else {
                    plain
                }
            }

            is Metric -> {
                one(st, listOf(p.spec.copy(range = config.ringRange, order = config.ringOrder, marks = false)))
            }

            is Status -> {
                one(st, emptyList())
            }

            is LastLogged -> {
                one(st, emptyList()).copy(last = LastShown())
            }
        }
    }

    private const val ALL_SHARE = 0.7f

    private fun one(
        st: CardStyle,
        rings: List<RingSpec>,
    ) = st.copy(
        graph = null,
        rings = rings,
        byPump = false,
        last = null,
        maxSlots = 1,
        pumpStatuses = PumpLook.STATUSES.toSet(),
    )

    private val ROW_GRID = 0xFF5C5D66.toInt()

    private const val NOW = PumpDayScene.NOW
    private const val MIN = 60L
    private const val H = 3600L
    private const val DAY = 24 * H

    internal fun model(
        p: Picture,
        words: CardWords,
        quiet: TreatmentQuiet,
    ): CardModel {
        val pump =
            when (p) {
                is Card -> pumpAt(p.moment).takeIf { p.pump }
                is Header -> pumpAt(p.moment).takeIf { p.pump }
                is Metric -> day.takeIf { p.spec.kind == SlotKind.IOB }
                is Status -> status(p)
                is LastLogged -> null
            }
        val treated = (p as? Card)?.moment == Moment.TREATED || (p as? Header)?.moment == Moment.TREATED || p is LastLogged
        val withPump = pump != null || (p as? LastLogged)?.pump == true
        val treatments =
            if ((p as? Card)?.moment == Moment.MARKS) {
                marks(words)
            } else {
                lunch +
                    listOfNotNull(
                        dose("c", TreatmentKind.RapidInsulin, 4.0, 38 * MIN).takeIf { treated && !withPump },
                        dose("d", TreatmentKind.Carbs, 35.0, 38 * MIN).takeIf { treated },
                    )
            }
        val moment = (p as? Card)?.moment ?: (p as? Header)?.moment
        val left = if (moment == Moment.SENSOR_ENDS) 2 * H else 9 * DAY
        return CardModel(
            readings =
                when (moment) {
                    Moment.RISING -> risingReadings
                    Moment.HIGH -> highReadings
                    else -> readings
                },
            treatments = treatments,
            nowS = NOW,
            words = words,
            muteRule = muteRuleOf(quiet),
            sensor = SensorInfo(NOW - 15 * DAY + left, NOW + left),
            metricsOf = { spec, bands ->
                metrics.getOrPut(spec.windowS to bands) {
                    app.mauri.sukrara.graph.stats.GlucoseMetrics
                        .of(readings, NOW - spec.windowS, NOW, bands)
                }
            },
            pump = pump,
        )
    }

    /** The metrics' numbers by window and ranges: a page draws the same few again and again. */
    private val metrics =
        java.util.concurrent.ConcurrentHashMap<
            Pair<Long, app.mauri.sukrara.graph.stats.Bands>,
            app.mauri.sukrara.graph.stats.GlucoseMetrics,
        >()

    /** 91 made-up days (the longest period a metric counts): today's curve, each earlier day stretched a little differently. */
    private val readings: List<GlucosePoint> by lazy {
        val today = PumpDayScene.readings()
        val start = NOW - 19 * H
        val shape = today.associate { it.t - start to it.sgv }
        buildList {
            for (k in 91 downTo 1) {
                for (i in 0 until 288) {
                    val s = i * 300L
                    val base = shape[s] ?: (112 + 10 * sin(i / 20.0)).roundToInt()
                    val stretch = 1 + 0.22 * sin(k * 1.7) + 0.08 * sin(i / 31.0 + k)
                    add(
                        GlucosePoint(start - k * DAY + s, (110 + (base - 110) * (1 + stretch) * 0.75).roundToInt().coerceIn(52, 290), null),
                    )
                }
            }
            addAll(today)
        }
    }

    private val risingReadings: List<GlucosePoint> by lazy { endingWith(162, RISING_RATE) }

    private val highReadings: List<GlucosePoint> by lazy { endingWith(HIGH_MGDL, HIGH_RATE) }

    private fun endingWith(
        mgdl: Int,
        rate: Double,
    ): List<GlucosePoint> {
        val last = readings.last()
        // the day's end turns towards it over 50 min, so the line gets there
        val climb =
            readings.dropLast(1).map {
                val near = 1 - (last.t - it.t) / (50.0 * MIN)
                if (near <= 0) it else it.copy(sgv = (it.sgv + (mgdl - last.sgv) * near).roundToInt())
            }
        return climb + last.copy(sgv = mgdl, rate = rate, band = TrendAngle.step(rate))
    }

    private fun dose(
        id: String,
        kind: TreatmentKind,
        amount: Double,
        ago: Long,
    ) = Treatment(
        id,
        kind,
        amount,
        Instant.ofEpochSecond(NOW - ago),
        modifiedAt = Instant.ofEpochSecond(NOW - ago),
        origin = TreatmentOrigin.Phone,
    )

    private val lunch =
        listOf(
            dose("a", TreatmentKind.RapidInsulin, 6.5, 5 * H + 5 * MIN),
            dose("b", TreatmentKind.Carbs, 60.0, 5 * H + 5 * MIN),
        )

    /** A treatment of the example: its amount (0 for a note) and how long ago, s. */
    data class Mark(
        val kind: TreatmentKind,
        val amount: Double,
        val agoS: Long,
    )

    /** [Moment.MARKS]: one of each kind by its mark's id ([MarkShow.KINDS]). */
    val MARKS: Map<String, Mark> =
        mapOf(
            "rapid" to Mark(TreatmentKind.RapidInsulin, 6.5, 5 * H + 5 * MIN),
            "long" to Mark(TreatmentKind.LongInsulin, 14.0, 10 * H + 10 * MIN),
            "carbs" to Mark(TreatmentKind.Carbs, 35.0, H + 20 * MIN),
            "note" to Mark(TreatmentKind.Note, 0.0, 2 * H + 15 * MIN),
        )

    private fun marks(words: CardWords) =
        MARKS.map { (id, m) ->
            val t = dose(id, m.kind, m.amount, m.agoS)
            if (m.kind == TreatmentKind.Note) t.copy(note = words.string(R.string.example_note)) else t
        }

    /** The day's statuses, hours of the day: each once, well apart (*Basal at 0* shows once it is on the line). */
    private val statuses =
        listOf(
            Triple(FloorKind.LESS, 9.3, 10.8),
            Triple(FloorKind.PAUSED, 11.7, 12.4),
            Triple(FloorKind.STOPPED, 13.1, 13.6),
            Triple(FloorKind.HOLDING, 13.85, 14.9),
            Triple(FloorKind.LIMITED, 15.1, 16.3),
            Triple(FloorKind.MANUAL, 17.0, 18.2),
        )

    /** The example's set, reservoir and battery. */
    internal val PARTS =
        listOf(
            PumpCard.Part(PartKind.Site, look = SiteLook.Set, days = 5),
            PumpCard.Part(PartKind.Insulin, units = 112.0, leftS = 2 * DAY + H),
            PumpCard.Part(PartKind.Battery, pct = 80.0, leftS = 4 * DAY),
        )

    /** What the example's shape says: active insulin, what goes in and her average (u/h), her typical daily peak. */
    const val IOB = 6.2
    const val RATE = 0.57
    const val PEAK = 4.4

    private val day: PumpCard by lazy {
        val c = PumpDayScene.card()
        val at = { hour: Double -> NOW - ((19 - hour) * H).toLong() }
        c.copy(
            parts = PARTS,
            chart =
                PumpChart(
                    iob = c.chart?.iob.orEmpty(),
                    floor = statuses.map { (k, a, b) -> FloorSegment(k, at(a), at(b), icon = true) },
                    states = statuses.map { (k, a, b) -> StateSpan(k, at(a), at(b)) },
                ),
        )
    }

    // nothing goes in while it is suspended: the rate says 0 too
    private fun pumpAt(m: Moment): PumpCard =
        if (m == Moment.SUSPENDED) day.copy(states = listOf(suspended), rate = 0.0, flow = PumpFlow.Paused) else day

    /** A 780G suspends until a person resumes: no end, so a square with the time since. */
    private val suspended = PumpCard.State(OverrideKind.Paused, NOW - 20 * MIN)

    private fun status(p: Status): PumpCard {
        val state =
            when (p.kind) {
                OverrideKind.Paused -> suspended
                OverrideKind.Stopped -> PumpCard.State(p.kind, NOW - 15 * MIN)
                OverrideKind.Limited -> PumpCard.State(p.kind, NOW - 40 * MIN, NOW + 200 * MIN)
                OverrideKind.Manual -> PumpCard.State(p.kind, NOW - 130 * MIN)
                OverrideKind.Less -> PumpCard.State(p.kind, NOW - 90 * MIN, NOW + 75 * MIN, p.name, 150.0)
                OverrideKind.More, OverrideKind.Sleep -> PumpCard.State(p.kind, NOW - 30 * MIN, NOW + 90 * MIN, p.name)
                else -> PumpCard.State(p.kind)
            }
        return day.copy(
            sendsIob = false,
            states = listOf(state),
            bolus = PumpCard.Bolus(3.0, 6.5).takeIf { p.kind == OverrideKind.Bolus },
            extended = PumpCard.Extended(NOW + 80 * MIN, 2 * H, 2.4).takeIf { p.kind == OverrideKind.Extended },
        )
    }
}
