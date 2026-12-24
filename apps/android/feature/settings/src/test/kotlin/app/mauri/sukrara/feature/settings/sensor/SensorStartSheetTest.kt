// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sensor

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** A sensor's start (#315): now, or a day and a time that gives a sensor still running. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h891dp")
class SensorStartSheetTest {
    @get:Rule val compose = createComposeRule()

    private val zone = ZoneId.of("Europe/Madrid")

    private fun at(s: String): Instant = LocalDateTime.parse(s).atZone(zone).toInstant()

    private val now = at("2026-12-16T19:00")
    private val saved = mutableListOf<Instant>()
    private var deleted = 0

    private fun show(
        current: Instant? = null,
        wearMin: Int = 15 * 1440,
    ) = compose.setContent {
        SukraraTheme(dark = false, dynamic = false) {
            SensorStartSheet(
                WornSensor.picked("dexcom-g7", canChoose = true),
                current,
                wearMin,
                now,
                zone,
                onClose = {},
                onDelete = if (current != null) ({ deleted += 1 }) else null,
                clock = { now.plusSeconds(20) },
            ) { saved += it }
        }
    }

    private fun save() {
        compose.onNodeWithTag("sheet-confirm").performClick()
        compose.waitForIdle()
    }

    @Test
    fun nowIsTheMomentOfTheTap() {
        show()
        compose.onNodeWithText("Log sensor start").assertExists()
        compose.onNodeWithTag("form-result").assertContentDescriptionContains("Ends: Thu 31 Dec", substring = true)
        compose.onNodeWithTag("sheet-delete").assertDoesNotExist()
        save()
        assertEquals(listOf(now.plusSeconds(20)), saved)
    }

    @Test
    fun theOneSetBeforeOpensOnItsDayAndCanBeDeleted() {
        val set = at("2026-12-14T09:12").plusSeconds(5)
        show(current = set)
        compose.onNodeWithText("Edit sensor start").assertExists()
        compose.onNodeWithText("Mon 14 Dec").assertIsSelected()
        save()
        assertEquals(listOf(set), saved)
    }

    @Test
    fun deletingIsOneTap() {
        show(current = at("2026-12-14T09:12"))
        compose.onNodeWithContentDescription("Delete sensor start").performClick()
        compose.waitForIdle()
        assertEquals(1, deleted)
        assertEquals(emptyList<Instant>(), saved)
    }

    @Test
    fun aStartWhoseSensorHasEndedCantBeSaved() {
        show(wearMin = 1440) // a day: yesterday at 19:00 ends now
        compose.onNodeWithText("Yesterday").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("form-error").assertTextContains("A sensor started then ended on 16 Dec")
        compose.onNodeWithTag("sheet-confirm").assertIsNotEnabled().performClick()
        assertEquals("A sensor started then ended on 16 Dec", ShadowToast.getTextOfLatestToast())
        val hour = compose.onNodeWithContentDescription("Hour")
        val h = hour.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        hour.performSemanticsAction(SemanticsActions.SetProgress) { it(h.current + 1) }
        compose.waitForIdle()
        save()
        assertEquals(listOf(at("2026-12-15T20:00")), saved)
    }
}
