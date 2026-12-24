// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.trended
import app.mauri.sukrara.graph.BarParts
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.PumpGlance
import app.mauri.sukrara.monitor.notify.LiveNotificationContent
import app.mauri.sukrara.monitor.notify.NotificationPrefs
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

/**
 * #346: the Live Update Android gets has the icon and the text of [app.mauri.sukrara.graph.ChipFace], which Settings ›
 * Status bar draws (`ChipPictureTest`). On Android 17: Robolectric's 16 is 36.0, without Live Updates.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PostedChipTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val now = Instant.parse("2026-01-15T12:00:00Z")

    @Test fun `the posted chip is the one the settings draw`() {
        val pump = PumpGlance(PumpGlance.Fresh.LIVE, now.epochSecond, "2.4u", "", null, null, "", units = 2.4)
        val texts = mutableListOf<String?>()
        for ((rate, ageS) in listOf(1.2 to 30L, null to 30L, 1.2 to 480L)) {
            for (shows in BarText.entries) {
                val reading = Reading(now.minusSeconds(ageS), 212, rate, SourceId.Libre3).trended()
                val state =
                    GlucoseState.Initial.copy(
                        spec = SourceSpec.YourSensor,
                        latest = reading,
                        recent = listOf(reading),
                        sensor = SensorState.Active(null),
                        monitoringStartedAt = now - Duration.ofHours(1),
                    )
                val prefs = NotificationPrefs(chip = true, promotionAllowed = true, pump = pump, shows = shows)
                val content = LiveNotificationContent.from(state, now, LiveNotification::face, prefs)
                val n = LiveNotification(ctx).build(content, now)
                assertTrue(n.extras.getBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING))
                // the arrow is drawn, the ring is the app's own icon
                val mark = if (n.smallIcon.type == Icon.TYPE_BITMAP) BarParts.Mark.ARROW else BarParts.Mark.RING
                val face = content.chip!!
                assertEquals(face.mark, mark)
                assertEquals(face.fit(ctx, now.epochSecond), n.shortCriticalText)
                texts += n.shortCriticalText
            }
        }
        assertEquals(listOf("212", "212 2.4u", "212 2.4u"), texts.take(3))
    }

    /** #370: with *Glucose on the lock screen* off, also over an alarm's page, where the status bar shows. */
    @Test fun `kept off the lock screen, there is no chip while the phone is locked`() {
        val reading = Reading(now.minusSeconds(30), 212, 1.2, SourceId.Libre3).trended()
        val state = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor, latest = reading, recent = listOf(reading))
        val prefs = NotificationPrefs(chip = true, promotionAllowed = true, lockScreen = false)
        val content = LiveNotificationContent.from(state, now, LiveNotification::face, prefs)
        val n = LiveNotification(ctx, locked = { true }).build(content, now)
        assertFalse(n.extras.getBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING))
        assertNull(n.shortCriticalText)
        assertEquals(Icon.TYPE_RESOURCE, n.smallIcon.type)
        assertEquals("212", LiveNotification(ctx, locked = { false }).build(content, now).shortCriticalText)
    }
}
