// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The automatic-dose guard against contracts/pump/cases/automatic.json (the Mac runs the same: PumpTests). */
class AutomaticDoseTest {
    @Test
    fun everyCase() {
        val root = Json.parseToJsonElement(Contracts.file("pump/cases/automatic.json").readText()).jsonObject
        val cases = root.getValue("cases").jsonArray.map { it.jsonObject }
        assertTrue(cases.size >= 30)
        for (c in cases) {
            val name = c.getValue("name").jsonPrimitive.content
            val fields = c.getValue("fields").jsonObject.mapValues { it.value.jsonPrimitive.content }
            val got = AutomaticDose.of(c.getValue("source").jsonPrimitive.content, fields)
            assertEquals(name, c.getValue("automatic").jsonPrimitive.boolean, got)
        }
    }

    @Test
    fun theCsvListIsTheHistoryContracts() {
        val csv = Json.parseToJsonElement(Contracts.file("history/carelink-csv.json").readText()).jsonObject
        assertEquals(
            csv
                .getValue("manualSources")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSet(),
            AutomaticDose.CARELINK_CSV_GIVEN,
        )
    }
}
