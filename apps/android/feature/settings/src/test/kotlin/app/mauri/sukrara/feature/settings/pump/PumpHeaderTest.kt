// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import android.content.res.Configuration
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.feature.settings.source.PumpHeld
import app.mauri.sukrara.feature.settings.source.SourceScenes
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.Locale

/** What the top of Settings › Insulin pump says ([PumpSays]), and the modes of each pump ([PumpModes]). */
@RunWith(RobolectricTestRunner::class)
class PumpHeaderTest {
    private fun says(name: String) = PumpSays.of(PumpScenes.HEADS.getValue(name))

    private fun doing(name: String) = (says(name) as PumpSays.Doing).state.kind

    @Test
    fun `what the pump does now is said first`() {
        assertEquals(PumpSays.Auto(120), says("auto"))
        assertEquals(OverrideKind.Less, doing("mode"))
        assertEquals(OverrideKind.Paused, doing("suspended"))
        assertEquals(OverrideKind.Stopped, doing("stopped"))
        assertEquals(OverrideKind.Limited, doing("limited"))
        assertEquals(OverrideKind.Manual, doing("manual"))
        // a source that says nothing of auto mode
        assertEquals(PumpSays.Arrives(120), says("arrives"))
    }

    @Test
    fun `old data never says what the pump does now`() {
        assertEquals(PumpSays.Old(25 * 60), says("old"))
        val stopped = PumpScenes.HEADS.getValue("stopped")
        assertTrue(PumpSays.of(stopped.copy(now = stopped.now.plusSeconds(3600))) is PumpSays.Old)
    }

    @Test
    fun `without data it says why`() {
        assertEquals(PumpSays.Waiting, says("waiting"))
        assertEquals(PumpSays.Waiting, says("chosen"))
        assertEquals(PumpSays.Unread, says("unread"))
        assertEquals(PumpSays.Unread, says("not-listed"))
        assertEquals(PumpSays.None, says("none"))
        assertEquals(PumpSays.Held(PumpHeld.GlucoseElse), says("held"))
        assertEquals(PumpSays.Held(PumpHeld.NotSaid), says("held-account"))
        assertEquals(PumpSays.Held(PumpHeld.SomeoneElses), says("held-else"))
        assertEquals(PumpSays.Held(PumpHeld.OwnGlucose), says("held-own"))
        // another pump that shows wins over one that doesn't
        val both = PumpScenes.PUMP.let { it.copy(pump = it.pump.copy(withheld = listOf("omnipod5")), from = SourceScenes.ANA_YOUR_OMNIPOD) }
        assertEquals(PumpSays.Auto(120), PumpSays.of(both))
        assertEquals(PumpSays.None, PumpSays.of(PumpScenes.OFF.copy(pump = PumpState.None)))
    }

    @Test
    fun `the set's next reminder is on the first page`() {
        val on = PumpScenes.PUMP.copy(reminders = SetReminderConfig())
        // the set went in two days ago for seven: its first reminder is ahead
        assertTrue(checkNotNull(on.nextReminder) > on.now.epochSecond)
        assertEquals(null, on.copy(reminders = SetReminderConfig(on = false)).nextReminder)
        assertEquals(null, PumpScenes.OFF.copy(reminders = SetReminderConfig()).nextReminder)
    }

    /** contracts/pump/words.json: each mode's name in both languages, its kind and its pumps; what each source says is left. */
    @Test
    fun `the modes are the contract's`() {
        val json = Json.parseToJsonElement(Contracts.file("pump/words.json").readText()).jsonObject
        val modes = json.getValue("modes").jsonArray.map { it.jsonObject }

        fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
        assertEquals(modes.map { it.text("id") }, PumpModes.entries.map { it.id })
        val app = RuntimeEnvironment.getApplication()
        for ((m, e) in modes.zip(PumpModes.entries)) {
            assertEquals(m.text("kind"), e.kind.id)
            assertEquals(m.getValue("on").jsonArray.map { it.jsonPrimitive.content }, e.on)
            for (lang in listOf("en", "es")) {
                val conf = Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(lang)) }
                assertEquals(m.getValue("name").jsonObject.text(lang), app.createConfigurationContext(conf).getString(e.title))
            }
        }
        val parts =
            json.getValue("sources").jsonArray.map { it.jsonObject }.filter { "parts" in it }.associate { s ->
                s.text("id") to
                    s
                        .getValue("parts")
                        .jsonArray
                        .map { it.jsonPrimitive.content }
                        .toSet()
            }
        assertEquals(parts, PumpModes.PARTS.mapValues { (_, v) -> v.map { it.id }.toSet() })
        assertTrue(PartKind.Insulin in PumpModes.parts("minimed"))
    }

    @Test
    fun `each pump has its own modes`() {
        fun of(ui: InsulinPumpUi) = PumpModes.of(checkNotNull(ui.pump.source), ui.model)
        assertEquals(listOf(PumpModes.TempTarget), of(PumpScenes.PUMP))
        assertEquals(listOf(PumpModes.Activity), of(PumpScenes.OMNIPOD_PUMP))
        assertEquals(listOf(PumpModes.Activity, PumpModes.Hypo, PumpModes.EatingSoon), of(PumpScenes.AAPS_PUMP))
        // Loop's and Trio's presets have the names she gave them there
        assertEquals(emptyList<PumpModes>(), of(PumpScenes.LOOP_PUMP))
    }
}
