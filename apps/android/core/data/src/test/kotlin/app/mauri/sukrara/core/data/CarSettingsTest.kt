// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import app.mauri.sukrara.core.data.settings.CarSettings
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CoverSize
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** Settings › Android Auto (#366) is the schema's: its options, its defaults, an unknown value. */
class CarSettingsTest {
    private fun entry(id: String): JsonObject =
        Json
            .parseToJsonElement(Contracts.file("settings/settings.json").readText())
            .jsonObject["settings"]!!
            .jsonArray
            .map { it.jsonObject }
            .single { it["id"]!!.jsonPrimitive.content == id }

    private fun default(id: String) = entry(id)["default"]!!.jsonPrimitive.content

    @Test fun `the defaults are the schema's`() {
        assertEquals(default("car.screen"), "${CarSettings.Screen.default}")
        assertEquals(default("car.fullArea"), "${CarSettings.FullArea.default}")
        assertEquals(default("car.useHeaderSpace"), "${CarSettings.UseHeaderSpace.default}")
        assertEquals(default("car.large"), "${CarSettings.Large.default}")
        assertEquals(default("car.on"), "${CarSettings.On.default}")
        assertEquals(default("car.look"), CarSettings.Look.default)
        assertEquals(default("car.size"), CarSettings.Size.default)
        assertEquals(default("car.axisLabels"), "${CarSettings.AxisLabels.default}")
        assertEquals(default("car.metrics"), CarSettings.Metrics.default)
        assertEquals(default("car.ownCard"), "${CarSettings.OwnCard.default}")
    }

    @Test fun `the app starts on and the music cover has its own switch`() =
        runTest {
            val settings = InMemorySettingsRepository()
            assertEquals(CarChoices(), CarSettings.choices(settings).first())

            suspend fun reads(
                id: String,
                set: suspend (String) -> Unit,
                read: (CarChoices) -> String,
            ) {
                for (v in entry(id)["values"]!!.jsonArray.map { it.jsonPrimitive.content }) {
                    set(v)
                    assertEquals(id, v, read(CarSettings.choices(settings).first()))
                }
            }
            reads("car.look", { settings.set(CarSettings.Look, it) }) { it.look }
            reads("car.size", { settings.set(CarSettings.Size, it) }) { it.size.key }
            reads("car.metrics", { settings.set(CarSettings.Metrics, it) }) { it.metrics?.toString() ?: CarChoices.SAME_AS_APP }
            settings.set(CarSettings.On, true)
            settings.set(CarSettings.AxisLabels, true)
            settings.set(CarSettings.OwnCard, true)
            assertEquals(CarChoices(true, "corner", CoverSize.WHOLE, true, 2, true), CarSettings.choices(settings).first())
            assertEquals(CoverSize.ANY, CoverSize.of("huge"))
            settings.set(CarSettings.Screen, false)
            settings.set(CarSettings.FullArea, false)
            settings.set(CarSettings.Large, true)
            settings.set(CarSettings.UseHeaderSpace, false)
            val choices = CarSettings.choices(settings).first()
            assertEquals(false, choices.useHeaderSpace)
            assertEquals(false, choices.screen)
            assertEquals(false, choices.fullArea)
            assertEquals(true, choices.on)
            assertEquals(true, choices.large)
        }
}
