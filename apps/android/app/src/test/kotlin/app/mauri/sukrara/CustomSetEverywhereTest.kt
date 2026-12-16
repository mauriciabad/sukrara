// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.home.pump.PumpPage
import app.mauri.sukrara.feature.home.pump.PumpPageState
import app.mauri.sukrara.feature.settings.sets.InfusionSetActions
import app.mauri.sukrara.feature.settings.sets.InfusionSetContent
import app.mauri.sukrara.feature.settings.sets.InfusionSetUi
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.SetLook
import app.mauri.sukrara.graph.setPainter
import app.mauri.sukrara.monitor.alerts.AlertAlarm
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.pumpcare.AndroidSetCarePresenter
import app.mauri.sukrara.monitor.pumpcare.SetCareActions
import app.mauri.sukrara.monitor.pumpcare.SetCareInputs
import app.mauri.sukrara.monitor.pumpcare.SetCareMemory
import app.mauri.sukrara.monitor.pumpcare.SetCareNotifier
import app.mauri.sukrara.monitor.pumpcare.SetCareSettings
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/**
 * One custom set (#315): her own name and drawing for it stand wherever a set is named, never *Infusion set* and the
 * plain mark, which is what a place that forgets to ask for her list would show. (The treatments list: `TreatmentRowTest`.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h1500dp")
class CustomSetEverywhereTest {
    @get:Rule val compose = createComposeRule()

    private val start = Instant.parse("2026-12-14T20:00:00Z")
    private val now = Instant.parse("2026-12-16T19:00:00Z")
    private val blue = MySet("own-1a2b3c4d", 4, "The blue one", "pod")
    private val params = PumpParams(zone = ZoneOffset.UTC, sets = SetConfig(listOf(blue)))
    private val pump = PumpState(status = PumpStatus(now.epochSecond, model = "minimed_780g"))
    private val entry =
        Treatment(
            "s1",
            TreatmentKind.SiteChange,
            0.0,
            start,
            modifiedAt = start,
            origin = TreatmentOrigin.Phone,
            site = SiteSet(blue.id, blue.days),
        )

    @Test fun thePage() {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                InfusionSetContent(
                    InfusionSetUi(now = now, pump = pump, treatments = listOf(entry), params = params),
                    null,
                    InfusionSetActions(),
                    {},
                    zone = ZoneOffset.UTC,
                )
            }
        }
        // the set she wears, and its row in *My infusion sets*
        assertEquals(2, compose.onAllNodes(hasText(blue.name!!, substring = true)).fetchSemanticsNodes().size)
        // and nothing else is called *Infusion set* than the page
        assertEquals(1, compose.onAllNodes(hasText("Infusion set")).fetchSemanticsNodes().size)
    }

    @Test fun thePumpPage() {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                PumpPage(PumpPageState(now, pump, listOf(entry), params), {}, {}, {}, zone = ZoneOffset.UTC)
            }
        }
        compose.onNodeWithText("The blue one · 2 days left", substring = true).assertExists()
    }

    @Test fun itsDrawing() {
        var painter: Painter? = null
        compose.setContent { SukraraTheme(dark = false, dynamic = false) { painter = setPainter(blue.id, listOf(blue)) } }
        compose.waitForIdle()
        assertTrue("$painter", painter is VectorPainter)
        assertEquals("pod", SetLook.of(blue.id, listOf(blue)))
    }

    /** The card draws a set or a pod: hers is the drawing she chose. */
    @Test fun theCard() {
        val parts = PumpCard.parts(pump, now.epochSecond, params, sites = PumpCard.siteEntries(listOf(entry)))
        val badge = parts.single { it.kind == PartKind.Site }
        assertEquals(SiteLook.Pod, badge.look)
        assertEquals(2, badge.days)
    }

    @Test fun theReminder() =
        runTest {
            val app = RuntimeEnvironment.getApplication()
            Channels.create(app)
            val clock = FakeClock(now, ZoneOffset.UTC)
            val settings = SetCareSettings(sets = listOf(blue))
            val nothing =
                object : SetCareActions {
                    override suspend fun changed(at: Long?) = false

                    override suspend fun turnOff() = Unit

                    override suspend fun clockOff() = Unit
                }
            var alarm: Long? = null
            val notifier =
                SetCareNotifier(
                    InMemoryStateStore(SetCareMemory()),
                    AndroidSetCarePresenter(app),
                    AlertAlarm { alarm = it },
                    clock,
                    nothing,
                ) { settings }
            val worn = PumpCard.site(pump, now.epochSecond, params, PumpCard.siteEntries(listOf(entry)))
            notifier.update(SetCareInputs(wearer = true, site = worn), settings)
            clock.instant = Instant.ofEpochSecond(checkNotNull(alarm))
            notifier.check()
            // it waits its turn to sound
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))
            val texts =
                shadowOf(app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                    .allNotifications
                    .mapNotNull { it.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() }
            assertTrue("$texts", texts.any { it.startsWith("The blue one, in since ") })
        }
}
