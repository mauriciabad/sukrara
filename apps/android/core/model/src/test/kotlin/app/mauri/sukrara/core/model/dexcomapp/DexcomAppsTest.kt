// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.dexcomapp

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Dexcom apps Sukrara reads are contracts/sources/dexcom-app/apps.json's, name by name. */
class DexcomAppsTest {
    private val doc = Json.parseToJsonElement(Contracts.file("sources/dexcom-app/apps.json").readText()).jsonObject

    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonElement.strings() = jsonArray.map { it.jsonPrimitive.content }

    @Test
    fun `the apps, their certificates and their layouts`() {
        val apps =
            doc.getValue("apps").jsonArray.map { it.jsonObject }.map { a ->
                DexcomPackage(a.str("package"), a.str("name"), a.getValue("certs").strings(), layouts.getValue(a.str("layout")))
            }
        assertEquals(apps, DexcomApps.ALL)
        assertEquals(layouts.values.toList(), DexcomApps.LAYOUTS)
    }

    private val layouts: Map<String, DexcomLayout> by lazy {
        doc.getValue("layouts").jsonObject.mapValues { (id, e) ->
            val l = e.jsonObject
            val s = l.getValue("strings").jsonObject

            fun names(key: String) = s.getValue(key).strings()
            DexcomLayout(
                id = id,
                layouts = l.getValue("layouts").strings(),
                value = l.str("value"),
                unit = l.str("unit"),
                status = l.getValue("status").strings(),
                arrows = l.getValue("arrows").jsonObject.mapValues { v -> v.value.jsonObject.mapValues { it.value.jsonPrimitive.int } },
                strings =
                    DexcomStrings(
                        high = names("high"),
                        low = names("low"),
                        empty = names("empty"),
                        mgdl = names("mgdl"),
                        mmol = names("mmol"),
                        reasons =
                            s
                                .getValue("reasons")
                                .jsonObject
                                .entries
                                .associate { (k, v) -> DexcomReason.entries.single { it.id == k } to v.strings() },
                        settingName = s.str("settingName"),
                        appRunning = s.str("appRunning"),
                    ),
            )
        }
    }

    @Test
    fun `an arrow's rate`() {
        val rates =
            doc
                .getValue("rates")
                .jsonObject.entries
                .associate { (k, v) -> k.toInt() to v.jsonPrimitive.double }
        assertEquals(rates, DexcomApps.RATES)
    }

    /** A package is read with one of its certificates only (Android checks them: `ReadApp.trusted`). */
    @Test
    fun `who is trusted`() {
        val cases = doc.getValue("trust").jsonArray.map { it.jsonObject }
        assertTrue(cases.isNotEmpty())
        for (c in cases) {
            val read = DexcomApps.ALL.any { it.id == c.str("package") && c.str("cert") in it.certificates }
            assertEquals(c.str("name"), c.getValue("read").jsonPrimitive.boolean, read)
        }
        val never = doc.getValue("notRead").jsonArray.map { it.jsonObject.str("package") }
        assertTrue(DexcomApps.ALL.none { a -> never.any { a.id == it || (it.endsWith("*") && a.id.startsWith(it.dropLast(1))) } })
        // without a certificate a package would be read whoever signed it
        assertTrue(DexcomApps.ALL.all { it.certificates.isNotEmpty() })
    }
}
