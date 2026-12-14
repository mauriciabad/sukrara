// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import app.mauri.sukrara.core.data.CareLinkPumpForms.norm
import app.mauri.sukrara.core.data.carelink.CareLinkClocks
import app.mauri.sukrara.core.data.carelink.CareLinkParse
import app.mauri.sukrara.core.data.carelink.CareLinkPump
import app.mauri.sukrara.core.data.carelink.CareLinkPumpMap
import app.mauri.sukrara.core.data.carelink.CareLinkPumpMemory
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The written forms of contracts/sources/carelink's pump fields: numbers as doubles, rows as lists, objects as maps. */
object CareLinkPumpForms {
    fun norm(e: JsonElement?): Any? =
        when (e) {
            null, JsonNull -> null
            is JsonArray -> e.map(::norm)
            is JsonObject -> e.mapValues { norm(it.value) }
            is JsonPrimitive -> if (e.isString) e.content else e.booleanOrNull ?: e.doubleOrNull
        }

    private fun Long?.d() = this?.toDouble()

    fun pump(p: CareLinkPump?): Any? =
        p?.let {
            mapOf(
                "t" to it.t.d(),
                "iob" to it.iob,
                "iobT" to it.iobT.d(),
                "shield" to it.shield,
                "banners" to it.banners.map { b -> listOf(b.type, b.minutes?.toDouble()) },
                "suspended" to it.suspended,
                "reservoir" to it.reservoir,
                "pumpBattery" to it.pumpBattery,
                "phoneBattery" to it.phoneBattery,
            )
        }

    fun bolus(b: PumpBolusDetail): List<Any?> =
        listOf(
            b.record,
            b.t.d(),
            b.treatment,
            b.delivered,
            b.programmed,
            b.extUnits?.let { listOf(it, b.extMinutes?.toDouble()) },
            b.ended?.id,
            b.unconfirmed,
        )

    /** An update as pump.json writes it. */
    fun update(u: PumpUpdate?): Any? {
        u ?: return null
        val s = u.status!!
        return mapOf(
            "status" to
                mapOf(
                    "t" to s.t.d(),
                    "automation" to s.automation?.let { listOf(it.state.id, it.name, it.t.d()) },
                    "delivery" to s.delivery?.let { listOf(it.kind.id, it.why?.id, it.t.d()) },
                    "iob" to s.iob?.let { listOf(it.units, it.t.d()) },
                    "insulin" to s.insulin?.let { listOf(it.units, it.t.d()) },
                    "battery" to s.battery?.let { listOf(it.pct, it.t.d()) },
                    "controller" to s.controller?.let { listOf(it.pct, it.t.d()) },
                    "alarm" to s.alarm?.let { listOf(it.kind.id, it.t.d()) },
                ),
            "iob" to u.iob.map { listOf(it.t.d(), it.units) },
            "doses" to u.doses.map { listOf(it.t.d(), it.units, it.bolus) },
            "intervals" to u.intervals.map { listOf(it.kind.id, it.start.d(), it.end.d(), it.why?.id) },
            "modes" to
                u.modes.map {
                    listOf(it.id, it.kind.id, it.name, it.target, it.start.d(), it.expectedEnd.d(), it.end.d(), it.by.id)
                },
            "parts" to u.parts.map { listOf(it.kind.id, it.start.d()) },
            "alarms" to u.alarms.map { listOf(it.kind.id, it.t.d(), it.cleared.d()) },
            "boluses" to u.boluses.map(::bolus),
            "maxBasal" to u.maxBasal,
            "covers" to u.covers?.let { listOf(it.from.d(), it.to.d()) },
        )
    }
}

/** contracts/sources/carelink/pump.json: CareLink's answers → the MiniMed source's pump updates, timeline by timeline. */
class MiniMedPumpTest {
    private val doc = Json.parseToJsonElement(Contracts.file("sources/carelink/pump.json").readText()).jsonObject

    @Test
    fun everyTimeline() {
        for (c in doc.getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c.getValue("name").jsonPrimitive.content
            var clocks = CareLinkClocks()
            var memory = CareLinkPumpMemory()
            c.getValue("steps").jsonArray.forEachIndexed { i, step ->
                val d = CareLinkParse.display(step.jsonObject.getValue("payload").jsonObject, null, clocks)!!
                clocks = d.clocks
                val (u, m) = CareLinkPumpMap.update(d, memory)
                memory = m
                assertEquals("$name, step ${i + 1}", norm(step.jsonObject["expect"]), CareLinkPumpForms.update(u))
            }
        }
    }
}
