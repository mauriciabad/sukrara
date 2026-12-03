// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import kotlin.math.abs

/**
 * The payload's `hist` (contracts/watchface/payload README "hist"): the history's slots as one string, a character per
 * slot, oldest first, instead of a list of numbers, which Garmin's serialization writes at 5 bytes each (#255). Each
 * character is one of the 91 from `#` to `~` without `\` (nothing JSON or Monkey C escapes): its index − 44 is the
 * change from the reading before it (mg/dL); `}` (89) is a gap; `~` (90) is a reading of its own in the next two
 * characters (91 × the first + the second), as the first reading always is, and any more than 44 from the one before.
 */
object WatchHistory {
    /** The alphabet, by index. */
    val SYMBOLS: String = (0x23..0x7E).filter { it != 0x5C }.map { it.toChar() }.joinToString("")

    /** The largest change one character carries, mg/dL. */
    const val DELTA = 44
    const val GAP = 89
    const val OWN = 90

    /** [slots] (mg/dL, null = no reading there), oldest first, as `hist`. */
    fun pack(slots: List<Int?>): String =
        buildString {
            var prev: Int? = null
            for (v in slots) {
                when {
                    v == null -> {
                        append(SYMBOLS[GAP])
                    }

                    prev != null && abs(v - prev) <= DELTA -> {
                        append(SYMBOLS[v - prev + DELTA])
                    }

                    else -> {
                        append(SYMBOLS[OWN]).append(SYMBOLS[v / SYMBOLS.length]).append(SYMBOLS[v % SYMBOLS.length])
                    }
                }
                if (v != null) prev = v
            }
        }

    /** `hist` back to its slots (the watch's SukraraFace.readings): the tests. */
    fun unpack(hist: String): List<Int?> {
        val out = mutableListOf<Int?>()
        var v = 0
        var i = 0
        while (i < hist.length) {
            when (val k = SYMBOLS.indexOf(hist[i])) {
                GAP -> {
                    out += null
                }

                OWN -> {
                    v = SYMBOLS.indexOf(hist[i + 1]) * SYMBOLS.length + SYMBOLS.indexOf(hist[i + 2])
                    out += v
                    i += 2
                }

                else -> {
                    v += k - DELTA
                    out += v
                }
            }
            i++
        }
        return out
    }
}
