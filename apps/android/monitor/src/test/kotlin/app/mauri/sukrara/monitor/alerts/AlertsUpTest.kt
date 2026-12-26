// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertQuietReason
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

/** What an alarm's page over the lock screen hears from the runtime (#368): an alert from its ring until it ends or is answered. */
class AlertsUpTest {
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()
    private val t0 = rig.clock.now().epochSecond
    private val runtime = rig.runtime()

    init {
        runBlocking { rig.store.setSettings(AlertSettings()) }
    }

    private fun reading(
        mgdl: Int,
        s: Long,
    ) = runBlocking {
        rig.clock.instant = Instant.ofEpochSecond(t0 + s)
        runtime.onState(rig.wearerState(latest = rig.reading(mgdl)).copy(monitoringStartedAt = Instant.ofEpochSecond(t0)))
    }

    private fun up() =
        runtime.up.value.alerts
            .map { it.firing.kind }

    @Test fun `an alert that is up says whether it rings like an alarm here`() {
        val settings = AlertSettings().let { it.withRule(AlertKind.HIGH, it.rule(AlertKind.HIGH).copy(alarm = false)) }

        fun up(escalated: Boolean) =
            AlertsUp(
                listOf(AlertsUp.Alert(firingOf(AlertKind.HIGH, 200, t0).copy(escalated = escalated), settings, who = null, relaxedMin = 0)),
            )
        assertEquals(false, up(escalated = false).alarm(AlertKind.HIGH))
        assertEquals("nobody answered it on the wearer's phone", true, up(escalated = true).alarm(AlertKind.HIGH))
        assertNull("not up", up(escalated = false).alarm(AlertKind.LOW))
    }

    @Test fun `up from the ring, with the value of now, until a reading is back in range`() {
        assertEquals(emptyList<AlertKind>(), up())
        reading(65, 0)
        assertEquals(listOf(AlertKind.LOW), up())
        reading(62, 60)
        assertEquals(
            62,
            runtime.up.value.alerts
                .single()
                .firing.reading
                ?.mgdl,
        )
        reading(50, 120)
        assertEquals("one place for the level alerts", listOf(AlertKind.VERY_LOW), up())
        reading(58, 180)
        assertFalse("still low", runtime.up.value.calm)
        reading(110, 240)
        assertEquals(emptyList<AlertKind>(), up())
        assertTrue(runtime.up.value.calm)
    }

    /**
     * The next reading's kind at once, never *Very low* over 62 (#368). A milder one said again for the same moment changes
     * nothing: the rules keep the worse, and so does the page.
     */
    @Test fun `a very low that rises is a low with its first reading`() {
        reading(45, 0)
        assertEquals(listOf(AlertKind.VERY_LOW), up())
        reading(62, 60)
        assertEquals(listOf(AlertKind.LOW), up())
        assertEquals(
            62,
            runtime.up.value.alerts
                .single()
                .firing.reading
                ?.mgdl,
        )
    }

    /** The page would tell somebody still low that it is over. */
    @Test fun `after carbs it is quiet and not calm, told in one go`() {
        reading(50, 0)
        val carbs = Treatment("c", TreatmentKind.Carbs, 15.0, rig.clock.now(), modifiedAt = rig.clock.now(), origin = TreatmentOrigin.Phone)
        runBlocking { runtime.onDoses(AlertRuntime.dosesOf(listOf(carbs))) }
        val now = runtime.up.value
        assertEquals(emptyList<AlertKind>(), up())
        assertEquals(AlertQuietReason.AfterCarbs, now.quiet.single().reason)
        assertFalse(now.calm)
    }

    @Test fun `a mute takes it away and says until when`() {
        reading(65, 0)
        runBlocking { runtime.mute("low", 30) }
        assertEquals(emptyList<AlertKind>(), up())
        val quiet = runtime.up.value.quiet
        assertEquals("low", quiet.single().kind)
        assertEquals("the same as every surface", rig.published.quiet, quiet)
        runBlocking { runtime.unmute("low") }
        assertEquals(listOf(AlertKind.LOW), up())
    }

    @Test fun `one swiped away isn't up until it rings again`() {
        reading(65, 0)
        val id =
            rig.presenter.posts
                .single()
                .id
        runBlocking { runtime.dismissed("low", id) }
        assertEquals(emptyList<AlertKind>(), up())
        reading(64, 300)
        assertEquals(listOf(AlertKind.LOW), up())
    }

    @Test fun `a follower's sensor that ended, until it is swiped away`() {
        val start = rig.clock.now()
        val last = rig.reading(120)
        val state =
            rig.followerState(last).let {
                it.copy(
                    link = it.link!!.copy(source = WearerSource(SourceKind.Sensor.id, "ended", at = start)),
                    sensor = SensorState.PastEnd(start.minusSeconds(60)),
                    monitoringStartedAt = start.minusSeconds(3600),
                )
            }
        runBlocking { runtime.onState(state) }
        assertNull(runtime.up.value.sensorEnded)
        rig.clock.instant = start.plusSeconds(901)
        runBlocking { runtime.tick() }
        assertEquals(
            "Ana",
            runtime.up.value.sensorEnded
                ?.who,
        )
        assertTrue(
            runtime.up.value.alerts
                .isEmpty(),
        )
        runBlocking { runtime.sensorEndedSeen() }
        assertNull(runtime.up.value.sensorEnded)
    }

    /** It may ring as the hub's state comes in, after the last input of the rules. */
    @Test fun `also when it rings with the hub's word instead of the alarm`() {
        val start = rig.clock.now()
        val last = rig.reading(120)

        fun hub(sensor: SensorState) =
            runBlocking {
                val s = rig.followerState(last)
                val said = s.link!!.copy(source = WearerSource(SourceKind.Sensor.id, "ended", at = rig.clock.now()))
                runtime.onState(s.copy(link = said, sensor = sensor, monitoringStartedAt = start.minusSeconds(3600)))
            }
        hub(SensorState.PastEnd(start.minusSeconds(60)))
        rig.clock.instant = start.plusSeconds(901)
        hub(SensorState.PastEnd(start.minusSeconds(60)))
        assertEquals(listOf("ring Ana"), rig.presenter.endedLog)
        assertEquals(
            "Ana",
            runtime.up.value.sensorEnded
                ?.who,
        )
    }
}
