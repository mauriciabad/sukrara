// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import app.mauri.sukrara.core.graph.R
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucoseMetrics
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.GlucoseStats
import java.util.Locale
import kotlin.math.min

/**
 * THE card renderer ("One graph everywhere"): value + trend arrow + badges + slots + chart in one drawing. Every card
 * surface ([CardSurface]) draws through [draw] (or [image]), choosing only its size, its place's [CardStyle] and the
 * [CardPart]; every glyph surface takes the value's decision from [face]. The layout adapts to the size: slots that
 * don't fit are dropped (last first), short wide cards put the value left of the chart.
 */
object GlucoseCard {
    /** A slot is only drawn when its window has at least this much data. */
    const val MIN_COVERAGE = 0.25

    /** The value's place beside the chart is at least this wide (dp). */
    const val BESIDE_CHART_DP = 72f

    /** Tests: every [CardLayout] drawn and every [GlucoseLook] decided, as it happens (null in the app). */
    @Volatile var observer: ((CardLayout) -> Unit)? = null

    @Volatile var faceObserver: ((CardSurface, GlucoseLook) -> Unit)? = null

    /**
     * Draw [part] of the card [model] for [surface] into ([w] × [h]) px at the canvas origin ([d] = px per dp) and
     * return what was laid out. [motion] = the app panel's value animation (paint only); [view] = a scrolled / zoomed
     * chart; [fontScale] = the system's font size (the surface's `Configuration.fontScale`): the chart's words grow with
     * it up to [GlucoseGraph.MAX_TEXT_SCALE].
     */
    fun draw(
        cv: Canvas,
        w: Float,
        h: Float,
        model: CardModel,
        st: CardStyle,
        pal: GraphPalette,
        d: Float,
        surface: CardSurface,
        part: CardPart,
        motion: CardMotion? = null,
        view: ChartView? = null,
        fontScale: Float = 1f,
    ): CardLayout {
        val rec = CardLayout(surface, part, st, w, h, d)
        val nowS = model.nowS
        val latest = model.latest
        val last = lastTreatment(model, st)
        val fr = Freshness.of(latest, nowS)
        val sl = SensorBadge.look(model.sensor, nowS, latest?.t, model.words)
        val rowH = (h * 0.34f).coerceIn(30 * d, 80 * d)
        // a low, wide card has its value beside the chart (a widget one row tall); a less wide one too where a chart under
        // the value had no room for its line and what was logged (the iPhone's Lock Screen, 143 x 58)
        val roomUnder = h - rowH - 6 * d >= GlucoseGraph.LINE_ROOM_DP * d
        val low =
            part == CardPart.ALL && st.graph != null && st.value && h < 100 * d && w > (if (roomUnder) 2.6f else 2f) * h
        // words instead of a value have no room there on a narrow one: they take all of it. No slot either: a ring's number
        // would be the only one, the largest of all, and read as the glucose
        val wordsAlone =
            low && w * 0.32f < BESIDE_CHART_DP * d && !face(latest, nowS, sl, surface, st.unit).shown
        if (wordsAlone && fr.showGraph) rec.add("chart.gone")
        val graph =
            st.graph?.takeIf { fr.showGraph && !wordsAlone }?.let { g -> view?.spanS?.let { g.copy(windowS = it) } ?: g }
        val bands = st.bands.sane()
        val spot = sensorSpot(st, sl, fr)
        val countdown = SensorBadge.ring(sl, model.sensor, nowS, st.countdownHours)
        val value = ValueFace(model, fr, bands, pal, d, sl, rec, motion)
        // the pill under the value: an alert's or the pump's (a pump card's third slot gives way to it)
        val look = if (st.badge) StatusBadge.card(model.status, model.pump, nowS, model.words) else null
        if (part == CardPart.SLOTS) {
            drawSlots(cv, RectF(0f, 0f, w, h), st, last, model, pal, d, countdown, rec, dedicated = true, pill = false, motion?.pump)
            return rec.also { observer?.invoke(it) }
        }
        val sideBySide = low && graph != null
        // a chart card whose chart is gone (3 h+ / none yet): the value's face takes the chart's place, the slots stay
        // in the header's row when the card is tall enough
        val noChart = st.graph != null && graph == null && part == CardPart.ALL
        val stacked = noChart && st.value && h - rowH - 6 * d >= 48 * d
        val headerH =
            when {
                part == CardPart.VALUE || part == CardPart.HEADER -> h
                part == CardPart.GRAPH || !st.value -> 0f
                stacked -> rowH
                graph == null || sideBySide -> h
                else -> rowH
            }
        val valueRight = if (sideBySide) (w * 0.32f).coerceIn(BESIDE_CHART_DP * d, 120 * d) else w
        val chart =
            when {
                sideBySide -> RectF(valueRight + 6 * d, 0f, w, h)
                part == CardPart.GRAPH -> RectF(0f, 0f, w, h)
                else -> RectF(0f, headerH + if (st.value) 6 * d else 0f, w, h)
            }
        // a card without a value still shows how old its data is (Freshness.AgeMark)
        val age = if (!st.value && part == CardPart.ALL && graph != null) fr.ageMark else Freshness.AgeMark.NONE
        if ((part == CardPart.ALL || part == CardPart.GRAPH) && graph != null) {
            val dimmed = if (age.dims) cv.saveLayerAlpha(null, (255 * Freshness.AgeMark.DIM_ALPHA).toInt()) else null
            val input =
                GlucoseGraph.Input(
                    model.readings,
                    model.marks,
                    nowS,
                    model.muteRule?.let { r ->
                        r::muteUntil
                    },
                    model.words,
                    latest?.t,
                    model.pump,
                    st.ground ?: pal.bg.takeIf { it ushr 24 == 0xFF } ?: GraphPalette.of(pal.dark).bg,
                )
            GlucoseGraph.draw(cv, chart, input, graph, pal, d, sl.takeIf { spot == SensorSpot.GRAPH }, rec, view, fontScale)
            dimmed?.let(cv::restoreToCount)
        }
        // a sensor that ended or is warming up says so instead of the reading's time, which would read as a gap
        if (age != Freshness.AgeMark.NONE && latest != null) {
            drawAgeLabel(cv, chart, latest.t, nowS, age, sl, model.words, pal, d, rec, model.pause)
        }
        // a graph-only card without its chart: the value's face alone (a graph card has no slots or badge)
        if (noChart && !st.value) value.draw(cv, chart, null, null)
        if (st.value && part != CardPart.GRAPH) {
            val box = RectF(0f, 0f, valueRight, if (sideBySide) h else headerH)
            val slotsW =
                if (sideBySide ||
                    wordsAlone ||
                    part == CardPart.VALUE
                ) {
                    0f
                } else {
                    drawSlots(cv, box, st, last, model, pal, d, countdown, rec, dedicated = false, pill = look != null, motion?.pump)
                }
            value.draw(cv, if (stacked) chart else RectF(box.left, box.top, box.right - slotsW, box.bottom), look, st.valueInk)
        }
        return rec.also { observer?.invoke(it) }
    }

    /**
     * A card without a value: the reading's time centred over the top of [chart] on a background pill, after the
     * "no readings" icon from 20 min ([age], freshness.json `graph_only`; GlucoseCard.swift `drawAgeLabel`). The
     * sensor's own states instead, as the value's place says them, so they never read as a gap in the readings: once it
     * has ended the checkered flag and "Sensor ended"; while a new one warms up its disc filling and "Warming up · 40m"
     * ("Almost ready" past the warm-up's end), the time left always labelled and at the pill's size, never a figure
     * that could pass for a value (#27). The text shrinks to fit the chart's width (down to 60 %) and the pill never
     * grows past it.
     */
    private fun drawAgeLabel(
        cv: Canvas,
        chart: RectF,
        t: Long,
        nowS: Long,
        age: Freshness.AgeMark,
        sensor: SensorBadge.Look?,
        w: CardWords,
        pal: GraphPalette,
        d: Float,
        rec: CardLayout,
        pause: CardPause? = null,
    ) {
        val warmup = sensor?.warmup
        val ended = sensor?.ended == true && warmup == null
        // LibreView's maintenance, once the reading is old enough for "no readings": what is happening, until when
        val paused = pause?.takeIf { warmup == null && !ended && age == Freshness.AgeMark.NO_READINGS }
        val text =
            when {
                warmup != null -> checkNotNull(sensor).warmupTitle(nowS, w)
                ended -> w.sensorEnded
                paused != null -> w.pauseLines(paused).joinToString(" · ")
                else -> Freshness.timeText(t, nowS)
            }
        val own = warmup != null || ended || paused != null
        val ink =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.inkSoft
                typeface = RoundedFont.typeface(600)
            }
        val hasIcon = own || age == Freshness.AgeMark.NO_READINGS

        // the pill's width at text size s: icon + gap + text + padding (the same proportions as below)
        fun width(s: Float): Float {
            ink.textSize = s
            return (if (hasIcon) s * 1.45f else 0f) + ink.measureText(text) + s
        }
        var size = (chart.height() * 0.11f).coerceIn(11 * d, 18 * d)
        val room = chart.width() - 4 * d
        if (width(size) > room) size *= (room / width(size)).coerceAtLeast(0.6f)
        ink.textSize = size
        val icon = if (hasIcon) size * 1.15f else 0f
        val gap = if (hasIcon) size * 0.3f else 0f
        val padX = size * 0.5f
        val padY = size * 0.25f
        val bw = min(icon + gap + ink.measureText(text) + 2 * padX, room.coerceAtLeast(0f))
        val bh = size * 1.2f + 2 * padY
        val box = RectF(chart.centerX() - bw / 2, chart.top + 2 * d, chart.centerX() + bw / 2, chart.top + 2 * d + bh)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.setAlphaComponent(pal.bg, (255 * 0.9f).toInt()) }
        cv.drawRoundRect(box, bh / 2, bh / 2, bg)
        val clip = cv.save()
        cv.clipRect(box)
        val iconBox = RectF(box.left + padX, box.centerY() - icon / 2, box.left + padX + icon, box.centerY() + icon / 2)
        when {
            warmup != null -> SensorBadge.disc(cv, box.left + padX, box.centerY() - icon / 2, icon, checkNotNull(sensor), pal)
            ended -> SensorBadge.flag(cv, iconBox, icon, pal.inkSoft)
            icon > 0 -> Glyphs.drawCentred(cv, Glyphs.noReadings, iconBox, icon, pal.inkSoft)
        }
        cv.drawText(text, box.left + padX + icon + gap, box.centerY() + size * 0.36f, ink)
        cv.restoreToCount(clip)
        rec.add(
            "graph.age",
            box,
            when {
                warmup != null -> "warmup"
                ended -> "ended"
                paused != null -> "pause"
                else -> age.key
            },
        )
        if (own) rec.add("graph.age.text", info = text) else rec.add("time.text", info = text)
    }

    /** [draw] into a new bitmap of [wDp] × [hDp] dp at [d] px per dp (widgets, the notification, the lock screen). */
    fun image(
        wDp: Float,
        hDp: Float,
        d: Float,
        model: CardModel,
        st: CardStyle,
        pal: GraphPalette,
        surface: CardSurface,
        part: CardPart = CardPart.ALL,
        fontScale: Float = 1f,
    ): Bitmap {
        val bmp = Bitmap.createBitmap((wDp * d).toInt().coerceAtLeast(1), (hDp * d).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), bmp.width.toFloat(), bmp.height.toFloat(), model, st, pal, d, surface, part, fontScale = fontScale)
        return bmp
    }

    /** The y range (mg/dL) of [st]'s chart for the window ending at [endS]: a scrolling surface animates towards it. */
    fun yRange(
        readings: List<GlucosePoint>,
        endS: Long,
        st: GraphStyle,
    ): Pair<Float, Float> {
        val from = endS - st.windowS
        return GlucoseGraph.yRange(GlucoseStats.window(readings, from - 60, endS), from, st.bands.sane())
    }

    /**
     * The value's decision for the newest reading [latest] for [surface]: the card's number and every glyph surface
     * take it from here ([Freshness.look]: a warming-up or ended sensor first, then the freshness steps), the number in
     * the person's [unit] with [locale]'s decimal separator.
     */
    fun face(
        latest: GlucosePoint?,
        nowS: Long,
        sensor: SensorBadge.Look?,
        surface: CardSurface,
        unit: GlucoseUnit,
        locale: Locale = Locale.getDefault(),
    ): GlucoseLook =
        Freshness
            .look(
                latest?.sgv,
                latest?.t,
                latest?.rate,
                nowS,
                band = latest?.band,
                ended = sensor?.ended == true,
                pastEnd = sensor?.pastEnd == true,
                warmup = sensor?.warmup,
                unit = unit,
                locale = locale,
                staleS = latest?.staleS,
            ).let { f -> if (sensor == null) f else f.copy(renew = sensor.renew) }
            .also { f -> faceObserver?.invoke(surface, f) }

    /**
     * Where the sensor's time left goes on a card [st] (the WHOLE card, also when drawn in parts): in the chart's
     * hour-label row whenever the card shows a chart with hour labels; nowhere else, nor when the place hides it,
     * nothing is known, or the sensor warms up / has ended (the value's place shows those). contracts/graph/place.
     */
    fun sensorSpot(
        st: CardStyle,
        look: SensorBadge.Look?,
        fr: Freshness,
    ): SensorSpot =
        when {
            look == null || !st.sensorTime || look.warmup != null || look.ended -> SensorSpot.NONE
            st.graph != null && fr.showGraph && st.graph.axisLabels -> SensorSpot.GRAPH
            else -> SensorSpot.NONE
        }

    /** The last treatment [st] shows now; null = none, or the person switched it off. */
    private fun lastTreatment(
        model: CardModel,
        st: CardStyle,
    ): LastTreatment.Info? = st.last?.let { LastTreatment.of(model.marks, model.muteRule, model.status, model.nowS, it) }

    /**
     * The slots a card [st] shows for [model], as words for a text-only place (`Slots.text`: value, short label), in
     * order (the main one first, [slotItems]), at most [max]: the same choice the drawn card makes, for a place that can only write text (Android 17's MetricStyle). The one exception (round 5 of #36): the
     * insulin and carbs pair the ring draws together, when its label would be cut ([Slots.fits]), gets one metric
     * each, a ring giving way when there's no room for both.
     */
    fun slotTexts(
        model: CardModel,
        st: CardStyle,
        max: Int,
    ): List<Pair<String, String>> {
        val items = slotItems(model, st, max)
        val texts = items.map { Slots.text(it, model.nowS, model.words) }
        val i = items.indexOfFirst { it is SlotItem.Last && it.info.carbs != null }
        val pair = items.getOrNull(i) as? SlotItem.Last
        val label = texts.getOrNull(i)?.second
        if (pair == null || label == null || Slots.fits(label) || max < 2) return texts.filterNotNull()
        val each = Slots.splitLast(pair, model.nowS, model.words)
        val rest = texts.filterIndexed { j, _ -> j != i }.filterNotNull()
        return (each + rest).take(max)
    }

    /**
     * The pump as the text places write it ([PumpGlance]: the Live Update, Android 16's line, active insulin beside the
     * glucose in the chip and the status bar), from the card's pump input [p] at [nowS] with the card's freshness;
     * [names] = her mode names (`pump.modeNames`). Null = no pump.
     */
    fun pumpGlance(
        p: PumpCard?,
        nowS: Long,
        w: CardWords,
        unit: GlucoseUnit,
        names: Map<OverrideKind, String> = emptyMap(),
    ): PumpGlance? = p?.let { PumpGlance.of(it, nowS, w, unit, names) }

    /**
     * The Live Update's metrics after the value (Android 17's MetricStyle, at most [max]): the card's own metrics and
     * temporary ones ([slotItems]), active insulin labelled with its rate (or the bolus going in, so a bolus takes no
     * place of its own beside it), a pump's status as a live timer (docs/50 "Live Update": a countdown for a state that
     * ends, a stopwatch for one that doesn't, its time unknown: its word). Without a pump, as [slotTexts] writes them.
     */
    fun liveMetrics(
        model: CardModel,
        st: CardStyle,
        max: Int,
    ): List<LiveMetric> {
        val p = model.pump?.showing(st.pumpStatuses) ?: return slotTexts(model, st, max).map { (v, l) -> LiveMetric(v, l) }
        val g = PumpGlance.of(p, model.nowS, model.words, st.unit, st.pumpModeNames)
        val last = lastTreatment(model, st)

        fun items(pump: PumpCard) =
            arranged(st, model.copy(pump = pump), last, max.coerceAtMost(st.maxSlots), false, GraphPalette.of(false)).main()
        // beside active insulin, whose label counts the bolus, a bolus takes no place as well
        val items =
            items(p).let { all ->
                if (all.any { it is SlotItem.Pump }) items(p.copy(states = p.states.filter { it.kind != OverrideKind.Bolus })) else all
            }
        return items
            .mapNotNull { item ->
                when (item) {
                    is SlotItem.Pump -> {
                        g.iob?.let { LiveMetric(it, g.label) }
                    }

                    is SlotItem.State -> {
                        g.state(item.slot.kind)?.let { s ->
                            s.at?.let { LiveMetric(null, s.label, it, s.countdown, s.tone, state = true) }
                                ?: LiveMetric(s.word, model.words.string(R.string.live_pump), tone = s.tone, state = true)
                        } ?: Slots.text(item, model.nowS, model.words)?.let { (v, l) -> LiveMetric(v, l) }
                    }

                    else -> {
                        Slots.text(item, model.nowS, model.words)?.let { (v, l) -> LiveMetric(v, l) }
                    }
                }
            }
    }

    /** The slots as spoken and written, main first. */
    internal fun slotItems(
        model: CardModel,
        st: CardStyle,
        max: Int,
    ): List<SlotItem> = slotArrangement(model, st, max, GraphPalette.of(false)).main()

    /** Respect the chosen order on pictures, including temporary metrics placed before the main one. */
    internal fun slotArrangement(
        model: CardModel,
        st: CardStyle,
        max: Int,
        palette: GraphPalette,
    ): Arranged {
        val pill = st.badge && StatusBadge.card(model.status, model.pump, model.nowS, model.words) != null
        return arranged(st, model, lastTreatment(model, st), max.coerceAtMost(st.maxSlots), pill, palette)
    }

    /** What a card shows beside the glucose, from the main end outwards; [main] = the main metric's index (-1 = none). */
    internal class Arranged(
        val items: List<SlotItem>,
        val main: Int,
    ) {
        /** The main one first, whatever the side and the temporary ones' place (what is said, not drawn). */
        fun main(): List<SlotItem> = if (main > 0) listOf(items[main]) + items.filterIndexed { i, _ -> i != main } else items
    }

    /**
     * A card's metrics and temporary ones, at most [n] ([MetricPlaces]; contracts/graph/pump/slots.json). The metrics: the
     * person's three ([CardStyle.metrics]) without those that have nothing to show (no data yet, active insulin without a
     * pump that sends it). The temporary ones: the pump's statuses she shows (insulin stopped always), and the treatment
     * logged in Sukrara between less insulin and sleep, with a pump never its own boluses (active insulin covers them). A
     * pill under the value takes a pump card's third place ([pill]). Active insulin's shape wears what no slot beside it
     * says (`shown`).
     */
    internal fun arranged(
        st: CardStyle,
        model: CardModel,
        last: LastTreatment.Info?,
        n: Int,
        pill: Boolean,
        pal: GraphPalette,
        motion: PumpMotion? = null,
    ): Arranged {
        val whole = model.pump
        val p = whole?.showing(st.pumpStatuses)
        val bands = st.bands.sane()
        // each metric with its rank among those other than active insulin: what dims the second and the third
        var rank = 0
        val metrics =
            st.metrics(whole).mapNotNull { spec ->
                if (spec.kind == SlotKind.IOB) {
                    (spec to null).takeIf { p?.sendsIob == true }
                } else {
                    val i = rank++
                    model
                        .metrics(spec, bands)
                        .takeIf { it.tir.coverage >= MIN_COVERAGE }
                        ?.let { spec to SlotItem.Metric(spec, it, Slots.emphasis(i, spec), st.unit) }
                }
            }
        val ground = ground(st, pal)
        val states = p?.let { PumpSlots.of(it, model.nowS, st.unit, model.words, st.pumpModeNames) }.orEmpty()
        val logged = if (p == null) last else pumpLast(last)
        // the pump's own order, most important first, the treatment before the first one under it
        val statuses = states.map { it.kind to SlotItem.State(it, PumpSlots.inks(it.kind, pal, ground)) }
        val above = statuses.indexOfFirst { it.first > OverrideKind.Treatment }.let { if (it < 0) statuses.size else it }
        val temporary: List<Pair<OverrideKind, SlotItem>> =
            statuses.take(above) +
                listOfNotNull(logged?.let { OverrideKind.Treatment to SlotItem.Last(it) }) +
                statuses.drop(above)
        val choice =
            MetricPlaces.of(
                metrics.map { MetricPlaces.Metric(insulin = it.second == null) },
                temporary.map { it.first == OverrideKind.Treatment },
                if (pill && p != null) min(n, 2) else n,
                st.temporaryBefore,
            )
        val shown =
            choice.places
                .filter { it.temporary }
                .map { temporary[it.i].first }
                .toSet()
        val items =
            choice.places.mapIndexed { i, place ->
                if (place.temporary) {
                    temporary[place.i].second
                } else {
                    // the main one is never dimmed
                    metrics[place.i].second?.let { if (i == choice.main) it.copy(emphasis = 1f) else it }
                        ?: checkNotNull(p?.let { pumpItem(st, it, model, pal, shown, ground, motion) })
                }
            }
        return Arranged(items, choice.main)
    }

    /**
     * The metrics at the right of [box], the main one at its right end or at the glucose's side ([CardStyle.mainLeft]);
     * returns the width used. Beside the value ([dedicated] false) at most [CardStyle.slotShare] of the row, or all of
     * them smaller ([CardStyle.smaller]): [MetricRoom]. In a box of their own as many as fit whole. [CardStyle.slotDisc]:
     * each on a disc.
     */
    private fun drawSlots(
        cv: Canvas,
        box: RectF,
        st: CardStyle,
        last: LastTreatment.Info?,
        model: CardModel,
        pal: GraphPalette,
        d: Float,
        countdown: Double?,
        rec: CardLayout,
        dedicated: Boolean,
        pill: Boolean,
        motion: PumpMotion? = null,
    ): Float {
        val pump = model.pump
        if (st.maxSlots < 1) return 0f
        val whole = if (st.slotDisc != null) min(box.height(), 84 * d) else min(box.height() * 0.96f, 84 * d)
        val apart = if (st.slotDisc != null) 6 * d else whole * 0.14f
        val lists = HashMap<Int, List<SlotItem>>()

        fun arranged(n: Int): List<SlotItem> = lists.getOrPut(n) { arranged(st, model, last, n, pill, pal, motion).items }
        val room =
            MetricRoom.of(
                box.width(),
                box.height(),
                whole,
                apart,
                d,
                arranged(st.maxSlots).size,
                dedicated,
                st.smaller,
                st.unit,
                st.slotShare,
            ) { n ->
                arranged(n).let { l ->
                    Slots.extraWidth(l, whole / 2, st.mainLeft) + if (dedicated) 0f else Slots.leftInset(l, whole / 2, st.mainLeft)
                }
            }
        val items = arranged(room.count)
        val size = whole * room.scale
        val gap = apart * room.scale
        if (items.isEmpty()) return 0f
        val main = Slots.mainIndex(items)
        val cx = Slots.centers(items, box.right, size, gap, st.mainLeft)
        val left = cx.min() - size / 2
        val cy = box.centerY()
        val disc = st.slotDisc
        val marked = items.any(Slots::hasLaurel)
        val ringR =
            if (disc == null) {
                size / 2
            } else if (marked) {
                size / 2 / 1.5f
            } else {
                size / 2 - 3 * d
            }
        // a pump card on the app panel: the slots move from the last picture's (PumpMotion); still everywhere else
        val frames =
            motion?.takeIf { pump != null }?.track?.frame(items, cx, motion.clockMs)
                ?: items.mapIndexed { i, it -> SlotTrack.Frame(it, cx[i], 1f, 1f, null, i) }
        for (f in frames.filter { it.index == null }) {
            moving(cv, f, cy) { Slots.draw(cv, f.item, f.x, cy, ringR, model.nowS, pal, d, model.words, null, square = f.square) }
        }
        val settled = frames.filter { it.index != null }
        Slots.drawUnder(cv, settled.map { it.item }, settled.map { it.x }, cy, ringR, pal)
        for (f in settled) {
            val i = checkNotNull(f.index)
            val item = f.item
            if (disc !=
                null
            ) {
                cv.drawCircle(f.x, cy, if (marked) ringR + 3 * d else size / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = disc })
            }
            val ring = countdown.takeIf { i == main }
            val centre =
                moving(cv, f, cy) { Slots.draw(cv, item, f.x, cy, ringR, model.nowS, pal, d, model.words, ring, rec, f.square) }
            rec.add(
                "slot",
                RectF(cx[i] - ringR, cy - ringR, cx[i] + ringR, cy + ringR),
                Slots.describe(item, i == main, ring),
                exact = true,
            )
            // a slot drawn under full strength (a second ring, the fallback beside a metric; layout rule `slot-dim`)
            if (item.emphasis < 1f) {
                rec.add(
                    "slot.dimmed",
                    RectF(cx[i] - ringR, cy - ringR, cx[i] + ringR, cy + ringR),
                    Slots.describe(item, i == main, ring),
                    exact = true,
                )
            }
            // exactly what a ring writes in its centre (contracts/graph/widgets/poc.json `rings`: the number, no "%")
            centre?.let { rec.add("slot.text", info = it) }
        }
        rec.add("slots", RectF(left, box.top, box.right, box.bottom), "${items.size}", exact = true)
        rec.add("slots.box", box, exact = true)
        // a laurel on the leftmost slot reaches past its ring: what is left of the slots keeps clear of it too
        return box.right - left + gap + Slots.leftInset(items, ringR, st.mainLeft)
    }

    /** [draw] one slot of a transition ([SlotTrack.Frame]): grown or shrunk about its centre, faded. */
    private inline fun <T> moving(
        cv: Canvas,
        f: SlotTrack.Frame,
        cy: Float,
        draw: () -> T,
    ): T {
        if (f.scale == 1f && f.alpha >= 1f) return draw()
        val saved = if (f.alpha < 1f) cv.saveLayerAlpha(null, (255 * f.alpha.coerceIn(0f, 1f)).toInt()) else cv.save()
        cv.scale(f.scale, f.scale, f.x, cy)
        return try {
            draw()
        } finally {
            cv.restoreToCount(saved)
        }
    }

    /**
     * The treatment a pump card's slot shows: one she logged in Sukrara, never rapid insulin (her boluses are the
     * pump's: the shape covers them); running insulin's carbs riding along take its place.
     */
    internal fun pumpLast(last: LastTreatment.Info?): LastTreatment.Info? =
        when {
            last == null -> null
            last.tr.k == "rapid" -> last.carbs?.let { LastTreatment.Info(it.tr, it.until) }
            else -> last
        }

    /** What a pump card's colours are blended over: the surface's own ground (or its slot disc), else the card. */
    private fun ground(
        st: CardStyle,
        pal: GraphPalette,
    ) = PumpRgb.of(st.slotDisc ?: st.ground ?: pal.bg.takeIf { it ushr 24 == 0xFF } ?: GraphPalette.of(pal.dark).bg)

    /**
     * The active-insulin shape's slot for the pump [card]; null = a source that sends no active insulin (iLet: the other
     * metrics take the places). [shown] = the pump states the slots beside it show: the shape
     * carries the rest itself (alone, every one).
     */
    private fun pumpItem(
        st: CardStyle,
        card: PumpCard,
        model: CardModel,
        pal: GraphPalette,
        shown: Set<OverrideKind>,
        ground: PumpRgb,
        motion: PumpMotion? = null,
    ): SlotItem.Pump? {
        // the panel's count: the number, the fill and the point at the values on their way (PumpMotion)
        val p = if (motion == null || card.iob == null) card else card.copy(iob = motion.iob ?: card.iob, rate = motion.rate ?: card.rate)
        val face = PumpFace.of(p, st.pumpShape, model.nowS, st.pumpScale.tip(p.usual), shown, model.words) ?: return null
        return SlotItem.Pump(face, PumpInks.of(face, st.pumpScale.peak(p.peak), ground, pal), p)
    }
}
