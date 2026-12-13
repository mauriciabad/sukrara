// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Locale

/**
 * A treatment's amount as every surface writes it ([TreatmentMarks.amount] over [app.mauri.sukrara.core.model.AmountText])
 * against contracts/treatments/amounts.json (#216: a pump's 1.95u is never 2u), in English and Spanish. The Mac's
 * AmountTextFixtureTests run the same file.
 */
class AmountTextFixtureTest {
    private val cases by lazy {
        Json
            .parseToJsonElement(Contracts.file("treatments/amounts.json").readText())
            .jsonObject
            .getValue("cases")
            .jsonArray
            .map { it.jsonObject }
    }

    @Test fun `every amount is written as the contract says`() {
        assertTrue(cases.size >= 10)
        val at = Instant.ofEpochSecond(1_800_000_000)
        for (c in cases) {
            val tr =
                Treatment(
                    id = "x",
                    kind = TreatmentKind.entries.first { it.id == c.getValue("k").jsonPrimitive.content },
                    amount = c.getValue("a").jsonPrimitive.double,
                    at = at,
                    note = "",
                    modifiedAt = at,
                    origin = TreatmentOrigin.Phone,
                )
            for ((lang, locale) in listOf("en" to Locale.ENGLISH, "es" to Locale.forLanguageTag("es"))) {
                val name = c.getValue("name").jsonPrimitive.content
                assertEquals("$name ($lang)", c.getValue(lang).jsonPrimitive.content, TreatmentMarks.amount(tr, locale))
            }
        }
    }
}
