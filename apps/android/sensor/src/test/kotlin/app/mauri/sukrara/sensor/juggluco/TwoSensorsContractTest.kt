// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.juggluco

import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Test

/** THE rule of whose readings count with two sensors on (contracts/sensor/two-sensors.json), as the Mac's. */
class TwoSensorsContractTest {
    private val file = Json.parseToJsonElement(Contracts.file("sensor/two-sensors.json").readText()).jsonObject

    @Test
    fun `the numbers are the contract's`() {
        fun number(name: String) = file[name]!!.jsonPrimitive.long
        assertEquals(number("changeAfterS"), TwoSensors.CHANGE_AFTER_S)
        assertEquals(number("settleS"), TwoSensors.SETTLE_S)
        assertEquals(number("runGapS"), TwoSensors.RUN_GAP_S)
        assertEquals(number("handOverS"), TwoSensors.HAND_OVER_S)
        assertEquals(
            "a change comes before the first one is said to have ended",
            SensorTiming.STOPPED_AFTER_S - 60,
            TwoSensors.CHANGE_AFTER_S,
        )
    }

    @Test
    fun `every case`() {
        val now = 1_798_000_000L
        for (e in file["cases"]!!.jsonArray) {
            val c = e.jsonObject
            val sensors =
                c["sensors"]!!.jsonObject.mapValues { (_, s) ->
                    val times =
                        s.jsonObject["readings"]!!.jsonArray.flatMap { r ->
                            val (first, last, every) = r.jsonArray.map { it.jsonPrimitive.long }
                            (first..last step every).map { now + it }
                        }
                    SensorSeen(now + s.jsonObject["start"]!!.jsonPrimitive.long, times)
                }
            val expect = c["expect"]!!.jsonPrimitive.contentOrNull
            assertEquals(
                c["name"]!!.jsonPrimitive.content,
                expect,
                TwoSensors.next(c["counts"]!!.jsonPrimitive.contentOrNull, sensors, now),
            )
        }
    }
}
