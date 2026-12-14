// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

/** The treatment list for pump users against contracts/pump/cases/list.json (the Mac runs the same: PumpTests). */
class PumpListTest {
    private val doc = Json.parseToJsonElement(Contracts.file("pump/cases/list.json").readText()).jsonObject
    private val now = doc.getValue("now").jsonPrimitive.long

    private fun JsonElement?.orNull(): JsonElement? = this?.takeIf { it != JsonNull }

    private fun min(e: JsonElement): Long = now + Math.round(e.jsonPrimitive.double * 60)

    private fun detail(e: JsonElement): PumpBolusDetail {
        val a = e.jsonArray
        return PumpBolusDetail(
            record = a[0].jsonPrimitive.content,
            t = min(a[1]),
            treatment = a[2].orNull()?.jsonPrimitive?.content,
            delivered = a[3].orNull()?.jsonPrimitive?.double,
            programmed = a[4].orNull()?.jsonPrimitive?.double,
            extUnits = a[5].orNull()?.jsonPrimitive?.double,
            extMinutes = a[6].orNull()?.jsonPrimitive?.int,
            ended =
                a[7]
                    .orNull()
                    ?.jsonPrimitive
                    ?.content
                    ?.let(BolusEnd::of),
            unconfirmed = a[8].jsonPrimitive.boolean,
        )
    }

    private fun JsonObject.cases(key: String) = getValue(key).jsonArray.map { it.jsonObject }

    private fun JsonObject.name() = getValue("name").jsonPrimitive.content

    private fun JsonObject.d(key: String): Double? = get(key).orNull()?.jsonPrimitive?.double

    @Test
    fun theConstants() {
        assertEquals(doc.getValue("near_s").jsonPrimitive.long, PumpList.NEAR_S)
        assertEquals(doc.getValue("run_gap_s").jsonPrimitive.long, PumpList.RUN_GAP_S)
    }

    @Test
    fun bolus() {
        for (c in doc.cases("bolus")) {
            val e = c.getValue("expect").jsonObject
            val got = PumpList.bolus(detail(c.getValue("detail")))
            val n = c.name()
            assertEquals(n, e.getValue("kind").jsonPrimitive.content, got.look.name.lowercase())
            assertEquals(n, e.d("units")!!, got.units, 1e-9)
            for ((k, v) in listOf("of" to got.of, "now" to got.now, "ext" to got.ext)) {
                val x = e.d(k)
                if (x == null) assertNull("$n $k", v) else assertEquals("$n $k", x, v!!, 1e-9)
            }
            assertEquals(n, e["minutes"].orNull()?.jsonPrimitive?.int, got.minutes)
        }
    }

    @Test
    fun rows() {
        val zone = ZoneId.of(doc.getValue("zone").jsonPrimitive.content)
        for (c in doc.cases("rows")) {
            val n = c.name()
            val entries = c.getValue("entries").jsonArray.associate { it.jsonArray[0].jsonPrimitive.content to min(it.jsonArray[1]) }
            val boluses = c.getValue("boluses").jsonArray.map(::detail)
            val doses =
                c.getValue("doses").jsonArray.map {
                    val a = it.jsonArray
                    AutoDose(min(a[0]), a[1].jsonPrimitive.double, a[2].jsonPrimitive.boolean)
                }
            val got = PumpList.rows(entries, boluses, doses, zone, min(c.getValue("from")), min(c.getValue("to")))
            val e = c.getValue("expect").jsonObject
            val piles = e.getValue("piles").jsonArray.map { it.jsonArray }
            assertEquals(n, piles.size, got.piles.size)
            piles.zip(got.piles).forEach { (x, p) ->
                assertEquals(n, x[0].jsonPrimitive.content, p.record)
                assertEquals(n, min(x[1]), p.t)
                assertEquals(n, x[2].jsonPrimitive.double, p.units, 1e-9)
            }
            val runs = e.getValue("runs").jsonArray.map { it.jsonArray }
            assertEquals(n, runs.size, got.runs.size)
            runs.zip(got.runs).forEach { (x, r) ->
                assertEquals(n, min(x[0]), r.from)
                assertEquals(n, min(x[1]), r.to)
                assertEquals(n, x[2].jsonPrimitive.int, r.count)
                assertEquals(n, x[3].jsonPrimitive.double, r.units, 1e-9)
            }
        }
    }

    @Test
    fun near() {
        for (c in doc.cases("near")) {
            val got = PumpList.near(c.getValue("boluses").jsonArray.map(::detail), min(c.getValue("t")))
            val e = c["expect"].orNull()?.jsonArray
            if (e == null) {
                assertNull(c.name(), got)
            } else {
                assertEquals(c.name(), min(e[0]), got!!.first)
                assertEquals(c.name(), e[1].jsonPrimitive.double, got.second, 1e-9)
            }
        }
    }

    @Test
    fun given() {
        for (c in doc.cases("given")) {
            val rapid = c.getValue("rapid").jsonArray.map { min(it.jsonArray[0]) to it.jsonArray[1].jsonPrimitive.double }
            val got = PumpList.given(rapid, c.getValue("boluses").jsonArray.map(::detail))
            val e = (c.getValue("expect") as JsonArray).map { min(it.jsonArray[0]) to it.jsonArray[1].jsonPrimitive.double }
            assertEquals(c.name(), e, got)
        }
    }
}
