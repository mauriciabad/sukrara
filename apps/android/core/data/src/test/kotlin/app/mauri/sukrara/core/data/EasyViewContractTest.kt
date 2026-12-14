// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import app.mauri.sukrara.core.data.CareLinkPumpForms.norm
import app.mauri.sukrara.core.data.medtrum.EasyView
import app.mauri.sukrara.core.data.medtrum.EasyViewPoll
import app.mauri.sukrara.core.data.medtrum.EasyViewPumpMap
import app.mauri.sukrara.core.data.medtrum.EasyViewPumpMemory
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Test

/** contracts/sources/medtrum: EasyView's calls, whose pump, the pump mapping and the polling, case for case. */
class EasyViewContractTest {
    private fun doc(name: String) = Json.parseToJsonElement(Contracts.file("sources/medtrum/$name").readText()).jsonObject

    private fun Long?.d() = this?.toDouble()

    /** An update as pump.json writes it. */
    private fun form(u: PumpUpdate?): Any? {
        u ?: return null
        val s = u.status!!
        return mapOf(
            "status" to
                mapOf(
                    "t" to s.t.d(),
                    "model" to s.model,
                    "delivery" to s.delivery?.let { listOf(it.kind.id, it.why?.id, it.t.d()) },
                    "iob" to s.iob?.let { listOf(it.units, it.counts.id, it.t.d()) },
                    "insulin" to s.insulin?.let { listOf(it.units, it.t.d()) },
                    "alarm" to s.alarm?.let { listOf(it.kind.id, it.code, it.t.d()) },
                ),
            "iob" to u.iob.map { listOf(it.t.d(), it.units) },
            "modes" to u.modes.map { listOf(it.id, it.kind.id, it.start.d(), it.end.d(), it.by.id) },
            "alarms" to u.alarms.map { listOf(it.kind.id, it.code, it.t.d(), it.cleared.d()) },
            "intervals" to u.intervals.map { listOf(it.kind.id, it.why?.id, it.start.d(), it.end.d()) },
            "parts" to u.parts.map { listOf(it.kind.id, it.look?.id, it.type, it.lifeDays?.toDouble(), it.start.d(), it.by.id) },
        )
    }

    @Test
    fun info() {
        val i = doc("pump.json").getValue("info")
        val c = EasyViewPumpMap.INFO.caps
        assertEquals(
            norm(i),
            mapOf(
                "id" to EasyViewPumpMap.INFO.id,
                "model" to EasyViewPumpMap.INFO.model,
                "algorithm" to EasyViewPumpMap.INFO.algorithm.id,
                "rank" to EasyViewPumpMap.INFO.rank.id,
                "everyS" to EasyViewPumpMap.INFO.everyS.d(),
                "delayS" to EasyViewPumpMap.INFO.delayS.d(),
                "caps" to
                    mapOf(
                        "liveRate" to c.liveRate,
                        "separatesAutoBoluses" to c.separatesAutoBoluses,
                        "sendsIob" to c.sendsIob,
                        "sendsMinus" to c.sendsMinus,
                        "sendsMax" to c.sendsMax,
                        "liveBolus" to c.liveBolus,
                    ),
            ),
        )
    }

    @Test
    fun everyTimeline() {
        for (c in doc("pump.json").getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c.getValue("name").jsonPrimitive.content
            var memory = EasyViewPumpMemory()
            c.getValue("steps").jsonArray.forEachIndexed { i, step ->
                val (u, m) = EasyViewPumpMap.update(step.jsonObject.getValue("pump_status").jsonObject, memory)
                memory = m
                assertEquals("$name, step ${i + 1}", norm(step.jsonObject["expect"]), form(u))
            }
        }
    }

    @Test
    fun everyCode() {
        val base =
            doc("pump.json")
                .getValue("cases")
                .jsonArray[0]
                .jsonObject["steps"]!!
                .jsonArray[0]
                .jsonObject["pump_status"]!!
                .jsonObject
        for (c in doc("pump.json").getValue("codes").jsonArray.map { it.jsonObject }) {
            val code = c.getValue("code").jsonPrimitive.int
            val ps = JsonObject(base + ("status" to kotlinx.serialization.json.JsonPrimitive(code)))
            val u = EasyViewPumpMap.update(ps, EasyViewPumpMemory()).first!!
            val s = u.status!!
            val got =
                mapOf(
                    "code" to code.toDouble(),
                    "delivery" to s.delivery?.let { listOf(it.kind.id, it.why?.id) },
                    "mode" to u.modes.map { it.kind.id },
                    "alarm" to s.alarm?.let { listOf(it.kind.id, it.code) },
                    "interval" to u.intervals.isNotEmpty(),
                    "patch" to u.parts.isNotEmpty(),
                )
            assertEquals("code $code", norm(c), got)
        }
    }

    @Test
    fun calls() {
        val d = doc("calls.json")
        val ex =
            d
                .getValue("request")
                .jsonObject
                .getValue("encodedExample")
                .jsonObject
        assertEquals(
            ex.getValue("body").jsonPrimitive.content,
            EasyView.encode(ex.getValue("user").jsonPrimitive.content, ex.getValue("password").jsonPrimitive.content),
        )
        val form =
            d
                .getValue("request")
                .jsonObject
                .getValue("login")
                .jsonObject
                .getValue("form")
                .jsonArray
        assertEquals(form.map { it.jsonArray[0].jsonPrimitive.content }, EasyView.fields("u", "p").map { it.first })
        assertEquals(
            EasyView.LOGIN,
            d
                .getValue("request")
                .jsonObject
                .getValue("login")
                .jsonObject
                .getValue("path")
                .jsonPrimitive.content,
        )
        assertEquals(
            EasyView.STATUS,
            d
                .getValue("request")
                .jsonObject
                .getValue("status")
                .jsonObject
                .getValue("path")
                .jsonPrimitive.content,
        )
        assertEquals(
            EasyView.APP_TAG,
            d
                .getValue("request")
                .jsonObject
                .getValue("headers")
                .jsonObject
                .getValue("AppTag")
                .jsonPrimitive.content,
        )

        fun body(c: JsonObject): String =
            c["body"]
                ?.takeIf {
                    it != JsonNull
                }?.let { if (it is JsonObject) it.toString() else it.jsonPrimitive.content }
                .orEmpty()
        for (c in d.getValue("login").jsonArray.map { it.jsonObject }) {
            val l =
                EasyView.parseLogin(
                    c.getValue("http").jsonPrimitive.int,
                    body(c),
                    c.getValue("cookies").jsonArray.map { it.jsonPrimitive.content },
                )
            assertEquals(c.getValue("name").jsonPrimitive.content, c.getValue("outcome").jsonPrimitive.content, l.outcome.id)
            assertEquals(c.getValue("name").jsonPrimitive.content, c["cookie"]?.jsonPrimitive?.contentOrNull, l.cookie)
        }
        for (c in d.getValue("status").jsonArray.map { it.jsonObject }) {
            val s = EasyView.parseStatus(c.getValue("http").jsonPrimitive.int, body(c))
            assertEquals(c.getValue("name").jsonPrimitive.content, c.getValue("outcome").jsonPrimitive.content, s.outcome.id)
        }
    }

    @Test
    fun whosePump() {
        for (c in doc("monitor.json").getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c.getValue("name").jsonPrimitive.content
            val body = c.getValue("body").jsonObject
            val people = EasyView.people(body)
            assertEquals(name, norm(c["people"]), people.map { listOf(it.uid, it.name, it.pump) })
            val pick = EasyView.pick(people, c["saved"]?.jsonPrimitive?.contentOrNull)
            assertEquals(name, c["pick"]?.jsonPrimitive?.contentOrNull, pick)
            val st = pick?.let { EasyView.pumpStatus(body, it) }
            assertEquals(name, c["pumpUpdateTime"]?.jsonPrimitive?.longOrNull, st?.get("updateTime")?.jsonPrimitive?.longOrNull)
        }
    }

    @Test
    fun polling() {
        val d = doc("poll.json")
        assertEquals(norm(d["hosts"]), EasyView.HOSTS)
        assertEquals(d.getValue("every_s").jsonPrimitive.longOrNull, EasyViewPoll.EVERY_S)
        for (c in d.getValue("cases").jsonArray.map { it.jsonObject }) {
            assertEquals(
                c.getValue("name").jsonPrimitive.content,
                c["wait_s"]?.jsonPrimitive?.longOrNull,
                EasyViewPoll.wait(
                    c.getValue("outcome").jsonPrimitive.content,
                    c.getValue("failures").jsonPrimitive.int,
                    c["retryAfter_s"]?.jsonPrimitive?.longOrNull,
                ),
            )
        }
    }
}
