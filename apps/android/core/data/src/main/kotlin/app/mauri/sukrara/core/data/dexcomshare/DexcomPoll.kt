// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.dexcomshare

import kotlinx.serialization.Serializable

/**
 * What the sign-ins of one account left behind (poll.json `tries`), kept with it: a restart grants no try. Refusals and
 * locks are counted apart, and only a sign-in Dexcom took clears them: a lock, no network or a server in trouble between
 * two refusals never makes the next one the first again.
 */
@Serializable
data class DexcomTries(
    val refusals: Int = 0,
    val refusedS: Long = 0,
    val locks: Int = 0,
    val lockedS: Long = 0,
) {
    /** After a sign-in that met [outcome] at [nowS]; anything but a refusal or a lock leaves it as it is. */
    fun after(
        outcome: DexcomOutcome?,
        nowS: Long,
    ): DexcomTries =
        when (outcome) {
            DexcomOutcome.Refused -> copy(refusals = refusals + 1, refusedS = nowS)
            DexcomOutcome.Locked -> copy(locks = locks + 1, lockedS = nowS)
            else -> this
        }

    /** After [round], which ended at [nowS]. */
    fun after(
        round: DexcomRound,
        nowS: Long,
    ): DexcomTries = (if (round.signedIn) DexcomTries() else this).after(round.outcome, nowS)

    /**
     * Seconds until the source may sign in by itself: both waits count, the longer one holds. 0 = now, null = never, only
     * the person. A clock set back never makes a wait longer than it was.
     */
    fun waitS(nowS: Long): Long? {
        val refused = left(DexcomOutcome.Refused, refusals, refusedS, nowS) ?: return null
        val locked = left(DexcomOutcome.Locked, locks, lockedS, nowS) ?: return null
        return maxOf(refused, locked)
    }

    private fun left(
        outcome: DexcomOutcome,
        count: Int,
        atS: Long,
        nowS: Long,
    ): Long? {
        if (count == 0) return 0
        val wait = DexcomPoll.afterS(outcome, count) ?: return null
        return (atS + wait - nowS).coerceIn(0, wait)
    }
}

/** When Dexcom Share is asked again (contracts/sources/dexcomshare/poll.json; docs/56 D5, D6). */
object DexcomPoll {
    const val CADENCE_S = 300L

    /** How long after a reading is due the call goes: 20 s at first, then what the answers teach ([learned]). */
    const val MARGIN_S = 20L
    const val MARGIN_DOWN_S = 5L
    const val MARGIN_HOLD = 2
    const val MARGIN_MAX_S = 150L

    /** The reading due isn't there: again after each of these. */
    val RETRY_S = listOf(30L, 60L, 90L)
    const val MIN_S = 15L
    val BACKOFF_S = listOf(60L, 120L, 300L, 600L)

    /** A refused password is tried once more by itself (a server in trouble has refused good ones), and never again. */
    val REFUSED_S = listOf(900L)

    /** A try during the lock makes it longer. */
    val LOCKED_S = listOf(1800L, 3600L)
    const val RATE_LIMITED_MIN_S = 600L
    const val RETIRED_S = 1800L

    /** After this many odd answers to the readings call a new session is asked for, at most once in [RENEW_EVERY_S]. */
    const val RENEW_AFTER = 3
    const val RENEW_EVERY_S = 3600L

    /** What the answers taught: the [marginS], the readings found in time in a row, the calls that missed the one due. */
    data class Timing(
        val marginS: Long = MARGIN_S,
        val streak: Int = 0,
        val misses: Int = 0,
    )

    private fun due(
        newestS: Long,
        nowS: Long,
        marginS: Long,
    ) = minOf(newestS, nowS) + CADENCE_S + marginS

    /**
     * The timing after an answer at [nowS] whose newest reading is [foundS] (null = none), [beforeS] the newest known
     * before it. A reading that wasn't there at its call and was at a later one says how late Share has it: the margin
     * goes half the way there. In time [MARGIN_HOLD] times in a row: a little sooner again. A reading more than a cadence
     * old says nothing (a phone that was away caught up).
     */
    fun learned(
        t: Timing,
        nowS: Long,
        beforeS: Long?,
        foundS: Long?,
    ): Timing {
        if (foundS == null || beforeS == null || foundS <= beforeS) {
            val late = beforeS != null && nowS >= due(beforeS, nowS, t.marginS)
            return if (late) t.copy(misses = t.misses + 1) else t
        }
        val age = nowS - foundS
        if (t.misses > 0) {
            val margin = if (age <= CADENCE_S) minOf(t.marginS + maxOf(0, age - t.marginS + 1) / 2, MARGIN_MAX_S) else t.marginS
            return Timing(margin)
        }
        val streak = t.streak + 1
        return if (streak >= MARGIN_HOLD) Timing(maxOf(t.marginS - MARGIN_DOWN_S, MARGIN_S)) else t.copy(streak = streak)
    }

    /**
     * Seconds to the next call after an answer: the margin after the next reading is due; not there: [RETRY_S], then once
     * for each reading due. A reading stamped ahead of this clock counts as now. No reading at all: a cadence.
     */
    fun timedS(
        nowS: Long,
        newestS: Long?,
        t: Timing,
    ): Long {
        newestS ?: return CADENCE_S
        var at = due(newestS, nowS, t.marginS)
        if (at > nowS) return maxOf(at - nowS, MIN_S)
        if (t.misses <= RETRY_S.size) return RETRY_S[maxOf(t.misses, 1) - 1]
        at += -Math.floorDiv(at - nowS - MIN_S, CADENCE_S) * CADENCE_S
        return at - nowS
    }

    /**
     * Seconds to the next call after a round that ended in [outcome], [failures] = how many in a row ended in it; null =
     * only when the person acts.
     */
    fun afterS(
        outcome: DexcomOutcome?,
        failures: Int = 1,
        nowS: Long = 0,
        newestS: Long? = null,
        timing: Timing = Timing(),
        retryAfterS: Long? = null,
    ): Long? =
        when (outcome) {
            null -> null
            DexcomOutcome.Ok -> timedS(nowS, newestS, timing)
            DexcomOutcome.Refused -> REFUSED_S.getOrNull(failures.coerceAtLeast(1) - 1)
            DexcomOutcome.Retired -> RETIRED_S
            DexcomOutcome.RateLimited -> maxOf(RATE_LIMITED_MIN_S, retryAfterS ?: 0)
            DexcomOutcome.Locked -> LOCKED_S.step(failures)
            DexcomOutcome.Network, DexcomOutcome.Server -> BACKOFF_S.step(failures)
        }

    /**
     * Whether the next round asks for a new session although nobody said the kept one is over: [odd] = the odd answers since
     * the last good one ([DexcomAnswer.Odd]), [renewedS] = when the last such try was (null = never).
     */
    fun renews(
        odd: Int,
        nowS: Long,
        renewedS: Long?,
    ) = odd >= RENEW_AFTER && (renewedS == null || nowS - renewedS >= RENEW_EVERY_S)

    private fun List<Long>.step(failures: Int) = this[(failures.coerceAtLeast(1) - 1).coerceAtMost(size - 1)]
}
