// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpAmount
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One pump state in a header slot (docs/50 "Slots and their priority"; contracts/graph/pump/slots.json; the Mac's
 * `PumpSlot` the same): the slot rule, a ring for a state that ends ([share] = its time left of the whole, emptying;
 * a bolus's delivered of programmed, filling) and a filled rounded square with no border for one that doesn't (null);
 * [main] the time (left on a ring, since on a square) or a bolus's count-up, [sub] the mode's value or its word.
 */
internal data class PumpSlot(
    val kind: OverrideKind,
    val share: Double?,
    val main: String,
    val sub: String,
    /** The spoken sentence's pieces: the state's own [detail] (a mode's value or word, a bolus's dose) and its time. */
    val detail: String? = null,
    val leftS: Long? = null,
    val sinceS: Long? = null,
    /** A bolus's dose, as written without its unit ("6.5"). */
    val dose: String? = null,
) {
    val ring: Boolean get() = share != null

    /** The layout report's and the fixture's words: kind, the ring's share (two decimals) or square, the two lines. */
    val describe: String get() = "${kind.id} ${share?.let { "ring " + "%.2f".format(Locale.ROOT, it) } ?: "square"} $main · $sub"
}

/**
 * The pump's first state as a watch says it in one place (contracts/watchface/payload `pump.m`): its [kind], the
 * card's slot word or value ([word]: "Paused", "+35%", "Sleep", her own name) and its set [end] (epoch s, null = none).
 */
data class PumpStateWord(
    val kind: OverrideKind,
    val word: String,
    val end: Long?,
)

/**
 * [p]'s most important state at [now] as the card's slot says it, a bolus going in left out (active insulin covers it);
 * null = none, or old data (the slots show no state then either).
 */
fun pumpStateWord(
    p: PumpCard,
    now: Long,
    unit: GlucoseUnit,
    w: CardWords,
    names: Map<OverrideKind, String> = emptyMap(),
): PumpStateWord? =
    PumpSlots
        .of(p, now, unit, w, names)
        .firstOrNull { it.kind != OverrideKind.Bolus && it.kind != OverrideKind.Extended }
        ?.let { s -> PumpStateWord(s.kind, s.sub.ifEmpty { s.main }, p.states.firstOrNull { it.kind == s.kind }?.end) }

/** The pump's states in the header slots: what each says, which slots take them, and how one is drawn. */
internal object PumpSlots {
    /** Whether the slots may show [p]'s states at [now]: only fresh data (a state without its age is never shown). */
    fun live(
        p: PumpCard,
        now: Long,
    ) = now - p.t < p.stale

    /** [p]'s states as slots, most important first; none while its data is old ([live]). */
    fun of(
        p: PumpCard,
        now: Long,
        unit: GlucoseUnit,
        w: CardWords,
        names: Map<OverrideKind, String> = emptyMap(),
    ): List<PumpSlot> =
        if (!live(p, now)) {
            emptyList()
        } else {
            // her own name for a mode (`pump.modeNames`) takes the place of her system's word
            p.states.mapNotNull { s -> one(names[s.kind]?.takeIf { it.isNotBlank() }?.let { s.copy(name = it) } ?: s, p, now, unit, w) }
        }

    private fun one(
        s: PumpCard.State,
        p: PumpCard,
        now: Long,
        unit: GlucoseUnit,
        w: CardWords,
    ): PumpSlot? {
        val since = s.since?.let { max(0L, now - it) }
        val left = s.end?.takeIf { it > now }?.let { it - now }
        val whole = if (s.end != null && s.since != null && s.end > s.since) s.end - s.since else null

        // a state that ends: its time left on the ring (the share of the whole, a full ring when the start isn't
        // known); one that doesn't: the time since it began on the square
        fun timed(
            sub: String,
            detail: String? = null,
        ): PumpSlot =
            if (left != null) {
                PumpSlot(s.kind, whole?.let { left.toDouble() / it } ?: 1.0, w.shortDuration(left, up = true), sub, detail, leftS = left)
            } else {
                PumpSlot(s.kind, null, since?.let { w.shortDuration(it) } ?: sub, if (since == null) "" else sub, detail, sinceS = since)
            }
        return when (s.kind) {
            OverrideKind.Stopped, OverrideKind.PauseOver -> {
                PumpSlot(
                    s.kind,
                    null,
                    since?.let { w.shortDuration(it) } ?: w.pumpStopped,
                    if (since ==
                        null
                    ) {
                        ""
                    } else {
                        w.pumpStopped
                    },
                    sinceS = since,
                )
            }

            OverrideKind.Paused -> {
                timed(w.pumpPaused)
            }

            OverrideKind.Bolus -> {
                val b = p.bolus ?: return null
                // only its share said (AAPS): the share, no dose
                b.percent?.let { pct ->
                    val share = w.pumpPercent(pct.roundToInt())
                    return PumpSlot(s.kind, b.share.coerceIn(0.001, 1.0), share, "", share)
                }
                val sep = DecimalFormatSymbols.getInstance(w.locale).decimalSeparator
                val count = "%.1f".format(Locale.ROOT, b.delivered).replace('.', sep)
                val dose = PumpAmount.units(b.programmed, w.locale)
                PumpSlot(
                    s.kind,
                    (b.delivered / max(b.programmed, 0.01)).coerceIn(0.001, 1.0),
                    count,
                    w.pumpOf(dose),
                    count,
                    dose = PumpAmount.of(b.programmed, w.locale),
                )
            }

            OverrideKind.Extended -> {
                val e = p.extended ?: return null
                val l = max(0L, e.end - now)
                // the insulin still to come: its share of the slow part's units, as its time left says
                val toCome = e.units?.let { it * min(1.0, l.toDouble() / max(e.length, 60L)) }
                val sub = toCome?.let { "+" + PumpAmount.units(it, w.locale) } ?: w.pumpExtended
                PumpSlot(
                    s.kind,
                    (l.toDouble() / max(e.length, 60L)).coerceIn(0.001, 1.0),
                    w.shortDuration(l, up = true),
                    sub,
                    toCome?.let { PumpAmount.of(it, w.locale) },
                    leftS = l,
                )
            }

            OverrideKind.Limited -> {
                timed(w.pumpLimited)
            }

            OverrideKind.Manual -> {
                val pct = s.percent?.let { "${it.roundToInt()}%" }
                PumpSlot(
                    s.kind,
                    null,
                    since?.let { w.shortDuration(it) } ?: (pct ?: w.pumpManual),
                    if (since ==
                        null
                    ) {
                        ""
                    } else {
                        pct ?: w.pumpManual
                    },
                    pct,
                    sinceS = since,
                )
            }

            OverrideKind.More -> {
                // the owner: the value when it has one ("+35%", a target), else her system's word
                val value =
                    s.percent?.takeIf { it.roundToInt() != 100 }?.let {
                        val d = (it - 100).roundToInt()
                        "${if (d > 0) "+" else "−"}${kotlin.math.abs(d)}%"
                    }
                        ?: s.target?.let { unit.text(it.roundToInt(), w.locale) }
                val word = value ?: w.pumpMode(s.name, s.kind)
                timed(word, word)
            }

            OverrideKind.Less -> {
                val value = s.target?.let { unit.text(it.roundToInt(), w.locale) } ?: s.percent?.let { "${it.roundToInt()}%" }
                val word = value ?: w.pumpMode(s.name, s.kind)
                timed(word, word)
            }

            OverrideKind.Sleep -> {
                val word = w.pumpMode(s.name, s.kind)
                timed(word, word)
            }

            OverrideKind.Treatment -> {
                null
            }
        }
    }

    /** What one place beside the shape shows ([order]). */
    sealed interface Pick {
        data class State(
            val slot: PumpSlot,
        ) : Pick

        /** The treatment logged in Sukrara (the last-treatment slot), priority 10. */
        data object Treatment : Pick

        /** The user's [i]-th metric with data (the 7-day ring, then the 30-day one in the defaults). */
        data class Ring(
            val i: Int,
        ) : Pick
    }

    /**
     * The places beside the shape, slot 2 first, at most [room]: every state by its priority with the [treatment]
     * logged in Sukrara between less insulin and sleep, then the user's [rings] metrics (slot 2's ring when no state
     * takes it; slot 3 the second state, else the ring slot 2 gave up, else the next one).
     */
    fun order(
        states: List<PumpSlot>,
        treatment: Boolean,
        rings: Int,
        room: Int,
    ): List<Pick> {
        val before = states.filter { it.kind.ordinal < OverrideKind.Treatment.ordinal }.map { Pick.State(it) }
        val after = states.filter { it.kind.ordinal > OverrideKind.Treatment.ordinal }.map { Pick.State(it) }
        val all = before + (if (treatment) listOf(Pick.Treatment) else emptyList()) + after + (0 until rings).map { Pick.Ring(it) }
        return all.take(max(0, room))
    }

    /**
     * The state's colours, opaque over the ground [g]: the ring's progress, its words and icon, the square's fill, the
     * square's words and icon.
     */
    data class Inks(
        val ring: Int,
        val ink: Int,
        val fill: Int,
        val squareInk: Int,
        val number: Int,
        val track: Int,
    )

    /** More insulin's amber (round 17: the golden end, kept apart from high glucose's orange amber). */
    fun boost(dark: Boolean) = if (dark) 0xFFFFD045.toInt() else 0xFFB38600.toInt()

    /** Sleep's indigo. */
    fun sleep(dark: Boolean) = if (dark) 0xFF9FA8DA.toInt() else 0xFF3949AB.toInt()

    fun inks(
        kind: OverrideKind,
        pal: GraphPalette,
        g: PumpRgb,
    ): Inks {
        val dark = pal.dark

        fun o(
            c: Int,
            a: Double = 1.0,
        ) = PumpTone.over(PumpRgb.of(c), a, g).argb
        val ink = PumpRgb.of(pal.ink)
        val greyRing = PumpTone.over(ink, 0.7, g).argb
        val greyInk = PumpTone.over(ink, 0.8, g).argb
        val greyFill = o(pal.inkSoft, if (dark) 0.24 else 0.16)
        val tp = TreatmentMarks.palette(dark)
        val (ring, words, fill) =
            when (kind) {
                OverrideKind.Stopped, OverrideKind.PauseOver -> {
                    Triple(o(pal.low), o(pal.low), o(pal.low, if (dark) 0.26 else 0.14))
                }

                OverrideKind.Limited, OverrideKind.Manual -> {
                    Triple(o(pal.inkSoft), greyInk, greyFill)
                }

                OverrideKind.Less -> {
                    Triple(o(tp.long), o(TreatmentMarks.tonalInk("long", dark)), o(tp.long, if (dark) 0.26 else 0.14))
                }

                OverrideKind.More -> {
                    val c = boost(dark)
                    Triple(o(c), boostInk(c, dark, g), o(c, if (dark) 0.26 else 0.16))
                }

                OverrideKind.Sleep -> {
                    val c = sleep(dark)
                    Triple(o(c), o(c), o(c, if (dark) 0.26 else 0.14))
                }

                OverrideKind.Bolus, OverrideKind.Extended -> {
                    Triple(o(tp.rapid), o(TreatmentMarks.tonalInk("rapid", dark)), o(tp.rapid, if (dark) 0.26 else 0.14))
                }

                else -> {
                    Triple(greyRing, greyInk, greyFill)
                }
            }
        return Inks(ring, words, fill, words, o(pal.ink), pal.grid)
    }

    /** Words in more insulin's amber: the colour itself in dark; in light a deeper shade that keeps 4.5:1 on [g]. */
    private fun boostInk(
        c: Int,
        dark: Boolean,
        g: PumpRgb,
    ): Int {
        val base = PumpTone.over(PumpRgb.of(c), 1.0, g)
        if (dark) return base.argb
        var k = 0.0
        var ink = base
        while (k < 0.6 && PumpTone.contrast(ink, g) < 4.5) {
            k += 0.025
            ink = PumpTone.mix(base, PumpRgb.BLACK, k)
        }
        return ink.argb
    }

    private fun bold(w: Int) = Typeface.create(Typeface.DEFAULT, w, false)

    private fun fit(
        p: Paint,
        s: String,
        size: Float,
        room: Float,
    ): Float {
        p.textSize = size
        return min(size, size * room / p.measureText(s).coerceAtLeast(1f))
    }

    /**
     * Draw [s] in the slot of [r] around ([cx], [cy]) (round 16's `drawState`): a ring with its time left (grey track,
     * the state's colour from 12 o'clock) or a rounded square with no border, simply filled, with the time since; the
     * state's icon above the time, the value or word under it.
     */
    fun draw(
        cv: Canvas,
        s: PumpSlot,
        inks: Inks,
        cx: Float,
        cy: Float,
        r: Float,
        rec: CardLayout? = null,
        square: Float? = null,
    ) {
        val inner: Float
        val words: Int
        val share = s.share
        val m = square?.coerceIn(0f, 1f)
        if (m != null && m > 0f && m < 1f) {
            // turning between ring and square (a state gaining or losing its end, PumpMotion): the ring's circle grows
            // into the square's rounded box, its stroke fading as the fill comes in
            val sw = r * 0.2f
            val rr = r - sw / 2
            val hsq = r * 0.84f
            val half = rr + (hsq - rr) * m
            val corner = half + (hsq * 0.42f - half) * m
            val box = RectF(cx - half, cy - half, cx + half, cy + half)
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inks.fill }
            fill.alpha = (fill.alpha * m).toInt()
            cv.drawRoundRect(box, corner, corner, fill)
            val ring =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = sw * (1 - m)
                    color = inks.track
                }
            ring.alpha = (ring.alpha * (1 - m)).toInt()
            cv.drawRoundRect(box, corner, corner, ring)
            inner = (r - sw) + (hsq * 0.92f - (r - sw)) * m
            words = if (m < 0.5f) inks.ink else inks.squareInk
        } else if (share != null && m != 1f) {
            val sw = r * 0.2f
            val rr = r - sw / 2
            val oval = RectF(cx - rr, cy - rr, cx + rr, cy + rr)
            val ring =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = sw
                    strokeCap = Paint.Cap.ROUND
                    color = inks.track
                }
            cv.drawOval(oval, ring)
            ring.color = inks.ring
            cv.drawArc(oval, -90f, max(2f, 360f * share.toFloat()), false, ring)
            inner = r - sw
            words = inks.ink
        } else if (share == null && m == 0f) {
            // a ring that lost its end, still a ring for this frame
            val sw = r * 0.2f
            val rr = r - sw / 2
            cv.drawOval(
                RectF(cx - rr, cy - rr, cx + rr, cy + rr),
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = sw
                    color = inks.track
                },
            )
            inner = r - sw
            words = inks.ink
        } else {
            val hs = r * 0.84f
            val rho = hs * 0.42f
            cv.drawRoundRect(RectF(cx - hs, cy - hs, cx + hs, cy + hs), rho, rho, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inks.fill })
            inner = hs * 0.92f
            words = inks.squareInk
        }
        val gs = r * 0.36f
        icon(cv, s.kind, RectF(cx - gs / 2, cy - r * 0.42f - gs / 2, cx + gs / 2, cy - r * 0.42f + gs / 2), words)
        val main =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = inks.number
                textAlign = Paint.Align.CENTER
                typeface = bold(800)
            }
        main.textSize = fit(main, s.main, r * 0.5f, inner * 2 * 0.86f)
        val base = cy + r * 0.17f
        cv.drawText(s.main, cx, base, main)
        if (s.sub.isNotEmpty()) {
            val sub =
                Paint(main).apply {
                    typeface = bold(700)
                    color = words
                }
            sub.textSize = fit(sub, s.sub, min(r * 0.3f, main.textSize * 0.75f), inner * 2 * 0.72f)
            cv.drawText(s.sub, cx, base + r * 0.375f, sub)
        }
        rec?.add("slot.state", RectF(cx - r, cy - r, cx + r, cy + r), s.describe)
    }

    /** Material Symbols Rounded, filled (Apache 2.0): "report" (the octagon), for a pump that stopped itself. */
    private val report: Path by lazy {
        androidx.core.graphics.PathParser.createPathFromPathData(
            "M480-280q17 0 28.5-11.5T520-320q0-17-11.5-28.5T480-360q-17 0-28.5 11.5T440-320q0 17 11.5 28.5T480-280Zm0-160q17 0 " +
                "28.5-11.5T520-480v-160q0-17-11.5-28.5T480-680q-17 0-28.5 11.5T440-640v160q0 17 11.5 28.5T480-440ZM363-120q-16 0-" +
                "30.5-6T307-143L143-307q-11-11-17-25.5t-6-30.5v-234q0-16 6-30.5t17-25.5l164-164q11-11 25.5-17t30.5-6h234q16 0 30.5 6t" +
                "25.5 17l164 164q11 11 17 25.5t6 30.5v234q0 16-6 30.5T817-307L653-143q-11 11-25.5 17t-30.5 6H363Z",
        )
    }

    /** "water_drop": a fingerstick (Enter BG). */
    private val drop: Path by lazy {
        androidx.core.graphics.PathParser.createPathFromPathData(
            "M480-80q-137 0-228.5-94T160-408q0-62 28-124t70-119q42-57 91-107t91-87q8-8 18.5-11.5T480-860q11 0 21.5 3.5T520-845q42 " +
                "37 91 87t91 107q42 57 70 119t28 124q0 140-91.5 234T480-80Zm11-120q12-1 20.5-9.5T520-230q0-14-9-22.5t-23-7.5q-41 3-87-" +
                "22.5T343-375q-2-11-10.5-18t-19.5-7q-14 0-23 10.5t-6 24.5q17 91 80 130t127 35Z",
        )
    }

    /** The octagon (a stop) and the drop (Enter BG), ink centred in [box]. */
    fun glyph(
        cv: Canvas,
        stop: Boolean,
        box: RectF,
        color: Int,
    ) = Glyphs.drawCentred(cv, if (stop) report else drop, box, min(box.width(), box.height()), color)

    /** A state's icon in [box] (its ink fitted to it): the octagon, ❙❙, the half-shield, the hand, the rocket, the runner, the moon, the ▼. */
    fun icon(
        cv: Canvas,
        kind: OverrideKind,
        box: RectF,
        color: Int,
    ) {
        val s = box.width()
        when (kind) {
            OverrideKind.Stopped -> {
                glyph(cv, true, box, color)
            }

            OverrideKind.PauseOver -> {
                PumpIcons.draw(cv, OverrideKind.Paused, box.inset(s * 0.05f), color)
            }

            OverrideKind.Bolus -> {
                TreatmentMarks.marker(cv, "rapid", box.centerX(), box.centerY() + s * 0.03f, s * 0.5f, color)
            }

            OverrideKind.Extended -> {
                extended(cv, box, color)
            }

            OverrideKind.Treatment -> {
                Unit
            }

            else -> {
                PumpIcons.draw(cv, kind, box.inset(s * 0.04f), color)
            }
        }
    }

    private fun RectF.inset(d: Float) = RectF(left + d, top + d, right - d, bottom - d)

    /**
     * An extended bolus: the bolus ▼ with its floor-line stretch running on from it (the chart's own picture of one),
     * wider than the box and centred on it.
     */
    private fun extended(
        cv: Canvas,
        box: RectF,
        color: Int,
    ) {
        val s = box.width()
        val r = s * 0.5f
        val lw = s * 0.2f
        val len = s * 0.62f
        val tx = box.centerX() - (2 * r + len) / 2 + r
        val ty = box.centerY() + s * 0.03f
        TreatmentMarks.marker(cv, "rapid", tx, ty, r, color)
        val ly = ty - r * 0.78f + lw / 2
        cv.drawLine(
            tx + r * 0.5f,
            ly,
            tx + r + len - lw / 2,
            ly,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                strokeWidth = lw
                strokeCap = Paint.Cap.ROUND
            },
        )
    }
}
