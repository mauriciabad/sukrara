// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import app.mauri.sukrara.core.model.GlucoseUnit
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
        val last = if (st.last != LastPlace.OFF) LastTreatment.of(model.treatments, model.muteRule, model.status, nowS) else null
        val fr = Freshness.of(latest, nowS)
        val sl = SensorBadge.look(model.sensor, nowS, latest?.t, model.words)
        val graph = st.graph?.takeIf { fr.showGraph }?.let { g -> view?.spanS?.let { g.copy(windowS = it) } ?: g }
        val bands = st.bands.sane()
        val spot = sensorSpot(st, sl, fr)
        val countdown = SensorBadge.ring(sl, model.sensor, nowS, model.countdownHours)
        val value = ValueFace(model, fr, bands, pal, d, sl, rec, motion)
        // the pill under the value: an alert's or the pump's (a pump card's third slot gives way to it)
        val look = if (st.badge) StatusBadge.card(model.status, model.pump, nowS, model.words) else null
        if (part == CardPart.SLOTS) {
            drawSlots(cv, RectF(0f, 0f, w, h), st, last, model, bands, pal, d, countdown, rec, dedicated = true, pill = false, motion?.pump)
            return rec.also { observer?.invoke(it) }
        }
        val sideBySide = part == CardPart.ALL && graph != null && st.value && h < 100 * d && w > 2.6f * h
        // a chart card whose chart is gone (3 h+ / none yet): the value's face takes the chart's place, the slots stay
        // in the header's row when the card is tall enough
        val noChart = st.graph != null && graph == null && part == CardPart.ALL
        val rowH = (h * 0.34f).coerceIn(30 * d, 80 * d)
        val stacked = noChart && st.value && h - rowH - 6 * d >= 48 * d
        val headerH =
            when {
                part == CardPart.VALUE || part == CardPart.HEADER -> h
                part == CardPart.GRAPH || !st.value -> 0f
                stacked -> rowH
                graph == null || sideBySide -> h
                else -> rowH
            }
        val valueRight = if (sideBySide) min(w * 0.32f, 120 * d) else w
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
                    model.treatments,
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
                    part == CardPart.VALUE
                ) {
                    0f
                } else {
                    drawSlots(cv, box, st, last, model, bands, pal, d, countdown, rec, dedicated = false, pill = look != null, motion?.pump)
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
                warmup != null -> if (sensor?.waiting(nowS) == true) warmup else "${w.warmingUp} · $warmup"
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

    /** The user's rings with enough data and the fallback ring (shown when no recent treatment takes its place). */
    private fun slotInputs(
        st: CardStyle,
        last: LastTreatment.Info?,
        model: CardModel,
        bands: Bands,
    ): Pair<List<Triple<Int, RingSpec, GlucoseMetrics>>, Pair<RingSpec, GlucoseMetrics>?> {
        val rings =
            st.rings.take(3).mapIndexedNotNull { i, spec ->
                model.metrics(spec, bands).takeIf { it.tir.coverage >= MIN_COVERAGE }?.let { Triple(i, spec, it) }
            }
        val fallback =
            if (st.last != LastPlace.OFF && last == null) {
                st.lastElse?.let { s -> model.metrics(s, bands).takeIf { it.tir.coverage >= MIN_COVERAGE }?.let { s to it } }
            } else {
                null
            }
        return rings to fallback
    }

    /**
     * The slots a card [st] shows for [model], as words for a text-only place (`Slots.text`: value, short label), in
     * priority order (main ring, a recent treatment, second ring, …), at most [max]: the same choice the drawn card
     * makes, for a place that can only write text (Android 17's MetricStyle). The one exception (round 5 of #36): the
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
        names: Map<app.mauri.sukrara.core.model.pump.OverrideKind, String> = emptyMap(),
    ): PumpGlance? = p?.let { PumpGlance.of(it, nowS, w, unit, names) }

    /**
     * The Live Update's metrics after the value (Android 17's MetricStyle, at most [max]): for a pump card active insulin
     * first, labelled with its rate (it never gives way), then slot 2's pump state as a live timer (docs/50 "Live
     * Update": a countdown for a state that ends, a stopwatch for one that doesn't, its time unknown: its word), then the
     * card's other slots as words (a treatment logged in Sukrara, her metrics), never a pump state twice; without a pump
     * the card's slots as [slotTexts] writes them.
     */
    fun liveMetrics(
        model: CardModel,
        st: CardStyle,
        max: Int,
    ): List<LiveMetric> {
        val p = model.pump ?: return slotTexts(model, st, max).map { (v, l) -> LiveMetric(v, l) }
        val g = PumpGlance.of(p, model.nowS, model.words, st.unit, st.pumpModeNames)
        val out = mutableListOf<LiveMetric>()
        g.iob?.let { out += LiveMetric(it, g.label) }
        g.state?.let { s ->
            out +=
                s.at?.let { LiveMetric(null, s.label, it, s.countdown, s.tone, state = true) }
                    ?: LiveMetric(s.word, model.words.string(app.mauri.sukrara.core.graph.R.string.live_pump), tone = s.tone, state = true)
        }
        val bands = st.bands.sane()
        val last = if (st.last != LastPlace.OFF) LastTreatment.of(model.treatments, model.muteRule, model.status, model.nowS) else null
        val (rings, fallback) = slotInputs(st, last, model, bands)
        // every slot the card could give (no pill takes room in words), less the shape and the states said above
        val rest =
            pumpArranged(st, model, last, rings, fallback, MAX_WORD_SLOTS, false, GraphPalette.of(false))
                .filter { it !is SlotItem.Pump && it !is SlotItem.State }
                .mapNotNull { Slots.text(it, model.nowS, model.words) }
                .map { (v, l) -> LiveMetric(v, l) }
        return (out + rest).take(max)
    }

    /** As many slots as words can take: every state, the treatment and three metrics. */
    private const val MAX_WORD_SLOTS = 16

    /** The slots a card [st] shows for [model], main first, at most [max] (what [slotTexts] and [A11y] say). */
    internal fun slotItems(
        model: CardModel,
        st: CardStyle,
        max: Int,
    ): List<SlotItem> {
        val bands = st.bands.sane()
        val last = if (st.last != LastPlace.OFF) LastTreatment.of(model.treatments, model.muteRule, model.status, model.nowS) else null
        val (rings, fallback) = slotInputs(st, last, model, bands)
        if (model.pump != null) {
            val pill = st.badge && StatusBadge.card(model.status, model.pump, model.nowS, model.words) != null
            return pumpArranged(st, model, last, rings, fallback, max.coerceAtMost(st.maxSlots), pill, GraphPalette.of(false))
        }
        val items = Slots.arrange(rings, st.last, last, fallback, max.coerceAtMost(st.maxSlots), st.unit)
        val main = Slots.mainIndex(items)
        return if (main > 0) listOf(items[main]) + items.filterIndexed { i, _ -> i != main } else items
    }

    /**
     * Slots right-aligned in [box] (main rightmost); returns the width used. Beside the value ([dedicated] false) at
     * most 55 % of the row; in a box of their own as many as fit whole. [CardStyle.slotDisc]: each slot on a disc.
     */
    private fun drawSlots(
        cv: Canvas,
        box: RectF,
        st: CardStyle,
        last: LastTreatment.Info?,
        model: CardModel,
        bands: Bands,
        pal: GraphPalette,
        d: Float,
        countdown: Double?,
        rec: CardLayout,
        dedicated: Boolean,
        pill: Boolean,
        motion: PumpMotion? = null,
    ): Float {
        val extra = st.last != LastPlace.OFF && (last != null || st.lastElse != null)
        val pump = model.pump
        if (st.rings.isEmpty() && !extra && pump == null) return 0f
        val size = if (st.slotDisc != null) min(box.height(), 84 * d) else min(box.height() * 0.96f, 84 * d)
        if (size < 30 * d) return 0f
        val gap = if (st.slotDisc != null) 6 * d else size * 0.14f
        // as many as fit, up to four (the PoC's rule, #181: small slots beside the value aren't capped at two)
        val fit = ((box.width() * (if (dedicated) 1f else 0.55f) + gap) / (size + gap)).toInt().coerceAtMost(st.maxSlots)
        if (fit < 1) return 0f
        val (rings, fallback) = slotInputs(st, last, model, bands)

        // a pump card: the active-insulin shape is the main slot, the rightmost; the pump's states and the rings share
        // what is left
        fun arranged(n: Int): List<SlotItem> =
            if (pump == null) {
                Slots.arrange(rings, st.last, last, fallback, n, st.unit)
            } else {
                pumpArranged(st, model, last, rings, fallback, n, pill, pal, motion)
            }
        var items = arranged(fit)
        // in a box of their own every slot fits whole, the laurels' extra room included
        if (dedicated) {
            while (items.isNotEmpty() &&
                items.size * size + (items.size - 1) * gap + Slots.extraWidth(items, size / 2) > box.width() + 0.5f
            ) {
                items = arranged(items.size - 1)
            }
        }
        if (items.isEmpty()) return 0f
        val main = Slots.mainIndex(items)
        val cx = Slots.centers(items, box.right, size, gap)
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
        rec.add("slots", RectF(cx.last() - size / 2, box.top, box.right, box.bottom), "${items.size}", exact = true)
        rec.add("slots.box", box, exact = true)
        // a laurel on the leftmost slot reaches past its ring: what is left of the slots keeps clear of it too
        return box.right - (cx.last() - size / 2) + gap + Slots.leftInset(items, ringR)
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
     * A pump card's slots, at most [n] (docs/50 "Slots and their priority"; contracts/graph/pump/slots.json): the
     * active-insulin shape rightmost (none when the source sends no active insulin: iLet), then slot 2 the most
     * important pump state, else the user's first metric at full strength; slot 3 the second state, else the metric
     * slot 2 gave up, else the next one (dimmed). The treatment logged in Sukrara is a state between less insulin and
     * sleep, never the pump's own boluses (the shape covers them). A pill under the value takes slot 3's room ([pill]).
     * The shape shows only what no slot beside it says (`shown`).
     */
    internal fun pumpArranged(
        st: CardStyle,
        model: CardModel,
        last: LastTreatment.Info?,
        rings: List<Triple<Int, RingSpec, GlucoseMetrics>>,
        fallback: Pair<RingSpec, GlucoseMetrics>?,
        n: Int,
        pill: Boolean,
        pal: GraphPalette,
        motion: PumpMotion? = null,
    ): List<SlotItem> {
        val p = model.pump ?: return emptyList()
        val total = if (pill) min(n, 2) else n
        val ground = ground(st, pal)
        val states = PumpSlots.of(p, model.nowS, st.unit, model.words, st.pumpModeNames)
        val logged = if (st.last == LastPlace.OFF) null else pumpLast(last)
        val ringItems =
            rings.map { (i, s, m) -> SlotItem.Metric(s, m, Slots.emphasis(i, s), st.unit) } +
                listOfNotNull(
                    fallback?.takeIf { logged == null && st.last != LastPlace.OFF }?.let { (s, m) ->
                        SlotItem.Metric(s, m, if (s.faded && rings.isNotEmpty()) Slots.FALLBACK_EMPHASIS else 1f, st.unit)
                    },
                )
        val shape = p.sendsIob
        val picks = PumpSlots.order(states, logged != null, ringItems.size, total - if (shape) 1 else 0)
        val chosen =
            picks.map {
                when (it) {
                    is PumpSlots.Pick.State -> SlotItem.State(it.slot, PumpSlots.inks(it.slot.kind, pal, ground))
                    PumpSlots.Pick.Treatment -> SlotItem.Last(checkNotNull(logged))
                    is PumpSlots.Pick.Ring -> ringItems[it.i]
                }
            }
        val shown = picks.filterIsInstance<PumpSlots.Pick.State>().map { it.slot.kind }.toSet()
        val face = pumpItem(st, model, pal, shown, ground, motion)?.takeIf { total >= 1 }
        return listOfNotNull(face) + chosen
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
     * The active-insulin shape's slot for a pump card ([CardModel.pump]); null = no pump, or a source that sends no
     * active insulin (iLet: the rings take the places). [shown] = the pump states the slots beside it show: the shape
     * carries the rest itself (alone, every one).
     */
    private fun pumpItem(
        st: CardStyle,
        model: CardModel,
        pal: GraphPalette,
        shown: Set<app.mauri.sukrara.core.model.pump.OverrideKind>,
        ground: PumpRgb,
        motion: PumpMotion? = null,
    ): SlotItem.Pump? {
        // the panel's count: the number, the fill and the point at the values on their way (PumpMotion)
        val p =
            model.pump?.let { p ->
                if (motion == null || p.iob == null) p else p.copy(iob = motion.iob ?: p.iob, rate = motion.rate ?: p.rate)
            } ?: return null
        val full =
            app.mauri.sukrara.core.model.pump.PumpUsual
                .full(p.usual, st.pumpFullFixed)
        val face = PumpFace.of(p, st.pumpShape, model.nowS, full, shown, model.words) ?: return null
        return SlotItem.Pump(face, PumpInks.of(face, p.peak, ground, pal), p)
    }
}
