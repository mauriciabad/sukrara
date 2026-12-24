// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import org.junit.Assert.assertEquals
import org.junit.Test

/** What is said to be quiet is the kind that is, not its side: a very low that rings beside carbs for the low never looks quiet. */
class QuietKindTest {
    @Test fun aVeryLowBesideALowQuietedByCarbs() {
        val m = AlertMachine(AlertRole.FOLLOWER_OWN, AlertSettings())
        val t = 1_760_000_040L

        fun reading(
            at: Long,
            mgdl: Int,
        ) = m.handle(AlertInput.Reading(AlertReading(at, mgdl)), at, at)
        m.start(null, null, null, t, t)
        reading(t, 65)
        m.handle(AlertInput.Treatments(Doses(carbs = listOf(t + 60))), t + 60, t + 60)
        assertEquals(listOf(AlertKind.LOW to QuietReason.CARBS), m.uiState(t + 60).quiet.map { it.kind to it.reason })
        val rang = reading(t + 300, 50)
        assertEquals(listOf(AlertKind.VERY_LOW), rang.filterIsInstance<AlertEffect.Fire>().map { it.firing.kind })
        assertEquals(emptyList<AlertKind>(), m.uiState(t + 300).quiet.map { it.kind })
    }
}
