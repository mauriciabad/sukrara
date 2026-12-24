// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

import app.mauri.sukrara.core.platform.formatRoot
import kotlin.math.roundToInt

/**
 * One picture of MiniMed's status notification (the SmartGuard shield, its suspend mark, a message's icon) as facts
 * (#315): MiniMed draws the pump's state into it, so another picture means the pump's state may have changed, and
 * CareLink is asked what it is. Sukrara never names a state from a picture: [line] goes to the diagnostic log beside
 * CareLink's own words, which is what could prove one day which picture means what. It holds nothing of the person.
 */
data class MiniMedPicture(
    val width: Int,
    val height: Int,
    /** The same picture gives the same one: its colours over an 8 × 8 grid, hashed. */
    val sign: String,
    /** The colours that fill the most of it (0xRRGGBB → whole percent of its opaque pixels), most first. */
    val colours: List<Pair<Int, Int>>,
) {
    val line: String
        get() = "${width}x$height $sign" + colours.joinToString("") { (c, p) -> " #%06x %d%%".formatRoot(c, p) }

    companion object {
        /** The views whose picture says something of the pump's state. */
        val VIEWS = listOf("auto_mode_shield", "plgm_state", "message_icon")

        private const val CELLS = 8
        private const val OPAQUE = 200
        private const val MAX_COLOURS = 4
        private const val MIN_PERCENT = 2

        /** [px]: [width] × [height] ARGB pixels, row by row; null = nothing in it. */
        fun of(
            px: IntArray,
            width: Int,
            height: Int,
        ): MiniMedPicture? {
            if (width <= 0 || height <= 0 || px.size < width * height) return null
            // sums per grid cell: alpha, and colour weighted by it
            val sums = LongArray(CELLS * CELLS * 5)
            val buckets = HashMap<Int, LongArray>()
            var opaque = 0L
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val c = px[y * width + x]
                    val a = c ushr 24
                    val r = c shr 16 and 0xFF
                    val g = c shr 8 and 0xFF
                    val b = c and 0xFF
                    val i = (y * CELLS / height * CELLS + x * CELLS / width) * 5
                    sums[i] += a.toLong()
                    sums[i + 1] += (r * a).toLong()
                    sums[i + 2] += (g * a).toLong()
                    sums[i + 3] += (b * a).toLong()
                    sums[i + 4] += 1L
                    if (a >= OPAQUE) {
                        opaque++
                        val n = buckets.getOrPut((r shr 5 shl 6) or (g shr 5 shl 3) or (b shr 5)) { LongArray(4) }
                        n[0]++
                        n[1] += r.toLong()
                        n[2] += g.toLong()
                        n[3] += b.toLong()
                    }
                }
            }
            if (sums.filterIndexed { i, _ -> i % 5 == 0 }.all { it == 0L }) return null
            var hash = 0xcbf29ce484222325uL
            for (i in sums.indices step 5) {
                val n = maxOf(1L, sums[i + 4])
                val a = sums[i]
                val cell = intArrayOf((a / n).toInt()) + IntArray(3) { k -> if (a == 0L) 0 else (sums[i + 1 + k] / a).toInt() }
                for (v in cell) hash = (hash xor (v shr 6).toULong()) * 0x100000001b3uL
            }
            val colours =
                buckets.values
                    .sortedByDescending { it[0] }
                    .take(MAX_COLOURS)
                    .map { n ->
                        val rgb = ((n[1] / n[0]).toInt() shl 16) or ((n[2] / n[0]).toInt() shl 8) or (n[3] / n[0]).toInt()
                        rgb to (n[0] * 100.0 / opaque).roundToInt()
                    }.filter { it.second >= MIN_PERCENT }
            return MiniMedPicture(width, height, "%016x".formatRoot(hash.toLong()).take(8), colours)
        }
    }
}
