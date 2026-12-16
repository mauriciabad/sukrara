// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.pumpcare

/**
 * The pump's clock as CareLink last placed it (its newest `CareLinkAnchor`): [offsetS] = the pump clock's UTC offset
 * (s; the anchor's `offsetS` negated), [t] = the last upload it held for (epoch s).
 */
data class PumpClockNow(
    val offsetS: Long,
    val t: Long,
)

/**
 * The new-time-zone prompt (docs/50 "Alerts and prompts", docs/54 L3; pure): a MiniMed 780G's clock is set by hand and
 * runs its basal pattern, so after a trip (or a daylight-saving change) the pump keeps the old time. When the pump's
 * clock and this phone's are *Difference allowed* (`pump.clockApartMin`, [APART_S] by default) or more apart, ask once per
 * mismatch (the pair of offsets) to set the pump's time; it goes when they match again (and a later trip asks again), when
 * CareLink no longer says ([GONE_S]), or when she swipes it (that pair stays quiet) or turns it off. CareLink only: it is where Sukrara learns the pump's clock.
 */
object PumpClockPrompt {
    /** The default: a time zone, not drift (the pump's own drift is minutes; zones are 30 min+). */
    const val APART_S = 30 * 60L

    /** A pump clock heard this recently decides (CareLink polls every few minutes). */
    const val FRESH_S = 3600L

    /** Older than this, Sukrara no longer knows the pump's clock: what was up goes. */
    const val GONE_S = 12 * 3600L

    sealed interface Step {
        /** Show the prompt for [key]: the pump's clock is [apartS] behind this phone's (negative: ahead). */
        data class Ask(
            val key: String,
            val apartS: Long,
        ) : Step

        /** Take it away (and forget the swiped pair: the clocks match again). */
        data class Clear(
            val forget: Boolean,
        ) : Step

        /** Nothing changes. */
        data object Keep : Step
    }

    /**
     * How far the pump's clock is behind this phone's now (s; negative: ahead) while they differ by [atS] or more
     * and CareLink still says it ([GONE_S]); null = they match, or nothing to say ([on] off, no clock).
     */
    fun apart(
        on: Boolean,
        pump: PumpClockNow?,
        phoneOffsetS: Long,
        now: Long,
        atS: Long = APART_S,
    ): Long? {
        if (!on || pump == null || now - pump.t > GONE_S) return null
        return (phoneOffsetS - pump.offsetS).takeIf { kotlin.math.abs(it) >= atS }
    }

    /** The mismatch's key: the pair of offsets (a swipe is remembered for it). */
    fun key(
        pumpOffsetS: Long,
        phoneOffsetS: Long,
    ): String = "$pumpOffsetS/$phoneOffsetS"

    /**
     * At [now]: [on] the setting (and this phone is the wearer's), [pump] CareLink's newest pump clock (null = none),
     * [phoneOffsetS] this phone's UTC offset now, [asked] the pair up now ("" = none), [seen] the pair she swiped, [atS]
     * *Difference allowed*.
     */
    fun step(
        on: Boolean,
        pump: PumpClockNow?,
        phoneOffsetS: Long,
        now: Long,
        asked: String,
        seen: String,
        atS: Long = APART_S,
    ): Step {
        if (!on || pump == null || now - pump.t > GONE_S) return if (asked.isNotEmpty()) Step.Clear(forget = false) else Step.Keep
        // an old pump clock asks nothing new and takes nothing away: she may not have set it yet
        if (now - pump.t > FRESH_S) return Step.Keep
        val apart = phoneOffsetS - pump.offsetS
        if (kotlin.math.abs(apart) < atS) {
            return if (asked.isNotEmpty() || seen.isNotEmpty()) Step.Clear(forget = true) else Step.Keep
        }
        val k = key(pump.offsetS, phoneOffsetS)
        return if (k == asked || k == seen) Step.Keep else Step.Ask(k, apart)
    }
}
