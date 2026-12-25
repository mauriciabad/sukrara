// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.libreview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.integrations.upload.UploadStatus
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.Instant

/** *Send earlier glucose* on the page: what it says and why it waits, and that *Send* sends from the moment it said. Pictures: build/outputs/roborazzi. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class LibreViewEarlierTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-12-25T18:00:00Z")
    private var shown by mutableStateOf(now - Duration.ofHours(9))
    private val asked = mutableListOf<Instant>()

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun english() = asks("may already be in LibreView", "or this phone did before Sukrara was reinstalled", "en")

    @Test
    @Config(qualifiers = "+es")
    fun spanish() = asks("Puede que ya esté en LibreView", "o este mismo antes de reinstalar Sukrara", "es")

    private fun asks(
        why: String,
        warning: String,
        name: String,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SukraraTheme(dark = false, dynamic = false) {
                    Column(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).verticalScroll(rememberScrollState()),
                    ) {
                        LibreViewContent(
                            LvPageState(
                                LvSettings(on = true),
                                true,
                                "person@example.com",
                                UploadStatus.Ok(now - Duration.ofMinutes(4), 1),
                                now - Duration.ofHours(1),
                                earlierFrom = shown,
                            ),
                            true,
                            LvTakeOverUi.Idle,
                            now,
                            LibreViewActions(sendEarlier = { asked += it }),
                            false,
                            {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithText(text(R.string.in_lv_earlier)).performScrollTo()
        compose.onNodeWithText(why, substring = true).assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/libreview-earlier-row-$name.png")
        compose.onNodeWithText(text(R.string.in_lv_earlier)).performClick()
        val dialog = compose.onNode(hasText(warning, substring = true) and hasAnyAncestor(isDialog()))
        dialog.assertExists()
        compose.onNode(isDialog()).captureRoboImage("build/outputs/roborazzi/libreview-earlier-asks-$name.png")
        val said = shown
        compose.onNode(hasText(text(R.string.in_lv_earlier_send)) and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf(said), asked)
        // what is offered next is another question
        shown = now - Duration.ofDays(3)
        compose.waitForIdle()
        dialog.assertDoesNotExist()
        assertTrue(asked.size == 1)
    }
}
