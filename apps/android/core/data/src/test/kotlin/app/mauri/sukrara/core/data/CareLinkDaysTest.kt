// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import app.mauri.sukrara.core.data.carelink.CareLinkClocks
import app.mauri.sukrara.core.data.carelink.CareLinkParse
import app.mauri.sukrara.core.data.carelink.CareLinkSensor
import app.mauri.sukrara.core.data.carelink.CareLinkTreatment
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingRank
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.TreeMap
import kotlin.math.abs

/**
 * Hours of a MiniMed pump through the CareLink rules, poll by poll (contracts/sources/carelink/days.json): whatever its
 * clock, the delays, missed polls and clock changes, what the phone holds is what happened. The whole range of clocks
 * over days runs in `simulate.py`.
 */
class CareLinkDaysTest {
    @Serializable
    private data class Expect(
        val offsets: List<Long>,
        val readings: List<List<Long>>,
        val boluses: List<List<Double>>,
    )

    @Serializable
    private data class Day(
        val name: String,
        val stamps: String,
        val minute: Boolean,
        val pump: List<List<Long>>,
        val phone: List<List<Long>>,
        val slots: List<Long>,
        val readings: List<List<Long>>,
        val boluses: List<List<Double>>,
        val polls: List<JsonArray>,
        val expect: Expect,
    )

    @Serializable
    private data class Days(
        val day0: Long,
        val cases: List<Day>,
    )

    private val days =
        Json { ignoreUnknownKeys = true }
            .decodeFromString(Days.serializer(), Contracts.file("sources/carelink/days.json").readText())
    private val day0 = days.day0

    private fun at(
        clock: List<List<Long>>,
        t: Long,
    ) = clock.last { t - day0 >= it[0] || it === clock.first() }[1]

    private class Poll(
        val upload: Long,
        val delay: Long,
        val status: Long,
        val offline: Boolean,
        /** The last time the pump was in the phone's reach, and the server time of its status then. */
        val told: Long,
        val heard: Long,
    )

    private fun Day.polls() =
        polls.map { p ->
            p.map { (it as JsonPrimitive).content }.let {
                Poll(
                    day0 + it[0].toLong(),
                    it[1].toLong(),
                    it[2].toLong(),
                    it[3] == "true",
                    day0 + it[4].toLong(),
                    day0 + it[5].toLong(),
                )
            }
        }

    private fun stamp(t: Long) = Instant.ofEpochSecond(t).toString().removeSuffix("Z")

    /** The answer of days.json's `_about` at [p], [lead] more seconds on the pump's clock. */
    private fun Day.answer(
        p: Poll,
        lead: Long,
    ): JsonObject {
        val now = at(pump, p.told)

        fun raw(t: Long) = (t + lead + if (stamps == "rewritten") now else at(pump, t)).let { if (minute) it / 60 * 60 else it }
        val seen = p.upload - 86_400 + 1..p.told - 60
        val have = readings.map { day0 + it[0] to it[1] }.filter { it.first in seen }
        val filled = have.mapTo(HashSet()) { it.first / 300 }
        val empty = List(slots[1].toInt()) { day0 + slots[0] + 300 * it to 0L }.filter { it.first in seen && it.first / 300 !in filled }

        fun <T> List<Pair<Long, T>>.listed() = sortedBy { if (stamps == "sorted") raw(it.first) else it.first }
        val sgs =
            (have + empty).listed().map { (t, v) ->
                buildJsonObject {
                    put("sg", v)
                    put("timestamp", stamp(raw(t)))
                }
            }

        fun marker(
            type: String,
            t: Long,
            values: JsonObject,
        ) = buildJsonObject {
            put("type", type)
            put("timestamp", stamp(raw(t)))
            put("data", buildJsonObject { put("dataValues", values) })
        }
        val given =
            boluses
                .filter { day0 + it[0].toLong() > p.upload - 86_400 && day0 + it[2].toLong() <= p.told - 20 }
                .map { day0 + it[0].toLong() to it[1].toString() }
        val markers =
            given.listed().map { (t, u) ->
                val values =
                    buildJsonObject {
                        put("activationType", "MANUAL")
                        put("programmedFastAmount", u)
                        put("deliveredFastAmount", u)
                        put("completed", true)
                    }
                marker("INSULIN", t, values)
            } +
                have.filterIndexed { i, _ -> i % 3 == 0 }.map { (t, _) ->
                    marker("AUTO_BASAL_DELIVERY", t + 20, buildJsonObject { put("bolusAmount", "0.1") })
                }
        val last = have.lastOrNull()?.takeIf { p.upload - it.first < 1200 && !p.offline }
        val server = (p.upload + p.delay) * 1000
        return buildJsonObject {
            put(
                "patientData",
                buildJsonObject {
                    put("lastConduitUpdateServerDateTime", server)
                    put("lastMedicalDeviceDataUpdateServerTime", p.heard * 1000)
                    put("lastConduitDateTime", stamp(p.upload + at(phone, p.upload)))
                    put("medicalDeviceTime", (p.told - p.status + now + lead) * 1000)
                    put("sgs", JsonArray(sgs))
                    put(
                        "lastSG",
                        buildJsonObject {
                            put("sg", last?.second ?: 0)
                            if (last != null) put("timestamp", stamp(raw(last.first)))
                        },
                    )
                    put("lastSGTrend", "NONE")
                    put("markers", JsonArray(markers))
                },
            )
        }
    }

    private class Held(
        val offsets: List<Long>,
        val readings: List<Reading>,
        val boluses: List<CareLinkTreatment>,
    )

    /** Every answer through the rules and dedup.json's; after each, the newest reading held is the pump's newest. */
    private fun Day.run(lead: Long = 0): Held {
        var clocks = CareLinkClocks()
        var sensor: CareLinkSensor? = null
        var kept = emptyMap<String, CareLinkTreatment>()
        val held = TreeMap<Instant, Reading>()
        val offsets = ArrayList<Long>()
        for (p in polls()) {
            val d = CareLinkParse.display(answer(p, lead), sensor, clocks)!!
            clocks = d.clocks
            sensor = d.sensor ?: sensor
            offsets += d.offsetS
            ReadingRank.plan(held.values.toList(), d.readings).let { plan ->
                plan.remove.forEach { held.remove(it.t) }
                plan.upsert.forEach { held[it.t] = it }
            }
            kept = CareLinkParse.reconcile(kept, d, Long.MIN_VALUE).kept
            val newest = readings.last { day0 + it[0] <= p.told - 60 }
            if (p.offline || p.upload - day0 - newest[0] >= 1200) continue
            val got = held.lastEntry().value
            assertEquals("$name, $lead s, upload ${p.upload - day0}: the newest", newest[1], got.mgdl.toLong())
            assertTrue("$name, $lead s: its time", abs(got.t.epochSecond - day0 - newest[0]) <= 400)
        }
        return Held(offsets, held.values.toList(), kept.values.sortedBy { it.t })
    }

    @Test
    fun `both apps place every answer of a pump's day the same`() {
        for (day in days.cases) {
            val got = day.run()
            assertEquals(day.name, day.expect.offsets, got.offsets)
            assertEquals(day.name, day.expect.readings, got.readings.map { listOf(it.t.epochSecond - day0, it.mgdl.toLong()) })
            assertEquals(day.name, day.expect.boluses, got.boluses.map { listOf((it.t - day0).toDouble(), it.amount) })
        }
    }

    @Test
    fun `from 15 minutes behind to 15 minutes ahead, nothing is lost, nothing is there twice`() {
        // the first case is a pump 220 s ahead: every lead from there, polled as MiniMed Mobile uploads
        val day = days.cases.first()
        for (lead in -900L - 220..900L - 220 step 60) {
            val got = day.run(lead)
            val seen = day.polls().last().upload - day0
            val from = day.polls().first().upload - day0 - 86_400
            assertEquals(
                "$lead s: the readings",
                day.readings.filter { it[0] > from && it[0] <= seen - 60 }.map { it[1] },
                got.readings.map { it.mgdl.toLong() },
            )
            val boluses = day.boluses.filter { it[0] > from && it[0] <= seen - 20 }
            assertEquals("$lead s: the boluses", boluses.map { it[1] }, got.boluses.map { it.amount })
            assertTrue("$lead s: their times", got.boluses.zip(boluses).all { (a, b) -> abs(a.t - day0 - b[0]) <= 120 })
        }
    }
}
