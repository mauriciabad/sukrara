// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.flow

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** A point of the map, in dp (pt on the Mac) from its top left. */
data class FlowPoint(
    val x: Double,
    val y: Double,
) {
    operator fun plus(o: FlowPoint) = FlowPoint(x + o.x, y + o.y)

    operator fun minus(o: FlowPoint) = FlowPoint(x - o.x, y - o.y)

    operator fun times(k: Double) = FlowPoint(x * k, y * k)

    val length: Double get() = hypot(x, y)

    internal val swapped get() = FlowPoint(y, x)
}

/** A stop in its place: the middle of its circle and its radius. */
data class FlowSpot(
    val stop: FlowStop,
    val at: FlowPoint,
    val radius: Double,
)

/** One line of a name or a note: [x] is its middle, or its start when [start]; [y] its top. */
data class FlowText(
    val place: FlowPlace,
    val text: String,
    val x: Double,
    val y: Double,
    val start: Boolean,
    /** A note ([FlowStop.note]), under the name. */
    val note: Boolean,
)

/**
 * A way to draw: its [points] (evenly apart, the last one is the arrow's tip), the middle of its [sign] (null = no room),
 * and where the disc of a broken or held way stands: the point [cut], [disc] wide.
 */
data class FlowTrack(
    val way: FlowWay,
    val faint: Boolean,
    val points: List<FlowPoint>,
    val cut: Int,
    val disc: Double,
    val sign: FlowPoint?,
) {
    val length: Double get() = lengthOf(points)
}

/** The drop's run through one way, each time it leaves: from [start] to [end] (ms), as far as the point [until]. */
data class FlowRun(
    val track: Int,
    val start: Double,
    val end: Double,
    val until: Int,
)

/** Everything to draw, in dp. [textScale]: the names are this much of their size, so that the longest word fits. */
data class FlowPlan(
    val width: Double,
    val height: Double,
    val turned: Boolean,
    val textScale: Double,
    val lineHeight: Double,
    val spots: List<FlowSpot>,
    val texts: List<FlowText>,
    val tracks: List<FlowTrack>,
) {
    /**
     * One reading leaves each device and goes the whole way as one drop, each way at its own pace ([FlowBeat.took]): it goes
     * into a stop and comes out of it after the time it takes to cross it ([crossing]), splits where the ways fork, waits
     * for no other and stops where nothing goes on. [waits]: a comparison's drop stays that much longer (ms) in a stop. The
     * first to reach Sukrara makes it pop ([FlowPlace.Sukrara] at the returned run's end).
     */
    fun runs(waits: Map<FlowPlace, Double> = emptyMap()): List<FlowRun> {
        // when it leaves each stop
        val leaves = HashMap<FlowPlace, Double>()
        for (s in spots) {
            if (s.stop.place.kind == FlowKind.Device && !s.stop.grey &&
                tracks.none { it.way.to == s.stop.place }
            ) {
                leaves[s.stop.place] = 0.0
            }
        }
        val out = ArrayList<FlowRun>()
        val left = tracks.indices.filterTo(ArrayList()) { !tracks[it].faint }
        while (true) {
            val next = left.filter { tracks[it].way.from in leaves }.minByOrNull { leaves.getValue(tracks[it].way.from) } ?: break
            left.remove(next)
            val t = tracks[next]
            val start = leaves.getValue(t.way.from)
            val through = t.way.now == FlowNow.Works
            val until = if (through) t.points.lastIndex else t.cut
            val end = start + FlowBeat.took(t.way.via, t.length * until / t.points.lastIndex)
            out += FlowRun(next, start, end, until)
            if (through) {
                val to = t.way.to
                leaves[to] = min(leaves[to] ?: Double.MAX_VALUE, end + crossing(t) + (waits[to] ?: 0.0))
            }
        }
        return out
    }

    /**
     * The time inside the stop [into] leads to, ms: from its tip to as far on the other side, half at the pace it came with
     * and half at the pace it leaves with. A fork has one time, at its ways' mean pace, so that they start together.
     */
    private fun crossing(into: FlowTrack): Double {
        val on = tracks.filter { !it.faint && it.way.from == into.way.to }.map { FlowBeat.pace(it.way.via) }
        if (on.isEmpty()) return 0.0
        val half = (spots.first { it.stop.place == into.way.to }.at - into.points.last()).length
        return half * (FlowBeat.pace(into.way.via) + on.average())
    }
}

/**
 * How often the drops leave, and how fast they go (#363; contracts/sources/flow.json `beat` and `pace`, the Mac's the same): every [EVERY_MS], so the maps
 * of one page move together and rest together. The rest is long enough to read a row's title and its line under it (about
 * 15 words) with nothing moving beside them, and a run longer than usual keeps [REST_MS] of it.
 *
 * Within one phone a drop is fastest, over the internet slowest, and over the air nearby (Bluetooth, Wi-Fi) in between: a
 * hop to the next device, with no server in it. What may go over the internet is dashed as it, and as slow.
 */
object FlowBeat {
    const val EVERY_MS = 9_000L
    const val REST_MS = 4_000L

    /** The still time after drops that ran for [ran] ms. */
    fun rest(ran: Float): Long = max(EVERY_MS - ran.toLong(), REST_MS)

    /** The ms for each dp of a way. */
    fun pace(via: FlowVia): Double =
        when (via) {
            FlowVia.Phone -> 4.0
            FlowVia.Bluetooth, FlowVia.Network -> 8.0
            FlowVia.Internet, FlowVia.Either -> 16.0
        }

    /** No way is gone in a blink, and none holds the round up. */
    const val SHORTEST_MS = 120.0
    const val LONGEST_MS = 1_800.0

    /** How long a drop takes for [length] dp of a way that goes by [via], ms. */
    fun took(
        via: FlowVia,
        length: Double,
    ): Double = (pace(via) * length).coerceIn(SHORTEST_MS, LONGEST_MS)
}

/** How wide a text is at full size, and how high a line is (dp, at the person's text size). */
interface FlowInk {
    val lineHeight: Double

    fun width(text: String): Double
}

/**
 * Where everything of a [FlowPicture] stands (#315; the Mac's the same, number for number:
 * contracts/sources/flow-layout.json): from the stops and the ways alone, so no setup says where anything goes.
 *
 * Left to right, the devices first. Every way is one stroke from the middle of a circle to the middle of the next, seen
 * only between them. The long way is the lowest. What hears the same sensor as Sukrara stands in its column. When a
 * name doesn't fit at the person's text size, the same map turns: top to bottom, the names beside, at full size.
 */
object FlowLayout {
    const val STOP = 16.0
    const val SUKRARA = 19.0

    /** From a circle to its ways and its name. */
    const val GAP = 3.0

    /** The room before a column where a way changes height, against a level one. */
    private const val WIDE = 1.15

    /** The most room between two columns. */
    private const val FAR = 104.0

    /** Two ways that part and meet again bow this much to each side of the line between. */
    private const val BOW = 20.0

    /** Two rows stand this much over and under the middle. */
    private const val ROW = 22.0

    /** Three stops in one column, one under another. */
    private const val THREE = 42.0

    /** From Sukrara down to what hears the same sensor, with a line of Sukrara's name between them. */
    private fun under(lineHeight: Double) = max(58.0, 42 + lineHeight)

    /** What only listens stands at least this far along from its sensor. */
    private const val NEAR = 18.0

    /** Names shrink to this much at most; then the map turns. */
    private const val SMALLEST = 0.78

    /** The first and the last circle stand this far from the edge. */
    private const val EDGE = 24.0

    /** A row of the turned map. */
    private const val TALL = 52.0

    fun of(
        picture: FlowPicture,
        width: Double,
        ink: FlowInk,
        words: (FlowName) -> String,
    ): FlowPlan {
        val m = Graph(picture, words)
        return level(m, width, ink) ?: turned(Graph(picture, words), width, ink)
    }

    // MARK: the graph

    /** A stop being placed: its column and, in the end, its place. */
    private class Put(
        val s: FlowStop,
        val name: String,
        val note: String?,
    ) {
        val place = s.place
        val r = if (place == FlowPlace.Sukrara) SUKRARA else STOP
        var col = 0
        var x = 0.0
        var y = 0.0

        /** Its name stands over it: what is over the middle, so the ways stay free. */
        var above = false

        /** Its name stands at its right: the middle one of three. */
        var beside = false
        var lines = listOf<String>()
        var notes = listOf<String>()
        val rows get() = lines.size + notes.size
        val at get() = FlowPoint(x, y)
    }

    private class Leg(
        val w: FlowWay,
        val a: Put,
        val b: Put,
        val faint: Boolean,
    )

    /** Two ways from one stop to another: the direct one, the long one, and the one through the stops [on] it. */
    private class Twin(
        val from: Put,
        val to: Put,
        val direct: Leg,
        val on: List<Put>,
    ) {
        operator fun contains(l: Leg) = l !== direct && (l.a === from || l.a in on) && (l.b === to || l.b in on)
    }

    private class Graph(
        picture: FlowPicture,
        words: (FlowName) -> String,
    ) {
        val puts = picture.stops.map { Put(it, words(it.name), it.note?.let { n -> words(FlowName(n)) }) }
        val legs =
            picture.ways.map { w ->
                Leg(w, puts.first { it.place == w.from }, puts.first { it.place == w.to }, picture.faint(w))
            }
        val sukrara = puts.first { it.place == FlowPlace.Sukrara }

        /** What Sukrara sends to. */
        val outs = legs.filter { it.a === sukrara }.map { it.b }

        fun into(p: Put) = legs.filter { it.b === p }

        fun out(p: Put) = legs.filter { it.a === p }

        private fun after(p: Put): Set<Put> = out(p).flatMap { after(it.b) + it.b }.toSet()

        /** What gets the data and sends none on: the Dexcom app, a pump that only hears the sensor. */
        val ends = puts.filter { it !== sukrara && it !in outs && into(it).isNotEmpty() && out(it).isEmpty() }

        private val starts = puts.filter { into(it).isEmpty() && out(it).isNotEmpty() }

        /** The one sensor of two ways that both pass other stops before they meet in Sukrara: neither is the straight one. */
        val fork: Put?

        /** Two ways that start apart, or part at the [fork]: the upper one, and the lower one. */
        val upper: List<Put>
        val lower: List<Put>

        /** The sensor, when what hears it stands in Sukrara's own column, one step away: they fan out of it. */
        val fan: Put?

        val twin: Twin?

        init {
            fork =
                starts.singleOrNull()?.takeIf { s ->
                    out(s).size == 2 && out(s).all { it.b !== sukrara && sukrara in after(it.b) } &&
                        out(s).none { l -> out(s).any { it.b in after(l.b) } }
                }
            val heads = if (starts.size == 2) starts else fork?.let { f -> out(f).map { it.b } }
            val own =
                heads?.map { p -> listOf(p) + after(p).filter { q -> q !in after(heads.first { it !== p }) && q !in ends } }
                    ?: listOf(emptyList(), emptyList())
            // a start with listeners of its own runs below: they stand under Sukrara
            val heard = own.map { o -> o.any { p -> out(p).any { it.b in ends } } }
            val swap = if (heard[0] != heard[1]) heard[0] else own[1].size > own[0].size
            upper = if (swap) own[1] else own[0]
            lower = if (swap) own[0] else own[1]
            columns()
            fan = if (upper.isEmpty()) ends.firstOrNull { it.col == sukrara.col }?.let { into(it).first().a } else null
            twin =
                legs.firstNotNullOfOrNull { d ->
                    val between = puts.filter { it in after(d.a) && d.b in after(it) }
                    if (between.isEmpty()) null else Twin(d.a, d.b, d, between)
                }
        }

        /** A column after the last stop that sends to it; what isn't connected first, each in its own. */
        private fun columns() {
            repeat(puts.size) { for (l in legs) l.b.col = max(l.b.col, l.a.col + 1) }
            val joined = legs.flatMap { listOf(it.a, it.b) }.toSet()
            val alone = puts.filter { it !in joined && it !== sukrara }
            alone.forEachIndexed { i, p -> p.col = i }
            for (p in joined) p.col += alone.size
            if (sukrara !in joined) sukrara.col = alone.size
            // beside another way it passes, what only listens would stand in that way: it goes under Sukrara
            if (upper.isNotEmpty()) for (p in ends) p.col = sukrara.col
            for (p in outs) p.col = sukrara.col + 1
        }

        val count get() = puts.maxOf { it.col } + 1
    }

    // MARK: left to right

    private fun level(
        m: Graph,
        width: Double,
        ink: FlowInk,
    ): FlowPlan? {
        fun longest(t: String?) = t?.split(' ')?.maxOf(ink::width) ?: 0.0

        fun word(p: Put) = max(longest(p.name), longest(p.note))
        heights(m, ink.lineHeight) { it.col.toDouble() }
        val at = columns(m, width, ::word)
        heights(m, ink.lineHeight) { at[it.col] }
        // an app that only listens over another stop stands halfway to it, or nearer the sensor when that stop's name
        // needs the room: no row of its own
        for (e in m.ends) {
            val under = m.puts.firstOrNull { it !== e && it.col == e.col && it.y < 0 && it.y > e.y }
            if (under == null || m.fan != null) continue
            e.x = min((at[e.col - 1] + at[e.col]) / 2, under.x - e.r - 4 - longest(under.name) / 2).coerceAtLeast(at[e.col - 1] + NEAR)
        }
        val apart = ink.lineHeight * 0.6

        fun room(p: Put): Double {
            if (p.beside) {
                return (m.puts.filter { it.col > p.col && abs(it.y - p.y) < ROW }.minOfOrNull { it.x - it.r } ?: (width - 2)) -
                    p.x -
                    p.r -
                    8
            }
            val next = m.puts.filter { it !in m.ends && abs(it.col - p.col) == 1 }.minOfOrNull { 2 * abs(it.x - p.x) - 8 } ?: width
            val most = minOf(next, 2 * p.x, 2 * (width - p.x))
            return m.puts
                .filter { it !== p && !it.beside && it.above == p.above }
                .minOfOrNull { q ->
                    val gap = abs(q.x - p.x) - apart
                    when {
                        // its circle stands beside this name
                        q.above && q.y < p.y - ROW -> 2 * (abs(q.x - p.x) - q.r - 4)

                        // a row apart; a large name reaches down to the next row's
                        abs(q.y - p.y) >= max(ROW, ink.lineHeight) -> width

                        ink.width(p.name) + ink.width(q.name) <= 2 * gap -> ink.width(p.name) + 1

                        else -> 2 * gap * longest(p.name) / (longest(p.name) + longest(q.name))
                    }
                }?.let { min(it, most) } ?: most
        }

        val scale = m.puts.minOf { p -> min(1.0, room(p) / longest(p.name)) }
        if (scale < SMALLEST) return null

        fun wide(t: String) = ink.width(t) * scale
        val lh = ink.lineHeight * scale
        for (p in m.puts) {
            p.lines = wrap(p.name, room(p), ::wide)
            p.notes = p.note?.let { n -> wrap(n, min(at[1] - at[0] + 16, 2 * min(p.x, width - p.x)), ::wide) }.orEmpty()
        }

        // names of stops at one height stand on one line, under the largest icon there
        fun foot(p: Put) = m.puts.filter { !it.above && !it.beside && it.y == p.y }.maxOf { it.r } + GAP

        fun top(p: Put) =
            if (p.beside) {
                p.y - lh * p.rows / 2
            } else if (p.above) {
                p.y - p.r - GAP - lh * p.rows
            } else {
                p.y + foot(p)
            }

        fun bottom(p: Put) = top(p) + lh * p.rows
        // the circles with one line of name stand in the middle of the card; more lines use the padding, and the other
        // side gets as much
        val high = m.puts.minOf { if (it.above) it.y - it.r - GAP - lh else it.y - it.r }
        val low = m.puts.maxOf { if (it.above || it.beside) it.y + it.r else it.y + foot(it) + lh }
        val extra = maxOf(high - m.puts.minOf { min(top(it), it.y - it.r) }, m.puts.maxOf { max(it.y + it.r, bottom(it)) } - low, 0.0)
        val pad = max(12.0, 8 + extra)
        for (p in m.puts) p.y += pad - high
        val texts =
            m.puts.flatMap { p ->
                (p.lines + p.notes).mapIndexed { i, t ->
                    FlowText(p.place, t, if (p.beside) p.x + p.r + 5 else p.x, top(p) + lh * i, p.beside, i >= p.lines.size)
                }
            }
        val tracks = tracks(m, false, 0.0, pad - high, Boxes(texts, ::wide, lh))
        return plan(m, width, low - high + 2 * pad, false, scale, lh, texts, tracks)
    }

    private fun plan(
        m: Graph,
        width: Double,
        height: Double,
        turned: Boolean,
        scale: Double,
        lineHeight: Double,
        texts: List<FlowText>,
        tracks: List<FlowTrack>,
    ) = FlowPlan(width, height, turned, scale, lineHeight, m.puts.map { FlowSpot(it.s, it.at, it.r) }, texts, tracks)

    /** The middle of every column. */
    private fun columns(
        m: Graph,
        width: Double,
        word: (Put) -> Double,
    ): List<Double> {
        val last = m.count - 1
        val first = max(EDGE, m.puts.filter { it.col == 0 }.maxOf { word(it) / 2 + 2 })
        val end = max(EDGE, m.puts.filter { it.col == last }.maxOf { if (it.beside) it.r + 7 + word(it) else word(it) / 2 + 2 })
        if (last == 0) return listOf(width / 2)
        val share = DoubleArray(last) { 1.0 }
        for (l in m.legs) if (l.a.y != l.b.y) share[l.b.col - 1] = WIDE
        m.twin?.let { for (i in it.from.col until it.to.col) share[i] = WIDE }
        val free = width - first - end
        val gaps = share.map { min(FAR, free / share.sum() * it) }
        return gaps.runningFold(first + (free - gaps.sum()) / 2) { a, b -> a + b }
    }

    /** The heights, from the middle line (0), and whose name stands over it. [x] = where each stop is, for the bow. */
    private fun heights(
        m: Graph,
        lineHeight: Double,
        x: (Put) -> Double,
    ) {
        for (p in m.puts) {
            p.x = x(p)
            p.y = 0.0
            p.above = false
            p.beside = false
        }
        val under = m.upper.isNotEmpty() && m.ends.isNotEmpty()
        for (p in m.upper) p.y = -ROW
        for (p in m.lower) {
            p.y =
                if (under) {
                    under(lineHeight) / 2
                } else if (m.twin == null) {
                    ROW
                } else {
                    ROW + 4
                }
        }
        // the stops stand on the bow, not the bow on the stops
        m.twin?.let { t -> for (p in t.on) p.y = floor(bow(t, -BOW, p.x, false) * 2 + 0.5) / 2 }
        val (pumps, apps) = m.ends.partition { it.place.kind == FlowKind.Device }
        when {
            m.fan != null -> {
                // what hears the sensor, over Sukrara: apps first, a pump between
                val over = apps + pumps
                val step = if (over.size == 1) ROW else THREE
                over.forEachIndexed { i, p -> p.y = -step + i * THREE }
                m.sukrara.y = step
                if (over.size > 1) over.last().beside = true
            }

            under -> {
                for (p in m.ends) p.y = under(lineHeight)
            }

            else -> {
                // over the way it isn't on; a stop of that way in its column needs a row of its own
                for (p in pumps) p.y = if (m.puts.any { it !== p && it !in m.ends && it.col == p.col }) -2 * ROW else -24.0
                for (p in apps) {
                    p.y = (
                        m.puts
                            .filter { it !== p && it.col == p.col }
                            .minOfOrNull { it.y }
                            ?.takeIf { it < 0 } ?: -2.0
                    ) - 30
                }
            }
        }
        m.outs.forEachIndexed { i, p ->
            p.y = m.sukrara.y +
                if (m.outs.size == 1) {
                    0.0
                } else if (i == 0) {
                    -ROW
                } else {
                    ROW
                }
        }
        for (p in m.puts) p.above = p.y < 0 && !p.beside
        if (m.outs.size == 2) m.outs[0].above = true
    }

    // MARK: how a way runs

    /** The height at [u] of the line from one end of [t] to the other, bowed by [by] in the middle: one even arc. */
    private fun bow(
        t: Twin,
        by: Double,
        u: Double,
        turned: Boolean,
    ): Double {
        fun along(p: Put) = if (turned) p.y else p.x

        fun across(p: Put) = if (turned) p.x else p.y
        val k = (u - along(t.from)) / (along(t.to) - along(t.from))
        return across(t.from) + (across(t.to) - across(t.from)) * k + 4 * by * k * (1 - k)
    }

    /**
     * A way, from the middle of a circle to the middle of the next, cut at the circles: it goes on behind them. Along =
     * the way the map runs (right, or down when [turned]). [side]: how far the bow goes when turned.
     */
    private fun arc(
        m: Graph,
        l: Leg,
        turned: Boolean,
        side: Double,
    ): List<FlowPoint> {
        fun at(p: Put) = if (turned) p.at.swapped else p.at
        val a = at(l.a)
        val b = at(l.b)
        val s = (b.y - a.y) / (b.x - a.x)
        val twin = m.twin
        val whole =
            when {
                twin != null && (l in twin || (l === twin.direct && !turned)) -> {
                    // over a long way from below the direct one bows less, so three ways reach Sukrara apart
                    val by =
                        if (l !== twin.direct) {
                            (if (turned) side else -BOW)
                        } else if (m.lower.isEmpty()) {
                            BOW
                        } else {
                            0.8 * BOW
                        }
                    (0..80).map { i -> (a.x + (b.x - a.x) * i / 80).let { u -> FlowPoint(u, bow(twin, by, u, turned)) } }
                }

                s == 0.0 -> {
                    listOf(a, b)
                }

                // past the others: level, then to its height in the last column; steeper when it meets two more there
                !turned && l.b.col - l.a.col > 1 && l.b !in m.ends -> {
                    val last = m.puts.filter { it.col == l.b.col - 1 }.maxOf { it.x }
                    val k = FlowPoint(if (twin == null) last else max(last, b.x - 2 * abs(b.y - a.y) / 0.95), a.y)
                    listOf(a) + cubic(k, b, 0.0, 2 * (b.y - k.y) / (b.x - k.x))
                }

                // out of one sensor, or out of Sukrara
                l.b in m.ends || l.b in m.outs || l.a === m.fork || (l.a === m.fan && !turned) -> {
                    cubic(a, b, 1.7 * s, 0.3 * s)
                }

                // two ways meet and go on as one
                m.into(l.b).size > 1 && l.b !== m.sukrara -> {
                    cubic(a, b, 0.75 * s, 1.25 * s)
                }

                // on from a level line
                else -> {
                    cubic(a, b, 0.0, 2 * s)
                }
            }
        val even = even(whole)
        val from = even.indexOfLast { (it - a).length < l.a.r + GAP } + 1
        val to = even.indexOfFirst { (it - b).length < l.b.r + GAP }.takeIf { it > from + 1 } ?: even.size
        val seen = even.subList(min(from, even.size - 2), to)
        return even(if (turned) seen.map { it.swapped } else seen)
    }

    /** From [a] to [b] with the slope [m0] at the start and [m1] at the end: a Bézier with its handles at the thirds. */
    private fun cubic(
        a: FlowPoint,
        b: FlowPoint,
        m0: Double,
        m1: Double,
    ): List<FlowPoint> {
        val third = (b.x - a.x) / 3
        val c = FlowPoint(a.x + third, a.y + m0 * third)
        val d = FlowPoint(b.x - third, b.y - m1 * third)
        return (0..60).map { i ->
            val t = i / 60.0
            val n = 1 - t
            a * (n * n * n) + c * (3 * n * n * t) + d * (3 * n * t * t) + b * (t * t * t)
        }
    }

    /** The same line with its points evenly apart, about one a dp. */
    private fun even(p: List<FlowPoint>): List<FlowPoint> {
        val at = p.zipWithNext { a, b -> (b - a).length }.runningFold(0.0) { a, b -> a + b }
        val n = max(12, floor(at.last()).toInt())
        var j = 0
        return (0..n).map { i ->
            val want = at.last() * i / n
            while (j < p.size - 2 && at[j + 1] < want) j++
            val len = at[j + 1] - at[j]
            p[j] + (p[j + 1] - p[j]) * (if (len > 0) ((want - at[j]) / len).coerceIn(0.0, 1.0) else 0.0)
        }
    }

    // MARK: signs and discs

    /** Where the names are. */
    private class Boxes(
        private val texts: List<FlowText>,
        private val wide: (String) -> Double,
        private val lineHeight: Double,
    ) {
        /** A disc of radius [r] at [o] would touch a name. */
        fun under(
            o: FlowPoint,
            r: Double,
        ) = texts.any { t ->
            val w = wide(t.text)
            val left = if (t.start) t.x else t.x - w / 2
            o.x + r > left && o.x - r < left + w && o.y + r > t.y && o.y - r < t.y + lineHeight
        }

        /** A sign [half] as wide, at [o], would touch a name. */
        fun hit(
            o: FlowPoint,
            half: Double,
        ) = texts.any { t ->
            val w = wide(t.text)
            val left = if (t.start) t.x else t.x - w / 2
            o.x + half + 2 > left && o.x - half - 2 < left + w && o.y + 6 > t.y && o.y - 6 < t.y + lineHeight
        }
    }

    /** How many signs a way has: [FlowVia.Either] shows both. */
    fun signs(w: FlowWay): Int = if (w.via == FlowVia.Either) 2 else 1

    private fun tracks(
        m: Graph,
        turned: Boolean,
        side: Double,
        middle: Double,
        names: Boxes,
    ): List<FlowTrack> {
        val ways = m.legs.map { arc(m, it, turned, side) }
        return m.legs.mapIndexed { i, l ->
            val line = ways[i]
            val disc = disc(lengthOf(line))
            val stops = l.w.now == FlowNow.Broken || l.w.now == FlowNow.Held
            val middleCut = cut(line)
            // a large name may reach the middle of the way: the disc goes on past it, or stays before it
            val cuts = (middleCut..(line.size - 1) * 3 / 4) + (middleCut downTo (line.size - 1) / 4)
            val cut = if (stops) cuts.firstOrNull { !names.under(line[it], disc / 2 + 1) } ?: middleCut else middleCut
            val half = signs(l.w) * 7.0

            fun free(o: FlowPoint) =
                m.puts.none { (o - it.at).length < it.r + 9 } && !names.hit(o, half) &&
                    ways.withIndex().none { (k, w) -> k != i && w.any { (it - o).length < 8 } } &&
                    (!stops || (o - line[cut]).length > disc / 2 + half + 1)
            // outside: under the long way and what is under the middle, over the rest; turned, at the left of the long way
            val mid = line[line.size / 2].let { if (turned) it.x else it.y }
            val long = l === m.twin?.direct || (m.ends.isNotEmpty() && l.b === m.sukrara && l.b.col - l.a.col > 1)
            val out = if (long || (!turned && mid > middle + 1)) -1.0 else 1.0
            val off =
                if (!turned) {
                    10.5
                } else if (signs(l.w) == 2) {
                    20.0
                } else {
                    13.0
                }
            // on a stopped way the sign says how it came, so it goes before the disc
            val places = if (stops) listOf(0.24, 0.18, 0.3, 0.12) else listOf(0.5, 0.42, 0.58, 0.34, 0.66, 0.26, 0.74)
            val sign =
                if (l.faint) {
                    null
                } else {
                    listOf(out, -out)
                        .flatMap { o -> places.map { it to o } }
                        .map { (f, o) ->
                            val k = floor(f * (line.size - 1)).toInt().coerceAtLeast(2)
                            val t = line[k] - line[k - 2]
                            val n = t * (1 / max(t.length, 0.01))
                            line[k] + FlowPoint(n.y, -n.x) * (off * o)
                        }.firstOrNull(::free)
                }
            FlowTrack(l.w, l.faint, line, cut, disc, sign)
        }
    }

    /** Where the disc of a broken or held way stands: in the middle, on a very short way further on, so some red shows. */
    private fun cut(p: List<FlowPoint>): Int {
        val long = lengthOf(p)
        val disc = disc(long)
        return floor(max(long / 2, min(7 + (disc + 3) / 2, long - disc / 2)) / long * (p.size - 1)).toInt()
    }

    /** A smaller disc on a short way. */
    private fun disc(length: Double) = if (length < 38) 14.0 else 17.0

    private fun wrap(
        text: String,
        room: Double,
        wide: (String) -> Double,
    ): List<String> =
        text.split(' ').fold(listOf()) { out, w ->
            if (out.isNotEmpty() && wide(out.last() + " " + w) <= room) out.dropLast(1) + (out.last() + " " + w) else out + w
        }

    // MARK: turned

    /** The same map from top to bottom: a row a stop, the ways side by side, the names at the right at full size. */
    private fun turned(
        m: Graph,
        width: Double,
        ink: FlowInk,
    ): FlowPlan {
        heights(m, ink.lineHeight) { it.col.toDouble() }
        val lh = ink.lineHeight
        // a listener goes twice as far when the same sensor also feeds a pump beside it
        val twice =
            m.ends.filter { e ->
                e.place.kind == FlowKind.App &&
                    m.into(e).any { l -> m.out(l.a).any { it.b !== e && it.b !== m.sukrara } }
            }
        // the long way runs straight down at the left, the other stops at its right, by their names
        val right = if (m.upper.size > m.lower.size || m.ends.isNotEmpty()) m.upper else m.lower
        val first = if (m.outs.size == 2) m.outs[0] else null

        fun lane(p: Put) =
            when {
                p in twice -> 2.0
                p in right || p in m.ends || p === first -> 1.0
                else -> 0.0
            }
        val widest =
            max(
                m.puts.maxOf(::lane),
                if (m.twin == null) {
                    0.0
                } else if (right.isNotEmpty()) {
                    1.5
                } else {
                    1.0
                },
            )
        val longest = m.puts.maxOf { p -> (p.name.split(' ') + p.note?.split(' ').orEmpty()).maxOf(ink::width) }
        val apart = ((width - 48 - longest) / max(widest, 1.0)).coerceIn(34.0, 52.0)
        val names = 48 + apart * widest
        for (p in m.puts) p.x = 20 + apart * lane(p)
        // what only listens comes right after its sensor, Sukrara after everything that leads to it
        val order =
            m.puts.filter { it !in m.ends }.sortedBy { it.col }.flatMap { p ->
                listOf(p) +
                    m.ends.filter { e -> m.into(e).first().a === p }
            }
        var y = 0.0
        for (p in order) {
            p.lines = wrap(p.name, width - names, ink::width)
            p.notes = p.note?.let { wrap(it, width - names, ink::width) }.orEmpty()
            val h = max(TALL, lh * p.rows + 8)
            p.y = y + h / 2
            y += h
        }
        m.twin?.let { t -> for (p in t.on) p.x = bow(t, apart, p.y, true) }
        for (p in m.puts) p.y += 10
        val texts =
            m.puts.flatMap { p ->
                (p.lines + p.notes).mapIndexed {
                    i,
                    t,
                    ->
                    FlowText(p.place, t, names, p.y - lh * p.rows / 2 + lh * i, true, i >= p.lines.size)
                }
            }
        val tracks = tracks(m, true, apart, 0.0, Boxes(texts, ink::width, lh))
        return plan(m, width, y + 20, true, 1.0, lh, texts, tracks)
    }
}

internal fun lengthOf(p: List<FlowPoint>) = p.zipWithNext { a, b -> (b - a).length }.sum()
