// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pens

import app.mauri.sukrara.core.model.PenCatalog
import app.mauri.sukrara.core.model.PenSessionInfo
import app.mauri.sukrara.core.model.PenSessionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The pen page's facts: which injection is the last one, and a word for every colour. */
class PenPageTest {
    private fun session(
        t: Long,
        status: PenSessionStatus,
        units: Double = 4.0,
        same: Boolean = false,
    ) = PenSessionInfo(
        serial = "SYNTH1",
        t = t,
        units = units,
        primed = 0.0,
        status = status,
        entry = null,
        question = null,
        sameQuestion = same,
        mergedFrom = null,
        incomplete = false,
        doses = emptyList(),
    )

    @Test
    fun `the last injection is the newest one that surely is one`() {
        val logged = session(10, PenSessionStatus.Logged)
        val not =
            listOf(
                session(20, PenSessionStatus.Priming),
                session(30, PenSessionStatus.Waiting),
                session(40, PenSessionStatus.Review),
                session(50, PenSessionStatus.Ignored),
                session(60, PenSessionStatus.Logged, units = 0.0),
            )
        assertEquals(logged, lastInjection(not + logged))
        assertNull(lastInjection(not))
        // logged or not, before Sukrara or now, asked whether it was typed too: the pen gave it
        for (s in listOf(PenSessionStatus.NotLogged, PenSessionStatus.Before, PenSessionStatus.Merged, PenSessionStatus.Corrected)) {
            assertEquals(s, lastInjection(listOf(logged, session(70, s)))?.status)
        }
        assertEquals(80L, lastInjection(listOf(logged, session(80, PenSessionStatus.Waiting, same = true)))?.t)
    }

    @Test
    fun `every colour has a word`() {
        for (p in PenCatalog.PENS) assertNotNull(p.color, penColor(p.color))
    }
}
