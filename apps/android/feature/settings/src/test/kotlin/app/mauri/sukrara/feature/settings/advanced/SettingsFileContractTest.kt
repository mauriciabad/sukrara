// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.advanced

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettingsCodec
import app.mauri.sukrara.core.data.CorruptionLog
import app.mauri.sukrara.core.data.settings.ImportResult
import app.mauri.sukrara.core.data.settings.PreferenceStores
import app.mauri.sukrara.core.data.settings.SettingsTransfer
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** contracts/settings/settings-file.json, as the iPhone's `FilesTests`: Android takes both apps' files, and gives each back as it came. */
class SettingsFileContractTest {
    @get:Rule val tmp = TemporaryFolder()

    private val contract = Json.parseToJsonElement(Contracts.file("settings/settings-file.json").readText()).jsonObject

    /** 80 and 80.0 are one number. */
    private fun plain(e: JsonElement): Any? =
        when (e) {
            is JsonObject -> e.mapValues { plain(it.value) }
            is JsonArray -> e.map(::plain)
            is JsonPrimitive -> if (e.isString) e.content else e.doubleOrNull ?: e.content
        }

    @Test
    fun `an iPhone's file and an Android's come in whole and go out the same`() =
        runTest {
            for (app in listOf("android", "iphone")) {
                val stores = PreferenceStores(tmp.newFolder(app), CorruptionLog(), FakeClock(), backgroundScope)
                // the alert settings as AppGraph takes them
                val transfer =
                    SettingsTransfer(
                        stores,
                        "1",
                        mapOf(
                            "alerts:alerts" to { t ->
                                AlertSettingsCodec.decode(t)?.let { AlertSettingsCodec.encode(it.copy(rings = emptySet(), ringsPump = "")) }
                            },
                        ),
                    )
                val file = contract[app]!!.jsonObject
                val settings = file["settings"]!!.jsonObject
                val count = settings.values.sumOf { it.jsonObject.size }
                assertEquals(app, ImportResult.Done(count, alertsChanged = true), transfer.import(file.toString()))
                val out = Json.parseToJsonElement(transfer.export()).jsonObject
                assertEquals(app, plain(settings), plain(out["settings"]!!))
                assertEquals(app, listOf(file["kind"], file["v"]), listOf(out["kind"], out["v"]))
            }
        }

    @Test
    fun `an iPhone's alert levels are read as it wrote them`() {
        val alerts =
            contract["iphone"]!!
                .jsonObject["settings"]!!
                .jsonObject["alerts"]!!
                .jsonObject["alerts"]!!
        val s = AlertSettingsCodec.decode(alerts.toString())!!
        assertEquals(80.0, s.rule(AlertKind.LOW).threshold, 0.0)
        assertTrue(s.night.on)
        assertEquals(75.0, s.night.rule(AlertKind.LOW).threshold, 0.0)
        assertTrue(s.night.rule(AlertKind.LOW).alarm)
    }

    /** What an iPhone keeps to itself, Android keeps too: neither writes what the other would miss. */
    @Test
    fun `what no file carries is kept here too`() {
        val kept = contract["kept"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(emptyList<String>(), kept.filter { it !in SettingsTransfer.KEPT })
    }
}
