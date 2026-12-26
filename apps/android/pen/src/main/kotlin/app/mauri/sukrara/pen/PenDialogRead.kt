// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import app.mauri.sukrara.core.model.PenFill
import kotlinx.serialization.Serializable

/**
 * *Next time, just tap your pen* (after rapid insulin typed by hand while a pen is read): at most once a day and three
 * times in all ([shown] so far, the last on epoch [day]).
 */
@Serializable
data class PenTapHint(
    val shown: Int = 0,
    val day: Long = -1,
) {
    fun due(today: Long): Boolean = shown < MAX && day != today

    fun shownOn(today: Long): PenTapHint = PenTapHint(shown + 1, today)

    companion object {
        const val MAX = 3
    }
}

/** What Add treatment shows of a read ([TagRead]): the newest injection the read logged, or the read's words; null = nothing. */
internal fun TagRead.fill(text: PenCardText): PenFill? {
    val st = (this as? TagRead.Shown)?.state ?: return null
    val newest = st.entries.maxByOrNull { it.t }
    return if (newest == null) {
        PenFill.Said(text.card(st).title, error = st.stage == PenReadState.Stage.Failed)
    } else {
        PenFill.Logged(newest.k, newest.a, newest.pr ?: 0.0, newest.t, also = st.entries.size - 1)
    }
}
