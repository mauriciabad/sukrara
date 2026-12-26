// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.statusbar

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.settings.HookPosition
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.HiddenCountdowns
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.RootAccess
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.trended
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewChoice
import app.mauri.sukrara.feature.settings.graph.PumpHere
import app.mauri.sukrara.feature.settings.pump.PumpScenes
import app.mauri.sukrara.graph.BarInsulin
import app.mauri.sukrara.graph.BarParts
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.PumpGlance
import app.mauri.sukrara.monitor.LiveNotification
import app.mauri.sukrara.monitor.notify.LiveNotificationContent
import app.mauri.sukrara.monitor.notify.NotificationPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.Instant

/**
 * #346: every chip on Settings › Status bar is the one the glucose notification posts for that choice, on this phone: the
 * page's pictures (the phone's top, then *What the text shows*'s three) against [LiveNotificationContent]'s chip,
 * which the built notification is held to by `PostedChipTest` (:monitor).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rUS-w411dp-h2700dp-xhdpi")
class ChipPictureTest {
    @get:Rule val compose = createComposeRule()

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val now = Instant.parse("2026-01-15T12:00:00Z")

    private data class Case(
        val mgdl: Int = 212,
        val ageS: Long = 30,
        val rate: Double? = 1.2,
        val unit: GlucoseUnit = GlucoseUnit.MGDL,
        val insulin: BarInsulin = BarInsulin(2.4),
        val shows: BarText = BarText.INSULIN_FIRST,
    )

    /** The chip Android gets: its icon, then its text. */
    private fun posted(
        c: Case,
        shows: BarText,
    ): List<String> {
        val reading = reading(c)
        val state =
            GlucoseState.Initial.copy(
                spec = SourceSpec.YourSensor,
                latest = reading,
                recent = listOf(reading),
                sensor = SensorState.Active(null),
                monitoringStartedAt = now - Duration.ofHours(1),
            )
        val fresh =
            when {
                c.insulin.units == null -> PumpGlance.Fresh.NONE
                c.insulin.old -> PumpGlance.Fresh.OLD
                else -> PumpGlance.Fresh.LIVE
            }
        val pump = PumpGlance(fresh, now.epochSecond, BarParts.units(c.insulin.units), "", null, null, "", units = c.insulin.units)
        val prefs = NotificationPrefs(chip = true, promotionAllowed = true, unit = c.unit, pump = pump, shows = shows)
        val content = LiveNotificationContent.from(state, now, LiveNotification::face, prefs)
        val mark = if (content.icon == LiveNotificationContent.Icon.TREND) BarParts.Mark.ARROW else BarParts.Mark.RING
        return listOfNotNull(mark.name, content.chip!!.fit(ctx, now.epochSecond))
    }

    private fun reading(c: Case) = Reading(now.minusSeconds(c.ageS), c.mgdl, c.rate, SourceId.Libre3).trended()

    private fun holds(cases: List<Case>) {
        var case by mutableStateOf(cases.first())
        compose.setContent {
            val c = case
            val config = GraphConfig(unit = c.unit)
            val yours =
                BarScene(
                    NotificationIconPreview.look(listOf(reading(c)), now, c.unit),
                    c.mgdl,
                    c.insulin,
                    config,
                    at = reading(c).t.epochSecond,
                    now = now.epochSecond,
                )
            SukraraTheme(dark = false, dynamic = false) {
                StatusBarContent(
                    NotificationPagePrefs(
                        NotificationStyle.Chip,
                        NotificationIcon.DEFAULT,
                        lockScreen = true,
                        colorize = false,
                        position = HookPosition.DEFAULT,
                        rootColor = true,
                        alertsInside = true,
                        shows = c.shows,
                        yours = yours,
                    ),
                    AndroidNotification(liveUpdates = true, shown = true),
                    SystemAccessState(),
                    busy = false,
                    problem = null,
                    NotificationPageActions(),
                    PumpHere(user = true, source = PumpScenes.SOURCE),
                    OwnPreview(choice = PreviewChoice().apply { this.yours = true }),
                ) {}
            }
        }
        for (c in cases) {
            case = c
            compose.waitForIdle()
            val drawn =
                compose
                    .onAllNodes(SemanticsMatcher.keyIsDefined(ChipShown), useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .map { it.config.getOrNull(ChipShown) }
            assertEquals("$c", (listOf(c.shows) + BarText.entries).map { posted(c, it) }, drawn)
        }
    }

    private val cases =
        listOf(
            Case(),
            Case(shows = BarText.GLUCOSE),
            Case(shows = BarText.WITH_INSULIN, rate = null),
            Case(ageS = 3 * 60),
            Case(ageS = 8 * 60),
            Case(mgdl = 39, insulin = BarInsulin(null)),
            Case(insulin = BarInsulin(12.5, old = true)),
            Case(unit = GlucoseUnit.MMOL, insulin = BarInsulin(12.5)),
        )

    @Test fun `every choice draws the chip the notification posts`() = holds(cases)

    /** The words themselves: the arrow is the icon, always first. */
    @Test fun `the insulin first is the glucose first in the chip`() {
        assertEquals(listOf("ARROW", "212"), posted(Case(), BarText.GLUCOSE))
        assertEquals(listOf("ARROW", "212 2.4u"), posted(Case(), BarText.WITH_INSULIN))
        assertEquals(listOf("ARROW", "212 2.4u"), posted(Case(), BarText.INSULIN_FIRST))
    }

    /** The timer chip shows only while the notification has it: not swiped away, its channel and Live Updates on. */
    @Test fun `your data has no timer where Android shows none`() {
        val until = now.plusSeconds(1683)
        val hidden = MutableStateFlow(HiddenCountdowns())
        val vm =
            StatusBarViewModel(
                InMemorySettingsRepository(),
                GlucoseNotificationPageTest.FakeAccess(RootAccess.Missing),
                flowOf(listOf(reading(Case(ageS = 5 * 60)))),
                FakeClock(now),
                sensor = flowOf(SensorState.WarmingUp(until)),
                source = flowOf(SourceSpec.YourSensor),
                hidden = hidden,
            )
        var android by mutableStateOf(AndroidNotification(liveUpdates = true, shown = true))
        compose.setContent {
            val prefs by vm.prefs.collectAsState()
            SukraraTheme(dark = false, dynamic = false) {
                prefs?.let {
                    StatusBarContent(
                        it,
                        android,
                        SystemAccessState(),
                        busy = false,
                        problem = null,
                        NotificationPageActions(),
                        PumpHere(user = true, source = PumpScenes.SOURCE),
                        OwnPreview(choice = PreviewChoice().apply { this.yours = true }),
                    ) {}
                }
            }
        }

        fun timer(): Boolean {
            compose.waitForIdle()
            return compose
                .onAllNodes(SemanticsMatcher.keyIsDefined(ChipShown), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .any { it.config.getOrNull(ChipShown)?.first() == "WARMUP" }
        }
        compose.waitUntil(5_000) { timer() }
        android = android.copy(countdowns = false)
        assertFalse("the countdowns' channel off", timer())
        android = android.copy(countdowns = true, liveUpdates = false)
        assertFalse("Live Updates refused", timer())
        android = android.copy(liveUpdates = true)
        assertTrue(timer())
        hidden.value = HiddenCountdowns(warmup = true)
        compose.waitUntil(5_000) { !timer() }
    }

    /** A warm-up has no value: the timer the notification counts down, and the choices from the example. */
    @Test fun `your data while a sensor warms up is the timer`() {
        val config = GraphConfig()
        val until = now.plusSeconds(1683)
        val old = reading(Case(ageS = 5 * 60))
        val look = NotificationIconPreview.look(listOf(old), now, GlucoseUnit.MGDL, SensorState.WarmingUp(until))
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                StatusBarStrip(
                    BarChoice(NotificationStyle.Icon),
                    BarScene(look, old.mgdl, null, config, old.t.epochSecond, now.epochSecond, until.epochSecond),
                )
            }
        }
        val chips = compose.onAllNodes(SemanticsMatcher.keyIsDefined(ChipShown), useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(listOf(listOf("WARMUP", "28:03")), chips.map { it.config.getOrNull(ChipShown) })
    }

    @Test
    @Config(fontScale = 1.5f)
    fun `at a large text size too, where the insulin has no room`() = holds(cases)
}
