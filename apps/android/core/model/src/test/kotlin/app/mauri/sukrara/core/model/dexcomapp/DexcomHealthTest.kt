// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.dexcomapp

import app.mauri.sukrara.core.model.notifications.AppCheck
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Test

/** How reading a Dexcom app's notification is going, over contracts/sources/dexcom-app/health.json. */
class DexcomHealthTest {
    private val doc = Json.parseToJsonElement(Contracts.file("sources/dexcom-app/health.json").readText()).jsonObject

    private fun JsonElement?.orNull() = this?.takeIf { it != JsonNull }?.jsonPrimitive

    private fun JsonObject.flag(key: String) = getValue(key).jsonPrimitive.boolean

    private fun JsonObject.str(key: String) = get(key).orNull()?.contentOrNull

    private val states =
        mapOf(
            "VALUE" to DexcomState.Value,
            "HIGH" to DexcomState.High,
            "LOW" to DexcomState.Low,
            "NO_VALUE" to DexcomState.NoValue,
            "NOT_RECOGNISED" to DexcomState.NotRecognised,
        )

    private fun facts(f: JsonObject) =
        DexcomHealth.Facts(
            access = f.flag("access"),
            installed = f.flag("installed"),
            check = AppCheck.entries.single { it.id == f.str("check") },
            showing = DexcomShowing.entries.single { it.id == f.str("showing") },
            showingForS = f.getValue("showingFor_s").jsonPrimitive.long,
            refusedInARow = f.getValue("refusedInARow").jsonPrimitive.int,
            last = f.str("last")?.let(states::getValue),
            mgdl = f["mgdl"].orNull()?.int,
            arrow = f["arrow"].orNull()?.int,
            reason = f.str("reason")?.let { r -> DexcomReason.entries.single { it.id == r } },
            postS = f["post_s"].orNull()?.long,
            readingS = f["reading_s"].orNull()?.long,
            heldS = f["held_s"].orNull()?.long,
        )

    @Test
    fun `every case is in the contract's state`() {
        for (c in doc.getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c.str("name")
            val f = facts(c.getValue("facts").jsonObject)
            assertEquals(name, c.str("state"), DexcomHealth.of(f).id)
            assertEquals(name, c.str("st"), DexcomHealth.status(f))
            assertEquals(name, c.str("shown"), DexcomHealth.shown(f)?.id)
        }
    }

    @Test
    fun `the times are the contract's`() {
        assertEquals(doc.getValue("steady_after_s").jsonPrimitive.long, DexcomHealth.STEADY_AFTER_S)
        assertEquals(doc.getValue("quiet_after_s").jsonPrimitive.long, DexcomHealth.QUIET_AFTER_S)
        assertEquals(doc.getValue("late_after_s").jsonPrimitive.long, DexcomHealth.LATE_AFTER_S)
        assertEquals(doc.getValue("alive_s").jsonPrimitive.long, DexcomHealth.ALIVE_S)
        assertEquals(doc.getValue("low_below").jsonPrimitive.int, DexcomHealth.LOW_BELOW)
    }
}
