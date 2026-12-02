// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/** contracts/sources/status.json (#265): the follower's `connected` decision, the states and the sensor names. */
class WearerSourceTest {
    private val contract = Json.parseToJsonElement(Contracts.file("sources/status.json").readText()).jsonObject
    private val now = Instant.parse("2026-12-02T03:00:00Z")

    @Test fun connectedCases() {
        contract.getValue("connected").jsonArray.map { it.jsonObject }.forEach { c ->
            val heard = c["heardAge_s"]?.jsonPrimitive?.longOrNull?.let { now.minusSeconds(it) }
            val every = c["every"]?.jsonPrimitive?.longOrNull
            assertEquals(
                c.getValue("name").jsonPrimitive.content,
                c.getValue("connected").jsonPrimitive.boolean,
                WearerSource.connected(heard, every, now),
            )
        }
    }

    @Test fun theStatesAndWhichAreFine() {
        val states = contract.getValue("states").jsonObject
        assertEquals(states.keys, WearerSource.STATES)
        assertEquals(states.filter { (it.value as JsonObject)["fine"]?.jsonPrimitive?.booleanOrNull == true }.keys, WearerSource.FINE)
    }

    @Test fun theSourcesAndSensors() {
        assertEquals(contract.getValue("sources").jsonObject.keys, WearerSource.SHARED.map { it.id }.toSet())
        assertEquals(contract.getValue("sensors").jsonObject.mapValues { it.value.jsonPrimitive.content }, WearerSource.SENSORS)
    }

    @Test fun anUnknownStateReadsAsFine() {
        // a newer wearer's state this app doesn't know: no blame it can't word ("readings aren't arriving")
        assertEquals(true, WearerSource("libreLinkUp", "somethingNew", at = now).fine)
        assertEquals(null, WearerSource("somewhereNew", "live", at = now).kind)
    }
}
