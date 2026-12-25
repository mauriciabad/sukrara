// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertRinger
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.NightProfile
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/** *Like an alarm* is asked of the rules in force as the alert rings: the night's at night, the day's by day (SPEC §1 "Night alerts"). */
class NightAlarmTest {
    /** Whether [kind]'s first ring at [hour] (UTC), with a glucose of [mgdl], is like an alarm; null = it didn't ring. */
    private fun alarm(
        settings: AlertSettings,
        hour: Int,
        kind: AlertKind,
        mgdl: Int,
    ): Boolean? =
        runBlocking {
            val now = Instant.parse("2026-12-24T%02d:00:00Z".format(hour))
            val rig = AlertRig(FakeClock(now))
            val rings = mutableListOf<DueRing>()
            val presenter =
                object : AlertPresenter by rig.presenter {
                    override suspend fun prove(due: List<DueRing>): List<Rang> {
                        rings += due
                        return due.map { Rang(Rang.By.SUKRARA, "rang") }
                    }
                }
            rig.store.setSettings(settings)
            val runtime = rig.runtime(presenter = presenter)
            runtime.onState(rig.wearerState(latest = null))
            runtime.process(AlertInput.Reading(AlertReading(now.epochSecond, mgdl, null, null)))
            rings.firstOrNull { it.kind == kind }?.alarm
        }

    private fun settings(
        kind: AlertKind,
        day: Boolean,
        night: Boolean,
        rings: Set<AlertRinger> = emptySet(),
    ): AlertSettings {
        val s = AlertSettings(rings = rings)
        val rule = s.rule(kind).copy(on = true)
        return s
            .withRule(kind, rule.copy(alarm = day))
            .copy(night = NightProfile(on = true, fromMin = 22 * 60, toMin = 7 * 60).withRule(kind, rule.copy(alarm = night)))
    }

    @Test fun anAlarmOnlyAtNight() {
        val s = settings(AlertKind.LOW, day = false, night = true)
        assertEquals(true, alarm(s, 23, AlertKind.LOW, 65))
        assertEquals(false, alarm(s, 12, AlertKind.LOW, 65))
    }

    @Test fun anAlarmOnlyByDay() {
        val s = settings(AlertKind.LOW, day = true, night = false)
        assertEquals(false, alarm(s, 23, AlertKind.LOW, 65))
        assertEquals(true, alarm(s, 12, AlertKind.LOW, 65))
    }

    /** *Alert sources* (SPEC §2) act on the rules in force: a high beside the pump never rings like an alarm, the safety net as she set it. */
    @Test fun alertSourcesAfterTheNightsRules() {
        val both = setOf(AlertRinger.PUMP, AlertRinger.SUKRARA)
        for (night in listOf(true, false)) {
            val high = settings(AlertKind.HIGH, day = !night, night = night, both)
            assertEquals(false, alarm(high, 23, AlertKind.HIGH, 200))
            assertEquals(false, alarm(high, 12, AlertKind.HIGH, 200))
            val veryLow = settings(AlertKind.VERY_LOW, day = !night, night = night, both)
            assertEquals(night, alarm(veryLow, 23, AlertKind.VERY_LOW, 50))
            assertEquals(!night, alarm(veryLow, 12, AlertKind.VERY_LOW, 50))
        }
    }

    /** SPEC §1 "The first night": in the wearer's night, what a follower chose by day and no night here says otherwise. */
    @Test fun aFollowersLowRingsAtNightAsByDay() {
        val day = AlertSettings()
        for (alarm in listOf(true, false)) {
            val mine = day.withRule(AlertKind.LOW, day.rule(AlertKind.LOW).copy(alarm = alarm))
            val theirs = day.turnNight(true)
            assertEquals(alarm, alarm(AlertMirror.effective(mine, theirs), 23, AlertKind.LOW, 65))
            assertEquals(alarm, alarm(AlertMirror.effective(mine, theirs), 12, AlertKind.LOW, 65))
        }
        val silent =
            day
                .withRule(
                    AlertKind.LOW,
                    day.rule(AlertKind.LOW).copy(alarm = true),
                ).withNightRule(AlertKind.LOW) { it.copy(alarm = false) }
        assertEquals(false, alarm(AlertMirror.effective(silent, day.turnNight(true)), 23, AlertKind.LOW, 65))
    }

    /**
     * The rules run before an update is settled (it waits for the follow, and after a restart for the unlock): what an earlier
     * version stored rings in the wearer's night as it did there, and a night made quieter here stays as quiet.
     */
    @Test fun beforeAnUpdateIsSettledTheNightIsAsLoudAsItWas() {
        val day = AlertSettings()
        val theirs = day.turnNight(true)
        val quietDay =
            day
                .withRule(AlertKind.VERY_LOW, day.rule(AlertKind.VERY_LOW).copy(alarm = false))
                .withRule(AlertKind.NO_DATA, day.rule(AlertKind.NO_DATA).copy(on = false))
                .let { it.copy(night = it.night.copy(set = null)) }
        val used = AlertMirror.effective(quietDay, theirs)
        assertEquals(true, alarm(used, 23, AlertKind.VERY_LOW, 50))
        assertEquals(false, alarm(used, 12, AlertKind.VERY_LOW, 50))
        assertEquals(true to false, used.night.rule(AlertKind.NO_DATA).on to used.rule(AlertKind.NO_DATA).on)
        val quietNight =
            day
                .withNightRule(AlertKind.VERY_LOW) { it.copy(alarm = false) }
                .let { it.copy(night = it.night.copy(set = null)) }
        assertEquals(false, alarm(AlertMirror.effective(quietNight, theirs), 23, AlertKind.VERY_LOW, 50))
    }
}
