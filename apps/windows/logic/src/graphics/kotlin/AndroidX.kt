// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package androidx.core.graphics

import android.graphics.Color
import android.graphics.Path

fun createBitmap(w: Int, h: Int) = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)

object PathParser {
    fun createPathFromPathData(d: String): Path = Path().apply { addPath(Path().also { it.put(org.jetbrains.skia.Path.makeFromSVGString(d)) }) }
}

object ColorUtils {
    fun setAlphaComponent(c: Int, a: Int) = (c and 0xFFFFFF) or (a shl 24)
    fun compositeColors(f: Int, b: Int): Int {
        val fa = Color.alpha(f); val ba = Color.alpha(b); val a = 255 - (255 - ba) * (255 - fa) / 255
        fun ch(x: Int, y: Int) = if (a == 0) 0 else (255 * x * fa + y * ba * (255 - fa)) / (a * 255)
        return Color.argb(a, ch(Color.red(f), Color.red(b)), ch(Color.green(f), Color.green(b)), ch(Color.blue(f), Color.blue(b)))
    }
    fun calculateLuminance(c: Int): Double {
        fun l(v: Int): Double { val s = v / 255.0; return if (s < 0.04045) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
        return 0.2126 * l(Color.red(c)) + 0.7152 * l(Color.green(c)) + 0.0722 * l(Color.blue(c))
    }
    fun calculateContrast(f: Int, b: Int): Double {
        val x = calculateLuminance(if (Color.alpha(f) < 255) compositeColors(f, b) else f) + 0.05; val y = calculateLuminance(b) + 0.05
        return maxOf(x, y) / minOf(x, y)
    }
    fun blendARGB(a: Int, b: Int, r: Float): Int {
        fun m(x: Int, y: Int) = (x * (1 - r) + y * r).toInt()
        return Color.argb(m(Color.alpha(a), Color.alpha(b)), m(Color.red(a), Color.red(b)), m(Color.green(a), Color.green(b)), m(Color.blue(a), Color.blue(b)))
    }
}
