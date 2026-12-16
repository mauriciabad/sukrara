// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Tandem Source's pump log → readings, her boluses and carbs, and the imported pump history, against
 * contracts/history/tandem-source.json (made-up events in the shape tconnectsync documents). Android only: the Mac has
 * no Import history.
 */
class TandemHistoryTest {
    private val doc = Json.parseToJsonElement(Contracts.file("history/tandem-source.json").readText()).jsonObject
    private val zone = ZoneId.of(doc.getValue("zone").jsonPrimitive.content)

    private fun t(e: JsonElement?) = Instant.parse(e!!.jsonPrimitive.content).epochSecond

    private fun JsonObject.opt(k: String) = this[k]?.takeIf { it != JsonNull }?.jsonPrimitive

    private fun JsonObject.list(k: String) = (this[k] as? JsonArray).orEmpty()

    @Test
    fun cases() {
        for (c in doc.getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c.getValue("name").jsonPrimitive.content
            val keep =
                (c["keep"] as? JsonArray)?.let {
                    LocalDate.parse(it[0].jsonPrimitive.content)..LocalDate.parse(it[1].jsonPrimitive.content)
                }
            val p = TandemHistory.parse(c.getValue("events").jsonArray, zone, keep)
            val u = p.pump
            val e = c.getValue("expect").jsonObject

            fun span(o: JsonObject) = o.getValue("span").jsonArray.let { t(it[0]) to t(it[1]) }

            assertEquals(
                name,
                e.list("readings").map {
                    val v = it.jsonArray[1].jsonPrimitive
                    val mgdl =
                        v.intOrNull ?: when (v.content) {
                            "HI" -> GlucoseRange.HI

                            // card-ok: the fixture's HI
                            else -> GlucoseRange.LO // card-ok: the fixture's LO
                        }
                    t(it.jsonArray[0]) to mgdl
                },
                p.readings.map { it.t.epochSecond to it.mgdl },
            )
            assertTrue(name, p.readings.all { it.source == ImportSource.Tandem.readings && it.sensorRate == null })
            assertEquals(
                name,
                e.list("treatments").map {
                    val a = it.jsonArray
                    Triple(a[0].jsonPrimitive.content, a[1].jsonPrimitive.double, t(a[2]))
                },
                p.treatments.map { Triple(it.treatment.kind.name, it.treatment.amount, it.treatment.at.epochSecond) },
            )
            assertTrue(name, p.treatments.all { it.record.importedFrom == ImportSource.Tandem })
            assertEquals(
                name,
                e.list("doses").map {
                    val a = it.jsonArray
                    t(a[0]) to a[1].jsonPrimitive.double
                },
                u.doses.map {
                    assertTrue(name, it.bolus)
                    it.t to it.units
                },
            )
            val rapid = p.treatments.filter { it.treatment.kind.name == "RapidInsulin" }.map { it.treatment.id }
            assertEquals(
                name,
                e.list("boluses").map {
                    val o = it.jsonObject
                    listOf(
                        t(o["t"]),
                        o.opt("delivered")?.double,
                        o.opt("programmed")?.double,
                        o.opt("extUnits")?.double,
                        o.opt("extMinutes")?.int,
                        o.opt("ended")?.content,
                    )
                },
                u.boluses.map { listOf(it.t, it.delivered, it.programmed, it.extUnits, it.extMinutes, it.ended?.id) },
            )
            assertTrue(name, u.boluses.all { it.treatment in rapid && !it.unconfirmed })
            assertEquals(
                name,
                e.list("intervals").map {
                    val o = it.jsonObject
                    listOf(o.opt("kind")!!.content, span(o), o.opt("rate")?.double, o.opt("why")?.content)
                },
                u.intervals.map { listOf(it.kind.id, it.start to it.end, it.rate, it.why?.id) },
            )
            assertEquals(
                name,
                e.list("modes").map {
                    val o = it.jsonObject
                    listOf(o.opt("kind")!!.content, span(o), o.opt("expectedEnd")?.let(::t), o.opt("by")!!.content)
                },
                u.modes.map { listOf(it.kind.id, it.start to it.end, it.expectedEnd, it.by.id) },
            )
            assertEquals(
                name,
                e.list("parts").map {
                    val a = it.jsonArray
                    a[0].jsonPrimitive.content to t(a[1])
                },
                u.parts.map { it.kind.id to it.start },
            )
            assertEquals(
                name,
                e.list("alarms").map {
                    val a = it.jsonArray
                    listOf(a[0].jsonPrimitive.content, a[1].takeIf { x -> x != JsonNull }?.jsonPrimitive?.content, t(a[2]), t(a[3]))
                },
                u.alarms.map { listOf(it.kind.id, it.code, it.t, it.cleared) },
            )
            assertTrue(name, u.iob.isEmpty() && u.status == null)
            // the hub keeps all of it (the imported source can say every kind), and a second import changes nothing
            val f = PumpFeed(TandemHistory.INFO).merge(PumpFeed(TandemHistory.INFO).accept(u))
            assertEquals(name, u.copy(), f.merge(PumpFeed(TandemHistory.INFO).accept(u)).toUpdate().copy(status = null))
        }
    }

    @Test
    fun `the same window read twice gives the same ids`() {
        val events =
            doc
                .getValue("cases")
                .jsonArray[2]
                .jsonObject
                .getValue("events")
                .jsonArray
        assertEquals(
            TandemHistory.parse(events, zone).treatments.map { it.treatment.id },
            TandemHistory.parse(events, zone).treatments.map { it.treatment.id },
        )
    }

    @Test
    fun `an event Sukrara can't read is left out, never guessed`() {
        val events =
            Json
                .parseToJsonElement(
                    """[{"eventCode": 399, "pumpDateTime": "yesterday", "eventProperties": {"currentGlucoseDisplayValue": 120}},
                   {"eventCode": "x", "pumpDateTime": "2026-11-10T08:00:00", "eventProperties": {}},
                   {"eventCode": 9999, "pumpDateTime": "2026-11-10T08:00:00", "eventProperties": {"a": 1}}]""",
                ).jsonArray
        val p = TandemHistory.parse(events, zone)
        assertTrue(p.readings.isEmpty() && p.treatments.isEmpty() && p.pumpRows == 0)
    }
}
