// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.AlertRequirement
import app.mauri.sukrara.core.model.BlockedFeature
import app.mauri.sukrara.core.model.CarState
import app.mauri.sukrara.core.model.ModuleState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.StorageTrouble
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.feature.home.Samples.NOW
import app.mauri.sukrara.feature.home.banners.BannerKind
import app.mauri.sukrara.feature.home.banners.BannerMemory
import app.mauri.sukrara.feature.home.banners.BlockedTaps
import app.mauri.sukrara.feature.home.banners.HistoryPlace
import app.mauri.sukrara.feature.home.banners.HomeBanners
import app.mauri.sukrara.feature.home.banners.HomeEnvironment
import app.mauri.sukrara.feature.home.banners.MainMetric
import app.mauri.sukrara.feature.home.banners.PumpTip
import app.mauri.sukrara.feature.home.banners.SETUP_LATER
import app.mauri.sukrara.feature.home.banners.carTipDue
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.RingSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

class BannerSlotTest {
    private val everything =
        HomeEnvironment(nextSetupStep = "Alerts", backedUp = false, widgetPlaced = false, clinicUploadSet = false)
    private val broken = AlertReadiness(setOf(AlertRequirement.ExactAlarm, AlertRequirement.Notifications))

    private fun pick(
        readiness: AlertReadiness? = AlertReadiness.Ready,
        env: HomeEnvironment = HomeEnvironment(),
        problems: Int = 0,
        memory: BannerMemory = BannerMemory(),
        at: java.time.Instant = NOW,
        stopped: Boolean = false,
        alerting: Boolean = false,
    ) = HomeBanners.pick(readiness, env, stopped, problems, memory, at, alerting = alerting)

    @Test fun `nothing to say shows no banner`() = assertNull(pick())

    @Test fun `an unknown checklist claims nothing`() = assertNull(pick(readiness = null))

    @Test fun `alert reliability comes first and names the checklist's first problem`() {
        assertEquals(BannerKind.AlertsUnreliable, pick(broken, everything, problems = 2))
        assertEquals(AlertRequirement.Notifications, broken.firstProblem)
    }

    @Test fun `a failed alert step is a safety banner that can't be closed and names the step first`() {
        val failed = AlertReadiness(setOf(AlertRequirement.AlertDelivery, AlertRequirement.ExactAlarm), failedSteps = setOf("Alarm"))
        val closed = BannerMemory(mapOf(BannerKind.AlertsUnreliable.name to 1L))
        assertEquals(BannerKind.AlertsUnreliable, pick(failed, everything, memory = closed))
        assertEquals(AlertRequirement.AlertDelivery, failed.firstProblem)
        // not a setup item: Finish setup's permission step doesn't wait for it
        assertEquals(true, AlertReadiness(setOf(AlertRequirement.AlertDelivery)).setupReady)
    }

    @Test fun `monitoring stopped outranks everything, even with a value on screen`() =
        assertEquals(BannerKind.MonitoringStopped, pick(broken, everything, problems = 1, stopped = true))

    @Test fun `blocked pen taps, sensor taps or both show the one taps banner, never dismissed`() {
        listOf(BlockedTaps(pen = true), BlockedTaps(sensor = true), BlockedTaps(pen = true, sensor = true)).forEach { taps ->
            val env = everything.copy(tapsBlocked = taps)
            assertEquals(BannerKind.TapsBlocked, pick(env = env))
            // closing isn't offered, and a stored close (an older build) never hides it
            assertEquals(BannerKind.TapsBlocked, pick(env = env, memory = BannerMemory(mapOf(BannerKind.TapsBlocked.name to 1L))))
            // the safety banners still come first
            assertEquals(BannerKind.DataProblem, pick(env = env, problems = 1))
        }
        assertEquals(BannerKind.FinishSetup, pick(env = everything.copy(tapsBlocked = BlockedTaps())))
    }

    @Test fun `a blocked feature shows after the taps and before the tips, and only one without a switch closes`() {
        val sharing = everything.copy(blocked = listOf(BlockedFeature.BluetoothSharing, BlockedFeature.HealthConnect))
        assertEquals(BannerKind.FeatureBlocked, pick(env = sharing))
        assertEquals(BlockedFeature.BluetoothSharing, sharing.blockedShown(BannerMemory()))
        assertEquals(BannerKind.TapsBlocked, pick(env = sharing.copy(tapsBlocked = BlockedTaps(pen = true))))
        assertEquals(BannerKind.AlertsUnreliable, pick(broken, sharing))
        // Turn off is its way out: a stored close never hides it
        val closedSharing = BannerMemory(mapOf(HomeEnvironment.blockedKey(BlockedFeature.BluetoothSharing) to 1L))
        assertEquals(BannerKind.FeatureBlocked, pick(env = sharing, memory = closedSharing))
        // Bluetooth following has no switch: Not now closes it, for that feature only
        val following = everything.copy(blocked = listOf(BlockedFeature.BluetoothFollowing))
        assertEquals(BannerKind.FeatureBlocked, pick(env = following))
        val closed = BannerMemory().dismissKey(HomeEnvironment.blockedKey(BlockedFeature.BluetoothFollowing), NOW)
        assertEquals(BannerKind.FinishSetup, pick(env = following, memory = closed))
        assertEquals(
            BlockedFeature.HomeNetwork,
            following.copy(blocked = listOf(BlockedFeature.BluetoothFollowing, BlockedFeature.HomeNetwork)).blockedShown(closed),
        )
        // Show closed tips brings it back
        assertEquals(BannerKind.FeatureBlocked, pick(env = following, memory = closed.restoreAll()))
    }

    @Test fun `a phone that can't save comes before the checklist and what is already damaged, never before stopped monitoring`() {
        val env = everything.copy(unsaved = StorageTrouble.Full)
        assertEquals(BannerKind.NotSaving, pick(env = env, problems = 1))
        assertEquals(BannerKind.NotSaving, pick(broken, env, problems = 1))
        assertEquals(BannerKind.MonitoringStopped, pick(broken, env, stopped = true))
        assertEquals("it goes by itself", BannerKind.DataProblem, pick(env = env.copy(unsaved = null), problems = 1))
    }

    @Test fun `an earlier history that stays is said before the full phone behind it`() {
        val env = everything.copy(changeUnfinished = true, unsaved = StorageTrouble.Full)
        assertEquals(BannerKind.EarlierHistory, pick(broken, env, problems = 1))
        assertEquals(BannerKind.MonitoringStopped, pick(broken, env, stopped = true))
        assertEquals("it goes by itself", BannerKind.NotSaving, pick(env = env.copy(changeUnfinished = false)))
    }

    @Test fun `damaged data comes before finish setup`() =
        assertEquals(BannerKind.DataProblem, pick(env = everything, problems = 1))

    @Test fun `safety banners can't be dismissed`() {
        BannerKind.entries.filter { it.safety }.forEach { kind ->
            val failed = runCatching { BannerMemory().dismiss(kind, NOW) }.isFailure
            assertEquals("$kind dismissible", true, failed)
        }
    }

    @Test fun `finish setup later hides it for a day, then it comes back`() {
        val env = HomeEnvironment(nextSetupStep = "Alerts", backedUp = false)
        val later = BannerMemory().dismiss(BannerKind.FinishSetup, NOW)
        assertEquals(BannerKind.NotBackedUp, pick(env = env, memory = later, at = NOW.plus(Duration.ofHours(23))))
        assertEquals(BannerKind.FinishSetup, pick(env = env, memory = later, at = NOW.plus(SETUP_LATER).plusSeconds(1)))
    }

    @Test fun `a dismissed nudge stays dismissed and the next one takes the slot`() {
        val env = HomeEnvironment(backedUp = false, widgetPlaced = false)
        val memory = BannerMemory().dismiss(BannerKind.NotBackedUp, NOW)
        assertEquals(BannerKind.AddWidget, pick(env = env, memory = memory, at = NOW.plus(Duration.ofDays(30))))
    }

    @Test fun `a closed restart card stays closed for that state and build, and comes back with a new build`() {
        val env = HomeEnvironment(backedUp = false, systemUiRestart = ModuleState.Restart, build = 7)
        assertEquals(BannerKind.RestartSystemUi, pick(env = env))
        val memory = BannerMemory().dismissKey(env.restartKey!!, NOW)
        assertEquals(BannerKind.NotBackedUp, pick(env = env, memory = memory))
        assertEquals(BannerKind.RestartSystemUi, pick(env = env.copy(build = 8), memory = memory))
        assertEquals(BannerKind.RestartSystemUi, pick(env = env.copy(systemUiRestart = ModuleState.Update), memory = memory))
        assertEquals(BannerKind.NotBackedUp, pick(env = env.copy(systemUiRestart = null), memory = memory))
        assertEquals(1, memory.closed)
        assertEquals(BannerKind.RestartSystemUi, pick(env = env, memory = memory.restore(BannerKind.RestartSystemUi)))
    }

    @Test fun `a stalled LibreView upload shows until closed, for that stall only, below blocked features`() {
        val env = HomeEnvironment(backedUp = false, clinicBehind = NOW.minus(Duration.ofHours(3)))
        assertEquals(BannerKind.ClinicUploadBehind, pick(env = env))
        assertEquals(BannerKind.FeatureBlocked, pick(env = env.copy(blocked = listOf(BlockedFeature.HealthConnect))))
        val memory = BannerMemory().dismissKey(env.behindKey!!, NOW)
        assertEquals(BannerKind.NotBackedUp, pick(env = env, memory = memory))
        // a later stall shows again; Undo brings this one back
        assertEquals(BannerKind.ClinicUploadBehind, pick(env = env.copy(clinicBehind = NOW.minus(Duration.ofHours(2))), memory = memory))
        assertEquals(BannerKind.ClinicUploadBehind, pick(env = env, memory = memory.restore(BannerKind.ClinicUploadBehind)))
        assertEquals(BannerKind.NotBackedUp, pick(env = env.copy(clinicBehind = null)))
    }

    @Test fun `earlier glucose that waits is said once, below what is wrong, and again only when more of it comes`() {
        val until = NOW.minus(Duration.ofHours(9))
        val env = HomeEnvironment(backedUp = false, earlierWaits = until)
        assertEquals(BannerKind.EarlierGlucoseWaits, pick(env = env))
        assertEquals(BannerKind.ClinicUploadBehind, pick(env = env.copy(clinicBehind = NOW.minus(Duration.ofHours(3)))))
        assertEquals(BannerKind.NotBackedUp, pick(env = env, alerting = true))
        // where her alarms ring comes first
        assertEquals(BannerKind.AlertSources, pick(env = env.copy(alertSourcesAsk = true)))
        val memory = BannerMemory().dismissKey(env.waitsKey!!, NOW)
        assertEquals(BannerKind.NotBackedUp, pick(env = env, memory = memory))
        // what is left once some was sent was there then; later hours are news, and Undo brings these back
        assertEquals(BannerKind.NotBackedUp, pick(env = env.copy(earlierWaits = until.minus(Duration.ofDays(2))), memory = memory))
        assertEquals(BannerKind.EarlierGlucoseWaits, pick(env = env.copy(earlierWaits = NOW), memory = memory))
        assertEquals(BannerKind.EarlierGlucoseWaits, pick(env = env, memory = memory.restore(BannerKind.EarlierGlucoseWaits)))
        assertEquals(BannerKind.NotBackedUp, pick(env = env.copy(earlierWaits = null)))
    }

    @Test fun `the Libre app stopped after a LibreView sign-in shows above a stalled upload, until closed, for that stop only`() {
        val stop = NOW.minus(Duration.ofMinutes(12))
        val env = HomeEnvironment(backedUp = false, clinicBehind = NOW.minus(Duration.ofHours(3)), libreAppStopped = stop)
        assertEquals(BannerKind.LibreAppStopped, pick(env = env))
        assertEquals(BannerKind.FeatureBlocked, pick(env = env.copy(blocked = listOf(BlockedFeature.HealthConnect))))
        val memory = BannerMemory().dismissKey(env.stoppedKey!!, NOW)
        assertEquals(BannerKind.ClinicUploadBehind, pick(env = env, memory = memory))
        // another stop shows again; sent again (no stop): gone
        assertEquals(BannerKind.LibreAppStopped, pick(env = env.copy(libreAppStopped = NOW), memory = memory))
        assertEquals(BannerKind.ClinicUploadBehind, pick(env = env.copy(libreAppStopped = null)))
    }

    @Test fun `CareLink alone with MiniMed Mobile here offers its notification until closed, and Show closed tips brings it back`() {
        val env = HomeEnvironment(miniMedMobileUnread = true)
        assertEquals(BannerKind.ReadMiniMedMobile, pick(env = env))
        // below the tips that fix something, above none of them
        assertEquals(BannerKind.NotBackedUp, pick(env = env.copy(backedUp = false)))
        val closed = BannerMemory().dismiss(BannerKind.ReadMiniMedMobile, NOW)
        assertNull(pick(env = env, memory = closed))
        assertEquals(1, closed.closed)
        assertEquals(BannerKind.ReadMiniMedMobile, pick(env = env, memory = closed.restoreAll()))
        assertNull(pick(env = HomeEnvironment(miniMedMobileUnread = false)))
    }

    @Test fun `the glucose in the car is offered after a drive, last of all, until closed or used`() {
        val home = CarState(everConnected = true)
        assertTrue(carTipDue(home, on = false))
        assertFalse("never in a car", carTipDue(home.copy(connected = true), on = false))
        assertFalse("never before a car", carTipDue(CarState(), on = false))
        assertFalse(carTipDue(home, on = true))
        assertFalse(carTipDue(home.copy(installed = false), on = false))
        val env = HomeEnvironment(carTip = true)
        assertEquals(BannerKind.AndroidAuto, pick(env = env))
        assertEquals("the lowest tip", BannerKind.ReadMiniMedMobile, pick(env = env.copy(miniMedMobileUnread = true)))
        assertNull(HomeBanners.pick(null, env, false, 0, BannerMemory(), NOW, alerting = true))
        val closed = BannerMemory().dismiss(BannerKind.AndroidAuto, NOW)
        assertNull(pick(env = env, memory = closed))
        assertEquals(1, closed.closed)
        assertEquals(BannerKind.AndroidAuto, pick(env = env, memory = closed.restoreAll()))
        // who had it on and turned it off isn't asked, and nothing counts as a tip they closed
        val used = BannerMemory().dismissKeys(listOf(HomeEnvironment.CAR_USED), NOW)
        assertNull(pick(env = env, memory = used))
        assertEquals(0, used.closed)
    }

    @Test fun `an update that lost the pump asks for it until it is answered, below the safety notices`() {
        val env = HomeEnvironment(choosePump = PumpTip(PumpSystem.Omnipod5), alertSourcesAsk = true, nextSetupStep = "Infusion sets")
        assertEquals(BannerKind.ChoosePump, pick(env = env))
        assertEquals(BannerKind.AlertsUnreliable, pick(readiness = broken, env = env))
        assertEquals(BannerKind.MonitoringStopped, pick(env = env, stopped = true))
        // it can't be closed: *No pump* is the way out
        assertEquals(BannerKind.ChoosePump, pick(env = env, memory = BannerMemory().dismiss(BannerKind.ChoosePump, NOW)))
        assertEquals(BannerKind.FinishSetup, pick(env = env.copy(choosePump = null)))
    }

    @Test fun `a pump linked after setup asks once where the alarms ring, until answered or closed for good`() {
        val env = HomeEnvironment(alertSourcesAsk = true, backedUp = false)
        // above the other tips (until she chooses, up to three things ring for one low), below finishing setup
        assertEquals(BannerKind.AlertSources, pick(env = env))
        assertEquals(BannerKind.FinishSetup, pick(env = env.copy(nextSetupStep = "Alerts")))
        assertEquals(BannerKind.AlertsUnreliable, pick(readiness = broken, env = env))
        // answered (Settings › Alerts › Alert sources): gone
        assertEquals(BannerKind.NotBackedUp, pick(env = env.copy(alertSourcesAsk = false)))
        // closed: for good, also days later; Show closed tips brings it back while still unanswered
        val closed = BannerMemory().dismiss(BannerKind.AlertSources, NOW)
        assertEquals(BannerKind.NotBackedUp, pick(env = env, memory = closed))
        assertEquals(BannerKind.NotBackedUp, pick(env = env, memory = closed, at = NOW.plus(Duration.ofDays(30))))
        assertEquals(1, closed.closed)
        assertEquals(BannerKind.AlertSources, pick(env = env, memory = closed.restore(BannerKind.AlertSources)))
        assertEquals(BannerKind.AlertSources, pick(env = env, memory = closed.restoreAll()))
    }

    @Test fun `the history tip shows while the main metric lacks readings, above the other tips, until closed or filled`() {
        val env = HomeEnvironment(historyPlace = HistoryPlace.CareLink, backedUp = false, widgetPlaced = false)

        fun pick(
            env: HomeEnvironment,
            short: Boolean = true,
            alerting: Boolean = false,
            memory: BannerMemory = BannerMemory(),
        ) = HomeBanners.pick(AlertReadiness.Ready, env, false, 0, memory, NOW, alerting = alerting, metricShort = short)
        assertEquals(BannerKind.BringBackHistory, pick(env))
        // the metric has its data (imported, or two days of readings): gone by itself
        assertEquals(BannerKind.NotBackedUp, pick(env, short = false))
        // nothing to bring back from (a sensor read here, someone else's glucose): never
        assertEquals(BannerKind.NotBackedUp, pick(env.copy(historyPlace = null)))
        // an alert under way: it waits
        assertEquals(BannerKind.NotBackedUp, pick(env, alerting = true))
        // below what fixes something and setup's next step
        assertEquals(BannerKind.FinishSetup, pick(env.copy(nextSetupStep = "Alerts")))
        val closed = BannerMemory().dismiss(BannerKind.BringBackHistory, NOW)
        assertEquals(BannerKind.NotBackedUp, pick(env, memory = closed))
        assertEquals(1, closed.closed)
        assertEquals(BannerKind.BringBackHistory, pick(env, memory = closed.restore(BannerKind.BringBackHistory)))
        assertEquals(BannerKind.BringBackHistory, pick(env, memory = closed.restoreAll()))
    }

    /**
     * The main metric is short as the card decides it (the MiniMed report, 2026-12-13: 40 h of 5-minute readings showed
     * only *No recent treatment*'s ring): time covered, so a 5-minute source counts like a 1-minute one.
     */
    @Test fun `the main metric is short under 42 h of a week, at 5 and 1 minute alike`() {
        fun hours(
            h: Int,
            stepS: Long,
        ) = (h * 3600L / stepS downTo 0).map { i -> Reading(NOW.minusSeconds(i * stepS), 120, null, SourceId.MiniMed) }
        val week = GraphConfig()
        assertEquals(true, MainMetric.short(hours(40, 300), week, NOW))
        assertEquals(true, MainMetric.short(hours(40, 60), week, NOW))
        assertEquals(false, MainMetric.short(hours(43, 300), week, NOW))
        assertEquals(false, MainMetric.short(hours(43, 60), week, NOW))
        // a one-day main metric has its data; none shown: nothing to fill
        val day = week.copy(slots = listOf(RingSpec(86_400L)) + GraphConfig.DEFAULT_SLOTS.drop(1))
        assertEquals(false, MainMetric.short(hours(40, 300), day, NOW))
        assertEquals(false, MainMetric.short(emptyList(), week.copy(appMetrics = 0), NOW))
    }

    @Test fun `Undo and Show closed tips bring closed tips back`() {
        val env = HomeEnvironment(backedUp = false, widgetPlaced = false)
        val two = BannerMemory().dismiss(BannerKind.NotBackedUp, NOW).dismiss(BannerKind.AddWidget, NOW)
        assertEquals(2, two.closed)
        assertEquals(null, pick(env = env, memory = two))
        assertEquals(BannerKind.AddWidget, pick(env = env, memory = two.restore(BannerKind.AddWidget)))
        assertEquals(BannerKind.NotBackedUp, pick(env = env, memory = two.restoreAll()))
        assertEquals(0, two.restoreAll().closed)
        // a kind this build no longer has isn't counted
        assertEquals(0, BannerMemory(mapOf("Gone" to 1L)).closed)
    }

    @Test fun `the updates suggestion comes after finish setup and before the other tips, and stays closed`() {
        val env = everything.copy(updateChecksOff = true)
        assertEquals(BannerKind.FinishSetup, pick(env = env))
        val noSetup = env.copy(nextSetupStep = null)
        assertEquals(BannerKind.TurnOnUpdates, pick(env = noSetup))
        // on, or no updater in this build (Google Play: null): never
        assertEquals(BannerKind.NotBackedUp, pick(env = noSetup.copy(updateChecksOff = false)))
        assertEquals(BannerKind.NotBackedUp, pick(env = noSetup.copy(updateChecksOff = null)))
        // Not now: closed for good (no day like Finish setup's Later), counted among the closed tips
        val closed = BannerMemory().dismiss(BannerKind.TurnOnUpdates, NOW)
        assertEquals(BannerKind.NotBackedUp, pick(env = noSetup, memory = closed, at = NOW.plus(Duration.ofDays(365))))
        assertEquals(1, closed.closed)
        assertEquals(BannerKind.TurnOnUpdates, pick(env = noSetup, memory = closed.restoreAll()))
    }
}
