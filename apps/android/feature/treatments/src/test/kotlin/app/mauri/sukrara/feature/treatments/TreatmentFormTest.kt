// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The form rules against contracts/treatments/treatment-form.json (the Mac runs the same cases). */
class TreatmentFormTest {
    private val fixture = Json.parseToJsonElement(Contracts.file("treatments/treatment-form.json").readText()).jsonObject

    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content

    private val wire =
        mapOf(
            "rapid" to TreatmentKind.RapidInsulin,
            "long" to TreatmentKind.LongInsulin,
            "carbs" to TreatmentKind.Carbs,
            "note" to TreatmentKind.Note,
        )

    @Test fun limitsMatchTheContract() {
        val limits = fixture.getValue("limits").jsonObject
        assertEquals(limits.getValue("units").jsonPrimitive.double, TreatmentForm.MAX_UNITS, 0.0)
        assertEquals(limits.getValue("grams").jsonPrimitive.double, TreatmentForm.MAX_GRAMS, 0.0)
        assertEquals(limits.getValue("noteBytes").jsonPrimitive.int, TreatmentForm.NOTE_BYTES)
    }

    @Test fun forms() {
        for (case in fixture.getValue("forms").jsonArray.map { it.jsonObject }) {
            val got = TreatmentForm.entries(case.str("rapid"), case.str("long"), case.str("carbs"), case.str("note"))
            val want =
                (case.getValue("entries") as? JsonArray)?.map { e ->
                    val (k, a, n) = e.jsonArray
                    NewEntry(wire.getValue(k.jsonPrimitive.content), a.jsonPrimitive.double, n.jsonPrimitive.content)
                }
            assertEquals(case.str("name"), want, got)
        }
    }

    @Test fun amountFilters() {
        for (case in fixture.getValue("filters").jsonArray.map { it.jsonObject }) {
            assertEquals(case.str("in"), case.str("out"), TreatmentForm.filterAmount(case.str("in")))
        }
    }
}
