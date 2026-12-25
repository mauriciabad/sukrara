// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import kotlin.math.abs

/** A number in an online source's answer: every source's JSON is read through here (contracts/sources, the Mac's `AnswerNumber`). */
object AnswerNumber {
    /** No time (in ms), amount or glucose is this large; an `Instant` made of one that is throws. */
    private const val ABSURD = 1e15

    /** [d], null when it is absurd (NaN and the infinite too). */
    fun sane(d: Double?): Double? = d?.takeIf { abs(it) < ABSURD }
}
