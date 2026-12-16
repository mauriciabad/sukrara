// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkPoll
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.wake.SleepPoll
import app.mauri.sukrara.core.model.wake.Wakes
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * When the CareLink channel asks next (#315), on time on a sleeping phone ([Wakes]). MiniMed Mobile's notification ([news], [changed]) brings the
 * call forward to when CareLink has what it announced (poll.json `news`); it never adds one to a steady pump's 12 an
 * hour, and a change adds at most two, [CareLinkPoll.NEWS_CHANGES_H] times an hour.
 */
internal class CareLinkTimer(
    private val clock: Clock,
    wakes: Wakes,
) {
    private val slot = wakes.slot(::wake)
    private val poke = Channel<Unit>(Channel.CONFLATED)
    private val rounds = MutableStateFlow(0L)

    // all under this object's lock
    private var plannedS = NEVER
    private var movable = false
    private var now = false
    private var lastS = 0L
    private var seenS = 0L
    private var changeS = 0L
    private var again = false
    private val changes = ArrayDeque<Long>()

    /** No call before this, whatever asks (a 429's wait). */
    private var holdS = 0L

    /** The last answer (0 = none yet): an hour without one, the phone is woken for CareLink as rarely as it can be. */
    private var answeredS = 0L

    private fun nowS() = clock.now().epochSecond

    /** One exact wake-up at this epoch second, replacing the last; null = none. */
    private fun alarm(at: Long?) {
        if (at == null) return slot.cancel()
        val inS = at - nowS()
        val down = answeredS in 1..nowS() - SleepPoll.QUIET_S
        slot.plan(inS * 1000, (if (down) maxOf(inS, SleepPoll.RARE_S) else inS) * 1000)
    }

    /** Ask now (*Try again*, the network back), unless CareLink asked to wait. */
    fun ask() {
        synchronized(this) { now = true }
        poke.trySend(Unit)
    }

    /** A new sign-in ends the old one's wait. */
    fun release() {
        synchronized(this) { holdS = 0L }
        poke.trySend(Unit)
    }

    /** The notification showed a new reading at [atS]: CareLink has it, and the pump's doses, a moment later. */
    fun news(atS: Long) {
        synchronized(this) {
            seenS = maxOf(seenS, atS)
            if (!move()) return
        }
        poke.trySend(Unit)
    }

    /** The notification's picture or message changed at [atS], or a pump alert came or went. */
    fun changed(atS: Long) {
        synchronized(this) {
            while (changes.isNotEmpty() && changes.first() <= atS - HOUR_S) changes.removeFirst()
            if (changes.size >= CareLinkPoll.NEWS_CHANGES_H) return
            changes += atS
            changeS = atS
            again = false
        }
        news(atS)
    }

    /** Brings the planned call forward to the newest news after the last call; false = it stays. */
    private fun move(): Boolean {
        if (!movable || plannedS == NEVER || seenS <= lastS) return false
        val at = CareLinkPoll.news(seenS, lastS, plannedS)
        if (at >= plannedS) return false
        plannedS = at
        alarm(at)
        return true
    }

    /** Returns once a 429's wait is over (at once without one): the channel starting again never asks inside it. */
    suspend fun held() {
        val until = synchronized(this) { holdS.also { if (it > nowS()) alarm(it) } }
        while (synchronized(this) { holdS } > nowS()) {
            withTimeoutOrNull(minOf(until - nowS(), TICK_MS / 1000).coerceAtLeast(1) * 1000) { poke.receive() }
        }
    }

    /** A round starts. */
    fun asking() =
        synchronized(this) {
            lastS = nowS()
            plannedS = NEVER
            now = false
            if (answeredS == 0L) answeredS = lastS
            slot.started()
        }

    /**
     * The round ended in [outcome]: the next one at [atS] (null = only when the person acts), sooner for news it hadn't
     * seen; [heardS] = the pump's last status in the answer.
     */
    fun asked(
        outcome: CareLinkPoll.Outcome,
        atS: Long?,
        heardS: Long?,
    ) {
        synchronized(this) {
            holdS = if (outcome == CareLinkPoll.Outcome.RateLimited) atS ?: 0L else 0L
            if (outcome == CareLinkPoll.Outcome.Ok) answeredS = nowS()
            movable = outcome == CareLinkPoll.Outcome.Ok || outcome == CareLinkPoll.Outcome.Network
            plannedS = atS ?: NEVER
            if (outcome == CareLinkPoll.Outcome.Ok && changeS in 1..lastS && plannedS != NEVER) {
                if (again) {
                    changeS = 0L
                } else {
                    plannedS = CareLinkPoll.again(changeS, heardS, nowS(), plannedS)
                    again = true
                    if (heardS != null && heardS >= changeS) changeS = 0L
                }
            }
            if (!move()) alarm(plannedS.takeIf { it != NEVER })
        }
        rounds.value += 1
    }

    /** Waits for the next round's time; [tick] every [TICK_MS] awake. */
    suspend fun await(tick: () -> Unit) {
        while (true) {
            val left =
                synchronized(this) {
                    val t = nowS()
                    if ((now || t >= plannedS) && t >= holdS) return
                    (if (now) holdS else maxOf(plannedS, holdS)) - t
                }
            withTimeoutOrNull(minOf(left, TICK_MS / 1000) * 1000) { poke.receive() }
            tick()
        }
    }

    /** The alarm rang: the round it was set for runs (also when the wall clock moved), and this returns when it ended. */
    private suspend fun wake() {
        val before = rounds.value
        synchronized(this) { if (plannedS != NEVER) now = true }
        poke.trySend(Unit)
        rounds.first { it > before }
    }

    /** The channel stopped: nothing wakes the phone for it. */
    fun stop() {
        synchronized(this) {
            plannedS = NEVER
            movable = false
            alarm(null)
        }
        rounds.value += 1
    }

    private companion object {
        const val NEVER = Long.MAX_VALUE
        const val HOUR_S = 3600L
        const val TICK_MS = 30_000L
    }
}
