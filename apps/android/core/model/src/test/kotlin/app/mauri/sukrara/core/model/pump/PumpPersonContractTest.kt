// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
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
            val glucose =
                SourceKind.of(c.str("source"))?.let {
                    PumpGlucose(Person.of(c.str("person")), it, c.str("site"), c.str("shown"), answers(c))
                }
            assertEquals(name, c.str("source"), glucose?.source?.id)
            for (id in c.strings("shows")) assertTrue("$name: $id shows", PumpPerson.shows(id, glucose))
            for (id in c.strings("hides")) assertFalse("$name: $id is hidden", PumpPerson.shows(id, glucose))
            val asks = c["asks"]?.jsonArray?.map { it.jsonPrimitive.content } ?: continue
            assertEquals("$name: asks", asks, (c.strings("shows") + c.strings("hides")).filter { PumpPerson.asks(it, glucose) })
        }
    }

    private fun answers(c: JsonObject): Map<String, WhosePump> =
        c["answers"]
            ?.jsonObject
            ?.mapValues { (_, a) ->
                WhosePump(
                    a.jsonObject.str("shown")!!,
                    a.jsonObject
                        .getValue("same")
                        .jsonPrimitive.boolean,
                )
            }.orEmpty()

    @Test
    fun `an answer is kept for the person shown, the phone's own pump needs none`() {
        for (c in list("pumpAnswers")) {
            val pump = c.str("pump")!!
            val same = c.getValue("same").jsonPrimitive.boolean
            val was = mapOf(pump to WhosePump("before", true))
            val kept = PumpPerson.answered(was, pump, Person.of(c.str("person")), "p1", same)
            assertEquals("$c", c["keeps"]?.jsonPrimitive?.booleanOrNull?.let { WhosePump("p1", it) }, kept[pump])
        }
    }

    @Test
    fun `a follower refuses a pump that isn't known to be the wearer's`() {
        val relayed = doc.getValue("relayed").jsonObject
        for (id in relayed.strings("takes")) assertTrue(id, PumpPerson.relayed(id))
        for (id in relayed.strings("refuses")) assertFalse(id, PumpPerson.relayed(id))
    }

    @Test
    fun `a pump as a person chooses it, and what it does to the glucose`() {
        val systems = list("pumpSystems")
        assertEquals(systems.map { it.str("id") }, PumpSystem.entries.map { it.id })
        for (c in systems) {
            val s = PumpSystem.of(c.str("id"))!!
            assertEquals(s.id, c.str("glucose"), s.glucose.id)
            assertEquals(s.id, c.str("source"), s.source?.id)
            assertEquals(s.id, c.strings("pumps"), s.pumps)
        }
        // every pump source belongs to one a person can have chosen
        for (p in list("pumps")) assertTrue("${p.str("id")}", PumpSystem.ofPump(p.str("id")!!) != null)
        assertEquals(PumpSystem.Nightscout, PumpSystem.ofPump("nightscout:0000000a"))
        assertEquals(PumpSystem.Medtrum, PumpSystem.ofPump("medtrum:0000000a"))
        // "brings a pump" is said of the glucose sources that do
        val brings = list("sources").filter { s -> s.strings("brings").contains("pump") }.map { it.str("id") }.toSet()
        assertEquals(PumpSystem.entries.mapNotNull { it.source?.id }.toSet(), brings)
    }

    @Test
    fun `the pump in use - the glucose source's own first, one that only comes with its glucose stays, apart`() {
        assertEquals(PumpSystem.MiniMed, PumpSystem.inUse("omnipod5", SourceKind.MiniMed, "minimed"))
        assertEquals(PumpSystem.Omnipod5, PumpSystem.inUse("omnipod5", SourceKind.Sensor, null))
        assertEquals(PumpSystem.MiniMed, PumpSystem.inUse("miniMed", SourceKind.Sensor, null))
        assertTrue(PumpSystem.MiniMed.apart(SourceKind.Sensor))
        assertFalse(PumpSystem.MiniMed.apart(SourceKind.MiniMed))
        assertFalse(PumpSystem.Omnipod5.apart(SourceKind.Sensor))
        assertEquals(PumpSystem.Nightscout, PumpSystem.inUse("", SourceKind.Nightscout, "nightscout:0000000a"))
        assertNull(PumpSystem.inUse("", SourceKind.Nightscout, null))
        assertEquals(PumpSystem.Aaps, PumpSystem.inUse("aaps", SourceKind.Nightscout, "aaps"))
        assertEquals(PumpSystem.Sukrara, PumpSystem.inUse("omnipod5", SourceKind.Sukrara, "sukrara"))
        assertEquals(PumpSystem.Omnipod5, PumpSystem.inUse("omnipod5", SourceKind.Sukrara, null))
        // its data shows and nobody chose it (an update from before the question): never "no pump"
        assertEquals(PumpSystem.Aaps, PumpSystem.inUse("", SourceKind.Sensor, "aaps"))
        assertEquals(PumpSystem.Medtrum, PumpSystem.inUse("", SourceKind.Sukrara, "medtrum:0000000a"))
        for (none in listOf("", PumpSystem.NONE)) assertNull(PumpSystem.inUse(none, SourceKind.Sensor, null))
    }
}
