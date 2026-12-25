// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import app.mauri.sukrara.core.data.settings.NotificationStyleSettings
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** docs/36 §11, §14: the glucose notification's one choice and its icon, the same for the settings page and setup. */
class NotificationStyleSettingsTest {
    @Test fun `the chip by default, each choice round-trips`() =
        runTest {
            val s = InMemorySettingsRepository()
            assertEquals(NotificationStyle.Chip, NotificationStyleSettings.flow(s).first())
            for (style in NotificationStyle.entries) {
                NotificationStyleSettings.set(s, style)
                assertEquals(style, NotificationStyleSettings.flow(s).first())
            }
        }

    @Test fun `before Android 16 the chip is the icon, before 14 the root text too, every other choice as it is`() {
        for (sdk in 33..37) {
            for (style in NotificationStyle.entries) {
                val missing = (sdk < 36 && style == NotificationStyle.Chip) || (sdk < 34 && style == NotificationStyle.Text)
                val shown = if (missing) NotificationStyle.Icon else style
                assertEquals("$style on $sdk", shown, NotificationStyleSettings.onAndroid(style, sdk))
            }
        }
    }

    @Test fun `the root text hides an icon that would repeat the value, and keeps one that doesn't`() =
        runTest {
            val s = InMemorySettingsRepository()
            NotificationStyleSettings.set(s, NotificationStyle.Text)
            assertEquals(NotificationIcon.None, NotificationStyleSettings.iconFlow(s).first())
            NotificationStyleSettings.setIcon(s, NotificationIcon.Trend)
            NotificationStyleSettings.set(s, NotificationStyle.Icon)
            NotificationStyleSettings.set(s, NotificationStyle.Text)
            assertEquals(NotificationIcon.Trend, NotificationStyleSettings.iconFlow(s).first())
        }

    @Test fun `a hidden icon comes back as the value when the text is left`() =
        runTest {
            val s = InMemorySettingsRepository()
            NotificationStyleSettings.set(s, NotificationStyle.Text)
            NotificationStyleSettings.set(s, NotificationStyle.Icon)
            assertEquals(NotificationIcon.ValueTrend, NotificationStyleSettings.iconFlow(s).first())
            // a stored "none" read under another choice is never a hidden icon
            s.set(SurfaceSettings.NotifIcon, NotificationIcon.None.key)
            assertEquals(NotificationIcon.ValueTrend, NotificationStyleSettings.icon(NotificationStyle.Icon, NotificationIcon.None.key))
        }
}
