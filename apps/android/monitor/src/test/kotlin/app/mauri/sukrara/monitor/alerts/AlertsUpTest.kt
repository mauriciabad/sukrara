// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
        reading(110, 180)
        assertEquals(emptyList<AlertKind>(), up())
    }

    @Test fun `a mute takes it away and says until when`() {
        reading(65, 0)
        runBlocking { runtime.mute("low", 30) }
        assertEquals(emptyList<AlertKind>(), up())
        assertEquals(
            "low",
            rig.published.quiet
                .single()
                .kind,
        )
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
}
