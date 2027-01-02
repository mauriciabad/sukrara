// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.auto

import android.app.Application
import android.graphics.Bitmap
import app.mauri.sukrara.car.CarFacts
import app.mauri.sukrara.car.CarScene
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingTrend
import app.mauri.sukrara.core.model.SensorAction
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.StopReason
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.TrendFrom
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.RoundedFont
import app.mauri.sukrara.graph.stats.toPoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReadingPaneTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val now = Instant.ofEpochSecond(1_766_745_000)
    private val reading = Reading(now, 117, null, SourceId.Libre3, ReadingTrend(-1.3, -1, TrendFrom.Readings, null))

    private fun scene(r: Reading = reading): CarScene {
        val recent =
            (180 downTo 1).map { r.copy(t = r.t.minusSeconds(it * 60L), mgdl = 128 + (18 * kotlin.math.sin(it * 0.06)).toInt()) } + r
        val g =
            GlucoseState.Initial.copy(
                spec = SourceSpec.YourSensor,
                monitoringStartedAt = r.t,
                source = SourceStatus.Live(r.t),
                service = ServiceState.Running,
                latest = r,
                recent = recent,
            )
        return CarScene(CarChoices(), true, CarFacts(), g)
    }

    @Before fun init() = RoundedFont.init(app)

    @Test fun aColdStartHasNoMissingReadingMessageOrOldValue() {
        for (api in 5..7) {
            val template = loadingTemplate(api)
            assertTrue(template.pane.isLoading)
            assertTrue(template.pane.rows.isEmpty())
            assertNull(template.pane.image)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun onlyStartupCanWaitForAConnectionAndItHasOneDeadline() =
        runTest {
            val first = FirstFrame()
            val base = scene()
            val disconnected = base.copy(connected = false)
            var timeouts = 0
            assertTrue(first.loading)
            first.start(this) { timeouts++ }
            assertTrue(first.pending(disconnected))
            assertTrue(first.pending(base.copy(glucose = GlucoseState.Initial)))
            assertFalse(first.pending(disconnected.copy(choices = CarChoices(screen = false))))
            assertFalse(first.pending(base.copy(glucose = base.glucose.copy(latest = null))))
            advanceTimeBy(3001)
            assertTrue(first.pending(disconnected))
            assertFalse(first.pending(base))
            first.finish()
            assertFalse(first.pending(disconnected))
            assertNull(disconnected.toPane(app, now).image)
            advanceTimeBy(6000)
            assertEquals(0, timeouts)
            first.start(this) { timeouts++ }
            advanceTimeBy(5001)
            assertEquals(1, timeouts)
            assertFalse(first.loading)
            assertTrue(first.delayed)
            assertTrue(first.pending(disconnected))
            assertTrue(first.pending(base.copy(glucose = base.glucose.copy(service = ServiceState.NotRunning))))
            assertFalse(first.pending(base))
            first.finish()
            assertFalse(first.delayed)
            assertFalse(first.pending(disconnected))
        }

    @Test fun restoredSourceCanArriveBeforeMonitoringButConfirmedStatesNeverWait() {
        val first = FirstFrame()
        val base = scene()

        fun pending(g: GlucoseState) = first.pending(base.copy(glucose = g))
        val restored = base.glucose.copy(service = ServiceState.NotRunning, source = SourceStatus.NotStarted)
        val starting = restored.copy(service = ServiceState.Running)
        assertTrue(pending(restored))
        assertTrue(pending(starting))
        assertTrue(pending(starting.copy(source = SourceStatus.Connecting, latest = null)))
        assertFalse(pending(base.glucose))
        assertFalse(pending(restored.copy(service = ServiceState.Stopped(StopReason.StartDenied))))
        assertFalse(pending(restored.copy(monitoringStartedAt = null)))
        assertFalse(pending(starting.copy(sensor = SensorState.WarmingUp(now.plusSeconds(60)))))
        assertFalse(pending(starting.copy(sensor = SensorState.Ended)))
        assertFalse(pending(starting.copy(sensor = SensorState.ActionNeeded(SensorAction.PairAgain))))
        assertFalse(pending(starting.copy(sensor = SensorState.CoreMissing)))
        assertFalse(pending(starting.copy(sensor = SensorState.BluetoothOff, source = SourceStatus.Connecting, latest = null)))
        assertFalse(pending(starting.copy(source = SourceStatus.Interrupted(now))))
        val stream = starting.copy(spec = SourceSpec.TheirSukrara, link = LinkState(null, now, active = true))
        assertFalse(pending(stream))
        assertFalse(pending(restored.copy(spec = stream.spec, link = LinkState(null, now, revoked = true))))
        first.finish()
        assertFalse(pending(restored))
        assertFalse(pending(starting))
    }

    @Test fun ageChangesBeforeTheNextReadingOnlyWhenShowingMetrics() {
        val at = now.minusSeconds(54)
        val dose = Treatment("rapid", TreatmentKind.RapidInsulin, 4.0, at, modifiedAt = at, origin = TreatmentOrigin.Phone)
        val base = scene()
        val withDose = base.copy(treatments = listOf(dose))
        assertEquals(now.epochSecond + 6, withDose.toPane(app, now).untilS)
        val normal = base.toPane(app, now).untilS
        assertEquals(normal, withDose.copy(choices = base.choices.copy(large = true)).toPane(app, now).untilS)
        assertEquals(normal, withDose.copy(config = GraphConfig(lastOn = false)).toPane(app, now).untilS)
    }

    @Test fun noMusicNoAccessAndRepeatedRefreshes() {
        val base = scene()
        assertTrue(base.choices.screen)
        assertFalse(base.choices.on)
        for (i in 0..8) {
            val pane = scene(reading.copy(mgdl = 117 + i)).toPane(app, now)
            val template = pane.template("Glucose", api = 5 + i % 3)
            val row = template.pane.rows.single()
            assertEquals("Glucose", row.title.toString())
            assertTrue(
                row.texts
                    .single()
                    .toString()
                    .contains("${117 + i} mg/dL ↘"),
            )
            assertTrue(pane.text.contains(":"))
            assertNotNull(template.pane.image)
        }
    }

    @Test fun noValueWhenDisabledDisconnectedOrSourceMissing() {
        val base = scene()
        val g = base.glucose
        for (s in listOf(
            base.copy(choices = CarChoices(screen = false, on = true)),
            base.copy(connected = false),
            base.copy(glucose = g.copy(service = ServiceState.NotRunning)),
            base.copy(glucose = g.copy(latest = null)),
            base.copy(glucose = g.copy(spec = null)),
            base.copy(glucose = g.copy(monitoringStartedAt = null)),
            base.copy(glucose = g.copy(startedAnew = true, monitoringStartedAt = now.plusSeconds(5))),
            scene(reading.copy(source = SourceId.Relay)),
            scene(reading.copy(source = SourceId.Imported.first())),
            base.copy(glucose = g.copy(source = SourceStatus.NotStarted)),
            base.copy(glucose = g.copy(sensorOf = SourceSpec.TheirSukrara)),
            base.copy(glucose = g.copy(recent = emptyList())),
            base.copy(glucose = g.copy(sensor = SensorState.WarmingUp(now.plusSeconds(600)))),
            base.copy(glucose = g.copy(sensor = SensorState.Ended)),
            scene(reading.copy(t = now.plusSeconds(1))),
        )) {
            val p = s.toPane(app, now)
            assertFalse("unexpected value with ${s.glucose.sensor}", p.text.contains("117"))
            assertNull(p.image)
            assertNull(p.template("Glucose").pane.image)
        }
    }

    @Test fun followRevokedOrAwaitingPermission() {
        val stream = scene(reading.copy(source = SourceId.Relay))
        val active = LinkState(null, now, active = true)
        val g = stream.glucose.copy(spec = SourceSpec.TheirSukrara, link = active, source = SourceStatus.NotStarted)
        assertNotNull(stream.copy(glucose = g).toPane(app, now).image)
        for (link in listOf(null, active.copy(revoked = true), active.copy(active = false))) {
            val p = stream.copy(glucose = g.copy(link = link)).toPane(app, now)
            assertNull(p.image)
            assertFalse(p.text.contains("117"))
        }
    }

    @Test fun oldByTheSensorClockIncludingSlowerSources() {
        for (r in listOf(reading, reading.copy(every = 300))) {
            val s = scene(r)
            val last = checkNotNull(r.toPoint().staleS)
            val fresh = s.toPane(app, now)
            assertFalse(fresh.validAt(now.epochSecond - 1))
            val late = s.toPane(app, now.plusSeconds(last))
            assertTrue(late.text.contains("117"))
            assertFalse(late.validAt(now.epochSecond + last + 1))
            for (age in listOf(last + 1, 1201L)) {
                val p = s.toPane(app, now.plusSeconds(age))
                assertNull(p.image)
                assertFalse(p.text.contains("117"))
                assertFalse(p.text.contains("↘"))
            }
        }
    }

    @Test
    @Config(qualifiers = "es-rES")
    fun spanishNumberAndCard() {
        val s = scene().copy(config = GraphConfig(unit = GlucoseUnit.MMOL))
        val card = s.toPane(app, now)
        val large = s.copy(choices = s.choices.copy(large = true)).toPane(app, now)
        assertEquals(card.text, large.text)
        assertTrue(card.text, card.text.contains("6,5 mmol/L"))
        assertFalse(checkNotNull(card.image).sameAs(large.image))
        for ((key, pane) in mapOf("card" to card, "large" to large)) {
            val out = File("build/outputs/auto/$key.png")
            out.parentFile.mkdirs()
            out.outputStream().use { checkNotNull(pane.image).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
