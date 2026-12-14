// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertRing
import app.mauri.sukrara.alerts.AlertRinger
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertUiState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * SPEC §2 "Alert sources": her answer is her own glucose's only. The alert rows' summaries read [AlertsUi.ringing], so a
 * follower phone with an answer left stored from before says each kind as the rules ring it, never "without sound".
 */
class AlertSourcesSummaryTest {
    private val quiet = AlertSettings(rings = setOf(AlertRinger.PUMP))

    @Test
    fun `her own phone says the preset, a follower the rules`() {
        val mine = AlertsUi(quiet, AlertUiState())
        assertEquals(AlertRing.SILENT, mine.ringing.ring(AlertKind.LOW))
        val theirs = AlertsUi(quiet, AlertUiState(), follower = true, owner = false)
        assertEquals(AlertSettings().ring(AlertKind.LOW), theirs.ringing.ring(AlertKind.LOW))
        assertEquals(setOf(AlertRinger.PUMP), theirs.settings.rings)
    }
}
