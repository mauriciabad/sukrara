// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// android.graphics over Skiko: only what the card renderer calls
package android.graphics

import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.FontWeight
import org.jetbrains.skia.FontWidth
import org.jetbrains.skia.FontSlant
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.PathDirection
import org.jetbrains.skia.PathEffect as SkPathEffect
import org.jetbrains.skia.PathFillMode
import org.jetbrains.skia.PathOp
import org.jetbrains.skia.RRect

typealias SkRect = org.jetbrains.skia.Rect
typealias SkPath = org.jetbrains.skia.Path
typealias SkPaint = org.jetbrains.skia.Paint

class Rect(@JvmField var left: Int = 0, @JvmField var top: Int = 0, @JvmField var right: Int = 0, @JvmField var bottom: Int = 0) {
    fun width() = right - left
    fun height() = bottom - top
    fun exactCenterX() = (left + right) / 2f
    fun exactCenterY() = (top + bottom) / 2f
    fun centerX() = (left + right) shr 1
    fun centerY() = (top + bottom) shr 1
}

data class RectF(@JvmField var left: Float = 0f, @JvmField var top: Float = 0f, @JvmField var right: Float = 0f, @JvmField var bottom: Float = 0f) {
    constructor(r: RectF) : this(r.left, r.top, r.right, r.bottom)
    val isEmpty get() = left >= right || top >= bottom
    fun width() = right - left
    fun height() = bottom - top
    fun centerX() = (left + right) * 0.5f
    fun centerY() = (top + bottom) * 0.5f
    fun set(l: Float, t: Float, r: Float, b: Float) { left = l; top = t; right = r; bottom = b }
    fun set(r: RectF) = set(r.left, r.top, r.right, r.bottom)
    fun inset(dx: Float, dy: Float) { left += dx; top += dy; right -= dx; bottom -= dy }
    fun offset(dx: Float, dy: Float) { left += dx; top += dy; right += dx; bottom += dy }
    fun contains(x: Float, y: Float) = left < right && top < bottom && x >= left && x < right && y >= top && y < bottom
    fun contains(r: RectF) = left < right && top < bottom && left <= r.left && top <= r.top && right >= r.right && bottom >= r.bottom
    fun intersects(l: Float, t: Float, r: Float, b: Float) = left < r && l < right && top < b && t < bottom
    fun union(r: RectF) { if (!r.isEmpty) { if (isEmpty) set(r) else set(minOf(left, r.left), minOf(top, r.top), maxOf(right, r.right), maxOf(bottom, r.bottom)) } }
    fun union(x: Float, y: Float) { left = minOf(left, x); right = maxOf(right, x); top = minOf(top, y); bottom = maxOf(bottom, y) }
    fun intersect(o: RectF): Boolean { if (!intersects(o.left, o.top, o.right, o.bottom)) return false; set(maxOf(left, o.left), maxOf(top, o.top), minOf(right, o.right), minOf(bottom, o.bottom)); return true }
    internal fun sk() = SkRect(left, top, right, bottom)
    companion object { fun intersects(a: RectF, b: RectF) = a.intersects(b.left, b.top, b.right, b.bottom) }
}

object Color {
    const val BLACK = 0xFF000000.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val TRANSPARENT = 0
    fun alpha(c: Int) = c ushr 24
    fun red(c: Int) = (c shr 16) and 255
    fun green(c: Int) = (c shr 8) and 255
    fun blue(c: Int) = c and 255
    fun rgb(r: Int, g: Int, b: Int) = argb(255, r, g, b)
    fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
}

enum class BlendMode(internal val sk: org.jetbrains.skia.BlendMode) {
    CLEAR(org.jetbrains.skia.BlendMode.CLEAR), SRC(org.jetbrains.skia.BlendMode.SRC), SRC_OVER(org.jetbrains.skia.BlendMode.SRC_OVER),
    SRC_IN(org.jetbrains.skia.BlendMode.SRC_IN), SRC_ATOP(org.jetbrains.skia.BlendMode.SRC_ATOP), DST_IN(org.jetbrains.skia.BlendMode.DST_IN),
    DST_OUT(org.jetbrains.skia.BlendMode.DST_OUT), HUE(org.jetbrains.skia.BlendMode.HUE), SATURATION(org.jetbrains.skia.BlendMode.SATURATION),
    DARKEN(org.jetbrains.skia.BlendMode.DARKEN),
}

class PorterDuff { enum class Mode(internal val sk: org.jetbrains.skia.BlendMode) { DST_OUT(org.jetbrains.skia.BlendMode.DST_OUT), CLEAR(org.jetbrains.skia.BlendMode.CLEAR), SRC_IN(org.jetbrains.skia.BlendMode.SRC_IN) } }
class PorterDuffXfermode(internal val mode: PorterDuff.Mode)

open class PathEffect(internal val sk: SkPathEffect)
class DashPathEffect(i: FloatArray, phase: Float) : PathEffect(SkPathEffect.makeDash(i, phase))

open class Shader(internal val sk: org.jetbrains.skia.Shader) { enum class TileMode { CLAMP } }
class LinearGradient(x0: Float, y0: Float, x1: Float, y1: Float, colors: IntArray, positions: FloatArray?, tile: TileMode) :
    Shader(org.jetbrains.skia.Shader.makeLinearGradient(x0, y0, x1, y1, org.jetbrains.skia.Gradient(org.jetbrains.skia.Gradient.Colors(Array(colors.size) { org.jetbrains.skia.Color4f(colors[it]) }, positions, FilterTileMode.CLAMP)))) {
    constructor(x0: Float, y0: Float, x1: Float, y1: Float, a: Int, b: Int, tile: TileMode) : this(x0, y0, x1, y1, intArrayOf(a, b), null, tile)
}

class Matrix {
    internal var m = Matrix33.IDENTITY
    fun reset() { m = Matrix33.IDENTITY }
    fun setScale(x: Float, y: Float) { m = Matrix33.makeScale(x, y) }
    fun setScale(x: Float, y: Float, px: Float, py: Float) { m = Matrix33.makeTranslate(px, py).makeConcat(Matrix33.makeScale(x, y)).makeConcat(Matrix33.makeTranslate(-px, -py)) }
    fun setTranslate(x: Float, y: Float) { m = Matrix33.makeTranslate(x, y) }
    fun postTranslate(x: Float, y: Float): Boolean { m = Matrix33.makeTranslate(x, y).makeConcat(m); return true }
    fun postScale(x: Float, y: Float): Boolean { m = Matrix33.makeScale(x, y).makeConcat(m); return true }
    fun setRotate(d: Float, x: Float, y: Float) { m = Matrix33.makeTranslate(x, y).makeConcat(Matrix33.makeRotate(d)).makeConcat(Matrix33.makeTranslate(-x, -y)) }
}

class Typeface internal constructor(internal val sk: org.jetbrains.skia.Typeface?) {
    companion object {
        const val NORMAL = 0
        const val BOLD = 1
        private val found = java.util.concurrent.ConcurrentHashMap<Int, Typeface>()
        private fun find(family: String?, weight: Int) = found.getOrPut(weight) { make(family, weight) }
        private fun make(family: String?, weight: Int) =
            Typeface(FontMgr.default.matchFamilyStyle(family, FontStyle(FontWeight(weight), FontWidth.NORMAL, FontSlant.UPRIGHT)))
        private val sans = System.getProperty("card.sans") ?: "Segoe UI"
        @JvmField val DEFAULT = find(sans, 400)
        @JvmField val DEFAULT_BOLD = find(sans, 700)
        fun create(base: Typeface?, weight: Int, italic: Boolean) = find(sans, weight)
        fun create(family: String?, style: Int) = find(sans, if (style == BOLD) 700 else 400)
        fun createFromAsset(a: android.content.res.AssetManager, path: String) =
            Typeface(FontMgr.default.makeFromFile(a.dir.resolve(path).path)!!)
    }
}

class Paint(flags: Int = 0) {
    constructor(o: Paint) : this(0) { set(o) }
    enum class Style { FILL, STROKE, FILL_AND_STROKE }
    enum class Cap { BUTT, ROUND, SQUARE }
    enum class Join { MITER, ROUND, BEVEL }
    enum class Align { LEFT, CENTER, RIGHT }
    class FontMetrics { @JvmField var ascent = 0f; @JvmField var descent = 0f; @JvmField var top = 0f; @JvmField var bottom = 0f; @JvmField var leading = 0f }
    var color = Color.BLACK
    var alpha: Int
        get() = color ushr 24
        set(v) { color = (color and 0xFFFFFF) or (v shl 24) }
    var isAntiAlias = true
    var style = Style.FILL
    var strokeWidth = 0f
    var strokeCap = Cap.BUTT
    var strokeJoin = Join.MITER
    var strokeMiter = 4f
    var textSize = 12f
    var textAlign = Align.LEFT
    var typeface: Typeface? = null
    var letterSpacing = 0f
    var textScaleX = 1f
    var blendMode: BlendMode? = null
    var xfermode: PorterDuffXfermode? = null
    var pathEffect: PathEffect? = null
    var shader: Shader? = null
    fun set(o: Paint) {
        color = o.color; style = o.style; strokeWidth = o.strokeWidth; strokeCap = o.strokeCap; strokeJoin = o.strokeJoin
        textSize = o.textSize; textAlign = o.textAlign; typeface = o.typeface; letterSpacing = o.letterSpacing; textScaleX = o.textScaleX
        blendMode = o.blendMode; xfermode = o.xfermode; pathEffect = o.pathEffect; shader = o.shader; strokeMiter = o.strokeMiter
    }
    internal fun sk() = SkPaint().also { p ->
        p.color = color; p.isAntiAlias = true
        p.mode = when (style) { Style.FILL -> org.jetbrains.skia.PaintMode.FILL; Style.STROKE -> org.jetbrains.skia.PaintMode.STROKE; else -> org.jetbrains.skia.PaintMode.STROKE_AND_FILL }
        p.strokeWidth = strokeWidth; p.strokeMiter = strokeMiter
        p.strokeCap = org.jetbrains.skia.PaintStrokeCap.valueOf(strokeCap.name)
        p.strokeJoin = org.jetbrains.skia.PaintStrokeJoin.valueOf(strokeJoin.name)
        (blendMode?.sk ?: xfermode?.mode?.sk)?.let { p.blendMode = it }
        pathEffect?.let { p.pathEffect = it.sk }
        shader?.let { p.shader = it.sk }
    }
    var isStrikeThruText = false
    fun measureText(s: String, a: Int, b: Int) = measureText(s.substring(a, b))
    fun getFillPath(p: Path, out: Path): Boolean { out.put(org.jetbrains.skia.PathUtils.fillPathWithPaint(p.sk(), sk())); return true }
    internal fun font() = Font((typeface ?: Typeface.DEFAULT).sk, textSize).apply { scaleX = textScaleX; isSubpixel = true; edging = org.jetbrains.skia.FontEdging.ANTI_ALIAS }
    fun measureText(s: String) = font().measureTextWidth(s)
    fun ascent() = font().metrics.ascent
    fun descent() = font().metrics.descent
    val fontMetrics get() = font().metrics.let { m -> FontMetrics().also { it.ascent = m.ascent; it.descent = m.descent; it.top = m.top; it.bottom = m.bottom; it.leading = m.leading } }
    fun getTextBounds(s: String, a: Int, b: Int, out: Rect) {
        val r = font().measureText(s.substring(a, b))
        out.left = kotlin.math.floor(r.left).toInt(); out.top = kotlin.math.floor(r.top).toInt()
        out.right = kotlin.math.ceil(r.right).toInt(); out.bottom = kotlin.math.ceil(r.bottom).toInt()
    }
    companion object { const val ANTI_ALIAS_FLAG = 1; const val FILTER_BITMAP_FLAG = 2 }
}

class Path() {
    internal var b = PathBuilder()
    constructor(o: Path) : this() { b.addPath(o.sk()) ; fillType = o.fillType }
    enum class FillType { WINDING, EVEN_ODD }
    enum class Direction { CW, CCW }
    enum class Op { UNION, DIFFERENCE, INTERSECT }
    var fillType = FillType.WINDING
    internal fun sk(): SkPath { b.setFillType(if (fillType == FillType.EVEN_ODD) PathFillMode.EVEN_ODD else PathFillMode.WINDING); return b.snapshot() }
    internal fun put(p: SkPath) { b = PathBuilder(p) }
    val isEmpty get() = sk().isEmpty
    fun reset() { b = PathBuilder(); fillType = FillType.WINDING }
    fun rewind() { b = PathBuilder() }
    fun moveTo(x: Float, y: Float) { b.moveTo(x, y) }
    fun lineTo(x: Float, y: Float) { b.lineTo(x, y) }
    fun rLineTo(x: Float, y: Float) { b.rLineTo(x, y) }
    fun quadTo(a: Float, c: Float, x: Float, y: Float) { b.quadTo(a, c, x, y) }
    fun cubicTo(a: Float, c: Float, d: Float, e: Float, x: Float, y: Float) { b.cubicTo(a, c, d, e, x, y) }
    fun close() { b.closePath() }
    fun arcTo(r: RectF, start: Float, sweep: Float) { b.arcTo(r.sk(), start, sweep, false) }
    fun arcTo(r: RectF, start: Float, sweep: Float, force: Boolean) { b.arcTo(r.sk(), start, sweep, force) }
    fun addArc(r: RectF, start: Float, sweep: Float) { b.addArc(r.sk(), start, sweep) }
    fun addCircle(x: Float, y: Float, r: Float, d: Direction) { b.addCircle(x, y, r, dir(d)) }
    fun addOval(r: RectF, d: Direction) { b.addOval(r.sk(), dir(d)) }
    fun addRect(r: RectF, d: Direction) { b.addRect(r.sk(), dir(d)) }
    fun addRect(l: Float, t: Float, r: Float, bt: Float, d: Direction) { b.addRect(SkRect(l, t, r, bt), dir(d)) }
    fun addRoundRect(r: RectF, x: Float, y: Float, d: Direction) { b.addRRect(RRect.makeXYWH(r.left, r.top, r.width(), r.height(), x, y), dir(d)) }
    fun addRoundRect(r: RectF, radii: FloatArray, d: Direction) { b.addRRect(RRect.makeComplexLTRB(r.left, r.top, r.right, r.bottom, radii), dir(d)) }
    fun addPath(p: Path) { b.addPath(p.sk()) }
    fun addPath(p: Path, m: Matrix) { b.addPath(p.sk(), m.m) }
    fun addPath(p: Path, dx: Float, dy: Float) { b.addPath(p.sk(), dx, dy) }
    fun transform(m: Matrix) { b.transform(m.m) }
    fun offset(dx: Float, dy: Float) { b.offset(dx, dy) }
    fun op(o: Path, op: Op): Boolean { val r = SkPath.makeCombining(sk(), o.sk(), PathOp.valueOf(op.name)) ?: return false; put(r); return true }
    fun computeBounds(r: RectF, exact: Boolean = true) { val k = sk().computeTightBounds(); r.set(k.left, k.top, k.right, k.bottom) }
    private fun dir(d: Direction) = if (d == Direction.CW) PathDirection.CLOCKWISE else PathDirection.COUNTER_CLOCKWISE
}

class Bitmap(val width: Int, val height: Int) {
    enum class Config { ARGB_8888, ALPHA_8, HARDWARE }
    val config = Config.ARGB_8888
    val isRecycled get() = sk.isClosed
    fun copy(c: Config, mutable: Boolean): Bitmap? = createBitmap(this, 0, 0, width, height)
    internal val sk = org.jetbrains.skia.Bitmap().also { it.allocN32Pixels(width, height, false); it.erase(0) }
    fun eraseColor(c: Int) { sk.erase(c) }
    fun getPixel(x: Int, y: Int) = sk.getColor(x, y)
    fun getPixels(out: IntArray, off: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        for (j in 0 until h) for (i in 0 until w) out[off + j * stride + i] = sk.getColor(x + i, y + j)
    }
    fun recycle() = sk.close()
    fun sameAs(o: Bitmap) = width == o.width && height == o.height && sk.readPixels().contentEquals(o.sk.readPixels())
    fun png(): ByteArray = org.jetbrains.skia.Image.makeFromBitmap(sk).encodeToData()!!.bytes
    companion object {
        fun createBitmap(w: Int, h: Int, c: Config) = Bitmap(w, h)

        fun createBitmap(b: Bitmap, x: Int, y: Int, w: Int, h: Int) = Bitmap(w, h).also { Canvas(it).drawBitmap(b, -x.toFloat(), -y.toFloat(), null) }
    }
}

class Canvas(val sk: org.jetbrains.skia.Canvas) {
    constructor(b: Bitmap) : this(org.jetbrains.skia.Canvas(b.sk))
    constructor() : this(Bitmap(1, 1))
    fun save() = sk.save()
    fun restore() { sk.restore() }
    fun restoreToCount(n: Int) { sk.restoreToCount(n) }
    fun saveLayer(r: RectF?, p: Paint?) = if (r == null) sk.saveLayer(SkRect(-1e5f, -1e5f, 1e5f, 1e5f), p?.sk()) else sk.saveLayer(r.sk(), p?.sk())
    fun saveLayer(l: Float, t: Float, r: Float, b: Float, p: Paint?) = sk.saveLayer(SkRect(l, t, r, b), p?.sk())
    fun saveLayerAlpha(r: RectF?, a: Int) = saveLayer(r, Paint().also { it.alpha = a })
    fun saveLayerAlpha(l: Float, t: Float, r: Float, b: Float, a: Int) = saveLayerAlpha(RectF(l, t, r, b), a)
    fun translate(x: Float, y: Float) { sk.translate(x, y) }
    fun scale(x: Float, y: Float) { sk.scale(x, y) }
    fun scale(x: Float, y: Float, px: Float, py: Float) { sk.translate(px, py); sk.scale(x, y); sk.translate(-px, -py) }
    fun rotate(d: Float) { sk.rotate(d) }
    fun rotate(d: Float, x: Float, y: Float) { sk.rotate(d, x, y) }
    fun clipRect(r: RectF): Boolean { sk.clipRect(r.sk()); return true }
    fun clipRect(l: Float, t: Float, r: Float, b: Float): Boolean { sk.clipRect(SkRect(l, t, r, b)); return true }
    fun clipPath(p: Path): Boolean { sk.clipPath(p.sk(), true); return true }
    fun clipOutPath(p: Path): Boolean { sk.clipPath(p.sk(), org.jetbrains.skia.ClipMode.DIFFERENCE, true); return true }
    fun drawPath(p: Path, c: Paint) { sk.drawPath(p.sk(), c.sk()) }
    fun drawCircle(x: Float, y: Float, r: Float, p: Paint) { sk.drawCircle(x, y, r, p.sk()) }
    fun drawLine(a: Float, b: Float, c: Float, d: Float, p: Paint) { sk.drawLine(a, b, c, d, p.sk()) }
    fun drawRect(r: RectF, p: Paint) { sk.drawRect(r.sk(), p.sk()) }
    fun drawRect(l: Float, t: Float, r: Float, b: Float, p: Paint) { sk.drawRect(SkRect(l, t, r, b), p.sk()) }
    fun drawRoundRect(r: RectF, x: Float, y: Float, p: Paint) { sk.drawRRect(RRect.makeXYWH(r.left, r.top, r.width(), r.height(), x, y), p.sk()) }
    fun drawRoundRect(l: Float, t: Float, r: Float, b: Float, x: Float, y: Float, p: Paint) = drawRoundRect(RectF(l, t, r, b), x, y, p)
    fun drawOval(r: RectF, p: Paint) { sk.drawOval(r.sk(), p.sk()) }
    fun drawOval(l: Float, t: Float, r: Float, b: Float, p: Paint) { sk.drawOval(SkRect(l, t, r, b), p.sk()) }
    fun drawArc(r: RectF, start: Float, sweep: Float, center: Boolean, p: Paint) { sk.drawArc(r.left, r.top, r.right, r.bottom, start, sweep, center, p.sk()) }
    fun drawArc(l: Float, t: Float, r: Float, b: Float, start: Float, sweep: Float, center: Boolean, p: Paint) { sk.drawArc(l, t, r, b, start, sweep, center, p.sk()) }
    fun drawColor(c: Int) { sk.clear(c) }
    fun drawBitmap(b: Bitmap, m: Matrix, p: Paint?) { sk.save(); sk.concat(m.m); drawBitmap(b, 0f, 0f, p); sk.restore() }
    fun drawBitmap(b: Bitmap, x: Float, y: Float, p: Paint?) { sk.drawImage(org.jetbrains.skia.Image.makeFromBitmap(b.sk), x, y, p?.sk()) }
    fun drawText(s: String, x: Float, y: Float, p: Paint) {
        // no TextLine: its shaper looks the fallback fonts up again for every string (20 ms each on a Mac)
        val width = p.measureText(s)
        val at = when (p.textAlign) { Paint.Align.LEFT -> x; Paint.Align.CENTER -> x - width / 2; Paint.Align.RIGHT -> x - width }
        sk.drawString(s, at, y, p.font(), p.sk())
        if (p.isStrikeThruText) sk.drawLine(at, y - p.textSize * 0.3f, at + width, y - p.textSize * 0.3f, p.sk().also { it.strokeWidth = p.textSize * 0.05f })
    }
}
