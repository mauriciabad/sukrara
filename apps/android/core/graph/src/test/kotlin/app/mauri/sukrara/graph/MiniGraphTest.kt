// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.graph.Fixtures.double
import app.mauri.sukrara.graph.Fixtures.long
import app.mauri.sukrara.graph.Fixtures.str
import app.mauri.sukrara.graph.stats.GlucosePoint
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The mini graph's rules over contracts/graph/mini/mini.json, the same file for every app that draws one. */
class MiniGraphTest {
    private val file by lazy { Fixtures.read("mini/mini.json") }
    private val near = 0.0002

    private fun JsonObject.numbers(key: String) = getValue(key).jsonArray.map { row -> row.jsonArray.map { it.double()!! } }

    @Test fun theBoxIsTheContracts() {
        val box = file.getValue("box").jsonObject
        assertEquals(MiniGraph.SPAN, box["span"].double()!!, 0.0)
        assertEquals(MiniGraph.MAX_AGE, box["maxAge"].double()!!, 0.0)
        assertEquals(MiniGraph.STEP, box["step"].double()!!, 0.0)
        assertEquals(MiniGraph.TOLERANCE, box["tolerance"].double()!!, 0.0)
        val (a, b) = box.getValue("band").jsonArray.map { it.double()!! }
        assertEquals(MiniGraph.BAND, a / b, 1e-9)
    }

    @Test fun theAxisIsLogarithmicAndEndsAtNow() {
        for ((age, x) in file.numbers("axis")) assertEquals("$age min", x, MiniGraph.x(age), near)
    }

    @Test fun whatRunsOverIsSqueezedAndFades() {
        for ((y, to, strength) in file.numbers("squeeze")) {
            assertEquals("$y", to, MiniGraph.squeeze(y), near)
            assertEquals("$y strength", strength, MiniGraph.strength(MiniGraph.squeeze(y)), near)
        }
    }

    @Test fun cases() {
        for (c in file.getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c["name"].str()!!
            val every = c["every"].long() ?: 5
            val age = c["age"].long()!!
            val readings =
                c.getValue("values").jsonArray.mapIndexedNotNull { i, v ->
                    v.long()?.let { GlucosePoint(NOW - (age + i * every) * 60, it.toInt(), null) }
                }
            val series = MiniGraph.series(readings, NOW)
            val mid = MiniGraph.mid(series, (c["low"].long() ?: 70).toInt(), (c["high"].long() ?: 180).toInt())
            val expect = c.getValue("expect")
            if (expect is JsonNull) {
                assertNull(name, mid)
                continue
            }
            val want = expect.jsonObject
            assertEquals("$name: steps", want["steps"].long()!!.toInt(), series.size)
            val oldest = (NOW - readings.minOf { it.t }) / 60.0
            assertEquals(
                "$name: missed",
                want.getValue("missed").jsonArray.map { it.double()!! },
                series.filter { it.mgdl == null && it.age <= oldest }.map { it.age },
            )
            assertEquals("$name: mid", want["mid"].double()!!, mid!!, near)
            for ((at, mgdl, x, y, strength) in want.numbers("points")) {
                val step = series.first { it.age == at }
                assertEquals("$name: $at min", mgdl.toInt(), step.mgdl)
                assertEquals("$name: x at $at min", x, MiniGraph.x(at), near)
                val squeezed = MiniGraph.squeeze(MiniGraph.y(mgdl, mid))
                assertEquals("$name: y at $at min", y, squeezed, near)
                assertEquals("$name: strength at $at min", strength, MiniGraph.strength(squeezed), near)
            }
        }
    }

    private companion object {
        const val NOW = 1_800_000_000L
    }
}
