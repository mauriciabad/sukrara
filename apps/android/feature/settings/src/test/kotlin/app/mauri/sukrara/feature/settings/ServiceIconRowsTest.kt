// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.PumpPicture
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.serviceIconTag
import app.mauri.sukrara.designsystem.rows.ROW_ICON_TAG
import app.mauri.sukrara.designsystem.rows.ROW_TAG
import app.mauri.sukrara.designsystem.rows.lookTag
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsContent
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsState
import app.mauri.sukrara.feature.settings.sensor.SensorSummary
import app.mauri.sukrara.feature.settings.sensor.SourceChoice
import app.mauri.sukrara.feature.settings.source.SourceActions
import app.mauri.sukrara.feature.settings.source.SourceNow
import app.mauri.sukrara.feature.settings.source.SourcePageContent
import app.mauri.sukrara.feature.settings.source.SourcePageState
import app.mauri.sukrara.graph.drawable
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneOffset

/**
 * #181 ("in settings we had app icons in some items, bring all of them back"): the settings rows that stand for
 * Juggluco show its own icon (the reading source's radio), as the PoC's did, and the start page's clinic banner shows LibreView's and Tidepool's. Review images:
 * build/outputs/roborazzi/icons-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class ServiceIconRowsTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-10-27T14:00:00Z")
    private val zone = ZoneOffset.UTC

    /** The row titled [title] carries the icon tagged [tag]. */
    private fun assertRowIcon(
        title: String,
        tag: String,
    ) {
        val icons =
            compose
                .onAllNodes(
                    hasTestTag(tag) and hasAnyAncestor(hasTestTag(ROW_TAG) and hasAnyDescendant(hasText(title))),
                    useUnmergedTree = true,
                ).fetchSemanticsNodes()
        assertTrue("$title has no $tag", icons.isNotEmpty())
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/icons-$name.png")
    }

    private var source by mutableStateOf(SourceNow(SourceSpec(Person.Yours, SourceKind.PhoneApp)))
    private var careLinkOnly by mutableStateOf(false)

    private fun sourcePage() =
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SukraraTheme(dark = false, dynamic = false) {
                    SourcePageContent(SourcePageState(source, careLinkOnly = careLinkOnly), now, SourceActions())
                }
            }
        }

    @Test
    fun theSourcePageShowsJugglucosOwnIcon() {
        sourcePage()
        assertRowIcon("Juggluco", serviceIconTag(Service.Juggluco))
        assertRowIcon("Whose glucose", ROW_ICON_TAG)
        capture("source")
    }

    /** The owner: "why not use own sukrara icon for sukrara?": another Sukrara is Sukrara's own app icon, not the drop. */
    @Test
    fun theSourcePageShowsSukrarasOwnIconForAnotherSukrara() {
        source = SourceNow(SourceSpec.TheirSukrara, name = "Ana")
        sourcePage()
        assertRowIcon("Ana's Sukrara", serviceIconTag(Service.Sukrara))
        capture("source-sukrara")
    }

    /**
     * The owner (2026-12-17): a row named after a pump shows the pump's drawing, as a sensor's row the sensor's. Someone
     * else's MiniMed is read from CareLink, and named so: CareLink's icon.
     */
    @Test
    fun theSourcePageShowsYourPumpAndTheirCareLink() {
        source = SourceNow(SourceSpec(Person.Yours, SourceKind.MiniMed), pump = PumpSystem.MiniMed)
        sourcePage()
        assertRowIcon("MiniMed 780G", lookTag(PumpPicture.Minimed.drawable))
        source = SourceNow(SourceSpec(Person.Theirs, SourceKind.MiniMed), pump = PumpSystem.MiniMed)
        compose.waitForIdle()
        assertRowIcon("MiniMed CareLink", serviceIconTag(Service.CareLink))
    }

    /** A pump with a way of its own has its drawing, also while it isn't on the card; an app for many pumps its own icon. */
    @Test
    fun theSourcePageShowsThePumpsDrawing() {
        source = SourceNow(SourceSpec.YourSensor, pump = PumpSystem.Omnipod5)
        sourcePage()
        assertRowIcon("Omnipod\u00A05", lookTag(PumpPicture.Pod.drawable))
        source = SourceNow(SourceSpec.YourSensor, pump = PumpSystem.Medtrum)
        compose.waitForIdle()
        assertRowIcon("Medtrum Nano", lookTag(PumpPicture.PatchSmall.drawable))
        source = SourceNow(SourceSpec.YourSensor, pump = PumpSystem.Aaps)
        compose.waitForIdle()
        assertRowIcon("AAPS", serviceIconTag(Service.Aaps))
    }

    @Test
    fun overviewClinicBannerShowsTheServices() {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SukraraTheme(dark = false, dynamic = false) {
                    SettingsOverviewContent(
                        true,
                        AlertUiState(),
                        AlertReadiness.Ready,
                        FakeClock(now, zone),
                        OverviewActions(),
                        clinicBanner = true,
                    ) {}
                }
            }
        }
        compose.onAllNodesWithTag(serviceIconTag(Service.LibreView), useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithTag(serviceIconTag(Service.Tidepool), useUnmergedTree = true).assertCountEquals(1)
        capture("overview-clinic")
    }
}
