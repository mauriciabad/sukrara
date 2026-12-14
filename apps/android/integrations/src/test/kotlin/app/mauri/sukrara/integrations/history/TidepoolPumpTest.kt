// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpRecord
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * A pump's records from Tidepool → the imported pump history, against contracts/history/tidepool-pump.json (made-up
 * datums in the shape of Tidepool's documented examples). Android only: the Mac has no Import history.
 */
class TidepoolPumpTest {
    private val doc = Json.parseToJsonElement(Contracts.file("history/tidepool-pump.json").readText()).jsonObject

    private fun t(e: JsonElement?) = Instant.parse(e!!.jsonPrimitive.content).epochSecond

    private fun JsonObject.opt(k: String) = this[k]?.takeIf { it != JsonNull }?.jsonPrimitive

    private fun JsonObject.list(k: String) = (this[k] as? JsonArray)?.map { it.jsonObject }.orEmpty()

    @Test
    fun cases() {
        for (c in doc.getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c.getValue("name").jsonPrimitive.content
            val data = c.getValue("data").jsonArray
            val u = TidepoolHistory.pump(data)
            val e = c.getValue("expect").jsonObject

            fun span(o: JsonObject) = o.getValue("span").jsonArray.let { t(it[0]) to t(it[1]) }

            assertEquals(
                name,
                e.list("intervals").map {
                    listOf(
                        it.opt("kind")!!.content,
                        span(it),
                        it.opt("expectedEnd")?.let(::t),
                        it.opt("rate")?.double,
                        it.opt("percent")?.double,
                        it.opt("why")?.content,
                    )
                },
                u.intervals.map { listOf(it.kind.id, it.start to it.end, it.expectedEnd, it.rate, it.percent, it.why?.id) },
            )
            assertEquals(
                name,
                e.list("doses").map { listOf(t(it["t"]), it.opt("units")!!.double, it.opt("bolus")!!.boolean) },
                u.doses.map { listOf(it.t, it.units, it.bolus) },
            )
            val ids = TidepoolHistory.treatments(data).map { it.treatment.id }
            assertEquals(
                name,
                e.list("boluses").map {
                    listOf(
                        PumpRecord.id("tidepool", it.opt("record")!!.content),
                        t(it["t"]),
                        it.opt("delivered")?.double,
                        it.opt("programmed")?.double,
                        it.opt("extUnits")?.double,
                        it.opt("extMinutes")?.int,
                        it.opt("ended")?.content,
                    )
                },
                u.boluses.map { listOf(it.record, it.t, it.delivered, it.programmed, it.extUnits, it.extMinutes, it.ended?.id) },
            )
            assertTrue(name, u.boluses.all { it.treatment in ids && !it.unconfirmed })
            assertEquals(name, e.list("parts").map { it.opt("kind")!!.content to t(it["start"]) }, u.parts.map { it.kind.id to it.start })
            assertEquals(
                name,
                e.list("alarms").map { listOf(it.opt("kind")!!.content, it.opt("code")?.content, t(it["t"]), t(it["t"])) },
                u.alarms.map { listOf(it.kind.id, it.code, it.t, it.cleared) },
            )
            assertEquals(
                name,
                e.list("modes").map {
                    listOf(
                        it.opt("kind")!!.content,
                        it.opt("name")?.content,
                        span(it),
                        it.opt("expectedEnd")?.let(::t),
                        it.opt("by")!!.content,
                    )
                },
                u.modes.map { listOf(it.kind.id, it.name, it.start to it.end, it.expectedEnd, it.by.id) },
            )
            assertEquals(name, e.list("iob").map { t(it["t"]) to it.opt("units")!!.double }, u.iob.map { it.t to it.units })
            // the hub keeps all of it (the imported source can say every kind), and a second import changes nothing
            val f = PumpFeed(TidepoolHistory.INFO).merge(PumpFeed(TidepoolHistory.INFO).accept(u))
            assertEquals(name, u.copy(), f.merge(PumpFeed(TidepoolHistory.INFO).accept(u)).toUpdate().copy(status = null))
            assertEquals(name, u.doses.size + u.intervals.size + u.iob.size, f.doses.size + f.intervals.size + f.iob.size)
        }
    }
}
