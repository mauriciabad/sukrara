// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package android.view.animation

class PathInterpolator(private val a: Float, private val b: Float, private val c: Float, private val d: Float) {
    fun getInterpolation(x: Float): Float {
        if (x <= 0f || x >= 1f) return x.coerceIn(0f, 1f)
        fun f(t: Float, p: Float, q: Float) = 3 * (1 - t) * (1 - t) * t * p + 3 * (1 - t) * t * t * q + t * t * t
        var lo = 0f; var hi = 1f
        repeat(24) { val m = (lo + hi) / 2; if (f(m, a, c) < x) lo = m else hi = m }
        return f((lo + hi) / 2, b, d)
    }
}
