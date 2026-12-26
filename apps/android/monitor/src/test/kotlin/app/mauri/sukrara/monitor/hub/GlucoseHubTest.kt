// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.hub

import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.HeardClock
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.NotMonitoringReason
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.TestDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class GlucoseHubTest {
    private val clock = FakeClock()
    private val repo = InMemoryReadingsRepository()
    private val record = InMemoryStateStore(MonitorRecord())
    private val role = MutableStateFlow<SourceSpec?>(SourceSpec.YourSensor)

    private class FakeSource : ReadingSource {
        val emitted = MutableSharedFlow<List<Reading>>()
        override val readings = emitted
        override val sensor = MutableStateFlow<SensorState>(SensorState.Active(null))
        override val status = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)
        var bluetoothOn = 0
        var bluetoothOff = 0

        override fun onBluetoothOn() {
            bluetoothOn++
        }

        override fun onBluetoothOff() {
            bluetoothOff++
        }
    }

    private fun reading(
        mgdl: Int,
        agoMin: Long = 0,
        source: SourceId = SourceId.Libre3,
    ) = Reading(clock.now() - Duration.ofMinutes(agoMin), mgdl, 0.5, source)

    private fun TestScope.hub(clock: Clock = this@GlucoseHubTest.clock): GlucoseHubImpl {
        val dispatchers = TestDispatchers(StandardTestDispatcher(testScheduler))
        return GlucoseHubImpl(
            CoroutineScope(backgroundScope.coroutineContext + dispatchers.dispatcher),
            dispatchers,
            clock,
            repo,
            record,
            role,
        ).also { it.start() }
    }

    @Test
    fun `not monitoring until the first reading, then monitoring from then on`() =
        runTest {
            val hub = hub()
            val source = FakeSource()
            runCurrent()
            assertEquals(NotMonitoringReason.NoSensorYet, hub.state.value.notMonitoring)
            assertNull(hub.state.value.monitoringStartedAt)

            backgroundScope.launch { hub.attach(source) }
            runCurrent()
            source.emitted.emit(listOf(reading(120)))
            runCurrent()

            assertNull(hub.state.value.notMonitoring)
            assertEquals(clock.now(), hub.state.value.monitoringStartedAt)
            assertEquals(
                120,
                hub.state.value.latest
                    ?.mgdl,
            )
            assertEquals(clock.now().toEpochMilli(), record.data.first().startedAtEpochMs)
        }

    /** #315: the high alert goes on; only the pill that asks for insulin goes, and comes back by itself. */
    @Test
    fun `no Take insulin while a pump is used that nothing is heard of`() =
        runTest {
            val hub = hub()
            val take = CardStatus.Needed(lowSide = false)

            fun status() = hub.state.value.alerts.status
            hub.setAlerts(AlertUiState(firingKinds = setOf("high"), status = take))
            assertEquals(take, status())
            hub.setPumpUnheard(true)
            assertEquals(CardStatus.None, status())
            assertEquals(setOf("high"), hub.state.value.alerts.firingKinds)
            for (other in listOf(CardStatus.Needed(lowSide = true), CardStatus.Paused(lowSide = false, until = 9))) {
                hub.setAlerts(AlertUiState(status = other))
                assertEquals(other, status())
            }
            hub.setAlerts(AlertUiState(status = take))
            assertEquals(CardStatus.None, status())
            hub.setPumpUnheard(false)
            assertEquals(take, status())
        }

    @Test
    fun `a follow kept behind another source lends it neither its link nor its name (Appendix G finding 3)`() =
        runTest {
            role.value = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
            val hub = hub()
            runCurrent()
            hub.setLink(LinkState("Ana", clock.now(), revoked = true))
            runCurrent()
            assertNull(hub.state.value.link)
            assertNull(hub.state.value.name)

            hub.setName(SourceKind.LibreLinkUp, "Leo")
            runCurrent()
            assertEquals("Leo", hub.state.value.name)

            // back to the stream: its link and its wearer's name, never LibreLinkUp's person
            role.value = SourceSpec.TheirSukrara
            runCurrent()
            assertEquals(
                "Ana",
                hub.state.value.link
                    ?.wearerName,
            )
            assertEquals("Ana", hub.state.value.name)

            // a source that names no one: no name at all
            role.value = SourceSpec(Person.Theirs, SourceKind.Nightscout)
            runCurrent()
            assertNull(hub.state.value.link)
            assertNull(hub.state.value.name)
        }

    @Test
    fun `no role means setup incomplete`() =
        runTest {
            role.value = null
            val hub = hub()
            runCurrent()
            assertEquals(NotMonitoringReason.SetupIncomplete, hub.state.value.notMonitoring)
        }

    @Test
    fun `readings are persisted and loaded back from the store`() =
        runTest {
            repo.upsert(listOf(reading(100, agoMin = 3)))
            val hub = hub()
            runCurrent()
            assertEquals(
                100,
                hub.state.value.latest
                    ?.mgdl,
            )

            val source = FakeSource()
            backgroundScope.launch { hub.attach(source) }
            runCurrent()
            source.emitted.emit(listOf(reading(110)))
            runCurrent()
            assertEquals(listOf(100, 110), repo.window(Instant.EPOCH).first().map { it.mgdl })
            assertEquals(
                listOf(100, 110),
                hub.state.value.recent
                    .map { it.mgdl },
            )
        }

    @Test
    fun `readings are ignored while no source is attached`() =
        runTest {
            val hub = hub()
            runCurrent()
            hub.ingest(listOf(reading(150)), SourceId.Libre3)
            runCurrent()
            assertNull(hub.state.value.latest)
            assertNull(hub.state.value.monitoringStartedAt)
        }

    @Test
    fun `attaching a second source detaches the first`() =
        runTest {
            val hub = hub()
            val first = FakeSource()
            val second = FakeSource()
            backgroundScope.launch { hub.attach(first) }
            runCurrent()
            backgroundScope.launch { hub.attach(second) }
            runCurrent()
            first.emitted.emit(listOf(reading(90)))
            runCurrent()
            assertNull("the detached source no longer feeds the hub", hub.state.value.latest)
            second.emitted.emit(listOf(reading(95)))
            runCurrent()
            assertEquals(
                95,
                hub.state.value.latest
                    ?.mgdl,
            )
        }

    @Test
    fun `LO and HI readings are stored as the flags, malformed and far-future ones dropped`() =
        runTest {
            val hub = hub()
            val source = FakeSource()
            backgroundScope.launch { hub.attach(source) }
            runCurrent()
            val future = Reading(clock.now() + Duration.ofHours(1), 130, null, SourceId.Libre3)
            source.emitted.emit(
                listOf(reading(0, agoMin = 5), reading(1200, agoMin = 4), reading(38, agoMin = 3), reading(450, agoMin = 2), future),
            )
            // Juggluco, the relay and Nearby pass raw numbers: the hub stores every LO / HI the same way, rate dropped
            hub.ingest(listOf(reading(12, agoMin = 1), reading(401, agoMin = 0)), SourceId.Relay)
            runCurrent()
            assertEquals(
                listOf(39 to null, 401 to null, 39 to null, 401 to null),
                hub.state.value.recent
                    .map { it.mgdl to it.sensorRate },
            )
        }

    @Test
    fun `a reading from ahead of the phone's clock says the clock is behind until one as new is accepted`() =
        runTest {
            val hub = hub()
            val source = FakeSource()
            backgroundScope.launch { hub.attach(source) }
            runCurrent()
            assertNull(hub.state.value.clockBehind)
            val ahead = Reading(clock.now() + Duration.ofMinutes(12), 130, null, SourceId.Libre3)
            source.emitted.emit(listOf(reading(120, agoMin = 3), ahead))
            runCurrent()
            val behind = checkNotNull(hub.state.value.clockBehind) { "the clock should be behind" }
            assertEquals(ahead.t, behind.readingAt)
            assertEquals(Duration.ofMinutes(12), behind.ahead)
            assertEquals(
                listOf(120),
                hub.state.value.recent
                    .map { it.mgdl },
            ) // the future one is still dropped

            // backfill older than the dropped reading says nothing about the clock
            source.emitted.emit(listOf(reading(118, agoMin = 2)))
            runCurrent()
            assertNotNull(hub.state.value.clockBehind)

            // the clock set right: the next reading is accepted and clears it
            clock.advance(Duration.ofMinutes(13))
            source.emitted.emit(listOf(reading(125)))
            runCurrent()
            assertNull(hub.state.value.clockBehind)
            assertEquals(
                125,
                hub.state.value.latest
                    ?.mgdl,
            )
        }

    @Test
    fun `reading a site with the phone's clock set back, every reading is as old as it is and a new one is taken in (#396)`() =
        runTest {
            role.value = SourceSpec.of(Person.Theirs, SourceKind.Nightscout)
            var ms = 0L
            val time = HeardClock(clock) { ms }

            fun pass(min: Long) {
                clock.advance(Duration.ofMinutes(min))
                ms += min * 60_000
            }
            val hub = hub(time)
            val source = FakeSource()
            backgroundScope.launch { hub.attach(source) }
            runCurrent()
            val t0 = clock.now()

            // as the app's HTTP client tells it, the site's server says the time in each answer
            suspend fun reads(mgdl: Int, min: Long) {
                time.served(t0 + Duration.ofMinutes(min))
                source.emitted.emit(listOf(Reading(t0 + Duration.ofMinutes(min), mgdl, null, SourceId.Nightscout)))
                runCurrent()
            }

            fun age() =
                Duration
                    .between(
                        hub.state.value.latest
                            ?.t,
                        time.now(),
                    ).toMinutes()
            reads(120, 0)
            pass(1)
            clock.advance(Duration.ofMinutes(-30))
            hub.onClockChanged()
            runCurrent()
            assertEquals(1, age())
            assertEquals(
                false,
                hub.state.value.clockBehind
                    ?.dropped,
            )
            pass(4)
            assertEquals("no newer one: it grows old", 5, age())
            reads(62, 5)
            assertEquals(
                "a low is taken in",
                62 to 0L,
                hub.state.value.latest
                    ?.mgdl to age(),
            )
            assertEquals(
                Duration.ofMinutes(30),
                hub.state.value.clockBehind
                    ?.ahead,
            )

            // set right again
            clock.advance(Duration.ofMinutes(30))
            hub.onClockChanged()
            assertNull(hub.state.value.clockBehind)
            assertEquals(0, age())
        }

    @Test
    fun `started with the phone's clock behind, the last reading stored is never one of now (#396)`() =
        runTest {
            role.value = SourceSpec.of(Person.Theirs, SourceKind.Nightscout)
            repo.upsert(listOf(Reading(clock.now() + Duration.ofMinutes(25), 120, null, SourceId.Nightscout)))
            val time = HeardClock(clock) { 0 }
            val hub = hub(time)
            runCurrent()
            assertEquals(
                10,
                Duration
                    .between(
                        hub.state.value.latest
                            ?.t,
                        time.now(),
                    ).toMinutes(),
            )
        }

    @Test
    fun `a reading within the tolerance is accepted and never says the clock is behind`() =
        runTest {
            val hub = hub()
            val source = FakeSource()
            backgroundScope.launch { hub.attach(source) }
            runCurrent()
            source.emitted.emit(listOf(Reading(clock.now() + Duration.ofMinutes(4), 130, null, SourceId.Libre3)))
            runCurrent()
            assertNull(hub.state.value.clockBehind)
            assertEquals(
                130,
                hub.state.value.latest
                    ?.mgdl,
            )
        }

    @Test
    fun `a source reporting no sensor never disarms monitoring, only an explicit reset does`() =
        runTest {
            val hub = hub()
            val source = FakeSource()
            backgroundScope.launch { hub.attach(source) }
            runCurrent()
            source.emitted.emit(listOf(reading(120)))
            runCurrent()
            source.sensor.value = SensorState.None
            runCurrent()
            assertNotNull(hub.state.value.monitoringStartedAt)

            hub.resetMonitoring()
            runCurrent()
            assertEquals(NotMonitoringReason.NoSensorYet, hub.state.value.notMonitoring)
        }

    /**
     * #128: a follow that ended fences what is still on its way (a relay or Bluetooth reading), also across a restart (the
     * fence is in the saved record); a join clears it, so its backfill arms no data.
     */
    @Test
    fun `a reading still on its way from the previous source is dropped after a source change`() =
        runTest {
            role.value = SourceSpec.TheirSukrara
            val hub = hub()
            val source = FakeSource()
            backgroundScope.launch { hub.attach(source) }
            runCurrent()
            // the sensor this phone read before is someone else's glucose now: never stored, never arms
            source.emitted.emit(listOf(reading(118, agoMin = 1)))
            runCurrent()
            assertNull(hub.state.value.latest)
            source.emitted.emit(listOf(reading(119, agoMin = 0, SourceId.Relay)))
            runCurrent()
            assertEquals(
                119,
                hub.state.value.latest
                    ?.mgdl,
            )
        }

    @Test
    fun `an ending's fence survives a restart and a join clears it`() =
        runTest {
            role.value = SourceSpec.TheirSukrara // the follow ended: its link is gone, so nothing "starts" a source again
            val first = hub()
            first.resetMonitoring(fence = true)
            runCurrent()
            assertNotNull(record.data.first().armAfterEpochMs)

            val restarted = hub() // the process died: a new hub over the same record
            val source = FakeSource()
            backgroundScope.launch { restarted.attach(source) }
            runCurrent()
            source.emitted.emit(listOf(reading(118, agoMin = 2, SourceId.Relay)))
            runCurrent()
            assertEquals(NotMonitoringReason.NoSensorYet, restarted.state.value.notMonitoring)

            restarted.resetMonitoring(fence = false) // a join: its backfill is stamped before it
            source.emitted.emit(listOf(reading(117, agoMin = 3, SourceId.Relay)))
            runCurrent()
            assertNotNull(restarted.state.value.monitoringStartedAt)
            assertNull(record.data.first().armAfterEpochMs)
        }

    /** #354: what is set up to read is armed after any reset, but an ending holds until a start finds something again. */
    @Test
    fun `a source that reads on counts again after a reset, after an ending only once it is expected again`() =
        runTest {
            val hub = hub()
            val source = FakeSource()
            backgroundScope.launch { hub.attach(source) }
            hub.expectReadings(role.value!!)
            runCurrent()
            clock.advance(Duration.ofMinutes(5))
            hub.resetMonitoring()
            runCurrent()
            assertEquals(clock.now(), hub.state.value.monitoringStartedAt)

            hub.resetMonitoring(fence = true)
            runCurrent()
            assertNull(hub.state.value.monitoringStartedAt)
            clock.advance(Duration.ofMinutes(5))
            hub.expectReadings(role.value!!)
            runCurrent()
            assertEquals(clock.now(), hub.state.value.monitoringStartedAt)
        }

    @Test
    fun `a start saved before it said of which source stays, another source's counts anew`() =
        runTest {
            record.update { MonitorRecord(startedAtEpochMs = 1_000) }
            val hub = hub()
            backgroundScope.launch { hub.attach(FakeSource()) }
            hub.expectReadings(role.value!!)
            runCurrent()
            assertEquals(Instant.ofEpochMilli(1_000), hub.state.value.monitoringStartedAt)

            role.value = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            runCurrent()
            hub.expectReadings(role.value!!)
            runCurrent()
            val started = clock.now()
            assertEquals(started, hub.state.value.monitoringStartedAt)
            clock.advance(Duration.ofMinutes(5))
            hub.expectReadings(role.value!!)
            runCurrent()
            assertEquals("the same again changes nothing", started, hub.state.value.monitoringStartedAt)
        }

    /** #416: a scan is a new start of the same source, and stays one over a restart; nothing else is. */
    @Test
    fun `a scan starts the count anew, another source's start and the same again don't`() =
        runTest {
            val hub = hub()
            backgroundScope.launch { hub.attach(FakeSource()) }
            hub.expectReadings(role.value!!)
            runCurrent()
            assertEquals(clock.now(), hub.state.value.monitoringStartedAt)
            assertEquals(false, hub.state.value.startedAnew)

            clock.advance(Duration.ofMinutes(5))
            val scan = clock.now()
            hub.sensorScanned()
            assertEquals("in the state as it returns", scan to true, hub.state.value.run { monitoringStartedAt to startedAnew })
            clock.advance(Duration.ofMinutes(5))
            hub.expectReadings(role.value!!)
            runCurrent()
            assertEquals("the same again changes nothing", scan to true, hub.state.value.run { monitoringStartedAt to startedAnew })

            role.value = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            runCurrent()
            hub.expectReadings(role.value!!)
            runCurrent()
            assertEquals("another source", clock.now() to false, hub.state.value.run { monitoringStartedAt to startedAnew })
        }

    /** Nothing is monitored before the sensor's source runs; then its start is the scan's. */
    @Test
    fun `a scan with nothing monitored arms nothing by itself`() =
        runTest {
            val hub = hub()
            hub.resetMonitoring(fence = true)
            hub.sensorScanned()
            runCurrent()
            assertEquals(null to false, hub.state.value.run { monitoringStartedAt to startedAnew })
            clock.advance(Duration.ofSeconds(20))
            backgroundScope.launch { hub.attach(FakeSource()) }
            runCurrent()
            assertEquals(clock.now() to true, hub.state.value.run { monitoringStartedAt to startedAnew })
        }

    @Test
    fun `a reading of a forgotten sensor still on its way doesn't arm monitoring again, the next sensor's does`() =
        runTest {
            val hub = hub()
            val source = FakeSource()
            backgroundScope.launch { hub.attach(source) }
            runCurrent()
            source.emitted.emit(listOf(reading(120, agoMin = 1)))
            runCurrent()
            assertNotNull(hub.state.value.monitoringStartedAt)

            hub.resetMonitoring(fence = true)
            // queued in the source before it stopped: stamped before the reset
            source.emitted.emit(listOf(reading(121, agoMin = 0)))
            runCurrent()
            assertEquals(NotMonitoringReason.NoSensorYet, hub.state.value.notMonitoring)
            assertEquals(
                121,
                hub.state.value.latest
                    ?.mgdl,
            )

            clock.advance(Duration.ofMinutes(1))
            source.emitted.emit(listOf(reading(125, agoMin = 0)))
            runCurrent()
            assertEquals(clock.now(), hub.state.value.monitoringStartedAt)
        }

    @Test
    fun `bluetooth off shows on a wearer and the source reconnects when it is back`() =
        runTest {
            val hub = hub()
            val source = FakeSource()
            backgroundScope.launch { hub.attach(source) }
            runCurrent()
            hub.onBluetoothChanged(false)
            runCurrent()
            assertEquals(SensorState.BluetoothOff, hub.state.value.sensor)
            assertEquals(1, source.bluetoothOff)

            hub.onBluetoothChanged(true)
            runCurrent()
            assertEquals(SensorState.Active(null), hub.state.value.sensor)
            assertEquals(1, source.bluetoothOn)
        }

    /** #343: a source that says only the end (a poll, a wearer's phone): the hub says past it and, once the readings stop, ended. */
    @Test
    fun `a sensor is past its end while readings come and ends when they stop`() =
        runTest {
            val hub = hub()
            val source = FakeSource()
            backgroundScope.launch { hub.attach(source) }
            runCurrent()
            val end = clock.now().plusSeconds(120)

            fun pass(min: Long) {
                clock.advance(Duration.ofMinutes(min))
                testScheduler.advanceTimeBy(min * 60_000)
                runCurrent()
            }
            source.sensor.value = SensorState.Active(end, "s1")
            source.emitted.emit(listOf(reading(120)))
            runCurrent()
            assertEquals(SensorState.Active(end, "s1"), hub.state.value.sensor)
            pass(2)
            assertEquals(SensorState.PastEnd(end, "s1"), hub.state.value.sensor)
            pass(10)
            source.emitted.emit(listOf(reading(118)))
            runCurrent()
            pass(15)
            assertEquals("a reading 15 min old still counts", SensorState.PastEnd(end, "s1"), hub.state.value.sensor)
            pass(1)
            assertEquals(SensorState.Ended, hub.state.value.sensor)

            // they come back: past its end again
            source.emitted.emit(listOf(reading(131)))
            runCurrent()
            assertEquals(SensorState.PastEnd(end, "s1"), hub.state.value.sensor)

            // the source itself says it ended: at once, whatever the last reading's age
            source.sensor.value = SensorState.Ended
            runCurrent()
            assertEquals(SensorState.Ended, hub.state.value.sensor)
        }

    /** #343: started again every few minutes, or Bluetooth turned off and on, it still ends 15 min after the first start. */
    @Test
    fun `starts a few minutes apart never keep an ended sensor past its end`() =
        runTest {
            val hub = hub()
            val end = clock.now().minus(Duration.ofHours(20))

            fun pass(min: Long) {
                clock.advance(Duration.ofMinutes(min))
                testScheduler.advanceTimeBy(min * 60_000)
                runCurrent()
            }
            val first = clock.now()
            var job: Job? = null
            repeat(3) {
                job?.cancel()
                runCurrent()
                val source = FakeSource().apply { sensor.value = SensorState.PastEnd(end, "s1") }
                job = backgroundScope.launch { hub.attach(source) }
                runCurrent()
                hub.onBluetoothChanged(false)
                hub.onBluetoothChanged(true)
                runCurrent()
                assertEquals(SensorState.PastEnd(end, "s1", first), hub.state.value.sensor)
                pass(5)
            }
            pass(1)
            assertEquals(SensorState.Ended, hub.state.value.sensor)
        }

    /**
     * #343: a source has no reading yet each time it starts (the app, the service, another source and back): that never
     * says that the sensor ended. The hub takes the stored readings, then gives new ones 15 min to come.
     */
    @Test
    fun `a start never says that a sensor past its end has ended`() =
        runTest {
            val hub = hub()
            val said = ArrayList<SensorState>()
            backgroundScope.launch { hub.state.collect { said += it.sensor } }
            val end = clock.now().minus(Duration.ofHours(20))

            fun pass(min: Long) {
                clock.advance(Duration.ofMinutes(min))
                testScheduler.advanceTimeBy(min * 60_000)
                runCurrent()
            }

            fun start(): Pair<FakeSource, Job> {
                // the newest reading it knows is gone: it says the end alone
                val source = FakeSource().apply { sensor.value = SensorState.PastEnd(end, "s1") }
                return source to backgroundScope.launch { hub.attach(source) }.also { runCurrent() }
            }
            // the app starts, a reading of 2 min ago stored
            repo.upsert(listOf(reading(120, agoMin = 2)))
            val (first, job) = start()
            assertEquals(SensorState.PastEnd(end, "s1", clock.now()), hub.state.value.sensor)
            first.emitted.emit(listOf(reading(121)))
            runCurrent()
            assertEquals(SensorState.PastEnd(end, "s1"), hub.state.value.sensor)

            // away for 40 min and back: the last reading is old, and nobody has asked yet
            job.cancel()
            pass(40)
            said.clear()
            val (again, second) = start()
            pass(5)
            assertFalse("$said", SensorState.Ended in said)
            again.emitted.emit(listOf(reading(122)))
            runCurrent()
            assertEquals(SensorState.PastEnd(end, "s1"), hub.state.value.sensor)

            // back once more, and no reading comes: 15 min later it has ended
            second.cancel()
            pass(40)
            val (_, third) = start()
            pass(15)
            assertTrue(hub.state.value.sensor is SensorState.PastEnd)
            pass(1)
            assertEquals(SensorState.Ended, hub.state.value.sensor)

            // Bluetooth off and on: the link starts over
            hub.onBluetoothChanged(false)
            hub.onBluetoothChanged(true)
            runCurrent()
            assertEquals(SensorState.PastEnd(end, "s1", clock.now()), hub.state.value.sensor)

            // a source that says itself that it ended is believed at once
            third.cancel()
            backgroundScope.launch { hub.attach(FakeSource().apply { sensor.value = SensorState.Ended }) }
            runCurrent()
            assertEquals(SensorState.Ended, hub.state.value.sensor)
        }

    @Test
    fun `the recent window holds the last 24 hours`() =
        runTest {
            repo.upsert(listOf(reading(80, agoMin = 25 * 60), reading(90, agoMin = 23 * 60)))
            val hub = hub()
            runCurrent()
            assertEquals(
                listOf(90),
                hub.state.value.recent
                    .map { it.mgdl },
            )
            assertTrue(
                hub.state.value.latest
                    ?.mgdl == 90,
            )
        }
}
