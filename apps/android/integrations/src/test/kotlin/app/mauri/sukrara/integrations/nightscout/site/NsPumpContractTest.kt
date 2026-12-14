// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs

/**
 * The site's pump read against contracts/sources/nightscout devicestatus.json and treatments.json `pump` (the cases the
 * Mac's NightscoutPumpTests pass too): each uploader's own sample mapped into the pump model.
 */
class NsPumpContractTest {
    private fun load(name: String) = Json.parseToJsonElement(Contracts.file("sources/nightscout/$name").readText()).jsonObject

    @Test
    fun `devicestatus becomes the pump's status, uploader by uploader`() {
        val d = load("devicestatus.json")
        run(d.getValue("cases").jsonArray, d.getValue("now").jsonPrimitive.long)
    }

    @Test
    fun `treatments become the pump's delivery, doses, modes and parts`() {
        val d = load("treatments.json")
        run(d.getValue("pump").jsonArray, d.getValue("pumpNow").jsonPrimitive.long)
    }

    private fun run(
        cases: JsonArray,
        now: Long,
    ) {
        assertTrue(cases.isNotEmpty())
        val failures = ArrayList<String>()
        for (c in cases.map { it.jsonObject }) {
            try {
                case(c, now)
            } catch (e: AssertionError) {
                failures += e.message.orEmpty()
            }
        }
        if (failures.isNotEmpty()) fail(failures.joinToString("\n"))
    }

    private fun case(
        c: JsonObject,
        now: Long,
    ) {
        run {
            val name = c.getValue("name").jsonPrimitive.content
            val read =
                NsPump.read(
                    c.getValue("devicestatus").jsonArray.map { it.jsonObject },
                    c.getValue("treatments").jsonArray.map { it.jsonObject },
                    c["profile"]?.takeIf { it != JsonNull }?.jsonObject,
                    now,
                    c["windowFrom"]?.jsonPrimitive?.longOrNull,
                )
            val expect = c.getValue("expect")
            if (expect == JsonNull) {
                if (read != null) fail("$name: no pump expected, got ${read.uploader}")
                return
            }
            if (read == null) fail("$name: a pump expected, got none")
            match(name, "", expect, dump(read!!))
        }
    }

    /** Every key of [want] matches [got] (null = absent); lists element by element; numbers to 1e-6. */
    private fun match(
        name: String,
        path: String,
        want: JsonElement,
        got: JsonElement?,
    ) {
        val g = got ?: JsonNull
        when (want) {
            is JsonNull -> {
                if (g != JsonNull) fail("$name: $path: want null, got $g")
            }

            is JsonObject -> {
                if (g !is JsonObject) fail("$name: $path: want $want, got $g")
                for ((k, v) in want) match(name, "$path.$k", v, (g as JsonObject)[k])
            }

            is JsonArray -> {
                if (g !is JsonArray || g.size != want.size) fail("$name: $path: want $want, got $g")
                want.forEachIndexed { i, v -> match(name, "$path[$i]", v, (g as JsonArray)[i]) }
            }

            is JsonPrimitive -> {
                val gp = g as? JsonPrimitive
                val wn = if (want.isString) null else want.doubleOrNull
                val gn = if (gp == null || gp.isString) null else gp.doubleOrNull
                val same = if (wn != null && gn != null) abs(wn - gn) < 1e-6 else gp != null && gp != JsonNull && gp.content == want.content
                if (!same) fail("$name: $path: want $want, got $g")
            }
        }
    }

    private fun dump(r: NsPump.Read): JsonObject =
        buildJsonObject {
            put("uploader", r.uploader.id)
            val i = r.info
            put(
                "info",
                buildJsonObject {
                    put("model", i.model)
                    put("algorithm", i.algorithm.id)
                    put("liveRate", i.caps.liveRate)
                    put("separatesAutoBoluses", i.caps.separatesAutoBoluses)
                    put("sendsIob", i.caps.sendsIob)
                    put("sendsMinus", i.caps.sendsMinus)
                    put("sendsMax", i.caps.sendsMax)
                    put("liveBolus", i.caps.liveBolus)
                    put("rank", i.rank.id)
                    put("everyS", i.everyS)
                    put("delayS", i.delayS)
                    put("bolusWindowMin", i.bolusWindowMin)
                },
            )
            val u = r.update
            val s = u.status
            if (s != null) {
                put(
                    "status",
                    buildJsonObject {
                        put("t", s.t)
                        put("model", s.model)
                        s.automation?.let { a ->
                            put(
                                "automation",
                                buildJsonObject {
                                    put("state", a.state.id)
                                    put("name", a.name)
                                    put("since", a.since)
                                    put("t", a.t)
                                },
                            )
                        }
                        s.delivery?.let { d ->
                            put(
                                "delivery",
                                buildJsonObject {
                                    put("kind", d.kind.id)
                                    put("why", d.why?.id)
                                    put("rate", d.rate)
                                    put("until", d.until)
                                    put("t", d.t)
                                },
                            )
                        }
                        s.iob?.let { o ->
                            put(
                                "iob",
                                buildJsonObject {
                                    put("units", o.units)
                                    put("counts", o.counts.id)
                                    put("t", o.t)
                                },
                            )
                        }
                        s.insulin?.let { o ->
                            put(
                                "insulin",
                                buildJsonObject {
                                    put("units", o.units)
                                    put("atLeast", o.atLeast)
                                    put("t", o.t)
                                },
                            )
                        }
                        s.battery?.let { put("battery", battery(it)) }
                        s.controller?.let { put("controller", battery(it)) }
                    },
                )
            }
            put(
                "iob",
                buildJsonArray {
                    u.iob.forEach { p ->
                        add(
                            buildJsonArray {
                                add(JsonPrimitive(p.t))
                                add(JsonPrimitive(p.units))
                            },
                        )
                    }
                },
            )
            put(
                "doses",
                buildJsonArray {
                    u.doses.forEach { p ->
                        add(
                            buildJsonArray {
                                add(JsonPrimitive(p.t))
                                add(JsonPrimitive(p.units))
                                add(JsonPrimitive(p.bolus))
                            },
                        )
                    }
                },
            )
            put(
                "intervals",
                buildJsonArray {
                    u.intervals.forEach { v ->
                        add(
                            buildJsonObject {
                                put("kind", v.kind.id)
                                put("start", v.start)
                                put("end", v.end)
                                put("expectedEnd", v.expectedEnd)
                                put("rate", v.rate)
                                put("percent", v.percent)
                                put("why", v.why?.id)
                            },
                        )
                    }
                },
            )
            put(
                "modes",
                buildJsonArray {
                    u.modes.forEach { m ->
                        add(
                            buildJsonObject {
                                put("id", m.id)
                                put("kind", m.kind.id)
                                put("name", m.name)
                                put("target", m.target)
                                put("percent", m.percent)
                                put("start", m.start)
                                put("expectedEnd", m.expectedEnd)
                                put("end", m.end)
                                put("by", m.by.id)
                            },
                        )
                    }
                },
            )
            put(
                "parts",
                buildJsonArray {
                    u.parts.forEach { p ->
                        add(
                            buildJsonObject {
                                put("kind", p.kind.id)
                                put("look", p.look?.id)
                                put("type", p.type)
                                put("lifeDays", p.lifeDays)
                                put("start", p.start)
                                put("by", p.by.id)
                            },
                        )
                    }
                },
            )
            put(
                "covers",
                u.covers?.let { c ->
                    buildJsonArray {
                        add(c.from)
                        add(c.to)
                    }
                } ?: JsonNull,
            )
        }

    private fun battery(b: PumpBattery) =
        buildJsonObject {
            put("pct", b.pct)
            put("charging", b.charging)
            put("t", b.t)
        }
}
