// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant

/**
 * contracts/alerts/SPEC.md §8 in the Android runtime (the rules themselves: the scenarios `pump-followers.txt`): a
 * follower rings the wearer's pump alarm once on its own notification and clears it, the wearer's phone never does,
 * a restart shows it again silently unless swiped, Mute all holds it, *Stop following* takes it away.
 */
class PumpAlertRuntimeTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()
    private val t0 = rig.clock.now().epochSecond
    private var runtime = rig.runtime()
    private val log get() = rig.presenter.pumpLog

    init {
        runBlocking { rig.store.setSettings(AlertSettings()) }
    }

    private fun at(s: Long) {
        rig.clock.instant = Instant.ofEpochSecond(t0 + s)
    }

    /** The wearer's newest pump event at the clock's now, with [open] alarms. */
    private fun event(vararg open: PumpAlarm) =
        runBlocking { runtime.onPumpAlarms(PumpAlarmsNow(rig.clock.now().epochSecond, 300, open.toList())) }

    private fun follower() = runBlocking { runtime.onState(rig.followerState(rig.reading(120))) }

    private val occlusion = PumpAlarm(AlarmKind.Occlusion, "occlusion", t0 - 600)

    @Test fun `a follower rings the wearer's occlusion once, with the wearer's name, and clears it`() {
        follower()
        event(occlusion)
        at(60)
        event(occlusion)
        assertEquals(listOf("ring pump_blocked"), log)
        assertEquals("Ana", rig.presenter.pumpWho.single())
        at(120)
        event()
        assertEquals(listOf("ring pump_blocked", "clear pump_blocked"), log)
    }

    @Test fun `the wearer's own phone never rings its pump's alarms`() {
        runBlocking { runtime.onState(rig.wearerState(rig.reading(120))) }
        event(occlusion)
        assertEquals(emptyList<String>(), log)
    }

    @Test fun `a restart shows it again without sound, unless it was swiped away`() {
        follower()
        event(occlusion)
        runtime = rig.runtime()
        runBlocking { runtime.start() }
        assertEquals(listOf("ring pump_blocked", "show pump_blocked"), log)
        runBlocking { runtime.pumpSeen(PumpAlertKind.BLOCKED.wire) }
        runtime = rig.runtime()
        runBlocking { runtime.start() }
        follower()
        event(occlusion)
        assertEquals("swiped: nothing more", listOf("ring pump_blocked", "show pump_blocked"), log)
    }

    @Test fun `Mute all holds it and Unmute rings what is still up`() {
        follower()
        runBlocking { runtime.muteAll(30) }
        event(occlusion)
        assertEquals(emptyList<String>(), log)
        at(60)
        runBlocking { runtime.unmuteAll() }
        assertEquals(listOf("ring pump_blocked"), log)
        event(occlusion)
        assertEquals("the same alarm: once", listOf("ring pump_blocked"), log)
    }

    @Test fun `the wearer's pump going away, or Stop following, takes it away`() {
        follower()
        event(occlusion)
        runBlocking { runtime.onPumpAlarms(PumpAlarmsNow.NoPump) }
        assertEquals(listOf("ring pump_blocked", "clear pump_blocked"), log)
    }

    @Test fun `a kind turned off on this phone stays quiet`() {
        runBlocking { rig.store.setSettings(AlertSettings(pump = PumpAlertKind.DEFAULTS - PumpAlertKind.BLOCKED)) }
        runtime = rig.runtime()
        follower()
        event(occlusion)
        assertEquals(emptyList<String>(), log)
    }
}
