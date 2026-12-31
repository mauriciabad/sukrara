// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.graph.ClockText
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneOffset

/** Settings › Infusion set's goldens (#315): the set worn, late, none, its sheets, the list with the drawings and its search. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h1300dp-xhdpi")
class InfusionSetGoldenTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-01-09T19:00:00Z")
    private val mine =
        listOf(MySet("minimed-extended", 7), MySet("minimed-mio-advance", 3), MySet("own-1a2b3c4d", 4, "The blue one", "grip"))

    @Before fun clock() {
        ClockText.hour24Source = { true }
    }

    @After fun clockBack() {
        ClockText.hour24Source = null
    }

    private fun ui(
        daysAgo: Long?,
        sets: List<MySet> = mine,
    ): InfusionSetUi {
        val entry =
            daysAgo?.let {
                val at = now.minusSeconds(it * 86_400)
                Treatment(
                    "s1",
                    TreatmentKind.SiteChange,
                    0.0,
                    at,
                    modifiedAt = at,
                    origin = TreatmentOrigin.Phone,
                    site = SiteSet(sets[0].id, 7),
                )
            }
        return InfusionSetUi(
            now = now,
            pump = PumpState(status = PumpStatus(now.epochSecond, model = "minimed_780g")),
            treatments = listOfNotNull(entry),
            params = PumpParams(zone = ZoneOffset.UTC, sets = SetConfig(sets)),
            choice = SetChoice(sets, sets.firstOrNull()?.id),
            editable = entry,
        )
    }

    private fun shot(
        name: String,
        dark: Boolean = false,
        act: () -> Unit = {},
        page: @Composable () -> Unit,
    ) {
        compose.setContent {
            // the app icons load at once, so a picture never depends on how fast they came
            SukraraTheme(dark = dark, dynamic = false) { CompositionLocalProvider(LocalInspectionMode provides true) { page() } }
        }
        compose.waitForIdle()
        act()
        compose.waitForIdle()
        captureScreenRoboImage("build/goldens/infusion-set-$name.png", roborazziOptions = GOLDEN)
    }

    @Composable
    private fun Page(ui: InfusionSetUi) = InfusionSetContent(ui, null, InfusionSetActions(), {}, zone = ZoneOffset.UTC)

    @Test fun oneSet() = shot("auto-light") { Page(ui(2, mine.take(1))) }

    @Test
    @Config(qualifiers = "es-rES-w360dp-h1300dp-xhdpi")
    fun oneSetSpanish() = shot("auto-es-dark", dark = true) { Page(ui(2, mine.take(1))) }

    @Test fun worn() = shot("light") { Page(ui(2)) }

    @Test fun late() = shot("late-dark", dark = true) { Page(ui(9)) }

    @Test fun none() = shot("none-light") { Page(ui(null, emptyList())) }

    @Test fun noPump() = shot("no-pump-dark", dark = true) { Page(ui(2).copy(hasPump = false)) }

    @Test fun log() =
        shot("log-light", act = { compose.onNodeWithTag("set-log-change").performClick() }) { Page(ui(2)) }

    @Test fun newReminder() =
        shot(
            "reminder-dark",
            dark = true,
            act = {
                compose.onNodeWithContentDescription("Add reminder").performScrollTo().performClick()
                compose.onNodeWithContentDescription("1 day earlier").performClick()
            },
        ) { Page(ui(2)) }

    @Test fun add() = shot("add-light") { AddSetContent(ui(2), null, MySetsActions(), {}) }

    @Test fun search() = shot("search-dark", dark = true) { AddSetContent(ui(2), null, MySetsActions(), {}, initialQuery = "mio") }

    @Test fun custom() = shot("custom-light") { CustomSetContent(mine[2], ui(2), MySetsActions(), {}, zone = ZoneOffset.UTC) }
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
