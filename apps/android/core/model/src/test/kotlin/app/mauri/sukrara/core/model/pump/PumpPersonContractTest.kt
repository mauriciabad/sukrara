// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [PumpPerson] against contracts/sources/sources.json `pumps`, `pumpKeying` and `relayed` (the Mac's SourcesTests the same). */
class PumpPersonContractTest {
    private val doc = Json.parseToJsonElement(Contracts.file("sources/sources.json").readText()).jsonObject

    private fun JsonObject.str(key: String) = get(key)?.jsonPrimitive?.contentOrNull

    private fun JsonObject.strings(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content }

    private fun list(key: String) = doc.getValue(key).jsonArray.map { it.jsonObject }

    @Test
    fun `every pump source says whose pump it reads`() {
        for (p in list("pumps")) {
            val id = p.str("id")!!
            assertEquals(id, p.str("of"), PumpPerson.of(id)?.id)
            assertEquals(id, p.str("source"), PumpPerson.source(id)?.id)
        }
        assertNull(PumpPerson.of("unknown"))
    }

    @Test
    fun `a pump shows only with its own person's glucose`() {
        for (c in list("pumpKeying")) {
            val name = c.str("name")!!
            val glucose = SourceKind.of(c.str("source"))?.let { PumpGlucose(Person.of(c.str("person")), it, c.str("site")) }
            assertEquals(name, c.str("source"), glucose?.source?.id)
            for (id in c.strings("shows")) assertTrue("$name: $id shows", PumpPerson.shows(id, glucose))
            for (id in c.strings("hides")) assertFalse("$name: $id is hidden", PumpPerson.shows(id, glucose))
        }
    }

    @Test
    fun `a follower refuses a pump that isn't known to be the wearer's`() {
        val relayed = doc.getValue("relayed").jsonObject
        for (id in relayed.strings("takes")) assertTrue(id, PumpPerson.relayed(id))
        for (id in relayed.strings("refuses")) assertFalse(id, PumpPerson.relayed(id))
    }
}
