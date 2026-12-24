// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.dexcomapp

/**
 * How the Dexcom app posts around a reading, for the diagnostic log (docs/56 "A number that repeats"): one log of somebody
 * else's shows three posts within 2 s whenever a reading comes. If that holds with an equal number and never while the
 * sensor is out of range, a steady glucose can count as readings one day; only a real phone tells. A line per group of posts
 * that came together or brought another number, never the number: counts and times only.
 */
class DexcomBursts {
    private class Group(
        val from: Long,
        var posts: Int = 0,
        var changed: Boolean = false,
        var graph: String = "none",
        var sinceReadingS: Long? = null,
    )

    private var group: Group? = null
    private var graph: Int? = null
    private var otherAt = Long.MIN_VALUE / 2

    /** The app's other always-on post, at [t] (epoch s). */
    fun other(t: Long) {
        otherAt = t
    }

    /**
     * A post of the glucose at [t]: whether its number is [changed], a fingerprint of its [picture] (null = none), and how
     * long after the last reading it came. The line of the group before it, null = nothing to say.
     */
    fun post(
        t: Long,
        changed: Boolean,
        picture: Int?,
        sinceReadingS: Long?,
    ): String? {
        val line = group?.takeIf { t - it.from !in 0..TOGETHER_S }?.let(::line)
        val now = group?.takeIf { t - it.from in 0..TOGETHER_S } ?: Group(t, sinceReadingS = sinceReadingS)
        now.posts++
        now.changed = now.changed || changed
        if (picture != null) {
            now.graph = if (graph != null && graph != picture) "changed" else now.graph.takeIf { it == "changed" } ?: "same"
            graph = picture
        }
        group = now
        return line
    }

    private fun line(g: Group): String? {
        if (g.posts < 2 && !g.changed) return null
        val number = if (g.changed) "changed" else "same"
        val since = g.sinceReadingS?.let { "$it s after the last reading" } ?: "no reading before"
        val other = if (otherAt - g.from in -1..TOGETHER_S + 1) "yes" else "no"
        return "dexcom burst: ${g.posts} posts in $TOGETHER_S s, number $number, $since, graph ${g.graph}, other post $other"
    }

    private companion object {
        const val TOGETHER_S = 2L
    }
}
