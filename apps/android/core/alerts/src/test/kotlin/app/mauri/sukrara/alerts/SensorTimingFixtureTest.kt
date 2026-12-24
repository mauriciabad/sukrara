// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import app.mauri.sukrara.core.model.SensorPhase
import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Test

/** The alert engine's sensor window decides the warm-up with THE numbers and rule (contracts/sensor/life.json). */
class SensorTimingFixtureTest {
    private val file = Json.parseToJsonElement(Contracts.file("sensor/life.json").readText()).jsonObject

    @Test
    fun numbersAreTheContracts() {
        assertEquals(file["warmupGraceS"]!!.jsonPrimitive.long, SensorTiming.WARMUP_GRACE_S)
        assertEquals(file["defaultWarmupMin"]!!.jsonPrimitive.int, SensorTiming.DEFAULT_WARMUP_MIN)
        assertEquals(file["saidWarmupMin"]!!.jsonPrimitive.int, SensorTiming.SAID_WARMUP_MIN)
        assertEquals(file["defaultWearMin"]!!.jsonPrimitive.int, SensorTiming.DEFAULT_WEAR_MIN)
        assertEquals(file["stoppedAfterS"]!!.jsonPrimitive.long, SensorTiming.STOPPED_AFTER_S)
        assertEquals("a reading stops alerting then", Rules.FRESH_S, SensorTiming.STOPPED_AFTER_S)
        assertEquals(SensorTiming.WARMUP_GRACE_S, SensorWindow.WARMUP_GRACE_S)
        assertEquals(SensorTiming.DEFAULT_WARMUP_MIN, SensorWindow.DEFAULT_WARMUP_MIN)
    }

    @Test
    fun windowWarmsUpLikeTheCard() {
        val now = 1_800_000_000L
        for (e in file["cases"]!!.jsonArray) {
            val c = e.jsonObject
            val start = now + c["start"]!!.jsonPrimitive.long
            val warmupEnd = now + c["warmupEnd"]!!.jsonPrimitive.long
            val latest =
                c["latest"]
                    ?.takeIf { it !is JsonNull }
                    ?.jsonPrimitive
                    ?.longOrNull
                    ?.let { now + it }
            val want = c["expect"]!!.jsonObject["warming"]!!.jsonPrimitive.boolean
            val window = SensorWindow(start, start + SensorTiming.DEFAULT_WEAR_MIN * 60L, warmupEnd)
            val name = c["name"]!!.jsonPrimitive.content
            assertEquals(name, want, window.warming(latest, now))
            assertEquals(name, want, SensorTiming.warming(start, warmupEnd, latest, now))
        }
    }

    /** THE phase rule, and no data quiet from the end on whether readings still come or not (SPEC §1). */
    @Test
    fun aSensorEndsWhenItsReadingsStop() {
        val now = 1_800_000_000L
        for (e in file["phases"]!!.jsonArray) {
            val c = e.jsonObject

            fun at(k: String) = (c[k] as? JsonPrimitive)?.longOrNull?.let { now + it }
            val name = c["name"]!!.jsonPrimitive.content
            val (start, warmupEnd, end) = listOf(at("start")!!, at("warmupEnd")!!, at("end")!!)
            val phase = SensorTiming.phase(start, warmupEnd, end, at("latest"), now, at("said"), at("sourceStart"), at("shown"))
            assertEquals(name, c["expect"]!!.jsonPrimitive.content, phase.name.lowercase())
            if (phase == SensorPhase.PAST_END) assertEquals(name, true, SensorWindow(start, end, warmupEnd).silent(at("latest"), now))
            if (phase == SensorPhase.ACTIVE) assertEquals(name, false, SensorWindow(start, end, warmupEnd).silent(at("latest"), now))
        }
    }
}
