// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.service

import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSource
import app.mauri.sukrara.alerts.NightProfile
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * The phone of somebody who follows, and its own *No data* (SPEC §3): the real hub and the real alert runtime, as the service wires
 * them, on a clock moved by hand. Its alarm rings when a test says so, as on a phone that sleeps (#394).
 */
class FollowerNoDataTest {
    private val due = Duration.ofMinutes(20)
    private val again = Duration.ofMinutes(80)

    private fun each(test: suspend FollowingPhone.(who: AlertSource) -> Unit) {
        for (who in AlertSource.entries) runTest { FollowingPhone(this, who).apply { start() }.test(who) }
    }

    /** Both phones count from the same reading, so hers says it in the very second it is due here. */
    @Test
    fun `her No data comes before this phone's own alarm - it rings, once`() =
        each { who ->
            reading()
            passes(due)
            hears(AlertKind.NO_DATA)
            assertEquals("$who", listOf(AlertKind.NO_DATA to due), rang)
            assertEquals("$who: this phone's own", listOf("no_data" to false), lately)
            assertEquals("$who: its repeat", now + Duration.ofMinutes(60), alarmAt)
            alarm(onItsWay = true)
            passes(Duration.ofSeconds(1))
            hears(AlertKind.NO_DATA)
            assertEquals("$who: once", 1, rang.size)
            // hers again, with this phone's alarm late again
            passes(Duration.ofMinutes(60) - Duration.ofSeconds(1))
            hears(AlertKind.NO_DATA)
            alarm()
            assertEquals("$who", listOf(AlertKind.NO_DATA to due, AlertKind.NO_DATA to again), rang)
        }

    @Test
    fun `this phone's alarm comes first - hers adds nothing`() =
        each { who ->
            reading()
            passes(due)
            alarm()
            hears(AlertKind.NO_DATA)
            assertEquals("$who", listOf(AlertKind.NO_DATA to due), rang)
        }

    @Test
    fun `her No data comes a second early - this phone's rings on its time`() =
        each { who ->
            reading()
            passes(due - Duration.ofSeconds(1))
            hears(AlertKind.NO_DATA)
            assertEquals("$who", emptyList<Pair<AlertKind, Duration>>(), rang)
            assertEquals("$who", now + Duration.ofSeconds(1), alarmAt)
            passes(Duration.ofSeconds(1))
            alarm()
            assertEquals("$who", listOf(AlertKind.NO_DATA to due), rang)
        }

    /** Whatever her phone says in that second, also what this one doesn't show. */
    @Test
    fun `any alert of hers in that second leaves this phone's No data`() {
        for (state in listOf(AlertEvent.State.CLEAR, AlertEvent.State.ANSWERED)) {
            each { who ->
                reading()
                passes(due)
                hears(AlertKind.LOW, state)
                alarm()
                assertEquals("$who, $state", listOf(AlertKind.NO_DATA to due), rang)
            }
        }
    }

    /** With its own rules a repeat is this phone's too. */
    @Test
    fun `an alert of hers never takes a repeat of this phone's own rules away`() =
        runTest {
            val phone = FollowingPhone(this, AlertSource.OWN)
            phone.start()
            phone.reading(60)
            phone.passes(Duration.ofMinutes(5))
            phone.hears(AlertKind.LOW)
            phone.alarm()
            assertEquals(listOf(AlertKind.LOW to Duration.ZERO, AlertKind.LOW to Duration.ofMinutes(5)), phone.rang)
        }

    /** She has set a night, from 22:00 to 7:00, and this phone has its No data on only then, or only by day. */
    private fun night(noDataAtNight: Boolean, from: String = "02:30", test: suspend FollowingPhone.() -> Unit) =
        runTest {
            val rule = AlertSettings.DEFAULT_RULES.getValue(AlertKind.NO_DATA)
            val own =
                AlertSettings(night = NightProfile().withRule(AlertKind.NO_DATA, rule.copy(on = noDataAtNight)))
                    .withRule(AlertKind.NO_DATA, rule.copy(on = !noDataAtNight))
            val hers = AlertSettings(night = NightProfile(on = true))
            FollowingPhone(this, AlertSource.WEARER, own, hers, FakeClock(Instant.parse("2026-10-09T$from:00Z"))).apply { start() }.test()
        }

    /** The readings have long stopped when this phone's No data comes on: with her night, and with its end. */
    @Test
    fun `a No data that comes on as her night starts or ends rings then`() {
        night(noDataAtNight = true, from = "21:00") {
            reading()
            minutes(70)
            assertEquals(listOf(AlertKind.NO_DATA to Duration.ofMinutes(60)), rang)
        }
        night(noDataAtNight = false) {
            reading()
            minutes(280)
            assertEquals(listOf(AlertKind.NO_DATA to Duration.ofMinutes(270)), rang)
        }
    }

    /** What she set comes only once the follow is read, after the rules have started (#390). */
    @Test
    fun `a restart in the night never rings a No data that is off for the night`() =
        night(noDataAtNight = false) {
            reading()
            for (minutes in listOf(30L, 1L, 45L)) {
                passes(Duration.ofMinutes(minutes))
                ends()
                start(reads = false)
                assertEquals("before her settings are read", emptyList<Pair<AlertKind, Duration>>(), rang)
                readsHers()
                alarm()
                assertEquals(emptyList<Pair<AlertKind, Duration>>(), rang)
            }
            // at 7:00 her night is over
            passes(Duration.between(now, Instant.parse("2026-10-09T07:00:00Z")))
            alarm()
            assertEquals(listOf(AlertKind.NO_DATA to Duration.ofMinutes(270)), rang)
        }

    /** The other way round: off by day and on in her night, which a process of its own knows only by what was saved. */
    @Test
    fun `the alarm alone rings a No data that is on only at night`() =
        night(noDataAtNight = true) {
            reading()
            passes(Duration.ofMinutes(5))
            ends()
            passes(Duration.ofMinutes(15))
            alarmAlone()
            assertEquals(listOf(AlertKind.NO_DATA to due), rang)
        }

    /** The readings came back: neither phone's old alarm rings on. */
    @Test
    fun `a reading before that second puts it off`() =
        each { who ->
            reading()
            passes(due - Duration.ofSeconds(1))
            reading()
            passes(Duration.ofSeconds(1))
            hears(AlertKind.NO_DATA)
            alarm()
            assertEquals("$who", emptyList<Pair<AlertKind, Duration>>(), rang)
            passes(due - Duration.ofSeconds(1))
            alarm()
            assertEquals("$who", listOf(AlertKind.NO_DATA to due), rang)
        }
}
