// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.dexcomapp

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Dexcom app's posts → readings over contracts/sources/dexcom-app/readings.json. */
class DexcomReadingsTest {
    private val doc = Json.parseToJsonElement(Contracts.file("sources/dexcom-app/readings.json").readText()).jsonObject

    private fun JsonElement?.orNull() = this?.takeIf { it != JsonNull }?.jsonPrimitive

    private fun unit(e: JsonElement?) = e.orNull()?.contentOrNull?.let { u -> GlucoseUnit.entries.single { it.symbol == u } }

    private val states =
        mapOf(
            "VALUE" to DexcomState.Value,
            "HIGH" to DexcomState.High,
            "LOW" to DexcomState.Low,
            "NO_VALUE" to DexcomState.NoValue,
            "NOT_RECOGNISED" to DexcomState.NotRecognised,
        )

    private fun state(s: JsonObject) =
        DexcomReadings.State(
            shown = s["shown"].orNull()?.int,
            shownUnit = unit(s["shownUnit"]),
            lastT = s["lastT"].orNull()?.long,
            lastMgdl = s["lastMgdl"].orNull()?.int,
            lastRate = s["lastRate"].orNull()?.double,
            postT = s["postT"].orNull()?.long,
        )

    private fun glucoses(e: JsonElement) =
        e.jsonArray.map { it.jsonArray }.map { g ->
            DexcomReadings.Glucose(g[0].jsonPrimitive.long, g[1].jsonPrimitive.int, g.getOrNull(2).orNull()?.double)
        }

    /** One case, or as a phone that restarts after each event ([restarts]: the state goes through a store and back). */
    private fun run(
        c: JsonObject,
        restarts: Boolean = false,
    ): Triple<List<DexcomReadings.Glucose>, List<String>, List<DexcomReadings.Glucose>> {
        var r = DexcomReadings(c["state"]?.let { state(it.jsonObject) } ?: DexcomReadings.State())
        val readings = ArrayList<DexcomReadings.Glucose>()
        val did = ArrayList<String>()
        val unsure = ArrayList<DexcomReadings.Glucose>()
        for (e in c.getValue("events").jsonArray.map(JsonElement::jsonArray)) {
            if (restarts) r = DexcomReadings(r.state)
            if (e.size == 1) {
                val what = e[0].jsonPrimitive.content
                if (what == "forget") r.forget() else r.connect()
                did += what
                continue
            }
            val step = r.post(e[0].jsonPrimitive.long, reading(e))
            step.reading?.let { readings += it }
            step.unsure?.let { unsure += it }
            did += step.did.id
        }
        return Triple(readings, did, unsure)
    }

    private fun reading(e: JsonArray) =
        DexcomReading(states.getValue(e[1].jsonPrimitive.content), e[2].orNull()?.int, unit(e[3]), e[4].orNull()?.int)

    @Test
    fun `every run of posts gives the contract's readings`() {
        for (c in doc.getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c.getValue("name").jsonPrimitive.content
            val (readings, did, unsure) = run(c)
            assertEquals(name, c.getValue("did").jsonArray.map { it.jsonPrimitive.content }, did)
            assertEquals(name, glucoses(c.getValue("readings")), readings)
            assertEquals(name, glucoses(c.getValue("held")), unsure)
        }
    }

    /** Whatever was on the notification while Sukrara was away, a restart never makes a reading of it. */
    @Test
    fun `a phone that restarts after every post tells no reading but corrections`() {
        for (c in doc.getValue("cases").jsonArray.map { it.jsonObject }) {
            val (_, did, _) = run(c, restarts = true)
            assertTrue(c.getValue("name").jsonPrimitive.content + did, "reading" !in did)
        }
    }

    @Test
    fun `the times are the contract's`() {
        assertEquals(doc.getValue("revise_s").jsonPrimitive.long, DexcomReadings.REVISE_S)
        assertEquals(doc.getValue("clockBack_s").jsonPrimitive.long, DexcomReadings.CLOCK_BACK_S)
        assertEquals(doc.getValue("handedBack_s").jsonPrimitive.long, DexcomReadings.HANDED_BACK_S)
        assertEquals(doc.getValue("alive_s").jsonPrimitive.long, DexcomReadings.ALIVE_S)
        assertEquals("half a slot", doc.getValue("slot_s").jsonPrimitive.long, DexcomReadings.REVISE_S * 2)
    }

    @Test
    fun `holding while the number shown isn't the last reading's`() {
        fun value(mgdl: Int) = DexcomReading(DexcomState.Value, mgdl, GlucoseUnit.MGDL, 0)
        val r = DexcomReadings()
        assertEquals(false, r.holding)
        r.post(0, value(120))
        assertEquals("the first number", true, r.holding)
        r.post(30, value(124))
        assertEquals("a reading", false, r.holding)
        r.connect()
        r.post(400, value(124))
        assertEquals("the reading's own number again", false, r.holding)
        r.connect()
        r.post(700, value(98))
        r.post(730, DexcomReading(DexcomState.NoValue))
        assertEquals("another one, and nothing after it", true, r.holding)
    }
}
