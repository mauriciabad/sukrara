// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import app.mauri.sukrara.core.model.PenCatalog
import app.mauri.sukrara.core.model.PenLook
import app.mauri.sukrara.core.model.UNTESTED_PEN_MODELS
import org.junit.Assert.assertEquals
import org.junit.Test

/** The pens a person can choose (contracts/pens/pens.json) are the ones Sukrara reads, under the same names. */
class PenCatalogTest {
    @Test
    fun `every pen Sukrara reads can be chosen, by its name`() {
        assertEquals(
            PenProfiles.ALL.map { it.id to it.name }.toSet(),
            PenCatalog.PENS.map { it.model to it.name }.toSet(),
        )
    }

    @Test
    fun `setup says untested of the pens that log nothing until they are checked`() {
        assertEquals(
            PenProfiles.ALL
                .filter { !it.verified }
                .map { it.id }
                .toSet(),
            UNTESTED_PEN_MODELS,
        )
    }

    @Test
    fun `every drawing is one pen's, and the plain one is nobody's`() {
        assertEquals(PenLook.entries - PenLook.Other, PenCatalog.PENS.map { it.look }.sorted())
    }

    @Test
    fun `a pen nobody chose, or one this version doesn't know, is the plain one`() {
        assertEquals(PenLook.Other, PenCatalog.lookOf(null))
        assertEquals(PenLook.Other, PenCatalog.lookOf("novopen-7-green"))
        assertEquals(PenLook.NovopenEchoPlusBlue, PenCatalog.lookOf("novopen-echo-plus-blue"))
    }
}
