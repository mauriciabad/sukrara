// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.wake

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * THE wake-ups of what waits for something outside the phone (the internet sources, the followers' link, the sensor's
 * reconnection): one exact alarm for all of them ([alarm]), so a sleeping phone is on time and wakes once for several.
 *
 * A coroutine's delay runs on the CPU's uptime, which stops while the phone sleeps (#315): a 5-minute wait on a phone
 * awake a few seconds in each 5 minutes takes 20 minutes or more. Everything here counts on the [elapsed] clock, which
 * runs on through the sleep and never jumps with the wall clock.
 *
 * A waiter says when it is due, and until when a sleeping phone may leave it ([Slot.plan]): awake, it goes on when due; the
 * alarm is set for the earliest of those latest times, and when it rings every waiter already due goes on with it.
 */
class Wakes(
    /** The clock that counts the phone's sleep, in ms (`SystemClock.elapsedRealtime`). */
    private val elapsed: () -> Long,
    /** One exact wake-up this many ms from now ([rang] then), replacing the last; null = none. */
    private val alarm: (Long?) -> Unit,
) {
    /** One waiter's wake-up. [ring]: runs it, and returns when it is done (the phone stays awake for it); [loop]: [loopSlot]. */
    inner class Slot internal constructor(
        internal val loop: Boolean,
        private val ring: suspend () -> Unit,
    ) {
        /** Counts each [plan] and [cancel], in the locked step that sets the alarm: a loop's round is over at the next one. */
        internal val plans = MutableStateFlow(0L)

        internal suspend fun rung(plansBefore: Long) {
            ring()
            if (loop) plans.first { it > plansBefore }
        }

        internal var dueAt = NEVER
        internal var latestAt = NEVER

        /** Its round isn't over: rung then, so a call the sleep cut short gets the phone awake again and ends. */
        internal var guardAt = NEVER

        /** Due in [dueMs]; a sleeping phone is woken for it in [latestMs] (null: never, it rides another's wake-up). */
        fun plan(
            dueMs: Long,
            latestMs: Long? = dueMs,
        ) = synchronized(this@Wakes) {
            plans.value += 1
            val now = elapsed()
            dueAt = now + dueMs.coerceAtLeast(0)
            latestAt = latestMs?.let { now + maxOf(it, dueMs, 0) } ?: NEVER
            guardAt = NEVER
            slots += this
            arm()
        }

        /** Its round goes on, guarded until the next [plan] or [cancel]. */
        fun started() =
            synchronized(this@Wakes) {
                dueAt = NEVER
                latestAt = NEVER
                guardAt = elapsed() + GUARD_MS
                slots += this
                arm()
            }

        /** Nothing wakes the phone for it any more. */
        fun cancel() =
            synchronized(this@Wakes) {
                plans.value += 1
                dueAt = NEVER
                latestAt = NEVER
                guardAt = NEVER
                slots -= this
                arm()
            }

        internal fun wakeAt() = minOf(latestAt, guardAt)
    }

    /** The ones with something to wait for. */
    private val slots = LinkedHashSet<Slot>()
    private var armed = NEVER

    fun slot(ring: suspend () -> Unit): Slot = Slot(loop = false, ring)

    /** A loop's: [poke] ends its wait, and the round it starts is over when the loop plans the next one or [Slot.cancel]s. */
    fun loopSlot(poke: () -> Unit): Slot = Slot(loop = true) { poke() }

    /** A loop's timer: [WakeTimer.await] between its rounds. */
    fun timer(): WakeTimer = WakeTimer(this, elapsed)

    /** The alarm for the earliest wake-up, set only when that changed. Under the lock. */
    private fun arm(force: Boolean = false) {
        val at = slots.minOfOrNull { it.wakeAt() } ?: NEVER
        if (at == armed && !force) return
        armed = at
        alarm(if (at == NEVER) null else (at - elapsed()).coerceAtLeast(0))
    }

    /**
     * The phone is awake and stays so while this runs: the alarm rang, or the screen came on. Every waiter already due goes on,
     * and a round already running (a loop that went on by itself as the alarm rang, #332) is waited for too, until its guard
     * at most. Returns when they ended, true when there was one.
     */
    suspend fun rang(): Boolean {
        val now = elapsed()
        val (due, running) =
            synchronized(this) {
                val running = slots.filter { it.guardAt != NEVER && it.guardAt > now }.map { Triple(it, it.plans.value, it.guardAt - now) }
                val due = slots.filter { minOf(it.dueAt, it.guardAt) <= now }.map { it to it.plans.value }
                due.forEach { (it, _) ->
                    it.dueAt = NEVER
                    it.latestAt = NEVER
                    it.guardAt = now + GUARD_MS
                }
                // the alarm that rang is spent, also when the clock says it came a moment early
                arm(force = true)
                due to running
            }
        coroutineScope {
            due.forEach { (s, plans) -> launch { ring(s, plans, now + GUARD_MS) } }
            running.forEach { (s, plans, guardMs) -> launch { over(s, plans, guardMs) } }
        }
        return due.isNotEmpty() || running.isNotEmpty()
    }

    /** Returns when the round [s] runs is over and its next alarm set, after [guardMs] at most: its guard's alarm is set still. */
    private suspend fun over(
        s: Slot,
        plansBefore: Long,
        guardMs: Long,
    ) {
        withTimeoutOrNull(guardMs) { s.plans.first { it > plansBefore } }
        // the count goes up before the alarm is set, both under the lock
        synchronized(this) { armed }
    }

    /** One that fails never costs the others their turn; one cut short keeps its guard. */
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private suspend fun ring(
        s: Slot,
        plansBefore: Long,
        guard: Long,
    ) {
        try {
            s.rung(plansBefore)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Unit
        }
        synchronized(this) {
            // a loop's next alarm is set once this has the lock. Any other: nothing planned since, the ring was all there was to
            // do. A loop's guard is never taken here: without it a round the sleep cut short would have no alarm left
            if (!s.loop && s.guardAt == guard) s.cancel()
        }
    }

    companion object {
        internal const val NEVER = Long.MAX_VALUE

        /** A round that isn't over gets the phone awake again after this, until it ends. */
        const val GUARD_MS = 120_000L

        /** Wake-ups that go nowhere (tests, previews): waits end by the clock alone. */
        fun none(elapsed: () -> Long) = Wakes(elapsed) {}
    }
}

/**
 * The wait between a loop's rounds, on time on a sleeping phone ([Wakes]). The loop runs inside [running] and calls [await] after
 * each round; a round a wake-up started counts as over at the next [await].
 */
class WakeTimer internal constructor(
    wakes: Wakes,
    private val elapsed: () -> Long,
) {
    private val kicks = Channel<Unit>(Channel.CONFLATED)
    private val rings = Channel<Unit>(Channel.CONFLATED)
    private val slot = wakes.loopSlot { rings.trySend(Unit) }

    /** Ask now (a new sign-in, the network back, *Try again*): ends the wait, unless it is held. */
    fun kick() {
        kicks.trySend(Unit)
        rings.trySend(Unit)
    }

    /** The loop's life: nothing wakes the phone for it once [block] ended. */
    suspend fun <T> running(block: suspend () -> T): T {
        try {
            return block()
        } finally {
            slot.cancel()
        }
    }

    /**
     * Waits [waitS] seconds (null = until a kick); a sleeping phone may leave it until [asleepS] (null: it isn't woken for it).
     * A [kick] ends the wait while [held] is false. [tick] runs about every [everyMs] awake, with the ms left to wait (0 = the
     * wait is over): work done in it (a page of old history) goes on in the wait's own time.
     */
    suspend fun await(
        waitS: Long?,
        asleepS: Long? = waitS,
        held: () -> Boolean = { false },
        everyMs: () -> Long = { TICK_MS },
        tick: suspend (leftMs: Long) -> Unit = {},
    ) {
        val until = waitS?.let { elapsed() + it * 1000 } ?: Long.MAX_VALUE
        if (waitS == null) slot.cancel() else slot.plan(waitS * 1000, asleepS?.let { it * 1000 })
        while (true) {
            if (kicks.tryReceive().isSuccess && !held()) break
            val left = until - elapsed()
            if (left <= 0) break
            withTimeoutOrNull(minOf(left, everyMs())) { rings.receive() } ?: tick((until - elapsed()).coerceAtLeast(0))
        }
        slot.started()
    }

    companion object {
        const val TICK_MS = 30_000L
    }
}
