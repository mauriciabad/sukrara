// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.PumpSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who uses Sukrara's one notification access, and when a page may say that nobody does (#366). */
class AccessReaderTest {
    private val yours = SourceSpec(Person.Yours, SourceKind.MiniMed)

    @Test
    fun `your MiniMed Mobile or an Omnipod 5 is read, nothing else`() {
        assertEquals(AccessReader.MiniMed, AccessReader.of(yours, careLinkOnly = false, PumpSystem.MiniMed))
        assertNull("from CareLink alone", AccessReader.of(yours, careLinkOnly = true, PumpSystem.MiniMed))
        val theirs = SourceSpec(Person.Theirs, SourceKind.MiniMed)
        assertNull("someone else's comes from CareLink", AccessReader.of(theirs, careLinkOnly = false, null))
        assertEquals(AccessReader.Omnipod5, AccessReader.of(SourceSpec.YourSensor, careLinkOnly = false, PumpSystem.Omnipod5))
        assertNull(AccessReader.of(SourceSpec.YourSensor, careLinkOnly = false, null))
        assertNull(AccessReader.of(null, careLinkOnly = false, null))
    }

    /** Settings › Source, *Also saved on this phone*: "Turn it off there". */
    @Test
    fun `the car's use keeps the access as much as a notification's`() {
        assertTrue(AccessReader.idle(access = true, reader = null, car = false))
        assertFalse("the glucose in the car would go", AccessReader.idle(access = true, reader = null, car = true))
        assertFalse(AccessReader.idle(access = false, reader = null, car = false))
        for (r in AccessReader.entries) assertFalse(AccessReader.idle(access = true, reader = r, car = false))
    }
}
