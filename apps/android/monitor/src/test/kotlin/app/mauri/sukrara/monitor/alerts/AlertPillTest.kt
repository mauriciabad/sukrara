// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SuspendWhy
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.monitor.LiveNotification
import app.mauri.sukrara.monitor.notify.CardFrame
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.GlucoseAlert
import app.mauri.sukrara.monitor.notify.LiveNotificationContent
import app.mauri.sukrara.monitor.notify.NotificationPrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/** The high alert's title in the glucose notification asks for what the card's pill does beside a pump (#339). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en")
class AlertPillTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val now = Instant.now()
    private val t = now.epochSecond - 60
    private val state =
        Reading(now.minusSeconds(30), 240, 0.0, SourceId.Libre3).let {
            GlucoseState.Initial.copy(
                spec = SourceSpec.YourSensor,
                latest = it,
                recent = listOf(it),
                sensor = SensorState.Active(null),
                monitoringStartedAt = now - Duration.ofHours(1),
                alerts = AlertUiState(status = CardStatus.Needed(lowSide = false)),
            )
        }
    private val live = LiveNotification(ctx, { state }, serviceRunning = { true })
    private val info =
        PumpSourceInfo("synthetic", null, PumpAlgorithm.Unknown, PumpCaps(true, true, true, true, true, true), PumpRank.Online, 300, 60)

    @Before fun setUp() {
        ctx.applicationInfo.icon = android.R.drawable.star_on
        Channels.createCore(ctx)
        AlertChannels.ensure(ctx)
        val alert =
            GlucoseAlert(
                AlertGroup.LEVEL,
                AlertKind.HIGH,
                "e",
                "High",
                "240 mg/dL",
                AlertChannels.id(ctx, AlertKind.HIGH, false),
                alarm = false,
                category = Notification.CATEGORY_ALARM,
                buttons = emptyList(),
            )
        live.alert(alert, GlucoseAlertSink.Post.RING)
    }

    @After fun close() {
        live.close()
        ctx.getSystemService(NotificationManager::class.java).cancelAll()
    }

    /** What the title says after the alert's headline; null = nothing. */
    private fun asks(pump: PumpStatus?): String? {
        val content = LiveNotificationContent.from(state, now, LiveNotification::face, NotificationPrefs(chip = false))
        val hub = pump?.let { PumpState(info, it) } ?: PumpState.None
        val n = live.build(content, now, CardFrame(state, emptyList(), GraphConfig(), dark = false, pump = hub))
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        return title.substringAfter("High", "(no headline: $title)").removePrefix(" · ").ifEmpty { null }
    }

    private fun says(automation: Automation?) = PumpStatus(t, automation = automation?.let { PumpAutomation(it, t = t) })

    @Test fun `take insulin only when the pump surely doesn't correct`() {
        assertEquals("no pump", "take insulin", asks(null))
        assertEquals("manual", "take insulin", asks(says(Automation.Manual)))
        assertEquals("automatic", null, asks(says(Automation.Automatic)))
        assertEquals("unknown", null, asks(says(Automation.Unknown)))
        assertEquals("never said (Medtrum)", null, asks(says(null)))
    }

    @Test fun `the pump's own pill, as the card`() {
        fun suspended(
            why: SuspendWhy,
            until: Long?,
        ) = says(Automation.Manual).copy(delivery = PumpDeliveryNow(DeliveryKind.Suspended, why, until = until, t = t))
        assertEquals("a pause past its end", "insulin stopped", asks(suspended(SuspendWhy.Person, now.epochSecond - 600)))
        assertEquals("the pump stopped itself", "delivery stopped", asks(suspended(SuspendWhy.Fault, null)))
        assertEquals("a pause with time left", "take insulin", asks(suspended(SuspendWhy.Person, now.epochSecond + 600)))
    }
}
