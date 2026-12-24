// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.ChipBeside
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingTrend
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.TrendFrom
import app.mauri.sukrara.core.testing.trended
import app.mauri.sukrara.monitor.alerts.AlertRig
import app.mauri.sukrara.monitor.alerts.AlertRuntime
import app.mauri.sukrara.monitor.alerts.GlucoseAlertSink
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.GlucoseAlert
import app.mauri.sukrara.monitor.notify.LiveNotificationContent
import app.mauri.sukrara.monitor.notify.LiveNotificationContent.Layout
import app.mauri.sukrara.monitor.notify.NotificationPrefs
import app.mauri.sukrara.monitor.notify.WarmupCountdown
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/** #345, #281: the glucose notification beside another app's Live Update, as *Hide the chip* has it. Android 17: Live Updates. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ChipBesideTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val now = Instant.parse("2026-01-15T12:00:00Z")
    private val live = LiveNotification(ctx)

    private fun content(
        beside: ChipBeside,
        mgdl: Int = 212,
        alerts: AlertUiState = AlertUiState(),
        lockScreen: Boolean = true,
    ): LiveNotificationContent {
        val reading = Reading(now.minusSeconds(30), mgdl, 1.2, SourceId.Libre3).trended()
        val state =
            GlucoseState.Initial.copy(
                spec = SourceSpec.YourSensor,
                latest = reading,
                recent = listOf(reading),
                sensor = SensorState.Active(null),
                monitoringStartedAt = now - Duration.ofHours(1),
                alerts = alerts,
            )
        val prefs =
            NotificationPrefs(
                chip = true,
                promotionAllowed = true,
                colorize = true,
                cardKey = "card",
                beside = beside,
                lockScreen = lockScreen,
            )
        return LiveNotificationContent.from(state, now, LiveNotification::face, prefs)
    }

    private fun promoted(n: Notification) = n.extras.getBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING)

    private fun low(mutedUntil: Long? = null) =
        GlucoseAlert(
            AlertGroup.entries.first(),
            AlertKind.LOW,
            "low-1",
            "Low",
            "62 ↘",
            Channels.GLUCOSE,
            false,
            "alarm",
            emptyList(),
            mutedUntil,
        )

    @Test fun `alone the chip has its number`() {
        val n = live.build(content(ChipBeside.ALONE), now)
        assertTrue(promoted(n))
        assertEquals("212", n.shortCriticalText)
    }

    @Test fun `hidden, the notification is the card and its icon the number`() {
        val c = content(ChipBeside.HIDES)
        val hidden = c.withoutChip()
        assertEquals(Layout.CARD, hidden.layout)
        assertEquals(LiveNotificationContent.Icon.NUMBER, hidden.icon)
        // the coloured background is greyed with the chip: it doesn't come with the hidden one
        assertFalse(hidden.colorize)
        assertEquals("the card's own key, or it would never be drawn again", "card", c.cardKey)
        val n = live.build(c, now)
        assertFalse(promoted(n))
        assertNull(n.shortCriticalText)
        assertEquals("the glucose is still drawn, for when no other chip is left", Icon.TYPE_BITMAP, n.smallIcon.type)
        assertTrue("first in the shade", n.extras.getBoolean(Notification.EXTRA_COLORIZED))
    }

    /** Whether Android would promote it isn't known here: what is asked for, and that the bar stays. */
    @Test fun `a warm-up's countdown gives way too`() {
        val warming =
            GlucoseState.Initial.copy(
                spec = SourceSpec.YourSensor,
                sensor = SensorState.WarmingUp(now.plusSeconds(1800)),
                monitoringStartedAt = now - Duration.ofHours(1),
            )
        val prefs = NotificationPrefs(warmup = WarmupCountdown(now.epochSecond + 1800, 460), beside = ChipBeside.HIDES)
        val c = LiveNotificationContent.from(warming, now, LiveNotification::face, prefs)
        assertEquals(Layout.WARMUP, c.layout)
        assertEquals(ChipBeside.HIDES, c.beside)
        val n = live.build(c, now)
        assertFalse(promoted(n))
        assertEquals(460, n.extras.getInt(Notification.EXTRA_PROGRESS))
    }

    @Test fun `where it stays, the icon Android leaves is the number`() {
        val n = live.build(content(ChipBeside.SHARES), now)
        assertTrue(promoted(n))
        assertEquals("", n.shortCriticalText)
        assertEquals(Icon.TYPE_BITMAP, n.smallIcon.type)
    }

    /** The ring comes before the state that says it fires: neither may wait for the other. */
    @Test fun `an alert brings the chip back from its ring on`() {
        assertFalse(promoted(live.build(content(ChipBeside.HIDES, 62), now)))
        live.alert(low(), GlucoseAlertSink.Post.RING)
        assertTrue(promoted(live.build(content(ChipBeside.HIDES, 62), now)))
    }

    /** Nothing fires any more then, and the low goes on. */
    @Test fun `a low keeps the chip until it is over, whatever quiets it`() {
        val quiets =
            mapOf<String, suspend (Phone) -> Unit>(
                "Mute" to { it.runtime.mute("low", 30) },
                "Mute all" to { it.runtime.muteAll(60) },
                "Mute all without an end" to { it.runtime.muteAll(null) },
                "carbs" to { it.carbs() },
            )
        for (follower in listOf(false, true)) {
            for ((what, quiet) in quiets) {
                val case = if (follower) "$what, on a follower's phone" else what
                val phone = Phone(follower)
                phone.reading(110, 0)
                assertFalse("$case: in range", phone.chip(110))
                phone.reading(65, 60)
                assertEquals(case, setOf("low"), phone.rig.published.firingKinds)
                assertTrue("$case: the low", phone.chip(65))
                runBlocking { quiet(phone) }
                assertEquals("$case: quiet", emptySet<String>(), phone.rig.published.firingKinds)
                assertTrue("$case: quiet, still low", phone.chip(65))
                phone.reading(62, 120)
                assertTrue("$case: the next reading", phone.chip(62))
                phone.reading(110, 600)
                assertFalse("$case: over", phone.chip(110))
            }
        }
    }

    @Test fun `a low swiped away, or that rises back into range by itself, keeps it too`() {
        val swiped = Phone()
        swiped.reading(65, 60)
        runBlocking {
            swiped.runtime.dismissed(
                "low",
                swiped.rig.presenter.posts
                    .single()
                    .id,
            )
        }
        assertTrue(swiped.chip(65))
        val rising = Phone()
        listOf(58, 59, 60, 61).forEachIndexed { i, v -> rising.reading(v, i * 60L) }
        assertEquals("quiet", emptySet<String>(), rising.rig.published.firingKinds)
        assertTrue(rising.chip(61))
    }

    /** The muted note is up all along: it says nothing of whether an alert goes on. */
    @Test fun `a side muted ahead isn't an alert, until its low comes`() {
        val phone = Phone()
        phone.reading(120, 0)
        runBlocking { phone.runtime.mute("low", 30) }
        live.alert(low(mutedUntil = now.epochSecond + 1800), GlucoseAlertSink.Post.QUIET)
        assertFalse(phone.chip(120, live))
        phone.reading(65, 60)
        assertEquals("it never rang", emptySet<String>(), phone.rig.published.firingKinds)
        assertTrue(phone.chip(65, live))
    }

    @Test fun `a fast fall keeps it with Mute all on`() {
        for (follower in listOf(false, true)) {
            val phone = Phone(follower) { it.withRule(AlertKind.FALLING_FAST, it.rule(AlertKind.FALLING_FAST).copy(on = true)) }
            phone.reading(130, 0)
            runBlocking { phone.runtime.muteAll(60) }
            assertFalse(phone.chip(130))
            phone.reading(124, 60, falling = 3.0)
            assertTrue(phone.chip(124))
        }
    }

    @Test fun `with every alert off nothing brings it back`() {
        for (follower in listOf(false, true)) {
            val phone = Phone(follower) { it.copy(on = false) }
            phone.reading(65, 60)
            assertFalse(phone.chip(65))
        }
    }

    /** #370: over an alarm's page the status bar shows, its icons too. */
    @Test fun `kept off the lock screen, a locked phone has no value in the hidden one either`() {
        val c = content(ChipBeside.HIDES, lockScreen = false)
        val locked = LiveNotification(ctx, locked = { true }).build(c, now)
        assertFalse(promoted(locked))
        assertEquals(Icon.TYPE_RESOURCE, locked.smallIcon.type)
        assertFalse("212" in locked.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(Icon.TYPE_BITMAP, LiveNotification(ctx, locked = { false }).build(c, now).smallIcon.type)
    }

    /** A phone whose alerts the real runtime decides: a state put together by hand can be one it never gives. */
    private inner class Phone(
        private val follower: Boolean = false,
        settings: (AlertSettings) -> AlertSettings = { it },
    ) {
        val rig = AlertRig()
        val runtime = rig.runtime()
        private val start = rig.clock.now()

        init {
            runBlocking { rig.store.setSettings(settings(AlertSettings())) }
        }

        /** [mgdl] comes [s] seconds after the start; a follower's phone hears of the wearer's low as the wearer's phone tells it. */
        fun reading(
            mgdl: Int,
            s: Long,
            falling: Double? = null,
        ) = runBlocking {
            rig.clock.instant = start.plusSeconds(s)
            val r = rig.reading(mgdl).copy(trend = falling?.let { ReadingTrend(-it, -2, TrendFrom.entries.first(), -it) })
            val state = if (follower) rig.followerState(r) else rig.wearerState(r)
            runtime.onState(state.copy(monitoringStartedAt = start))
            if (follower && mgdl == 65) runtime.process(AlertInput.Remote(AlertEvent.fire(wearers(mgdl))))
        }

        private fun wearers(mgdl: Int): Firing {
            val t = rig.clock.now().epochSecond
            return Firing(AlertKind.LOW, "w1", 1, AlertReading(t, mgdl, null), 70.0, t)
        }

        /** The wearer eats, and logs it: a follower gets the treatment, and that the wearer's alert is quiet. */
        suspend fun carbs() {
            val at = rig.clock.now()
            val eaten = Treatment("c", TreatmentKind.Carbs, 15.0, at, modifiedAt = at, origin = TreatmentOrigin.Phone)
            runtime.onDoses(AlertRuntime.dosesOf(listOf(eaten)))
            if (follower) runtime.process(AlertInput.Remote(AlertEvent.clear(AlertKind.LOW, "w1", at.epochSecond, null)))
        }

        /** Whether the chip shows beside an app it hides for. */
        fun chip(
            mgdl: Int,
            on: LiveNotification = LiveNotification(ctx),
        ) = promoted(on.build(content(ChipBeside.HIDES, mgdl, rig.published), now))
    }
}
