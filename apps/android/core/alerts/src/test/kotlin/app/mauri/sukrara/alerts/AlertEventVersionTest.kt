// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The alert event rides in the sharing format: its `v` is that format's version (contracts/apps/formats.json). */
class AlertEventVersionTest {
    @Test fun theAlertEventSpeaksTheSharingVersion() {
        val sharing =
            Json
                .parseToJsonElement(Contracts.file("apps/formats.json").readText())
                .jsonObject
                .getValue("formats")
                .jsonArray
                .map { it.jsonObject }
                .single { it.getValue("format").jsonPrimitive.content == "sharing" }
        assertEquals(sharing.getValue("version").jsonPrimitive.int, AlertEvent.VERSION)
    }
}
