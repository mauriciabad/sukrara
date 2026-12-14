// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import app.mauri.sukrara.core.data.settings.SetReminderSettings
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.SensorReminder
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import org.junit.Assert.assertEquals
import org.junit.Test

/** The set's reminders as stored (`pump.setReminders`: the sensor reminders' wire, a day at a time). */
class SetReminderSettingsTest {
    @Test
    fun `empty is the due evening at 20 00 and once more, on`() {
        val d = SetReminderSettings.decode("")
        assertEquals(SetReminderConfig(true, listOf(SensorReminder(0, 20 * 60)), again = true), d)
        assertEquals(d, SetReminderSettings.decode("not json"))
    }

    @Test
    fun `a round trip keeps the switch, the list and again, invalid or hour reminders go`() {
        val c = SetReminderConfig(false, listOf(SensorReminder(1, 9 * 60), SensorReminder(0, 21 * 60)), again = false)
        assertEquals(c, SetReminderSettings.decode(SetReminderSettings.encode(c)))
        val odd = """{"reminders":[{"days":0,"minute":1200},{"days":0,"minute":9999},{"days":0,"minute":0,"hours":3}]}"""
        assertEquals(listOf(SensorReminder(0, 1200)), SetReminderSettings.decode(odd).reminders)
    }
}
