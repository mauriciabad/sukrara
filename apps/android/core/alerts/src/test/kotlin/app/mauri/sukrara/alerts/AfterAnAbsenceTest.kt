// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset

/**
 * #406: Sukrara had no process for a while, and a *Mute all* ended meanwhile. The timelines are contracts/alerts/scenarios/absence.txt,
 * on the wearer's phone; here every role a phone can have.
 */
class AfterAnAbsenceTest {
    private val t0 = 1_760_000_040L

    private fun at(min: Int) = t0 + min * 60L

    /** The low repeats every hour, so nothing here rings as a repeat; no data is quiet. */
    private val settings =
        AlertSettings().let { s ->
            s
                .withRule(AlertKind.LOW, s.rule(AlertKind.LOW).copy(repeatMin = 60))
                .withRule(AlertKind.NO_DATA, s.rule(AlertKind.NO_DATA).copy(on = false))
        }

    /** A low rang at minute 0 (with *Their settings* the wearer's phone said so), and at 5 *Mute all* until 10 took it away. */
    private inner class Phone(private val role: AlertRole) {
        private var ids = 0
        private var machine = make()

        init {
            machine.start(null, null, null, t0, t0)
            hears(65, 0)
            if (role == AlertRole.FOLLOWER_MIRROR) {
                val low =
                    AlertEvent(id = "hers", k = AlertKind.LOW, state = AlertEvent.State.FIRE, at = t0, t = t0, sgv = 65, th = 70.0, n = 1)
                machine.handle(AlertInput.Remote(low), t0, t0)
            }
            machine.handle(AlertInput.MuteAll(at(10)), at(5), at(5))
        }

        private fun make() = AlertMachine(role, settings, newId = { "id${ids++}" }, zone = { ZoneOffset.UTC })

        /** What rings with this glucose, just read. */
        fun hears(mgdl: Int, min: Int) = rang(machine.handle(AlertInput.Reading(AlertReading(at(min), mgdl)), at(min), at(min)))

        /** What rings as a new process starts at [t] over what the one before saved. */
        fun starts(t: Long): List<AlertKind> {
            val saved = AlertStateCodec.decode(AlertStateCodec.encode(machine.snapshot()))
            val last = machine.engine.last
            machine = make()
            return rang(machine.start(saved, last, null, t, t))
        }
    }

    private fun rang(effects: List<AlertEffect>) =
        effects.filterIsInstance<AlertEffect.Fire>().filterNot { it.silent }.map { it.firing.kind }

    @Test fun `it rings as Sukrara is back, once, also when that ends every few seconds`() {
        for (role in AlertRole.entries) {
            val phone = Phone(role)
            assertEquals("$role", listOf(AlertKind.LOW), phone.starts(at(12)))
            for (n in 1..50) assertEquals("$role, start $n", emptyList<AlertKind>(), phone.starts(at(12) + n * 3L))
            assertEquals("$role", emptyList<AlertKind>(), phone.hears(64, 15))
        }
    }

    @Test fun `with a glucose over 15 minutes old it waits for one that says that the low lasts`() {
        for (role in AlertRole.entries) {
            val phone = Phone(role)
            assertEquals("$role", emptyList<AlertKind>(), phone.starts(at(17)))
            assertEquals("$role, again", emptyList<AlertKind>(), phone.starts(at(18)))
            assertEquals("$role", listOf(AlertKind.LOW), phone.hears(64, 19))
        }
    }

    @Test fun `a low that is over never rings`() {
        for (role in AlertRole.entries) {
            val phone = Phone(role)
            assertEquals("$role", emptyList<AlertKind>(), phone.starts(at(17)))
            assertEquals("$role", emptyList<AlertKind>(), phone.hears(95, 19))
            assertEquals("$role", emptyList<AlertKind>(), phone.starts(at(20)))
        }
    }

    /** The readings of minutes 60 to 120 come only as Sukrara is back at 600: by then nothing has come for eight hours again. */
    @Test fun `a no data without repeats rings again when readings had come and stopped meanwhile`() {
        val once = AlertSettings().let { s -> s.withRule(AlertKind.NO_DATA, s.rule(AlertKind.NO_DATA).copy(repeatMin = 0)) }
        for (role in AlertRole.entries) {
            val before = AlertMachine(role, once, newId = { "first" }, zone = { ZoneOffset.UTC })
            before.start(null, null, null, at(0), at(0))
            before.handle(AlertInput.Reading(AlertReading(at(0), 110)), at(0), at(0))
            assertEquals("$role", listOf(AlertKind.NO_DATA), rang(before.handle(AlertInput.Tick, at(21), at(21))))
            val after = AlertMachine(role, once, newId = { "second" }, zone = { ZoneOffset.UTC })
            val saved = AlertStateCodec.decode(AlertStateCodec.encode(before.snapshot()))
            assertEquals(
                "$role",
                listOf(AlertKind.NO_DATA),
                rang(after.start(saved, AlertReading(at(120), 110), null, at(600), at(600))),
            )
        }
    }
}
