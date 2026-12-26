// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToLong

/** contracts/sources/clock.json: this device's clock, put right by the readings that come from elsewhere (#396). */
class HeardClockTest {
    private val zero = Instant.parse("2026-12-26T12:00:00Z")

    private fun at(min: Double) = zero.plusMillis((min * 60_000).roundToLong())

    @Test fun contract() {
        val cases = Json.parseToJsonElement(Contracts.file("sources/clock.json").readText()).jsonObject.getValue("cases")
        val failed = cases.jsonArray.flatMap { run(it.jsonObject) }
        assertEquals(failed.joinToString("\n"), 0, failed.size)
    }

    private fun run(case: JsonObject): List<String> {
        var m = 0.0
        var off = 0.0
        val device =
            object : Clock {
                override val zone: ZoneId = ZoneOffset.UTC

                override fun now() = at(m + off)
            }
        val clock = HeardClock(device) { (m * 60_000).roundToLong() }
        return case.getValue("steps").jsonArray.map { it.jsonObject }.mapNotNull { s ->
            fun num(key: String) = s[key]?.jsonPrimitive?.double
            m = num("m") ?: error("no m")
            num("clock")?.let { off = it }
            if ("forget" in s) clock.forget()
            s["own"]?.let { clock.stamps(it.jsonPrimitive.boolean) }
            num("stored")?.let { clock.stored(at(it)) }
            num("served")?.let { clock.served(at(it)) }
            s["heard"]?.let { h -> clock.heard((h as? JsonArray ?: listOf(h)).map { at(it.jsonPrimitive.double) }) }
            num("live")?.let { clock.heard(at(it), live = true) }
            val want = at(num("now") ?: error("no now")) to num("behind")
            val got = clock.now() to clock.behind?.let { it.toMillis() / 60_000.0 }
            if (want == got) null else "${case["name"]} at $m: want $want, got $got"
        }
    }
}
