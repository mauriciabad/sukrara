// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.ChipBeside
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.trended
import app.mauri.sukrara.monitor.alerts.GlucoseAlertSink
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.GlucoseAlert
import app.mauri.sukrara.monitor.notify.LiveNotificationContent
import app.mauri.sukrara.monitor.notify.LiveNotificationContent.Layout
import app.mauri.sukrara.monitor.notify.NotificationPrefs
import app.mauri.sukrara.monitor.notify.WarmupCountdown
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
        firing: Set<String> = emptySet(),
    ): LiveNotificationContent {
        val reading = Reading(now.minusSeconds(30), mgdl, 1.2, SourceId.Libre3).trended()
        val state =
            GlucoseState.Initial.copy(
                spec = SourceSpec.YourSensor,
                latest = reading,
                recent = listOf(reading),
                sensor = SensorState.Active(null),
                monitoringStartedAt = now - Duration.ofHours(1),
                alerts = AlertUiState(firingKinds = firing),
            )
        val prefs = NotificationPrefs(chip = true, promotionAllowed = true, colorize = true, cardKey = "card", beside = beside)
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
    @Test fun `an alert always brings the chip back`() {
        live.alert(low(), GlucoseAlertSink.Post.RING)
        assertTrue("from the ring on", promoted(live.build(content(ChipBeside.HIDES, 62), now)))
        assertTrue("on a notification of its own", promoted(LiveNotification(ctx).build(content(ChipBeside.HIDES, 62, setOf("low")), now)))
        live.alert(low(mutedUntil = now.epochSecond + 600), GlucoseAlertSink.Post.QUIET)
        assertTrue("muted, it still goes on", promoted(live.build(content(ChipBeside.HIDES, 62, setOf("low")), now)))
        assertFalse("a side muted ahead isn't an alert", promoted(live.build(content(ChipBeside.HIDES, 120), now)))
    }
}
