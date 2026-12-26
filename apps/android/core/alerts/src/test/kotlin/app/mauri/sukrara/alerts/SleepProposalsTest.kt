// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset

/**
 * The timelines of a computer that sleeps (contracts/alerts/proposals/sleep.txt; SPEC §1 "A source that must be asked"). They wait
 * for the owner's OK, so where these rules give another minute than the one proposed, [DIFFERS] says so and neither side is changed.
 */
class SleepProposalsTest {
    private val proposed =
        AlertScenarios.dir().resolveSibling("proposals/sleep.txt").let { AlertScenarios.parse(it.name, it.readText()) }

    @Test fun asProposed() {
        assertEquals(DIFFERS, proposed.associate { it.title to AlertScenarios.run(it) }.filterValues { it.isNotEmpty() })
    }

    /** What rings doesn't depend on whether the process ended after every input. */
    @Test fun endingAfterEveryInput() {
        val got = proposed.associate { it.title to AlertScenarios.run(it) { s, t -> Ending(MachineDevice(s, t, asks = true), s) } }
        assertEquals(DIFFERS, got.filterValues { it.isNotEmpty() })
    }

    /** The run ahead tells the next ring of no data, if nothing new comes from that moment on. */
    @Test fun runsAhead() {
        val m = AlertMachine(AlertRole.FOLLOWER_OWN, AlertSettings(), asks = true)
        val t = 1_760_000_040L
        val woke = t + 8 * 3600
        m.start(null, null, null, t, t)
        m.handle(AlertInput.Reading(AlertReading(t, 120, null, null)), t, t)
        assertEquals(t + 20 * 60, m.noDataRingsAt(t))
        m.handle(AlertInput.Slept(7 * 3600 + 3500), woke, woke)
        assertEquals(woke + 120, m.noDataRingsAt(woke))
        m.handle(AlertInput.Mute(AlertKind.NO_DATA, 60), woke, woke)
        assertEquals(woke + 3600, m.noDataRingsAt(woke))
        m.handle(AlertInput.MuteAll(Rules.NEVER), woke, woke)
        assertEquals(null, m.noDataRingsAt(woke))
    }

    private class Ending(
        private val machine: MachineDevice,
        private val settings: AlertSettings,
    ) : ScenarioDevice {
        private var sensor: SensorWindow? = null

        override fun handle(
            input: AlertInput,
            t: Long,
            elapsed: Long,
        ): List<AlertEffect> {
            if (input is AlertInput.Sensor) sensor = input.sensor
            return machine.handle(input, t, elapsed) +
                restart(settings, Doses(), sensor, t, elapsed).filterNot { (it is AlertEffect.Fire && it.silent) || it is AlertEffect.Show }
        }

        override fun restart(
            settings: AlertSettings,
            doses: Doses,
            sensor: SensorWindow?,
            t: Long,
            elapsed: Long,
        ) = machine.restart(settings, doses, sensor, t, elapsed)

        override fun zone(zone: ZoneOffset) = machine.zone(zone)
    }

    private companion object {
        /** The timeline, and what it gives instead. */
        val DIFFERS = emptyMap<String, List<String>>()
    }
}
