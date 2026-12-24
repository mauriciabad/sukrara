// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.service

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.monitor.alerts.AlertRig
import app.mauri.sukrara.monitor.alerts.AlertRuntime
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * #386: Android ends Sukrara's process and brings it back past a sensor's end, or in a warm-up. The alerts run before the
 * source is read, and the source says nothing of its sensor until it has read its pairing or was answered. The real hub and
 * the real alert runtime, in the service's order, on a clock moved by hand.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RestartNoDataTest {
    private class Source(first: SensorState) : ReadingSource {
        val out = MutableSharedFlow<List<Reading>>()
        override val readings = out
        override val sensor = MutableStateFlow(first)
        override val status = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)

        override fun onBluetoothOn() = Unit

        override fun onBluetoothOff() = Unit
    }

    /** A phone that reads [spec]: what it saves outlives its process. */
    private class Phone(
        private val test: TestScope,
        private val spec: SourceSpec,
    ) {
        private val rig = AlertRig()
        private val dispatchers = TestDispatchers(StandardTestDispatcher(test.testScheduler))
        private val readings = InMemoryReadingsRepository()
        private val record = InMemoryStateStore(MonitorRecord())
        private lateinit var process: CoroutineScope
        private lateinit var hub: GlucoseHubImpl
        private lateinit var runtime: AlertRuntime
        lateinit var source: Source
        val now: Instant get() = rig.clock.now()
        val alarmAt: Instant? get() = rig.alarm.at?.let(Instant::ofEpochSecond)

        /** The process starts and the service attaches the alerts; the source isn't read yet. */
        fun start() {
            val outer = test.backgroundScope.coroutineContext
            process = CoroutineScope(outer + dispatchers.dispatcher + Job(outer[Job]))
            hub = GlucoseHubImpl(process, dispatchers, rig.clock, readings, record, flowOf(spec))
            hub.start()
            if (spec.stream) hub.setLink(LinkState("Ana", null, active = true))
            test.runCurrent()
            runtime = rig.runtime()
            runtime.observe(process, hub.state, flowOf(null), emptyFlow())
            test.runCurrent()
        }

        /** The service reads the source, whose word of its sensor is [first]. */
        fun reads(first: SensorState) {
            source = Source(first)
            process.launch { hub.attach(source) }
            test.runCurrent()
        }

        fun says(sensor: SensorState) {
            source.sensor.value = sensor
            test.runCurrent()
        }

        suspend fun reading() {
            source.out.emit(listOf(Reading(now, 120, null, spec.kind.readings(spec.person).first())))
            test.runCurrent()
        }

        /** Android ends the process; it is gone for [away]. */
        suspend fun ends(away: Duration) {
            process.cancel()
            test.runCurrent()
            rig.clock.advance(away)
        }

        /** The phone sleeps: its clock goes on, nothing runs, and no alarm comes. */
        fun sleeps(time: Duration) {
            rig.clock.advance(time)
        }

        /** [n] minutes go by, the exact alarm coming when it is due. */
        suspend fun minutes(n: Int) =
            repeat(n) {
                rig.clock.advance(Duration.ofMinutes(1))
                test.testScheduler.advanceTimeBy(60_000)
                test.runCurrent()
                if (rig.alarm.at.let { it != null && it <= now.epochSecond }) {
                    rig.alarm.at = null
                    runtime.tick()
                    test.runCurrent()
                }
            }

        /** When *No data* rang. */
        val rang: List<Instant>
            get() =
                rig.presenter.posts
                    .filter { it.kind == AlertKind.NO_DATA && !it.silent }
                    .map { Instant.ofEpochSecond(it.now) }

        /** How often *Sensor ended* rang (SPEC §10, not on the phone that reads your own glucose). */
        val ended: Int get() = rig.presenter.endedLog.count { it.startsWith("ring") }
    }

    private val sources =
        listOf(
            SourceSpec.YourSensor,
            SourceSpec(Person.Yours, SourceKind.LibreLinkUp),
            SourceSpec(Person.Theirs, SourceKind.LibreLinkUp),
            SourceSpec.TheirSukrara,
        )

    /** What a source says before it knows: a sensor read here and a followed phone nothing, an online one no dates. */
    private val unknown = listOf(SensorState.None, SensorState.Active(null))

    private fun eachPhone(test: suspend Phone.(what: String, first: SensorState) -> Unit) {
        for (spec in sources) for (first in unknown) runTest { Phone(this, spec).test("$spec, $first", first) }
    }

    /** Its sensor X ended [ago] and its readings stopped with it; then Android ended the process for 5 minutes. */
    private suspend fun Phone.past(ago: Int): SensorState {
        start()
        val end = now + Duration.ofMinutes(1)
        reads(SensorState.Active(end, "X"))
        reading()
        minutes(1 + ago)
        assertEquals("quiet from the end on", emptyList<Instant>(), rang)
        ends(Duration.ofMinutes(5))
        return SensorState.PastEnd(end, "X")
    }

    @Test
    fun `a restart past the sensor's end rings no No data`() =
        eachPhone { what, first ->
            val sensor = past(ago = 300)
            val told = ended
            start()
            assertEquals("$what: before its source is read", emptyList<Instant>(), rang)
            reads(first)
            assertEquals("$what: before its source knows", emptyList<Instant>(), rang)
            minutes(1)
            says(sensor)
            minutes(180)
            assertEquals("$what: after it", emptyList<Instant>(), rang)
            assertEquals("$what: Sensor ended was told before", told, ended)
        }

    @Test
    fun `a restart in a warm-up rings no No data until the first reading is late`() =
        eachPhone { what, first ->
            start()
            reads(SensorState.Active(now + Duration.ofMinutes(1), "X"))
            reading()
            minutes(2)
            val ready = now + Duration.ofMinutes(60)
            says(SensorState.WarmingUp(ready, "Y"))
            minutes(30)
            ends(Duration.ofMinutes(5))
            start()
            reads(first)
            minutes(1)
            says(SensorState.WarmingUp(ready, "Y"))
            minutes(20)
            assertEquals("$what: warming up", emptyList<Instant>(), rang)
            minutes(60)
            assertTrue("$what: rang at $rang, ready at $ready", rang.first() in ready..ready + Duration.ofMinutes(17))
        }

    /** The old sensor's end must not keep it quiet: the source really has no other, or it never answers. */
    @Test
    fun `a source that says nothing of a sensor for 2 minutes has none, and No data rings`() =
        eachPhone { what, first ->
            past(ago = 300)
            start()
            val since = now
            reads(first)
            assertEquals("$what: the phone may sleep", since + Duration.ofMinutes(2), alarmAt)
            minutes(3)
            assertEquals(what, listOf(since + Duration.ofMinutes(2)), rang)
        }

    @Test
    fun `a source that is never read rings No data too`() =
        eachPhone { what, _ ->
            past(ago = 300)
            start()
            val since = now
            minutes(3)
            assertEquals(what, listOf(since + Duration.ofMinutes(2)), rang)
        }

    /** A phone in deep sleep brings the exact alarm late. */
    @Test
    fun `an alarm that comes late still ends the 2 minutes`() =
        eachPhone { what, first ->
            past(ago = 300)
            start()
            reads(first)
            sleeps(Duration.ofMinutes(9))
            minutes(1)
            assertEquals(what, listOf(now), rang)
        }

    @Test
    fun `starts in a row put No data off by 2 minutes, not each by its own`() =
        eachPhone { what, first ->
            past(ago = 300)
            val since = now
            repeat(5) {
                start()
                reads(first)
                minutes(1)
                ends(Duration.ZERO)
            }
            assertEquals(what, since + Duration.ofMinutes(2), rang.firstOrNull())
        }

    @Test
    fun `No data that isn't due yet rings on time after the restart`() =
        eachPhone { what, first ->
            past(ago = 5)
            start()
            val last = now - Duration.ofMinutes(11)
            reads(first)
            minutes(30)
            assertEquals(what, last + Duration.ofMinutes(20), rang.firstOrNull())
        }

    @Test
    fun `the restart puts nothing off for a sensor that runs`() =
        eachPhone { what, first ->
            start()
            reads(SensorState.Active(now + Duration.ofDays(5), "X"))
            reading()
            minutes(10)
            ends(Duration.ofMinutes(15))
            start()
            reads(first)
            assertEquals(what, listOf(now), rang)
        }

    /**
     * Its readings came back for an hour after *Sensor ended* rang: another sensor's, so that end keeps nothing quiet (SPEC §1).
     * Not on the phone that reads your own glucose: it has another notice.
     */
    @Test
    fun `an end that was disproved stays so over the restart`() =
        eachPhone { what, first ->
            start()
            reads(SensorState.Active(now + Duration.ofMinutes(1), "X"))
            reading()
            minutes(20)
            if (ended == 0) return@eachPhone
            repeat(15) {
                reading()
                minutes(5)
            }
            reading()
            val last = now
            minutes(14)
            assertEquals(what, emptyList<Instant>(), rang)
            ends(Duration.ofMinutes(5))
            start()
            reads(first)
            minutes(3)
            assertEquals("$what: due a minute after the start", listOf(last + Duration.ofMinutes(20)), rang)
        }

    /** Once it has said something of a sensor, *none* is its word, also in the first 2 minutes. */
    @Test
    fun `a source that then says that there is no sensor is believed at once`() =
        eachPhone { what, first ->
            val sensor = past(ago = 300)
            start()
            reads(first)
            says(sensor)
            assertEquals("$what: ended", emptyList<Instant>(), rang)
            says(first)
            assertEquals("$what: none", listOf(now), rang)
        }
}
