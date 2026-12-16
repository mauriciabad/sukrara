// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.graph.Fixtures.bool
import app.mauri.sukrara.graph.Fixtures.long
import app.mauri.sukrara.graph.Fixtures.str
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * The card guide's sections and items are THE guide's (contracts/guide/guide.json): the same ids in the same order,
 * each with its part, width and pump flag, a symbol with a name, and an example the renderer draws (the Mac's GuideContractTests the same).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuideContractTest {
    private val sections by lazy { Fixtures.read("../guide/guide.json")["sections"]!!.jsonArray.map { it.jsonObject } }

    @Test
    fun sectionsAndItemsAreTheContracts() {
        assertEquals(sections.map { it["id"].str() }, Guide.SECTIONS.map { it.id })
        for ((s, section) in sections.zip(Guide.SECTIONS)) {
            val items = s["items"]!!.jsonArray.map { it.jsonObject }
            assertEquals("${section.id} items", items.map { it["id"].str() }, section.items.map { it.id })
            for ((o, item) in items.zip(section.items)) {
                assertEquals("${item.id} part", o["part"].str(), item.part.name.lowercase())
                assertEquals("${item.id} slots", o["slots"].long()!!.toInt(), item.slots)
                assertEquals("${item.id} pump", o["pump"].bool(), item.pump)
                assertEquals("${item.id} has a name", "name" in o, item.part.symbol)
            }
        }
    }

    /** Without a pump: no pump item, and no section left empty. */
    @Test
    fun sectionsWithoutAPumpLeaveThePumpOut() {
        val shown = Guide.sections(pump = false)
        assertTrue(shown.flatMap { it.items }.none { it.pump })
        assertTrue(shown.none { it.items.isEmpty() })
        assertEquals(Guide.ITEMS.size, Guide.sections(pump = true).sumOf { it.items.size })
    }

    /** Every item's example draws: a real picture (its layout has elements), never the "no example" error. */
    @Test
    fun everyItemDraws() {
        val words = Scenes.words()
        for (item in Guide.ITEMS) {
            val (w, h) = Guide.size(item)
            val bmp = android.graphics.Bitmap.createBitmap((w * 2).toInt(), (h * 2).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
            val layout = Guide.draw(android.graphics.Canvas(bmp), item, w * 2, h * 2, 2f, GraphConfig(), words, false, CardSurface.GUIDE)
            // a symbol without a card: something stands on the empty picture
            val empty = android.graphics.Bitmap.createBitmap(bmp.width, bmp.height, android.graphics.Bitmap.Config.ARGB_8888)
            assertTrue("${item.id} draws nothing", layout?.elements?.isNotEmpty() ?: !bmp.sameAs(empty))
        }
    }
}
