// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source.flow

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.flow.FlowNow
import app.mauri.sukrara.core.model.flow.FlowPlace
import app.mauri.sukrara.core.model.flow.FlowPlan
import app.mauri.sukrara.core.model.flow.FlowPoint
import app.mauri.sukrara.core.model.flow.FlowRun
import app.mauri.sukrara.core.model.flow.FlowTrack
import app.mauri.sukrara.core.model.flow.FlowVia
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The map's colours and signs. */
internal class FlowLook(
    val strong: Boolean,
    val ink: Color,
    val words: Color,
    val faint: Color,
    val broken: Color,
    val onBroken: Color,
    val held: Color,
    val onHeld: Color,
    val drop: Color,
    val ground: Color,
    val bluetooth: Painter,
    val phone: Painter,
    val network: Painter,
    val internet: Painter,
    val linkOff: Painter,
    val hidden: Painter,
) {
    fun signs(via: FlowVia): List<Painter> =
        when (via) {
            FlowVia.Bluetooth -> listOf(bluetooth)
            FlowVia.Phone -> listOf(phone)
            FlowVia.Network -> listOf(network)
            FlowVia.Internet -> listOf(internet)
            FlowVia.Either -> listOf(bluetooth, internet)
        }
}

/**
 * The map between two states: [from] the one before, [to] the one now, [change] how far (0 to 1), [clock] the ms since
 * the drop left. What stands in both slides; a new way is drawn from its start, a break runs red up to the broken link,
 * a repair goes on from where it had broken. Then the drop runs, on opening everywhere, after a change only where
 * something new goes through.
 */
internal class FlowMotion(
    private val from: FlowPlan,
    val to: FlowPlan,
    private val change: () -> Float,
    private val clock: () -> Float,
    private val running: () -> Boolean = { true },
    /** A comparison's own drop: the way it is in + the part of it behind it, null = it waits in a stop. */
    private val lane: (() -> Float?)? = null,
    private val landed: (() -> Float)? = null,
) {
    constructor(
        from: FlowPlan,
        to: FlowPlan,
        change: Float,
        clock: Float,
        lane: (() -> Float?)? = null,
        landed: (() -> Float)? = null,
    ) : this(from, to, { change.coerceIn(0f, 1f) }, { clock }, { lane == null }, lane, landed)

    private val moved = from !== to
    private val runs: List<FlowRun> =
        to.runs().let { all ->
            if (!moved) return@let all
            val news =
                all.filter { r ->
                    to.tracks[r.track].let {
                        it.way.now == FlowNow.Works &&
                            !old(it).let { o -> o != null && o.way.now == FlowNow.Works && !o.faint }
                    }
                }
            val first = news.minOfOrNull { it.start } ?: 0.0
            news.map { it.copy(start = it.start - first, end = it.end - first) }
        }
    private val lands: Double? =
        runs
            .filter {
                to.tracks[it.track].way.let { w ->
                    w.to == FlowPlace.Sukrara && w.now == FlowNow.Works
                }
            }.minOfOrNull { it.end }

    /** When the last drop has stopped, ms. */
    val end: Float = maxOf(runs.maxOfOrNull { it.end } ?: 0.0, (lands ?: -POP_MS.toDouble()) + POP_MS).toFloat()

    /** Not clamped: the spring may go a little past the place and come back. */
    private val t: Float get() = if (moved) change() else 1f

    val height: Double get() = from.height + (to.height - from.height) * t.coerceIn(0f, 1f)

    val pop: Float get() = landed?.invoke() ?: if (lands != null && running()) bump(clock() - lands.toFloat()) else 0f

    private fun old(track: FlowTrack): FlowTrack? = from.tracks.firstOrNull { it.way.from == track.way.from && it.way.to == track.way.to }

    private fun before(place: FlowPlace) = from.spots.firstOrNull { it.stop.place == place }

    /** How far [place] still is from where it goes, dp. */
    fun shift(place: FlowPlace): Pair<Float, Float> {
        val a = before(place)?.at ?: return 0f to 0f
        val b = to.spots.first { it.stop.place == place }.at
        val left = 1 - t
        return ((a.x - b.x) * left).toFloat() to ((a.y - b.y) * left).toFloat()
    }

    /** A new stop fades in. */
    fun shown(place: FlowPlace): Float = if (before(place) != null) 1f else t.coerceIn(0f, 1f)

    /** One way as it is now. */
    class Piece(
        val track: FlowTrack,
        val was: FlowTrack?,
        val points: List<FlowPoint>,
        val part: Float,
    )

    fun pieces(): List<Piece> {
        val k = t
        return to.tracks.map { n ->
            val o = old(n)
            val points =
                if (o == null || k == 1f) {
                    n.points
                } else {
                    n.points.mapIndexed { i, p ->
                        val q = o.points[(i.toFloat() * o.points.lastIndex / n.points.lastIndex).roundToInt()]
                        q + (p - q) * k.toDouble()
                    }
                }
            Piece(n, o, points, if (moved) k.coerceIn(0f, 1f) else 1f)
        }
    }

    /** The ways that are gone, fading: the track and how much of it is left. */
    fun gone(): List<Pair<FlowTrack, Float>> {
        if (!moved || t >= 1f) return emptyList()
        return from.tracks.filter { o -> to.tracks.none { it.way.from == o.way.from && it.way.to == o.way.to } }.map {
            it to
                1 - t.coerceIn(0f, 1f)
        }
    }

    /** Where the drops are now. */
    fun drops(): List<FlowPoint> {
        lane?.invoke()?.let { at ->
            val way = at.toInt().coerceIn(0, to.tracks.lastIndex)
            return listOf(along(to.tracks[way].points, (at - way).coerceIn(0f, 1f), to.tracks[way].points.lastIndex))
        }
        if (!running()) return emptyList()
        val now = clock()
        return runs.filter { now >= it.start && now < it.end }.map { r ->
            along(to.tracks[r.track].points, ((now - r.start) / (r.end - r.start)).toFloat(), r.until)
        }
    }

    /** The place [part] of the way to the point [until], slower at its ends. */
    private fun along(
        p: List<FlowPoint>,
        part: Float,
        until: Int,
    ): FlowPoint {
        val at = part * part * (3 - 2 * part) * until.toDouble()
        val i = at.toInt().coerceAtMost(p.lastIndex - 1)
        return p[i] + (p[i + 1] - p[i]) * (at - i)
    }
}

/** The ways, faint ones first, so one that works stays on top where two meet; then discs, signs and the drops. */
internal fun DrawScope.drawFlow(
    m: FlowMotion,
    look: FlowLook,
) {
    for ((track, left) in m.gone()) {
        line(track.points, look.faint.copy(alpha = look.faint.alpha * left), THIN, track.way.via.dashed)
    }
    val pieces =
        m.pieces().sortedBy {
            if (it.track.faint) {
                0
            } else if (it.track.way.now == FlowNow.Works) {
                2
            } else {
                1
            }
        }
    for (p in pieces) way(p, look)
    for (p in pieces) {
        disc(p, look)
        signs(p, look)
    }
    for (d in m.drops()) drawCircle(look.drop, 4.dp.toPx(), d.px(this))
}

private const val WHOLE = 2f
private const val THIN = 1.25f

private fun DrawScope.way(
    p: FlowMotion.Piece,
    look: FlowLook,
) {
    val w = p.track.way
    val last = p.points.lastIndex
    val was = p.was
    if (p.track.faint || w.now == FlowNow.Works) {
        val dashed = w.via.dashed
        val color = if (p.track.faint) look.faint else look.ink
        val thick = if (p.track.faint) THIN else WHOLE
        // drawn on from where it had stopped, or from its start when it is new
        val start =
            when {
                was == null -> 0
                !p.track.faint && was.faint -> 0
                !p.track.faint && was.way.now != FlowNow.Works -> (was.cut.toFloat() / was.points.lastIndex * last).roundToInt()
                else -> last
            }
        val tip = (start + (last - start) * p.part).roundToInt().coerceIn(1, last)
        if (tip < last && was != null) line(p.points, look.faint, THIN, dashed)
        if (tip > 1) line(p.points.subList(0, tip + 1), color, thick, dashed)
        head(p.points, tip, color, thick)
        return
    }
    val cut = p.track.cut
    if (w.now == FlowNow.Broken) {
        line(p.points.subList(cut, last + 1), look.faint, THIN, false)
        head(p.points, last, look.faint, THIN)
        val fresh = was != null && was.way.now == FlowNow.Works && !was.faint
        val red = if (fresh) (cut * p.part).roundToInt().coerceAtLeast(1) else cut
        if (red < cut) line(p.points.subList(red, cut + 1), look.ink, WHOLE, w.via.dashed)
        line(p.points.subList(0, red + 1), look.broken, WHOLE, false)
    } else {
        line(p.points.subList(0, cut + 1), look.ink, WHOLE, w.via.dashed)
    }
}

private fun DrawScope.line(
    points: List<FlowPoint>,
    color: Color,
    width: Float,
    dashed: Boolean,
) {
    if (points.size < 2) return
    val path = Path()
    points.forEachIndexed { i, q -> q.px(this).let { if (i == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
    val dash = if (dashed) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.5.dp.toPx())) else null
    drawPath(path, color, style = Stroke(width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dash))
}

/** The arrow's head at the point [tip], along the last dp of the way. */
private fun DrawScope.head(
    points: List<FlowPoint>,
    tip: Int,
    color: Color,
    width: Float,
) {
    // a way just begun has no direction yet
    if (tip < 4) return
    val e = points[tip]
    val d = e - points[(tip - 5).coerceAtLeast(0)]
    val at = atan2(d.y, d.x)
    for (side in listOf(HEAD, -HEAD)) {
        val q = FlowPoint(e.x + cos(at + side) * 6.4, e.y + sin(at + side) * 6.4)
        drawLine(color, q.px(this), e.px(this), width.dp.toPx(), StrokeCap.Round)
    }
}

/** 135 degrees, in radians: back from the tip. */
private const val HEAD = 2.36

private fun DrawScope.disc(
    p: FlowMotion.Piece,
    look: FlowLook,
) {
    val now = p.track.way.now
    val was = p.was
    val stopped = !p.track.faint && (now == FlowNow.Broken || now == FlowNow.Held)
    val stood = was != null && !was.faint && (was.way.now == FlowNow.Broken || was.way.now == FlowNow.Held)
    val broken = if (stopped) now == FlowNow.Broken else was?.way?.now == FlowNow.Broken
    val at =
        if (stopped) {
            p.points[p.track.cut]
        } else if (stood) {
            was!!.points[was.cut]
        } else {
            return
        }
    // it pops once the red has come to it, and shrinks away when the way goes on
    val size =
        if (stopped &&
            stood
        ) {
            1f
        } else if (stopped) {
            ((p.part - 0.6f) / 0.4f).coerceIn(0f, 1f)
        } else {
            (1 - p.part / 0.4f).coerceIn(0f, 1f)
        }
    if (size <= 0f) return
    val r = ((if (stopped) p.track.disc else was!!.disc) / 2 * size).toFloat()
    val c = at.px(this)
    drawCircle(look.ground, (r + 1.5f).dp.toPx(), c)
    drawCircle(if (broken) look.broken else look.held, r.dp.toPx(), c)
    glyph(if (broken) look.linkOff else look.hidden, c, r * 1.4f, if (broken) look.onBroken else look.onHeld)
}

private fun DrawScope.signs(
    p: FlowMotion.Piece,
    look: FlowLook,
) {
    val at = p.track.sign ?: return
    val was = p.was?.sign
    // a sign goes with its way; one that had none fades in
    val here = if (was == null) at else was + (at - was) * p.part.toDouble()
    val color = if (was == null && p.was !== p.track) look.ink.copy(alpha = look.ink.alpha * p.part) else look.ink
    val signs = look.signs(p.track.way.via)
    signs.forEachIndexed { i, s ->
        glyph(s, (here + FlowPoint((i - (signs.size - 1) / 2.0) * 14, 0.0)).px(this), 12f, color)
    }
}

/** [painter], [side] dp wide, with its middle at [c]. */
private fun DrawScope.glyph(
    painter: Painter,
    c: Offset,
    side: Float,
    color: Color,
) {
    val px = side.dp.toPx()
    translate(c.x - px / 2, c.y - px / 2) { with(painter) { draw(Size(px, px), colorFilter = ColorFilter.tint(color)) } }
}

private fun FlowPoint.px(scope: DrawScope) = with(scope) { Offset(x.toFloat().dp.toPx(), y.toFloat().dp.toPx()) }
