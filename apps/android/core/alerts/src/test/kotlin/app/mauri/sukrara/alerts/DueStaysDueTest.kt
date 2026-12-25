// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset

/**
 * What is due stays due, whatever is heard first in that second: the one alarm of a phone may be late, and the wearer's own No data
 * comes in the very second a follower's is due (both count from the same reading). An input that looks at no rule itself must not
 * leave an alarm that is past it: No data would never ring.
 */
class DueStaysDueTest {
    private val t0 = 1_760_000_040L

    private fun machine(role: AlertRole) =
        AlertMachine(role, AlertSettings(source = AlertSource.WEARER), zone = { ZoneOffset.UTC })
            .also { it.start(null, null, null, t0, t0) }

    private fun event(k: AlertKind, state: AlertEvent.State, at: Long) = AlertEvent(id = "$k", k = k, state = state, at = at)

    /**
     * Whether [kind] rings by [input] at [at], or by the alarm that it leaves, a second later at most: here, and from the wearer's
     * phone also there.
     */
    private fun AlertMachine.rings(kind: AlertKind, input: AlertInput, at: Long): Boolean {
        val did = handle(input, at, at).toMutableList()
        val next = did.filterIsInstance<AlertEffect.Schedule>().last().at
        if (next != null && next <= at + 1) did += handle(AlertInput.Tick, at + 1, at + 1)
        val here = did.any { it is AlertEffect.Fire && it.firing.kind == kind }
        val there = did.any { it is AlertEffect.Mirror && it.event.k == kind && it.event.state == AlertEvent.State.FIRE }
        return here && (there || role != AlertRole.WEARER)
    }

    /** What takes the alarm of [kind] away, due [dueS] after one reading of [mgdl]; [late]: how late the phone's own alarm is. */
    private fun lost(role: AlertRole, mgdl: Int, kind: AlertKind, dueS: Long, late: Long, inputs: List<AlertInput>): List<String> =
        inputs
            .filterNot { input ->
                val m = machine(role)
                m.handle(AlertInput.Reading(AlertReading(t0, mgdl)), t0, t0)
                m.rings(kind, input, t0 + dueS + late)
            }.map { "${it::class.simpleName}, $late s late" }

    private val actions =
        listOf(
            AlertInput.Mute(AlertKind.HIGH, 30),
            AlertInput.RemindLess(AlertKind.HIGH),
            AlertInput.RemindAsUsual(AlertKind.HIGH),
            AlertInput.Unmute(AlertKind.HIGH),
            AlertInput.UnmuteAll,
        )

    @Test fun `a follower's No data, due as the wearer's alert arrives or the person does something`() {
        val at = t0 + 20 * 60
        val inputs =
            AlertEvent.State.entries.map { AlertInput.Remote(event(AlertKind.NO_DATA, it, at)) } +
                AlertInput.Remote(event(AlertKind.LOW, AlertEvent.State.FIRE, at)) + actions
        for (role in listOf(AlertRole.FOLLOWER_MIRROR, AlertRole.FOLLOWER_OWN)) {
            assertEquals("$role", emptyList<String>(), listOf(0L, 5L).flatMap { lost(role, 120, AlertKind.NO_DATA, 20 * 60, it, inputs) })
        }
    }

    @Test fun `on the wearer's phone, No data and a low's repeat as an alert is tapped`() {
        val inputs = actions + AlertInput.Acknowledge(AlertKind.LOW)
        assertEquals(emptyList<String>(), listOf(0L, 5L).flatMap { lost(AlertRole.WEARER, 120, AlertKind.NO_DATA, 20 * 60, it, inputs) })
        assertEquals(emptyList<String>(), listOf(0L, 5L).flatMap { lost(AlertRole.WEARER, 60, AlertKind.LOW, 5 * 60, it, inputs) })
    }
}
