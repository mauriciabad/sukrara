// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.PathParser
import app.mauri.sukrara.core.model.pump.OverrideKind
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A point of an outline (the shape's own, so the geometry stays plain arithmetic). */
internal data class Pt(
    val x: Float,
    val y: Float,
)

/** The shape's outlines (unit radius, centred on 0, y-down, clockwise from the top; PumpShape.swift the same). */
internal object PumpOutline {
    private const val PI_F = PI.toFloat()

    fun circle(n: Int = 240): List<Pt> =
        List(n) { i ->
            val a = -PI_F / 2 + 2 * PI_F * i / n
            Pt(cos(a), sin(a))
        }

    /**
     * A bead (f = 0) that grows a drop's point as [f] rises: the body shrinks and drops so the point reaches the top;
     * the point's sides hollow near the tip, as a falling drop. Returns the outline, where the words centre and the
     * radius they scale with.
     */
    fun drop(f: Float): Triple<List<Pt>, Pt, Float> {
        if (f <= 0.004f) return Triple(circle(), Pt(0f, 0f), 1f)
        val g = f.pow(0.7f)
        val b = 1 - 0.27f * g
        val cy = 1 - b
        val ax = 0f
        val ay = -1f
        val phi = acos(min(1f, b / (cy + 1)))
        val psi = phi + (PI_F / 2 - phi) * 0.22f * g
        val jx = b * sin(psi)
        val jy = cy - b * cos(psi)
        val tjx = cos(psi)
        val tjy = sin(psi)
        val alpha = (PI_F / 2 - phi) * (1 - 0.45f * g)
        val l = hypot(jx - ax, jy - ay)
        val p1x = ax + l * 0.42f * sin(alpha)
        val p1y = ay + l * 0.42f * cos(alpha)
        val p2x = jx - l * 0.38f * tjx
        val p2y = jy - l * 0.38f * tjy

        fun cubic(t: Float): Pt {
            val u = 1 - t
            return Pt(
                u * u * u * ax + 3 * u * u * t * p1x + 3 * u * t * t * p2x + t * t * t * jx,
                u * u * u * ay + 3 * u * u * t * p1y + 3 * u * t * t * p2y + t * t * t * jy,
            )
        }
        val pts = ArrayList<Pt>(300)
        for (i in 0 until 60) pts += cubic(i / 60f)
        val a0 = -PI_F / 2 + psi
        val a1 = -PI_F / 2 + 2 * PI_F - psi
        for (i in 0 until 180) {
            val a = a0 + (a1 - a0) * i / 180
            pts += Pt(b * cos(a), cy + b * sin(a))
        }
        for (i in 0 until 60) {
            val p = cubic(1 - i / 60f)
            pts += Pt(-p.x, p.y)
        }
        return Triple(pts, Pt(0f, cy), b)
    }

    /** The Material cookie: a circle (f = 0) whose edge ruffles into 9 soft lobes as [f] rises (the outer edge stays 1). */
    fun cookie(
        f: Float,
        lobes: Int = 9,
    ): List<Pt> {
        val a = if (f < 0.004f) 0f else 0.03f + 0.12f * f
        val r = 1 / (1 + a)
        return List(360) { i ->
            val t = -PI_F / 2 + 2 * PI_F * i / 360
            val rr = r * (1 + a * cos(lobes * (t + PI_F / 2)))
            Pt(rr * cos(t), rr * sin(t))
        }
    }

    /** A stop sign: an octagon with a flat top and soft corners, from the top centre clockwise. */
    fun octagon(round: Float = 0.12f): List<Pt> {
        val v =
            List(8) { i ->
                val a = -PI_F / 2 + PI_F / 8 + i * PI_F / 4
                Pt(cos(a), sin(a))
            }
        val pts = arrayListOf(Pt(0f, -cos(PI_F / 8)))
        for (i in 0 until 8) {
            val p = v[i]
            val prev = v[(i + 7) % 8]
            val next = v[(i + 1) % 8]
            val cut = hypot(next.x - p.x, next.y - p.y) * round

            fun toward(q: Pt): Pt {
                val l = hypot(q.x - p.x, q.y - p.y)
                return Pt(p.x + (q.x - p.x) * cut / l, p.y + (q.y - p.y) * cut / l)
            }
            val a = toward(prev)
            val b = toward(next)
            for (j in 0..12) {
                val t = j / 12f
                val u = 1 - t
                pts += Pt(u * u * a.x + 2 * u * t * p.x + t * t * b.x, u * u * a.y + 2 * u * t * p.y + t * t * b.y)
            }
        }
        return pts
    }

    /** The outline for [face] around ([cx], [cy]) at radius [r]: points, where the words centre, the radius they scale with. */
    fun of(
        face: PumpFace,
        cx: Float,
        cy: Float,
        r: Float,
    ): Triple<List<Pt>, Pt, Float> {
        val (unit, tc, tr) =
            when (face.outline) {
                PumpFace.Outline.OCTAGON -> {
                    Triple(octagon(), Pt(0f, 0f), cos(PI.toFloat() / 8))
                }

                PumpFace.Outline.DROP -> {
                    drop(face.level.toFloat())
                }

                PumpFace.Outline.COOKIE -> {
                    val pts = cookie(face.level.toFloat())
                    // a little outside the ruffle's valleys, so the words stay centred however deep it is
                    val valley = pts.minOf { hypot(it.x, it.y) }
                    Triple(pts, Pt(0f, 0f), valley + (1 - valley) * 0.25f)
                }
            }
        return Triple(unit.map { Pt(cx + it.x * r, cy + it.y * r) }, Pt(cx + tc.x * r, cy + tc.y * r), tr * r)
    }

    fun path(pts: List<Pt>): Path =
        Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
            close()
        }

    /** The outline moved [dist] inwards along its normals (dense outlines only). */
    fun inset(
        pts: List<Pt>,
        dist: Float,
    ): List<Pt> {
        val n = pts.size
        var a = 0f
        for (i in 0 until n) {
            val p = pts[i]
            val q = pts[(i + 1) % n]
            a += p.x * q.y - q.x * p.y
        }
        val sgn = if (a > 0) 1f else -1f
        return List(n) { i ->
            val p0 = pts[(i - 1 + n) % n]
            val p1 = pts[(i + 1) % n]
            val l = max(hypot(p1.x - p0.x, p1.y - p0.y), 1e-6f)
            val tx = (p1.x - p0.x) / l
            val ty = (p1.y - p0.y) / l
            Pt(pts[i].x - ty * sgn * dist, pts[i].y + tx * sgn * dist)
        }
    }

    fun bounds(pts: List<Pt>) = RectF(pts.minOf { it.x }, pts.minOf { it.y }, pts.maxOf { it.x }, pts.maxOf { it.y })
}

/**
 * The band inside an outline, [w] wide: every border, one width, an exact region (round 5): the outline minus the
 * outline moved [w] in (a parallel curve whose loop at a sharp apex is cut off), so it fills the drop's tip itself.
 * Lengths run along its centre line from the apex / top centre clockwise; progress pieces are cut square across it.
 */
internal class PumpBand(
    pts: List<Pt>,
    w: Float,
) {
    val o: List<Pt> = pts
    val i: List<Pt> = PumpOutline.inset(pts, w)
    val c: List<Pt> = PumpOutline.inset(pts, w / 2)
    val sharp: Boolean
    val lo: Int
    val hi: Int
    val tip: Pt = pts[0]
    val y: Pt
    val x: Pt
    val at = HashMap<Int, Float>()
    val total: Float
    val inner: List<Pt>
    val n: Int get() = o.size

    init {
        val ti = trim(i)
        val tc = trim(c)
        if (ti != null && tc != null) {
            var acc = hypot(c[tc.i + 1].x - tc.x.x, c[tc.i + 1].y - tc.x.y)
            for (k in (tc.i + 1)..tc.j) {
                if (k > tc.i + 1) acc += hypot(c[k].x - c[k - 1].x, c[k].y - c[k - 1].y)
                at[k] = acc
            }
            sharp = true
            lo = ti.i + 1
            hi = ti.j
            y = ti.x
            x = tc.x
            total = acc + hypot(tc.x.x - c[tc.j].x, tc.x.y - c[tc.j].y)
            inner = ti.pts
        } else {
            at[0] = 0f
            var acc = 0f
            for (k in 1..pts.size) {
                acc += hypot(c[k % pts.size].x - c[k - 1].x, c[k % pts.size].y - c[k - 1].y)
                at[k] = acc
            }
            sharp = false
            lo = 0
            hi = pts.size
            y = i[0]
            x = c[0]
            total = acc
            inner = i
        }
    }

    private class Trim(
        val pts: List<Pt>,
        val i: Int,
        val j: Int,
        val x: Pt,
    )

    private fun cross(
        a: Pt,
        b: Pt,
        c: Pt,
        e: Pt,
    ): Pt? {
        val rx = b.x - a.x
        val ry = b.y - a.y
        val qx = e.x - c.x
        val qy = e.y - c.y
        val den = rx * qy - ry * qx
        if (kotlin.math.abs(den) <= 1e-9f) return null
        val t = ((c.x - a.x) * qy - (c.y - a.y) * qx) / den
        val u = ((c.x - a.x) * ry - (c.y - a.y) * rx) / den
        if (t <= 0 || t >= 1 || u <= 0 || u >= 1) return null
        return Pt(a.x + rx * t, a.y + ry * t)
    }

    /** The moved sides' outermost crossing near index 0 (a sharp apex): the trimmed line and where it was cut. */
    private fun trim(q: List<Pt>): Trim? {
        val n = q.size
        if (n <= 8) return null
        var bi = -1
        var bj = -1
        var bx: Pt? = null
        for (ii in 0 until n / 4) {
            for (jj in n - 1 downTo 3 * n / 4) {
                if (ii == 0 && jj == n - 1) continue
                val xx = cross(q[ii], q[ii + 1], q[jj], q[(jj + 1) % n]) ?: continue
                if (bx == null || ii + (n - jj) > bi + (n - bj)) {
                    bi = ii
                    bj = jj
                    bx = xx
                }
            }
        }
        val cut = bx ?: return null
        return Trim(listOf(cut) + q.subList(bi + 1, bj + 1), bi, bj, cut)
    }

    /** The fractional index at centre-line length [s], within the band's valid stretch. */
    fun position(s: Float): Float {
        var k = lo
        while (k < hi) {
            val next = at[k + 1] ?: break
            if (next >= s) break
            k++
        }
        val s0 = at[k]
        val s1 = at[k + 1]
        if (s0 == null || k >= hi || s1 == null) return k.coerceIn(lo, hi).toFloat()
        return k + ((s - s0) / max(s1 - s0, 1e-6f)).coerceIn(0f, 1f)
    }

    private fun lerp(
        a: List<Pt>,
        p: Float,
    ): Pt {
        val n = a.size
        val k = floor(p).toInt()
        val f = p - k
        val u = a[((k % n) + n) % n]
        val v = a[(((k + 1) % n) + n) % n]
        return Pt(u.x + (v.x - u.x) * f, u.y + (v.y - u.y) * f)
    }

    /** The band's piece from length [s0] to [s1], cut square across; at a sharp apex it takes its half of the tip. */
    fun piece(
        s0: Float,
        s1: Float,
    ): Path {
        val p = Path()
        if (!sharp && s1 > total + 0.01f) {
            p.addPath(piece(s0, total))
            p.addPath(piece(0f, s1 - total))
            return p
        }
        val startApex = sharp && s0 <= (at[lo] ?: 0f)
        val endApex = sharp && s1 >= (at[hi] ?: total)
        if (startApex && endApex) {
            p.addPath(PumpOutline.path(o))
            p.addPath(PumpOutline.path(inner))
            return p
        }
        val outer = ArrayList<Pt>()
        val inn = ArrayList<Pt>()
        val pa = if (startApex) lo.toFloat() else position(s0)
        val pb = if (endApex) hi.toFloat() else position(s1)
        if (startApex) {
            outer += tip
            for (k in 1..max(1, floor(pb).toInt())) outer += o[k % n]
        } else {
            outer += lerp(o, pa)
            val k0 = kotlin.math.ceil(pa).toInt()
            val k1 = floor(pb).toInt()
            for (k in k0..k1) outer += o[k % n]
        }
        if (endApex) {
            val k0 = kotlin.math.ceil(pa).toInt()
            for (k in k0..(n - 1)) outer += o[k]
            outer += tip
            inn += y
            for (k in hi downTo k0) inn += i[k]
            inn += lerp(i, pa)
        } else {
            outer += lerp(o, pb)
            inn += lerp(i, pb)
            val lowK = if (startApex) lo else kotlin.math.ceil(pa).toInt()
            val k1 = floor(pb).toInt()
            for (k in k1 downTo lowK) inn += i[k % n]
            inn += if (startApex) y else lerp(i, pa)
        }
        val all = outer + inn
        p.moveTo(all[0].x, all[0].y)
        for (k in 1 until all.size) p.lineTo(all[k].x, all[k].y)
        p.close()
        return p
    }

    /** The whole band (a track, the 0u outline, a low fill's border). */
    fun fill(
        cv: Canvas,
        col: Int,
    ) {
        val p = PumpOutline.path(o).apply { addPath(PumpOutline.path(inner)) }
        p.fillType = Path.FillType.EVEN_ODD
        cv.drawPath(p, paint(col))
    }

    /**
     * The progress, clockwise for [share] of the band, round caps centred on it: from the top centre, or from the drop's
     * apex vertical where the centre lines meet (x), its body cut square there; the tip above stays the track's.
     */
    fun run(
        cv: Canvas,
        share: Double,
        w: Float,
        col: Int,
    ) {
        val s1 = total * share.coerceIn(0.005, 1.0).toFloat()
        val p = paint(col)

        fun dot(q: Pt) = cv.drawCircle(q.x, q.y, w / 2, p)
        val k0 = at.keys.minOrNull()
        if (sharp && share < 0.999 && k0 != null) {
            val q = c[min(n - 1, k0 + 4)]
            val l = max(hypot(q.x - x.x, q.y - x.y), 1e-6f)
            val dx = (q.x - x.x) / l
            val dy = (q.y - x.y) / l
            val len = w * 40
            val keep =
                Path().apply {
                    moveTo(x.x + dy * len, x.y - dx * len)
                    lineTo(x.x + dy * len + dx * len, x.y - dx * len + dy * len)
                    lineTo(x.x - dy * len + dx * len, x.y + dx * len + dy * len)
                    lineTo(x.x - dy * len, x.y + dx * len)
                    close()
                }
            cv.save()
            cv.clipPath(keep)
            cv.drawPath(piece(0f, s1).apply { fillType = Path.FillType.EVEN_ODD }, p)
            cv.restore()
            dot(x)
        } else {
            cv.drawPath(piece(0f, s1).apply { fillType = Path.FillType.EVEN_ODD }, p)
            if (!sharp && share < 0.999) dot(c[0])
        }
        if (share < 0.999) {
            val pe = if (sharp && s1 >= (at[hi] ?: total)) hi.toFloat() else position(s1)
            dot(lerp(c, pe))
        }
    }

    /** Whole dashes on the band, one centred on the apex / top centre. */
    fun dashes(
        cv: Canvas,
        w: Float,
        col: Int,
    ) {
        val k = max(6f, (total / (w * 2.6f)).roundToInt().toFloat())
        val unit = total / k
        val a = unit * 0.55f
        val path = Path()
        for (m in 0 until k.toInt()) {
            val mid = m * unit
            if (m == 0) {
                path.addPath(piece(0f, a / 2))
                path.addPath(piece(total - a / 2, total))
            } else {
                path.addPath(piece(mid - a / 2, mid + a / 2))
            }
        }
        path.fillType = Path.FillType.EVEN_ODD
        cv.drawPath(path, paint(col))
    }

    private fun paint(col: Int) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = col
            style = Paint.Style.FILL
        }
}

/**
 * The active-insulin shape in the card's main slot (docs/50 "The active-insulin shape"; PumpShape.swift the same): the
 * drop or the cookie filled by active insulin on the log curve, the point / ruffle for what goes in now, the number and
 * the rate under it, every state of docs/50's table. Every colour opaque ([PumpInks]), every border the band.
 */
internal object PumpShape {
    /** The band's width: max(2.2 dp, 0.13 r), the same for every border, the dashes' ring half of it. */
    fun bandWidth(
        r: Float,
        d: Float,
    ) = max(2.2f * d, r * 0.13f)

    /** The words of [face] in an outline whose text circle is [tr] wide (radius) and whose border [bw]; and the radius left. */
    fun words(
        face: PumpFace,
        tr: Float,
        bw: Float,
        d: Float,
    ): Pair<PumpWords.Fit, Float> {
        val ring = face.border == PumpFace.Border.RING
        val r =
            max(
                tr * 0.5f,
                tr -
                    if (ring) {
                        bw * 1.95f
                    } else if (face.banded) {
                        bw * 1.15f
                    } else {
                        0f
                    },
            )
        val isWord = face.underKind == PumpFace.Under.WORD
        val fit =
            PumpWords.fit(
                r = r,
                margin = r * PumpWords.margin(face.border),
                gapMin = 1.8f * d,
                number = PumpWords.text(face.main, heavy = true),
                under =
                    face.under?.let {
                        val text = PumpWords.text(it, heavy = false)
                        PumpWords.Line(
                            text,
                            target = r * if (ring) PumpWords.RING_LINE else min(PumpWords.LINE, PumpWords.LINE_WIDTH / text.width),
                            floor = (if (isWord) 4 else 7) * d,
                            drop = !isWord || ring,
                        )
                    },
                icon = face.icon != null,
            )
        return fit to r
    }

    /** Draws [face] (its inks [k]) centred on ([cx], [cy]) at radius [r]; returns what it wrote, for the layout report. */
    fun draw(
        cv: Canvas,
        face: PumpFace,
        k: PumpInks,
        cx: Float,
        cy: Float,
        r: Float,
        d: Float,
    ): String {
        val (pts, tc, tr) = PumpOutline.of(face, cx, cy, r)
        val shape = PumpOutline.path(pts)
        val bw = bandWidth(r, d)
        val band = PumpBand(pts, bw)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = k.fill.argb }
        // 1. the body; every border is the band, on the edge
        when (face.border) {
            PumpFace.Border.BAND, PumpFace.Border.FADE -> {
                cv.drawPath(shape, fill)
                band.fill(cv, k.band.argb)
            }

            PumpFace.Border.DASHED -> {
                // one dashed ring half the band wide on the silhouette: the shape in the gaps' grey, the inside in the
                // fill's, then the dashes
                val thin = PumpBand(pts, bw / 2)
                cv.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = k.gap.argb })
                cv.drawPath(PumpOutline.path(thin.inner), fill)
                thin.dashes(cv, bw, k.band.argb)
            }

            PumpFace.Border.RING -> {
                // the fill keeps clear of the ring by a band and a gap (everything that near the edge erased in its layer)
                val box = PumpOutline.bounds(pts).apply { inset(-2f, -2f) }
                val layer = cv.saveLayer(box, null)
                cv.drawPath(shape, fill)
                cv.drawPath(
                    shape,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 2 * bw * 1.55f
                        strokeJoin = Paint.Join.ROUND
                        color = Color.BLACK
                        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                    },
                )
                cv.restoreToCount(layer)
                band.fill(cv, k.band.argb)
                band.run(cv, face.ring ?: 0.0, bw, k.progress.argb)
            }

            PumpFace.Border.NONE -> {
                cv.drawPath(shape, fill)
            }
        }
        // 2. the words, as large as the outline's circle lets them ([PumpWords]): the number, one line under it, an icon
        // over it on the shape alone
        val (w, rr) = words(face, tr, bw, d)
        val yNum = tc.y + w.baseline
        val num =
            PumpWords.font(w.number, heavy = true).apply {
                color = k.ink.argb
                textAlign = Paint.Align.CENTER
            }
        cv.drawText(face.main, tc.x, yNum, num)
        if (face.strike) {
            val xr = Rect()
            num.getTextBounds("x", 0, 1, xr)
            val half = num.measureText(face.main) / 2
            val sy = yNum - xr.height() * 0.55f
            cv.drawLine(
                tc.x - half,
                sy,
                tc.x + half,
                sy,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = k.ink.argb
                    strokeWidth = max(1.5f * d, w.number * 0.06f)
                },
            )
        }
        val under = face.under?.takeIf { w.under > 0 }
        under?.let {
            val line =
                PumpWords.font(w.under, heavy = false).apply {
                    color = k.under.argb
                    textAlign = Paint.Align.CENTER
                }
            cv.drawText(it, tc.x, tc.y + w.underBaseline, line)
        }
        face.icon?.let {
            val h = rr * PumpWords.ICON / 2
            PumpIcons.draw(cv, it, RectF(tc.x - h, tc.y + w.icon - h, tc.x + h, tc.y + w.icon + h), k.icon.argb)
        }
        return listOfNotNull(face.main, under).joinToString(" ")
    }
}

/**
 * The words on the shape, as large as its text circle lets them (contracts/graph/pump/shape.json `fit`, README.md "The
 * words on the shape"; the Mac's `PumpWords` the same): the number, at most one line under it, a state's icon over it,
 * every corner a margin clear of the circle.
 */
internal object PumpWords {
    /** The line's size and a bolus's ring's, × the circle's radius; the icon's, and the gap between two rows. */
    const val LINE = 0.44f
    const val RING_LINE = 0.56f
    const val ICON = 0.56f
    private const val GAP = 0.13f

    /** The line at most this wide, × the radius: a long word ("22m ago") leaves the widest part to the number. */
    const val LINE_WIDTH = 1.5f

    /** The number at most this large with a line under it, and alone. */
    private const val MOST = 1.18f
    private const val MOST_ALONE = 1.35f

    /** What a glyph's round corners leave free of its box's corners, × its height. */
    private const val CORNER = 0.16f

    /** The line under the number keeps this far (of the radius) from the number's decimal comma. */
    private const val CLEAR = 0.05f

    /** How far a round digit hangs under its baseline at 100 px: not a comma. */
    private const val OVERSHOOT = 2

    /**
     * The line at most this share of the number, so the number stays the main one; at its least size, the number at least
     * [NUMBER_OF_LINE] times it, else the line goes (a state's word stays: it says why the number is grey).
     */
    private const val LINE_OF_NUMBER = 0.62f
    private const val NUMBER_OF_LINE = 1.2f

    /** The margin to the circle, × its radius: the fill's edge needs air; a band is an edge of its own, a bolus's ring most. */
    fun margin(b: PumpFace.Border): Float =
        when (b) {
            PumpFace.Border.NONE -> 0.16f
            PumpFace.Border.BAND, PumpFace.Border.FADE, PumpFace.Border.DASHED -> 0.09f
            PumpFace.Border.RING -> 0.07f
        }

    private val heavy: Typeface = Typeface.create(Typeface.DEFAULT, 800, false)
    private val bold: Typeface = Typeface.create(Typeface.DEFAULT, 700, false)

    fun font(
        size: Float,
        heavy: Boolean,
    ) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = if (heavy) this@PumpWords.heavy else bold
        textSize = size
    }

    /** A text's width, its cap height and what hangs under its baseline (a decimal comma), in em. */
    data class Text(
        val width: Float,
        val cap: Float,
        val descent: Float = 0f,
    )

    /** [s] measured with every digit as wide as a 0, so a size never moves with the digits. */
    fun text(
        s: String,
        heavy: Boolean,
    ): Text {
        val p = font(100f, heavy)
        val r = Rect()
        p.getTextBounds("H", 0, 1, r)
        val cap = r.height() / 100f
        p.getTextBounds(s, 0, s.length, r)
        // a digit's own overshoot doesn't count
        val descent = max(0, r.bottom - OVERSHOOT) / 100f
        return Text(p.measureText(s.map { if (it.isDigit()) '0' else it }.joinToString("")) / 100 - 0.06f, cap, descent)
    }

    data class Line(
        val text: Text,
        val target: Float,
        val floor: Float,
        val drop: Boolean,
    )

    /** The sizes (the line's 0: none), and the baselines and the icon's centre from the circle's centre (y-down). */
    data class Fit(
        val number: Float,
        val baseline: Float,
        val under: Float,
        val underBaseline: Float,
        val icon: Float,
    )

    fun fit(
        r: Float,
        margin: Float,
        gapMin: Float,
        number: Text,
        under: Line?,
        icon: Boolean,
    ): Fit {
        val rho = r - margin
        val gap = max(gapMin, GAP * r)
        val ih = if (icon) ICON * r else 0f

        /** The rows at these sizes centred in the range they fit in, null when they don't. */
        fun place(
            n: Float,
            u: Float,
        ): Fit? {
            var lo = Float.NEGATIVE_INFINITY
            var hi = Float.POSITIVE_INFINITY
            var y = 0f

            fun row(
                half: Float,
                h: Float,
            ): Boolean {
                val c = h * CORNER
                for ((px, py) in arrayOf(half - c to y, half to y + c, half to y + h - c, half - c to y + h)) {
                    if (px > rho) return false
                    val q = sqrt(rho * rho - px * px)
                    lo = max(lo, -q - py)
                    hi = min(hi, q - py)
                }
                y += h
                return true
            }
            if (icon) {
                if (!row(ih / 2, ih)) return null
                y += gap
            }
            if (!row(n * number.width / 2, n * number.cap)) return null
            val base = y
            if (u > 0 && under != null) {
                y += max(gap, n * number.descent + CLEAR * r)
                if (!row(u * under.text.width / 2, u * under.text.cap)) return null
            }
            if (lo > hi) return null
            val top = (lo + hi) / 2
            return Fit(n, top + base, u, if (u > 0) top + y else 0f, top + ih / 2)
        }

        /** The largest number over a line of [u]. */
        fun largest(u: Float): Fit? {
            var a = 0.3f * r
            var b = (if (u > 0) MOST else MOST_ALONE) * r
            place(b, u)?.let { return it }
            var best = place(a, u) ?: return null
            repeat(20) {
                val m = (a + b) / 2
                val f = place(m, u)
                if (f != null) {
                    a = m
                    best = f
                } else {
                    b = m
                }
            }
            return best
        }
        if (under != null) {
            val top = max(under.target, under.floor)
            for (k in 0 until 34) {
                val u = max(under.floor, top * (1 - 0.03f * k))
                val last = u <= under.floor
                val f = largest(u)
                val least = last && (!under.drop || (f != null && f.number >= NUMBER_OF_LINE * u))
                if (f != null && (f.number * LINE_OF_NUMBER >= u || least)) return f
                if (last) break
            }
        }
        return largest(0f) ?: Fit(0.3f * r, 0.15f * r * number.cap, 0f, 0f, 0f)
    }
}

/**
 * The states' icons on the shape alone (Material Symbols Rounded, filled, Apache 2.0; viewBox 0 -960 960 960; the
 * Mac's `PumpIcons` the same): ❙❙ paused, the half-shield limited, the hand manual, the rocket more insulin, the runner
 * less insulin, the moon sleep. Drawn by their ink, fitted to the box.
 */
internal object PumpIcons {
    private val PATHS =
        mapOf(
            OverrideKind.Paused to
                "M640-200q-33 0-56.5-23.5T560-280v-400q0-33 23.5-56.5T640-760q33 0 56.5 23.5T720-680v400q0 33-23.5 56.5T640-200Zm-320 0q-33 0-56.5-23.5T240-280v-400q0-33 23.5-56.5T320-760q33 0 56.5 23.5T400-680v400q0 33-23.5 56.5T320-200Z",
            OverrideKind.Limited to
                "M480-84q-7 0-13-1t-12-3q-135-45-215-166.5T160-516v-189q0-25 14.5-45t37.5-29l240-90q14-5 28-5t28 5l240 90q23 9 37.5 29t14.5 45v189q0 140-80 261.5T505-88q-6 2-12 3t-13 1Zm0-80q104-33 172-132t68-220v-189l-240-90-240 90v189q0 121 68 220t172 132ZM480-164V-795l-240 90v189q0 121 68 220t172 132Z",
            OverrideKind.Manual to
                "M500-40q-142 0-241-99t-99-241v-380q0-17 11.5-28.5T200-800q17 0 28.5 11.5T240-760v240h80v-320q0-17 11.5-28.5T360-880q17 0 28.5 11.5T400-840v320h80v-360q0-17 11.5-28.5T520-920q17 0 28.5 11.5T560-880v360h80v-280q0-17 11.5-28.5T680-840q17 0 28.5 11.5T720-800v230q-29 21-44.5 53T660-450v50h-50q-63 0-106.5 43.5T460-250v50q0 13 8.5 21.5T490-170q13 0 21.5-8.5T520-200v-50q0-38 26-64t64-26h70q17 0 28.5-11.5T720-380v-70q0-38 26-64t64-26q13 0 21.5 8.5T840-510v130q0 142-99 241T500-40Z",
            OverrideKind.More to
                "M245-474q26-66 62.5-127T390-716l-52-11q-20-4-39 2t-33 20L140-579q-15 15-11.5 36t23.5 29l93 40Zm588-390q-106-5-201.5 41T461-702q-48 48-84.5 104T313-480q-5 13-5 26.5t10 23.5l125 125q10 10 23.5 10t26.5-5q62-27 118-63.5T715-448q75-75 121-170.5T877-820q0-8-4-16t-10-14q-6-6-14-10t-16-4ZM579-566q-23-23-23-56.5t23-56.5q23-23 56.5-23t56.5 23q23 23 23 56.5T692-566q-23 23-56.5 23T579-566Zm-92 334 40 93q8 20 29 24t36-11l126-126q14-14 20-33.5t2-39.5l-10-52q-55 46-115.5 82.5T487-232Zm-325-86q35-35 85-35.5t85 34.5q35 35 35 85t-35 85q-48 48-113.5 57T87-74q9-66 18.5-131.5T162-318Z",
            OverrideKind.Less to
                "M520-80v-200l-84-80-31 138q-4 16-17.5 24.5T358-192l-198-40q-17-3-26-17t-6-31q3-17 17-26.5t31-5.5l152 32 64-324-72 28v96q0 17-11.5 28.5T280-440q-17 0-28.5-11.5T240-480v-122q0-12 6.5-21.5T264-638l134-58q35-15 51.5-19.5T480-720q21 0 39 11t29 29l40 64q21 34 54.5 59t77.5 33q17 3 28.5 15t11.5 29q0 17-11.5 28t-27.5 9q-54-8-101-33.5T540-540l-24 120 72 68q6 6 9 13.5t3 15.5v243q0 17-11.5 28.5T560-40q-17 0-28.5-11.5T520-80Zm20-660q-33 0-56.5-23.5T460-820q0-33 23.5-56.5T540-900q33 0 56.5 23.5T620-820q0 33-23.5 56.5T540-740Z",
            OverrideKind.Sleep to
                "M524-40q-84 0-157.5-32t-128-86.5Q184-213 152-286.5T120-444q0-128 72-232t193-146q22-8 41 5.5t18 36.5q-3 85 27 162t90 137q60 60 137 90t162 27q26-1 38.5 17.5T903-305q-44 120-147.5 192.5T524-40Z",
        )

    private val cache = HashMap<OverrideKind, Path>()

    private fun path(k: OverrideKind): Path? =
        synchronized(cache) {
            cache[k] ?: PATHS[k]?.let { d ->
                PathParser.createPathFromPathData(d).apply { fillType = Path.FillType.EVEN_ODD }.also { cache[k] = it }
            }
        }

    /** [k]'s icon, its ink fitted to [box] (the larger side) and centred in it, even-odd (the half-shield's hole). */
    fun draw(
        cv: Canvas,
        k: OverrideKind,
        box: RectF,
        color: Int,
    ) {
        val p = path(k) ?: return
        val ink = RectF()
        p.computeBounds(ink)
        val s = min(box.width(), box.height()) / max(max(ink.width(), ink.height()), 1f)
        cv.save()
        cv.translate(box.centerX() - ink.centerX() * s, box.centerY() - ink.centerY() * s)
        cv.scale(s, s)
        cv.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        cv.restore()
    }
}
