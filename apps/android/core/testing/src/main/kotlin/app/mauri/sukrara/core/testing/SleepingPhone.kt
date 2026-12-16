// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.testing

import app.mauri.sukrara.core.model.wake.Wakes
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import java.time.Duration

/**
 * A phone that sleeps: the coroutines' time ([scope]) is the CPU's uptime, [clock] the wall's, and they part while it sleeps.
 * [wakes] is its one alarm: it rings on time and keeps the phone awake [AWAKE_S] seconds; nothing else wakes it but [sleep]'s
 * own wake-ups.
 */
class SleepingPhone(
    private val scope: TestScope,
    val clock: FakeClock = FakeClock(),
) {
    private var elapsedMs = 0L
    private var alarmAt: Long? = null

    /** When the alarm rang (s since the phone started). */
    val rings = mutableListOf<Long>()

    val wakes = Wakes({ elapsedMs }) { inMs -> alarmAt = inMs?.let { elapsedMs + it } }

    /** Seconds since the phone started, asleep or awake. */
    val nowS get() = elapsedMs / 1000

    private fun pass(ms: Long) {
        elapsedMs += ms
        clock.advance(Duration.ofMillis(ms))
    }

    /** The phone awake for [seconds]: every clock runs; its alarm rings too. */
    fun awake(seconds: Int) =
        repeat(seconds) {
            pass(1_000)
            scope.advanceTimeBy(1_000)
            ring()
            scope.runCurrent()
        }

    /**
     * The phone asleep for [seconds]: woken by its alarm (not with [alarms] false: Android's exact alarms refused), and every
     * [everyS] for [awakeS] by something that isn't Sukrara's.
     */
    fun sleep(
        seconds: Long,
        alarms: Boolean = true,
        everyS: Long = Long.MAX_VALUE,
        awakeS: Int = AWAKE_S,
    ) {
        val end = nowS + seconds
        var other = if (everyS == Long.MAX_VALUE) Long.MAX_VALUE else nowS + everyS
        while (nowS < end) {
            val alarm = alarmAt?.takeIf { alarms } ?: Long.MAX_VALUE
            val at = minOf(alarm, other.let { if (it == Long.MAX_VALUE) it else it * 1000 }, end * 1000)
            pass((at - elapsedMs).coerceAtLeast(0))
            if (at == end * 1000) break
            if (nowS >= other) other += everyS
            if (alarms) ring()
            scope.runCurrent()
            awake(awakeS)
        }
    }

    private fun ring() {
        if ((alarmAt ?: return) > elapsedMs) return
        alarmAt = null
        rings += nowS
        scope.backgroundScope.launch { wakes.rang() }
        scope.runCurrent()
    }

    companion object {
        const val AWAKE_S = 3
    }
}
