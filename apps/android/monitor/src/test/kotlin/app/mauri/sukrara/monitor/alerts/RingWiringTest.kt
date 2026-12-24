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
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.GlucoseAlert
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Every notification that rings is watched, on the channel it rings on, and none that shows without sound (#372). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class RingWiringTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)

    /** The channels whose choices were read right before a post, and how many notifications were up then. */
    private val read = mutableListOf<Pair<String, Int>>()
    private val sounds = FakeRingPhone()
    private val phone =
        object : RingPhone by sounds {
            override fun facts(
                channelId: String,
                kind: AlertKind,
                alarm: Boolean,
            ): RingFacts {
                read += channelId to nm.activeNotifications.count { !it.notification.isGroupSummary() }
                return sounds.facts(channelId, kind, alarm)
            }
        }
    private val notifier = AlertNotifier(ctx, RingProof(phone, clock = { 0 }))
    private val settings =
        AlertSettings().let { it.withRule(AlertKind.LOW, it.rule(AlertKind.LOW).copy(on = true, alarm = true)) }
    private val low = Firing(AlertKind.LOW, "e", 1, AlertReading(1_000, 62, -2.5), 70.0, 1_000)
    private val lowChannel get() = AlertChannels.id(ctx, AlertKind.LOW, alarm = true)

    private fun Notification.isGroupSummary() = flags and Notification.FLAG_GROUP_SUMMARY != 0

    @Before fun setUp() {
        ctx.applicationInfo.icon = android.R.drawable.star_on
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        AlertChannels.ensure(ctx)
    }

    private fun reads(post: () -> Unit): List<String> {
        nm.cancelAll()
        read.clear()
        post()
        assertEquals("read before the post", emptyList<Int>(), read.map { it.second }.filter { it != 0 })
        return read.map { it.first }
    }

    @Test fun `each ring is watched on its own channel`() {
        assertEquals(listOf(lowChannel), reads { notifier.show(low, settings, silent = false, who = null, relaxedMin = 0) })
        assertEquals(listOf(lowChannel), reads { notifier.showPlain(low, settings, silent = false, who = null) })
        assertEquals(listOf(Channels.STATUS), reads { notifier.showProblem(AlertGroup.LEVEL, AlertKind.LOW, silent = false) })
        assertEquals(listOf(lowChannel), reads { notifier.showTest(AlertKind.LOW, settings) })
        val occlusion = PumpAlarm(AlarmKind.Occlusion, "occlusion", 1_000)
        assertEquals(
            listOf(Channels.ALERT_PUMP),
            reads { notifier.showPump(PumpAlertKind.entries.first(), occlusion, who = null, silent = false) },
        )
        assertEquals(
            listOf(AlertChannels.id(ctx, AlertKind.NO_DATA, alarm = true)),
            reads { notifier.showSensorEnded(who = null, sure = true, alarm = true, silent = false) },
        )
    }

    @Test fun `what shows without sound isn't, nor the checklist's test of the unlocked phone`() {
        val quiet =
            reads {
                notifier.show(low, settings, silent = true, who = null, relaxedMin = 0)
                notifier.showPlain(low, settings, silent = true, who = null)
                notifier.showSensorEnded(who = null, sure = true, alarm = null, silent = false)
                notifier.showTest(AlertKind.LOW, settings, ownSound = false)
            }
        assertEquals(emptyList<String>(), quiet)
    }

    @Test fun `the glucose notification's ring is watched, and one under a louder ring isn't`() {
        val presenter =
            GlucoseAlertPresenter(
                notifier,
                object : GlucoseAlertSink {
                    override fun alert(
                        alert: GlucoseAlert?,
                        how: GlucoseAlertSink.Post,
                    ) = Unit

                    override fun showing() = true
                },
                watch = { false },
                canFullScreen = { false },
                onPage = { false },
                later = { _, _ -> },
            )
        val falling = Firing(AlertKind.FALLING_FAST, "f", 1, AlertReading(1_000, 62, -2.5), 2.0, 1_000)
        val rings =
            reads {
                presenter.show(low, settings, silent = false, who = null, relaxedMin = 0, now = 1_000)
                presenter.show(falling, settings, silent = false, who = null, relaxedMin = 0, now = 1_000)
            }
        assertEquals(listOf(lowChannel), rings)
    }

    /** The pump's occlusion is over as it reports that it stopped: one pass takes the one away and rings the other. */
    @Test fun `what goes takes only its own ring along`() {
        val kinds = listOf(PumpAlertKind.STOPPED, PumpAlertKind.BLOCKED)
        var now = 0L
        val proof = RingProof(sounds, clock = { now })
        val notifier = AlertNotifier(ctx, proof)
        notifier.showPump(kinds[0], PumpAlarm(AlarmKind.DeliveryStopped, "stopped", 1_000), who = null, silent = false)
        now += 5
        notifier.clearPump(kinds[1])
        assertEquals(true, proof.asked(AlertKind.NO_DATA))
        // no data rings as Sensor ended goes: a new sensor that nobody said is on
        now += 60_000
        val noData = Firing(AlertKind.NO_DATA, "n", 1, null, 0.0, 1_000)
        notifier.show(noData, settings, silent = false, who = null, relaxedMin = 0)
        now += 5
        notifier.clearSensorEnded()
        assertEquals(true, proof.asked(AlertKind.NO_DATA))
        notifier.clear(AlertGroup.NO_DATA)
        now += 5
        assertEquals("it went itself", false, proof.asked(AlertKind.NO_DATA))
    }

    @Test fun `clearing or muting an alert stops Sukrara's own sound`() =
        runTest {
            val due = DueRing(AlertGroup.LEVEL.wire, AlertKind.LOW, alarm = true, posted = false)
            notifier.prove(listOf(due))
            assertEquals(true, sounds.sounding)
            notifier.clear(AlertGroup.LEVEL)
            assertEquals(false, sounds.sounding)
            notifier.prove(listOf(due))
            notifier.showMuted(AlertGroup.LEVEL, AlertKind.LOW.side, AlertKind.LOW, until = 5_000, settings, now = 1_000)
            assertEquals(false, sounds.sounding)
        }
}
