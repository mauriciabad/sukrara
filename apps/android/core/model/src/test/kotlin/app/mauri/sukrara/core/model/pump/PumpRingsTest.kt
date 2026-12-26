// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.model.SourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SPEC §2 "Alert sources", *About one pump* and *Only while that pump is heard*; the Mac's `PumpRingsTests` has the same cases. */
class PumpRingsTest {
    private val now = 1_800_000_000L

    private fun read(
        id: String?,
        ageS: Long? = 60,
    ) = PumpState(
        source =
            id?.let {
                val caps = PumpCaps(false, false, sendsIob = true, sendsMinus = false, sendsMax = false, liveBolus = false)
                PumpSourceInfo(it, null, PumpAlgorithm.Unknown, caps, PumpRank.PhoneApp, everyS = 300, delayS = 0)
            },
        status = ageS?.let { PumpStatus(now - it) },
    )

    private fun holds(
        answeredFor: String,
        pump: PumpSystem?,
        read: PumpState,
    ) = PumpRings.holds(answeredFor, pump, read, now)

    @Test fun `the answer holds for the pump it was about, while its data comes`() {
        assertTrue(holds("omnipod5", PumpSystem.Omnipod5, read("omnipod5")))
        // an account's source names its person too
        assertTrue(holds("medtrum", PumpSystem.Medtrum, read("medtrum:0000000a")))
    }

    @Test fun `another pump, none, or an answer that names none never keeps Sukrara quiet`() {
        assertFalse(holds("miniMed", PumpSystem.Omnipod5, read("omnipod5")))
        assertFalse(holds("miniMed", PumpSystem.Other, read(null, null)))
        assertFalse(holds("miniMed", null, read("minimed")))
        assertFalse("0.25.0's", holds("", PumpSystem.MiniMed, read("minimed")))
        assertFalse(holds("", null, read(null, null)))
    }

    @Test fun `a pump whose data stopped may not ring either`() {
        assertFalse("old", holds("omnipod5", PumpSystem.Omnipod5, read("omnipod5", 3 * 3600)))
        assertFalse("nothing heard yet", holds("omnipod5", PumpSystem.Omnipod5, read("omnipod5", null)))
        assertFalse("another pump's data", holds("omnipod5", PumpSystem.Omnipod5, read("nightscout:0000000a")))
    }

    @Test fun `a sensor this phone reads itself is no pump's, but AAPS gets its glucose from Sukrara`() {
        for (p in PumpSystem.entries) {
            assertEquals(p.id, p.takeIf { it == PumpSystem.Aaps }, PumpRings.hears(p, SourceKind.Sensor))
            assertEquals(p.id, p, PumpRings.hears(p, SourceKind.DexcomShare))
        }
        assertNull(PumpRings.hears(null, SourceKind.DexcomShare))
    }

    @Test fun `one Sukrara can't read has no data to stop`() {
        for (p in listOf(PumpSystem.Tandem, PumpSystem.TandemMobi, PumpSystem.Other)) assertTrue(holds(p.id, p, read(null, null)))
    }
}
