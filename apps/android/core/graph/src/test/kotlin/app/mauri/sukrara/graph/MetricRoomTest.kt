// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.graph.Fixtures.bool
import app.mauri.sukrara.graph.Fixtures.double
import app.mauri.sukrara.graph.Fixtures.long
import app.mauri.sukrara.graph.Fixtures.str
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.min

/** *Make them smaller*: how many metrics stand beside the glucose and at what size (contracts/graph/layout/rules.json `smaller`). */
class MetricRoomTest {
    private val rule = Fixtures.read("layout/rules.json")["smaller"]!!.jsonObject

    @Test
    fun cases() {
        assertEquals(rule["min"].double()!!.toFloat(), MetricRoom.MIN)
        assertEquals(rule["share"].double()!!.toFloat(), MetricRoom.SHARE)
        assertEquals(rule["slot"].double()!!.toFloat(), MetricRoom.MIN_DP)
        for (c in rule["cases"]!!.jsonArray.map { it.jsonObject }) {
            val w = c["w"].double()!!.toFloat()
            val h = c["h"].double()!!.toFloat()
            val size = min(h * 0.96f, 84f)
            val extra = c["extra"]?.jsonArray?.map { it.double()!!.toFloat() }

            fun room(smaller: Boolean) =
                MetricRoom.of(w, h, size, size * 0.14f, 1f, c["want"].long()!!.toInt(), c["alone"].bool() == true, smaller) { n ->
                    (extra?.getOrNull(n - 1) ?: 0f) * size / 2
                }
            val got = room(smaller = true)
            val name = c["name"].str()
            assertEquals(name, c["count"].long()!!.toInt(), got.count)
            assertEquals(name, c["scale"].double()!!, got.scale.toDouble(), 0.005)
            val fewer = room(smaller = false)
            assertEquals("$name: fewer never shrinks", 1f, fewer.scale)
            assertTrue("$name: smaller never shows less", got.count >= fewer.count)
        }
    }
}
