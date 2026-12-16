// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import app.mauri.sukrara.core.graph.R
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.pump.CareLevel
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAmount
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.SiteLook
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * What the reservoir's or the battery's time left says (`pump.reservoirFormat`, `pump.batteryFormat`, options
 * `pumpBadges`; docs/50 "Badges and parts"): the amount and the time left (the amount first, the default), both with the
 * time first, the amount, or the time left. One with only one of them says that one whatever the format.
 */
enum class BadgeFormat(
    val id: String,
) {
    BOTH("both"),
    TIME_FIRST("timeFirst"),
    UNITS("units"),
    TIME("time"),
    ;

    /** The badge's text from its [amount] and [time] (either may be missing). */
    fun text(
        amount: String?,
        time: String?,
    ): String =
        when (this) {
            BOTH -> listOfNotNull(amount, time)
            UNITS -> listOfNotNull(amount ?: time)
            TIME -> listOfNotNull(time ?: amount)
            TIME_FIRST -> listOfNotNull(time, amount)
        }.joinToString(" · ")

    companion object {
        /** A stored name; unknown = [BOTH]. */
        fun of(id: String?): BadgeFormat = entries.firstOrNull { it.id == id } ?: BOTH
    }
}

/**
 * The parts she looks after, stacked on the sensor badge (docs/50 "Badges and parts"; contracts/graph/pump/badges.json;
 * the Mac's `PumpBadges` the same): set D or Pod A with its whole days, the drop with insulin left, Battery A (calm cyan
 * while charging), the controller phone only when low. Each item's text, colour and spoken words, which ones the stack
 * keeps where fewer rows fit, and its drawing (icons in opaque colours, centred by their ink).
 */
internal object PumpBadges {
    enum class Icon(
        val id: String,
    ) {
        SET("set"),
        POD("pod"),
        DROP("drop"),
        BATTERY("battery"),
        PHONE("phone"),
    }

    /** One badge: its [text], [level] (the colour), the icon's [fill] (0…1), [charging], and what TalkBack says. */
    data class Item(
        val kind: PartKind,
        val icon: Icon,
        val text: String,
        val level: CareLevel,
        val fill: Double,
        val charging: Boolean,
        val spoken: String,
    )

    /**
     * Sukrara's own thresholds where the pump says none (its low / empty alarm wins): insulin low at 20 u or under a day
     * left, a battery low at 20 % or under a day left and empty at 5 %, the controller phone shown from 20 %.
     */
    const val INSULIN_LOW_U = 20.0
    const val BATTERY_LOW_PCT = 20.0
    const val BATTERY_EMPTY_PCT = 5.0
    const val LOW_LEFT_S = 86_400L

    /** The drop's fill: the time left over a reservoir's usual 3 days. */
    const val FULL_S = 3 * 86_400L

    /** The stack's items at most, the sensor badge included (no pump needs a 5th). */
    const val MAX_ITEMS = 4

    /** The order bottom up, and the tie order when fewer rows fit. */
    val ORDER = listOf(PartKind.Site, PartKind.Insulin, PartKind.Battery, PartKind.Controller)

    fun rank(l: CareLevel) =
        when (l) {
            CareLevel.Error -> 2
            CareLevel.Warning -> 1
            CareLevel.Ok -> 0
        }

    private fun worst(
        a: CareLevel,
        b: CareLevel?,
    ) = if (b != null && rank(b) > rank(a)) b else a

    /** The part's colour level: Sukrara's thresholds, the pump's own alarm when worse. */
    fun level(p: PumpCard.Part): CareLevel {
        val mine =
            when (p.kind) {
                PartKind.Site -> {
                    p.days?.let(PumpDays::level) ?: CareLevel.Ok
                }

                PartKind.Insulin -> {
                    when {
                        (p.units ?: 1.0) <= 0 || p.leftS == 0L -> CareLevel.Error
                        (p.units ?: Double.MAX_VALUE) <= INSULIN_LOW_U || (p.leftS ?: Long.MAX_VALUE) < LOW_LEFT_S -> CareLevel.Warning
                        else -> CareLevel.Ok
                    }
                }

                PartKind.Battery, PartKind.Controller -> {
                    if (p.charging) return CareLevel.Ok
                    val pct = p.pct ?: 100.0
                    when {
                        pct <= BATTERY_EMPTY_PCT || p.leftS == 0L -> CareLevel.Error
                        pct <= BATTERY_LOW_PCT || (p.leftS ?: Long.MAX_VALUE) < LOW_LEFT_S -> CareLevel.Warning
                        else -> CareLevel.Ok
                    }
                }
            }
        return worst(mine, p.alarm)
    }

    /** Every part [st] shows with something to say, as [items] below. */
    fun items(
        parts: List<PumpCard.Part>,
        w: CardWords,
        st: GraphStyle,
    ): List<Item> = items(parts.filter { it.kind in st.pumpParts }, w, st.pumpReservoir, st.pumpBattery)

    /** Every part with something to show, bottom up (site, insulin, battery, the controller phone only when low). */
    fun items(
        parts: List<PumpCard.Part>,
        w: CardWords,
        reservoir: BadgeFormat = BadgeFormat.BOTH,
        battery: BadgeFormat = BadgeFormat.BOTH,
    ): List<Item> {
        val dw = w.durations
        val out = ArrayList<Item>()
        for (kind in ORDER) {
            val p = parts.firstOrNull { it.kind == kind } ?: continue
            val lv = level(p)
            when (kind) {
                PartKind.Site -> {
                    val d = p.days ?: continue
                    val pod = p.look == SiteLook.Pod
                    out +=
                        Item(
                            kind,
                            if (pod) Icon.POD else Icon.SET,
                            (if (d < 0) PumpAmount.MINUS else "") + dw.days.format(abs(d)),
                            lv,
                            1.0,
                            false,
                            site(pod, d, w),
                        )
                }

                PartKind.Insulin -> {
                    val amount = p.units?.let { "${floor(max(0.0, it)).toInt()}u" } ?: p.atLeast?.let { ">${it.toInt()}u" }
                    // a time only beside an amount the source sent (">50u" has none), and none once empty
                    val time = if (timed(p)) p.leftS?.let { Durations.whole(it / 60, dw) } else null
                    val text = reservoir.text(amount, time)
                    if (text.isEmpty()) continue
                    val fill = p.leftS?.let { min(1.0, it.toDouble() / FULL_S) } ?: p.units?.let { min(1.0, it / 200) } ?: 0.5
                    out += Item(kind, Icon.DROP, text, lv, fill, false, insulin(p, w))
                }

                PartKind.Battery, PartKind.Controller -> {
                    val pct = p.pct ?: continue
                    if (kind == PartKind.Controller && (p.charging || lv == CareLevel.Ok)) continue
                    val level = w.string(R.string.pump_percent, "${floor(max(0.0, pct)).toInt()}")
                    val time = if (kind == PartKind.Battery && !p.charging) p.leftS?.let { Durations.whole(it / 60, dw) } else null
                    out +=
                        Item(
                            kind,
                            if (kind == PartKind.Battery) Icon.BATTERY else Icon.PHONE,
                            battery.text(level, time),
                            lv,
                            (pct / 100).coerceIn(0.0, 1.0),
                            p.charging,
                            battery(p, w),
                        )
                }
            }
        }
        return out
    }

    private fun timed(p: PumpCard.Part) = (p.units ?: 1.0) > 0 && (p.units != null || p.atLeast == null)

    /**
     * The rows the stack keeps where [room] fit (bottom up): every item while they fit, else the most urgent (ties:
     * set, insulin, battery), in their order.
     */
    fun pick(
        items: List<Item>,
        room: Int,
    ): List<Item> {
        if (items.size <= room) return items
        if (room <= 0) return emptyList()
        val keep =
            items.indices
                .sortedWith(compareByDescending<Int> { rank(items[it].level) }.thenBy { it })
                .take(room)
                .sorted()
        return keep.map { items[it] }
    }

    // spoken

    /** A whole number of days as said ("3 days", "1 day") and the set's / pod's sentence. */
    private fun site(
        pod: Boolean,
        d: Int,
        w: CardWords,
    ): String {
        val days = { n: Int -> w.plural(R.plurals.a11y_days, n, n) }
        return when {
            d > 0 -> w.plural(if (pod) R.plurals.a11y_part_pod_left else R.plurals.a11y_part_set_left, d, days(d))
            d == 0 -> w.string(if (pod) R.string.a11y_part_pod_due else R.string.a11y_part_set_due)
            else -> w.string(if (pod) R.string.a11y_part_pod_late else R.string.a11y_part_set_late, days(-d))
        }
    }

    /** A time left as said: whole days from a day, else hours or minutes ("5 h", "30 min"), and its plural quantity. */
    private fun time(
        s: Long,
        w: CardWords,
    ): Pair<String, Int> {
        val m = max(0L, s) / 60
        return when {
            m >= 1440 -> w.plural(R.plurals.a11y_days, (m / 1440).toInt(), (m / 1440).toInt()) to (m / 1440).toInt()
            m >= 60 -> Durations.text(m / 60 * 60, w.durations) to (m / 60).toInt()
            else -> Durations.text(m, w.durations) to m.toInt()
        }
    }

    private fun insulin(
        p: PumpCard.Part,
        w: CardWords,
    ): String {
        val amount =
            p.units?.let {
                val n = floor(max(0.0, it)).toInt()
                w.plural(R.plurals.a11y_units, if (n == 1) 1 else 2, "$n")
            } ?: p.atLeast?.let { w.string(R.string.a11y_part_over, w.plural(R.plurals.a11y_units, 2, "${it.toInt()}")) }
        val time = if (timed(p)) p.leftS?.let { time(it, w).first } else null
        return w.string(R.string.a11y_part_insulin, listOfNotNull(amount, time).joinToString(", "))
    }

    private fun battery(
        p: PumpCard.Part,
        w: CardWords,
    ): String {
        val pct = w.string(R.string.pump_percent, "${floor(max(0.0, p.pct ?: 0.0)).toInt()}")
        if (p.kind == PartKind.Controller) return w.string(R.string.a11y_part_phone_battery, pct)
        val head = w.string(R.string.a11y_part_pump_battery, pct)
        if (p.charging) return head + ", " + w.string(R.string.a11y_part_charging)
        val s = p.leftS ?: return head
        val (t, q) = time(s, w)
        return head + ", " + w.plural(R.plurals.a11y_part_left, if (q == 1) 1 else 2, t)
    }

    // drawing

    fun textPaint(
        h: Float,
        color: Int,
    ) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = h * 0.95f
        typeface = RoundedFont.typeface(600)
    }

    /** The icon's width at height [h]. */
    fun iconW(
        i: Item,
        h: Float,
    ): Float =
        when (i.icon) {
            Icon.SET -> h * 1.2f
            Icon.POD -> h * 1.1f
            Icon.DROP, Icon.PHONE -> h
            Icon.BATTERY -> if (i.charging) h * 1.48f else h * 1.02f
        }

    /** The room a row keeps free (the [TextModel], as the sensor badge's `sensorWidth`): what the dent steps by. */
    fun room(
        i: Item,
        h: Float,
    ): Float = iconW(i, h) + h * 0.3f + TextModel.width(i.text, h * 0.95f)

    /** The row as drawn (the font's width); without its icon, [mark] off. */
    fun width(
        i: Item,
        h: Float,
        mark: Boolean = true,
    ): Float = textStart(i, h, mark) + textPaint(h, 0).measureText(i.text)

    private fun textStart(
        i: Item,
        h: Float,
        mark: Boolean,
    ) = if (mark) iconW(i, h) + h * 0.3f else 0f

    fun color(
        l: CareLevel,
        pal: GraphPalette,
    ) = when (l) {
        CareLevel.Ok -> pal.inkSoft
        CareLevel.Warning -> pal.high
        CareLevel.Error -> pal.low
    }

    /** The charging bolt's calm cyan: no range colour, not a warning's. */
    fun charging(dark: Boolean) = PumpRgb.of(if (dark) 0xFF5CC8DC.toInt() else 0xFF0B7D91.toInt())

    /** The item [h] tall, top-left at ([x], [y]), its colours laid opaque over [ground] ([mark] off: its text alone); returns its width. */
    fun draw(
        cv: Canvas,
        i: Item,
        x: Float,
        y: Float,
        h: Float,
        pal: GraphPalette,
        ground: PumpRgb,
        mark: Boolean = true,
    ): Float {
        val text = color(i.level, pal)
        val ink = if (i.charging) charging(pal.dark) else PumpRgb.of(text)
        if (mark) drawIcon(cv, i, RectF(x, y, x + iconW(i, h), y + h), ink, ground)
        val t = textPaint(h, text)
        val fm = t.fontMetrics
        cv.drawText(i.text, x + textStart(i, h, mark), y + h / 2 - (fm.ascent + fm.descent) / 2, t)
        return width(i, h, mark)
    }

    /** One piece of an icon: a path filled or stroked ([stroke] width) in a colour, [clip] = where a fill may go. */
    private class Piece(
        val path: Path,
        val color: Int,
        val stroke: Float = 0f,
        val clip: Path? = null,
    )

    private fun rr(
        r: RectF,
        k: Float,
    ): Path {
        val c = min(k, min(r.width() / 2, r.height() / 2))
        return Path().apply { addRoundRect(r, c, c, Path.Direction.CW) }
    }

    private fun rect(
        l: Float,
        t: Float,
        w: Float,
        h: Float,
    ) = Path().apply { addRect(l, t, l + w, t + h, Path.Direction.CW) }

    /** The icon's pieces in a box [h] tall at the origin (the prototype's drawings: set D, Pod A, the drop, Battery A). */
    private fun pieces(
        i: Item,
        h: Float,
        ink: PumpRgb,
        g: PumpRgb,
    ): List<Piece> {
        val col = ink.argb
        val faint = PumpTone.over(ink, 0.31, g).argb
        val soft = PumpTone.over(ink, 0.42, g).argb
        val sw = h * 0.14f
        val f = i.fill.coerceIn(0.0, 1.0).toFloat()
        return when (i.icon) {
            Icon.SET -> {
                // a soft round pad, the hub at its edge, the tube curving up to the side
                val r = h * 0.31f
                val w = h * 1.2f
                val pcx = r + sw / 2
                val pcy = h - r - sw / 2
                val ax = pcx + r * 0.6f
                val ex = w - sw / 2
                val ey = h * 0.08f
                val tube =
                    Path().apply {
                        moveTo(ax, pcy)
                        cubicTo(ex - h * 0.02f, pcy, ex, pcy - h * 0.2f, ex, ey)
                    }
                val s = h * 0.22f
                listOf(
                    Piece(Path().apply { addOval(RectF(0f, pcy - r - sw / 2, 2 * r + sw, pcy + r + sw / 2), Path.Direction.CW) }, soft),
                    Piece(tube, col, sw),
                    Piece(rr(RectF(ax - s / 2, pcy - s / 2, ax + s / 2, pcy + s / 2), s * 0.28f), col),
                )
            }

            Icon.POD -> {
                // the device on its adhesive, seen from the side
                val strip = RectF(0f, h * 0.74f, h * 1.1f, h * 0.96f)
                val body = RectF(h * 0.16f + sw / 2, h * 0.16f, h * 0.16f + sw / 2 + h * 0.78f - sw, h * 0.74f)
                listOf(
                    Piece(rr(strip, strip.height() / 2), soft),
                    Piece(rr(body, h * 0.2f), soft),
                    Piece(rr(body, h * 0.2f), col, sw * 0.9f),
                )
            }

            Icon.DROP -> {
                // a drop filled to what is left: the faint outline, then the level over the body and its outline
                val p = dropPath(h / 2, sw * 0.4f, h - sw * 0.9f)
                val outline =
                    Path().also {
                        Paint()
                            .apply {
                                style = Paint.Style.STROKE
                                strokeWidth = sw * 0.9f
                                strokeCap = Paint.Cap.ROUND
                                strokeJoin = Paint.Join.ROUND
                            }.getFillPath(p, it)
                    }
                val whole = Path(p).apply { op(outline, Path.Op.UNION) }
                val level = rect(-h, h - h * 0.94f * f - sw * 0.3f, 3 * h, 2 * h)
                listOf(Piece(p, if (f >= 0.99f) col else faint, sw * 0.9f), Piece(level, col, clip = whole))
            }

            Icon.BATTERY -> {
                // the level battery, its nub, and the bolt beside it while charging
                val r = RectF(sw / 2, h * 0.23f, sw / 2 + h * 0.9f - sw, h * 0.77f)
                val inner = RectF(r.left + sw, r.top + sw, r.right - sw, r.bottom - sw)
                listOfNotNull(
                    Piece(rr(r, h * 0.1f), faint, sw),
                    Piece(rect(inner.left, inner.top, max(inner.width() * f, sw * 0.6f), inner.height()), col),
                    Piece(rect(r.right + sw * 0.5f, h * 0.4f, h * 0.1f, h * 0.2f), col),
                    if (i.charging) Piece(bolt(h * 1.26f, h / 2, h * 0.8f), col) else null,
                )
            }

            Icon.PHONE -> {
                val r = RectF(h * 0.2f + sw / 2, sw / 2, h * 0.8f - sw / 2, h - sw / 2)
                val inner = RectF(r.left + sw * 1.1f, r.top + sw * 1.1f, r.right - sw * 1.1f, r.bottom - sw * 1.1f)
                val fh = (inner.height() - h * 0.1f) * f
                listOf(
                    Piece(rr(r, h * 0.14f), col, sw * 0.9f),
                    Piece(rect(inner.left, inner.bottom - fh, inner.width(), fh), soft),
                    Piece(rect(h * 0.42f, r.top + sw * 0.9f, h * 0.16f, sw * 0.55f), col),
                )
            }
        }
    }

    /**
     * A *Set changed* entry's marker (the treatment lists' badge, `TreatmentMarks.marker("site")`; the quick actions
     * dialog's set, "pod" = Pod A): set D in [color], [r] = half its height, centred on ([x], [y]); the pad in the colour at 42 % (the badge's soft piece).
     */
    fun siteMark(
        cv: Canvas,
        x: Float,
        y: Float,
        r: Float,
        color: Int,
        icon: Icon = Icon.SET,
    ) {
        val h = 2 * r
        val ink = PumpRgb.of(color)
        val ps = pieces(Item(PartKind.Site, icon, "", CareLevel.Ok, 0.0, false, ""), h, ink, ink)
        val b = inkBounds(ps)
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
        // the soft pieces: the set's pad; the pod's strip and the inside of its body
        val soft = if (icon == Icon.POD) 2 else 1
        cv.save()
        cv.translate(x - b.centerX(), y - b.centerY())
        for ((k, p) in ps.withIndex()) {
            paint.color = color
            if (k < soft) paint.alpha = (Color.alpha(color) * 0.42f).toInt()
            paint.style = if (p.stroke > 0f) Paint.Style.STROKE else Paint.Style.FILL
            paint.strokeWidth = p.stroke
            cv.drawPath(p.path, paint)
        }
        cv.restore()
    }

    /** The icon in [box], its ink centred vertically and starting at the box's left. */
    private fun drawIcon(
        cv: Canvas,
        i: Item,
        box: RectF,
        ink: PumpRgb,
        ground: PumpRgb,
    ) {
        val ps = pieces(i, box.height(), ink, ground)
        val b = inkBounds(ps)
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
        cv.save()
        cv.translate(box.left - b.left, box.centerY() - b.centerY())
        for (p in ps) {
            cv.save()
            p.clip?.let { cv.clipPath(it) }
            paint.color = p.color
            paint.style = if (p.stroke > 0f) Paint.Style.STROKE else Paint.Style.FILL
            paint.strokeWidth = p.stroke
            cv.drawPath(p.path, paint)
            cv.restore()
        }
        cv.restore()
    }

    /** Where the pieces put ink (a stroke's half width outside its path, a clipped fill inside its clip). */
    private fun inkBounds(ps: List<Piece>): RectF {
        val out = RectF()
        var first = true
        for (p in ps) {
            val b = RectF()
            p.path.computeBounds(b, true)
            if (p.stroke > 0f) b.inset(-p.stroke / 2, -p.stroke / 2)
            p.clip?.let {
                val c = RectF()
                it.computeBounds(c, true)
                if (!b.intersect(c)) continue
            }
            if (first) out.set(b) else out.union(b)
            first = false
        }
        return out
    }

    fun dropPath(
        cx: Float,
        y: Float,
        h: Float,
    ): Path {
        val r = h * 0.36f
        val cy = y + h - r
        return Path().apply {
            moveTo(cx, y)
            cubicTo(cx + r * 0.25f, y + h * 0.2f, cx + r, cy - r * 0.6f, cx + r, cy)
            arcTo(RectF(cx - r, cy - r, cx + r, cy + r), 0f, 180f, false)
            cubicTo(cx - r, cy - r * 0.6f, cx - r * 0.25f, y + h * 0.2f, cx, y)
            close()
        }
    }

    fun bolt(
        cx: Float,
        cy: Float,
        s: Float,
    ): Path {
        val pts = listOf(0.12f to -0.5f, -0.3f to 0.08f, -0.02f to 0.08f, -0.12f to 0.5f, 0.3f to -0.08f, 0.02f to -0.08f)
        return Path().apply {
            pts.forEachIndexed { k, (qx, qy) -> if (k == 0) moveTo(cx + qx * s, cy + qy * s) else lineTo(cx + qx * s, cy + qy * s) }
            close()
        }
    }
}
