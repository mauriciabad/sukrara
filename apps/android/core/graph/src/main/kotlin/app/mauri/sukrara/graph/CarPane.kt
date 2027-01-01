// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.GlucoseRange
import kotlin.math.min

// VD-1 requires 4.5:1. Keep headroom for video colour conversion and the translucent graph band.
// The phone, music cover and widget palettes are independent of this host.
private val carDay =
    GraphPalette.LIGHT.copy(
        inkSoft = 0xFF515158.toInt(),
        veryLow = 0xFF8C1308.toInt(),
        low = 0xFFB21717.toInt(),
        tight = 0xFF006B30.toInt(),
        target = 0xFF456700.toInt(),
        high = 0xFF8C5100.toInt(),
        veryHigh = 0xFFA33000.toInt(),
        extremelyHigh = 0xFF8C177C.toInt(),
    )
private val carNight =
    GraphPalette.DARK.copy(
        inkSoft = 0xFFB2B2BC.toInt(),
        veryLow = 0xFFFF787D.toInt(),
        low = 0xFFFF9890.toInt(),
        veryHigh = 0xFFFF9254.toInt(),
        extremelyHigh = 0xFFF182DB.toInt(),
    )

internal fun carPanePalette(dark: Boolean) = if (dark) carNight else carDay

/**
 * Android Auto's centre display and its Settings preview. [inset] is the host's visible rectangle in surface pixels.
 * Null gives the whole picture. An empty rectangle or a disabled display clears every pixel, including any old value.
 * The host supplies [dark] independently of the phone's theme.
 */
fun CarChoices.fullAreaImage(
    model: CardModel,
    config: GraphConfig,
    width: Int,
    height: Int,
    dark: Boolean,
    inset: Rect? = null,
): Bitmap {
    val picture = createBitmap(width, height)
    val palette = carPanePalette(dark)
    picture.eraseColor(palette.bg)
    val visible = Rect(0, 0, width, height)
    if (!screen || (inset != null && !visible.intersect(inset))) return picture
    // The host can report a sliver of the pane while it changes the layout. Never offer a partial number.
    if (visible.width() < 64 || visible.height() < 64) return picture
    val canvas = Canvas(picture)
    // The host can report one uniform outer margin plus a strip for the corner button.
    // Preserve the margin. A different shape can signal a sidebar, a banner or another overlay.
    val margin = visible.left
    val strip = visible.top - margin
    val corner =
        if (useHeaderSpace && width - visible.right == margin && height - visible.bottom == margin &&
            strip in 1..min(visible.width() / 4, (visible.bottom - margin) / 3) && model.autoText(config).current
        ) {
            strip
        } else {
            0
        }
    canvas.clipRect(visible.left, visible.top - corner, visible.right, visible.bottom)
    if (corner > 0) canvas.clipOutRect(visible.right - corner, margin, visible.right, visible.top)
    val layout = CarPane(canvas, RectF(visible), model, config, palette, large, corner.toFloat()).draw()
    GlucoseCard.observer?.invoke(layout)
    return picture
}

/** The same ranges, units, arrows and metrics as the phone. Keep treatments and pump charts off the car display. */
internal fun GraphConfig.carPaneStyle(): CardStyle {
    val panel = appPanelStyle()
    return panel.copy(
        // Secondary metrics stay legible in the car, even when faded on the phone.
        rings = panel.rings.map { it.copy(faded = false) },
        badge = false,
        last = null,
        sensorTime = false,
        graph = panel.graph?.copy(treatments = false, pumpArea = false, pumpLine = emptySet(), pumpParts = emptySet()),
    )
}

/** Layout of the full card and the large reading with a three-hour trace (#420). */
private class CarPane(
    private val canvas: Canvas,
    visible: RectF,
    private val model: CardModel,
    config: GraphConfig,
    private val palette: GraphPalette,
    private val large: Boolean,
    private val corner: Float,
) {
    private val surface = CardSurface.ANDROID_AUTO
    private val style = config.carPaneStyle().copy(rangeSaid = large, headerRightPaddingPx = corner)
    private val bands = style.bands.sane()
    private val status = model.autoText(config)
    private val words = model.words
    private val latest = model.latest
    private val scale = min(visible.width(), visible.height() * 1.2f) / 100
    private val inner =
        RectF(visible).apply {
            top -= corner
            inset(4 * scale, 3 * scale)
        }
    private val small = 4.8f * scale
    private val line = small * 1.45f
    private val layout = CardLayout(surface, CardPart.ALL, style, canvas.width.toFloat(), canvas.height.toFloat(), scale)

    fun draw(): CardLayout {
        if (!status.current || latest == null) {
            val ink = text(small * 1.3f, palette.inkSoft, 600)
            ink.textSize *= min(1f, inner.width() / ink.measureText(status.text).coerceAtLeast(1f))
            ink.textAlign = Paint.Align.CENTER
            canvas.drawText(status.text, inner.centerX(), inner.centerY() - (ink.ascent() + ink.descent()) / 2, ink)
            layout.add("value.none", inner, status.text)
        } else if (!large) {
            card()
        } else if (inner.width() > 2.1f * inner.height()) {
            beside()
        } else {
            stacked()
        }
        return layout
    }

    private fun card() {
        caption(inner.top, inner.width() - corner)
        val area = RectF(inner.left, inner.top + line + 1.5f * scale, inner.right, inner.bottom)
        // Preserve the graph scale and metric sizes when the header moves up.
        val height = area.height() - corner
        val widthDp = if (area.width() > height * 0.8f) 380f else 190f
        part(CardPart.ALL, area, min(area.width() / widthDp, height / 200f))
    }

    /** A wide, low pane leaves more room for both the reading and the line when they sit side by side. */
    private fun beside() {
        val right = inner.left + inner.width() * 0.48f
        val top = inner.top + inner.height() * 0.08f
        caption(top, right - inner.left)
        val value = RectF(inner.left, top + line, right, inner.bottom - inner.height() * 0.08f)
        // The entire left column is clear. Only the trace on the right meets the action.
        part(CardPart.VALUE, value, value.height() / 90f, style.copy(headerRightPaddingPx = 0f))
        trace(RectF(right + 4 * scale, inner.top + corner, inner.right, inner.bottom))
    }

    private fun stacked() {
        val share = if (inner.width() > 1.5f * inner.height()) 0.43f else 0.52f
        val height = min(inner.height() * share, inner.width() * 0.36f)
        val gap = 2 * scale
        val available = inner.height() - line - height - 2 * gap
        val traceHeight = if (corner > 0) available else min(available, inner.width() * 0.8f)
        val top = inner.centerY() - (line + height + 2 * gap + traceHeight) / 2
        caption(top, inner.width() - corner)
        val y = top + line + gap
        part(CardPart.VALUE, RectF(inner.left, y, inner.right, y + height), height / 90f)
        trace(RectF(inner.left, y + height + gap, inner.right, y + height + gap + traceHeight))
    }

    /** The reading time must remain visible even if the car freezes the last frame. */
    private fun caption(top: Float, room: Float) {
        val reading = checkNotNull(latest)
        val at = Freshness.timeText(reading.t, model.nowS, words.locale)
        val label = "$at  ·  ${style.unit.symbol}"
        val sayRange = large && !GlucoseRange.isLo(reading.sgv) && !GlucoseRange.isHi(reading.sgv)
        val range = if (sayRange) RangeState.of(reading.sgv, bands)?.let(words::range) else null
        val bold = text(small * 1.15f, palette.at(bands, reading.sgv), 700)
        val plain = text(small, palette.inkSoft, 600)
        val gap = if (range == null) 0f else small * 0.6f
        val fit = min(1f, room / (plain.measureText(label) + gap + (range?.let(bold::measureText) ?: 0f)).coerceAtLeast(1f))
        bold.textSize *= fit
        plain.textSize *= fit
        var left = inner.left
        val middle = top + line / 2
        if (range != null) {
            canvas.drawText(range, left, middle + bold.textSize * ValueGlyphs.CAP / 2, bold)
            layout.add("value.range", RectF(left, top, left + bold.measureText(range), top + line), range)
            left += bold.measureText(range) + gap
        }
        canvas.drawText(label, left, middle + plain.textSize * ValueGlyphs.CAP / 2, plain)
        layout.add("time.text", RectF(left, top, left + plain.measureText(label), top + line), at)
        layout.add("value.unit", info = style.unit.symbol)
    }

    private fun text(size: Float, colour: Int, weight: Int) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colour
            textSize = size
            typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        }

    private fun part(part: CardPart, box: RectF, density: Float, cardStyle: CardStyle = style) {
        val saved = canvas.save()
        canvas.translate(box.left, box.top)
        val result = GlucoseCard.draw(canvas, box.width(), box.height(), model, cardStyle, palette, density, surface, part)
        canvas.restoreToCount(saved)
        for (e in result.elements) {
            layout.add(e.name, e.box?.let { RectF(it).apply { offset(box.left, box.top) } }, e.info, e.exact)
        }
    }

    private fun trace(box: RectF) {
        val reading = checkNotNull(latest)
        MiniGraph.draw(
            canvas,
            box,
            model.readings,
            model.nowS,
            bands,
            old = false,
            trend = reading.rate != null,
            inks =
                MiniGraph.Inks(
                    line = palette.ink,
                    limits = palette.inkSoft,
                    band = ColorUtils.setAlphaComponent(palette.tight, 0x29),
                    dot = palette.at(bands, reading.sgv),
                ),
            d = scale / 2,
            labels = MiniGraph.Labels(small * 0.95f, limit = { style.unit.text(it, words.locale) }, ago = { words.shortDuration(it) }),
            rec = layout,
        )
    }
}
