// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.juggluco

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.TrendRate
import app.mauri.sukrara.core.model.TrendSetting
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.sensor.SensorInfo
import app.mauri.sukrara.sensor.ble.BleScanner
import app.mauri.sukrara.sensor.ble.GattConnector
import app.mauri.sukrara.sensor.ble.GattEvent
import app.mauri.sukrara.sensor.ble.ScanHit
import app.mauri.sukrara.sensor.brand.ScanSpec
import app.mauri.sukrara.sensor.juggluco.FakeJuggluco.Sensor
import app.mauri.sukrara.sensor.pairing.PairingStore
import app.mauri.sukrara.sensor.source.SensorSourceKind
import app.mauri.sukrara.sensor.source.SourceManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.abs

/** Juggluco with two sensors on (#374), as its web server answers then ([FakeJuggluco]). */
class JugglucoTwoSensorsTest {
    private val t0 = 1_798_000_020L
    private val hour = 3600L

    /** The first sensor, 13 days old, reads a flat 100; the next one, on for 3 hours, a flat 160. */
    private fun old(late: Int = 0, climbs: Boolean = false, gives: (Long) -> Boolean = { true }) =
        Sensor(OLD, t0 - 13 * 86_400L, flat = 100, second = 5, late = late, climbs = climbs, gives = gives)

    private fun new(start: Long = t0 - 3 * hour, gives: (Long) -> Boolean = { true }) =
        Sensor(NEW, start, flat = 160, second = 35, gives = gives)

    /** What Sukrara gets of [juggluco], each with the time it came at. */
    private class Got(
        private val juggluco: FakeJuggluco,
        remembered: JugglucoTurns = JugglucoTurns(),
    ) : JugglucoSink {
        val live = ArrayList<Pair<Long, Reading>>()
        val history = ArrayList<Reading>()
        val uploads = ArrayList<JugglucoEntry>()
        val sensors = ArrayList<String>()
        var pair: JugglucoPair? = null
        var turns = remembered
        val source =
            JugglucoSource(
                juggluco.http,
                "http://127.0.0.1:1",
                now = { juggluco.now },
                remembered = { turns },
                elapsed = { juggluco.real },
            ) { ZoneOffset.UTC }

        val all: List<Reading> get() = (history + live.map { it.second }).sortedBy { it.t }

        /** The values that came live, each once in a row. */
        val line: List<Int> get() = live.map { it.second.mgdl }.fold(emptyList()) { l, v -> if (l.lastOrNull() == v) l else l + v }

        override fun onReadings(readings: List<Reading>, live: Boolean) {
            if (live) this.live += readings.map { juggluco.real to it } else history += readings
        }

        override fun onSensorReadings(entries: List<JugglucoEntry>, live: Boolean) {
            uploads += entries
        }

        override fun onStatus(status: JugglucoStatus) = Unit

        override fun onSensor(info: SensorInfo) {
            sensors += info.serial
        }

        override fun onPair(pair: JugglucoPair?) {
            this.pair = pair
        }

        override fun onTurns(turns: JugglucoTurns) {
            this.turns = turns
        }
    }

    /** Reads [juggluco] until its end (nothing waits: its stream moves the time on). */
    private fun read(
        juggluco: FakeJuggluco,
        remembered: JugglucoTurns = JugglucoTurns(),
        during: (Got) -> Unit = {},
    ): Got {
        val got = Got(juggluco, remembered)
        during(got)
        runTest {
            val job = launch { got.source.run(got) }
            runCurrent()
            job.cancel()
        }
        // whatever happens, a moment has one sensor's values: nothing of the other's among them, nor in the LibreView upload
        for (r in got.all) assertTrue("${r.mgdl} at ${r.t}", got.turns.counts(if (r.mgdl < 150) OLD else NEW, r.t.epochSecond))
        assertEquals(got.all.map { it.t to it.mgdl }.toSet(), got.uploads.map { it.reading.t to it.reading.mgdl }.toSet())
        return got
    }

    /** #374: while both read, one line has one sensor's values: the first one's, which goes on. */
    @Test
    fun `two sensors at once never make one line`() {
        val got = read(FakeJuggluco(t0, t0 + hour, old(), new()))
        assertEquals("the sensors in the live line", setOf(100), got.live.map { it.second.mgdl }.toSet())
        assertEquals(
            60,
            got.live
                .map { it.second.t }
                .toSet()
                .size,
        )
        assertEquals(setOf(100), got.history.map { it.mgdl }.toSet())
        assertEquals(listOf(OLD), got.sensors)
        assertEquals(JugglucoPair(OLD, NEW), got.pair)
    }

    /** Its history goes back over the hours in which Juggluco answers with the other sensor's. */
    @Test
    fun `the history has the first one's values, also when the other read last`() {
        // 40 s into the minute the new one has read last
        val got = read(FakeJuggluco(t0 + 40, t0 + 41, old(), new()))
        assertEquals(setOf(100), got.history.map { it.mgdl }.toSet())
        val steps =
            got.history
                .map { it.t.epochSecond }
                .distinct()
                .sorted()
                .zipWithNext { a, b -> b - a }
        assertEquals("a value every minute, none missing", setOf(60L), steps.toSet())
        assertTrue("since its first reading", got.history.minOf { it.t.epochSecond } < t0 - 12 * 86_400L)
    }

    /**
     * The first one stops: 14 minutes later the other counts, before the first would be said to have ended (15 min). The line
     * has a gap no trend goes over, so the 60 mg/dL between the two are no arrow and no fast alert.
     */
    @Test
    fun `the first one stops and the other takes its turn`() {
        val stop = t0 + 20 * 60
        val got = read(FakeJuggluco(t0, t0 + hour, old { it < stop }, new()))
        assertEquals(listOf(100, 160), got.line)
        val last =
            got.live
                .last { it.second.mgdl == 100 }
                .second.t.epochSecond
        val (at, first) = got.live.first { it.second.mgdl == 160 }
        assertTrue("${at - last} s after the last one", at - last in 840..899)
        assertTrue("a current value", at - first.t.epochSecond < 60)
        assertEquals(listOf(OLD, NEW), got.sensors)
        assertEquals(JugglucoPair(NEW, null), got.pair)
        for (setting in TrendSetting.OWN - TrendSetting.Sensor) {
            val steep =
                TrendRate.annotate(got.all.distinctBy { it.t }, setting).filter { r ->
                    r.trend?.let { abs(it.rate) > 0.01 } == true
                }
            assertEquals("$setting", emptyList<Reading>(), steep)
        }
    }

    /** Two sensors that read at the same second of the minute, the first one's value coming later: never in the live stream. */
    @Test
    fun `values the live stream leaves out are read from Juggluco's list`() {
        val got = read(FakeJuggluco(t0, t0 + hour, old(late = 40), new()))
        assertEquals(setOf(100), got.live.map { it.second.mgdl }.toSet())
        val steps =
            got.live
                .map { it.second.t.epochSecond }
                .distinct()
                .zipWithNext { a, b -> b - a }
        assertTrue("$steps", steps.size >= 57 && steps.all { it == 60L })
    }

    @Test
    fun `the first one out of reach for 10 minutes stays the one that counts`() {
        val got = read(FakeJuggluco(t0, t0 + hour, old { it !in t0 + 600..t0 + 1200 }, new()))
        assertEquals(listOf(100), got.line)
        assertEquals(OLD, got.turns.serial)
    }

    /** The phone in another room for half an hour: the new one is back 30 s before the first. */
    @Test
    fun `both out of reach, and the other back first, is no change`() {
        val away = t0 + 600..t0 + 2400 + 10
        val got = read(FakeJuggluco(t0, t0 + 2 * hour, old { it !in away }, new { it !in away }))
        assertEquals(listOf(100), got.line)
    }

    @Test
    fun `both out of reach and only the other back counts after 3 minutes`() {
        val back = t0 + 2400
        val got = read(FakeJuggluco(t0, t0 + 2 * hour, old { it < t0 + 600 }, new { it !in t0 + 600..back }))
        assertEquals(listOf(100, 160), got.line)
        assertTrue(got.live.first { it.second.mgdl == 160 }.first - back in 180..260)
    }

    @Test
    fun `both ended is a stop like any other`() {
        val stop = t0 + 600
        val got = read(FakeJuggluco(t0, t0 + 2 * hour, old { it < stop }, new { it < stop }))
        assertEquals(listOf(100), got.line)
        assertEquals(OLD, got.turns.serial)
        assertEquals(JugglucoPair(OLD, null), got.pair)
    }

    /** The usual change: the next sensor is started when the last one has ended. Its first reading counts at once. */
    @Test
    fun `a sensor put on after the last one ended counts from its first reading`() {
        val start = t0 + 600
        val got = read(FakeJuggluco(t0, t0 + 2 * hour, old { it < t0 + 300 }, new(start)))
        val (at, first) = got.live.first { it.second.mgdl == 160 }
        assertEquals(start + hour + 35, first.t.epochSecond)
        assertEquals(start + hour + 35, at)
        assertEquals(listOf(OLD, NEW), got.sensors)
    }

    @Test
    fun `the phone's clock changed by an hour, either way, changes nothing`() {
        for (by in listOf(3600L, -3600L)) {
            val first = old(climbs = true)
            val juggluco = FakeJuggluco(t0, t0 + hour, first, new())
            juggluco.clockChange = by
            juggluco.clockChangedAt = t0 + 1200
            val got = read(juggluco)
            assertEquals("$by", OLD, got.turns.serial)
            // each one the value the sensor has just taken, never one from before the change that its time says is newer
            for ((at, r) in got.live) assertEquals("$by, ${at - t0} s in", first.value(first.taken(at).first()), r.mgdl)
            assertEquals(
                "$by",
                60,
                got.live
                    .map { it.second.t }
                    .toSet()
                    .size,
            )
        }
    }

    /** A restart in the days of two sensors goes on with the one that counted, whichever read last. */
    @Test
    fun `a restart keeps the one that counted, and its history`() {
        val turns = JugglucoTurns(listOf(JugglucoTurn(OLD, t0 - 12 * 86_400L), JugglucoTurn(NEW, t0 - 1800)))
        for (second in listOf(10L, 40L)) {
            val got = read(FakeJuggluco(t0 + second, t0 + 1800, old(), new()), turns)
            assertEquals(listOf(160), got.line)
            assertEquals(turns, got.turns)
            assertTrue("the old one's until the change", got.history.any { it.mgdl == 100 })
            assertEquals(JugglucoPair(NEW, OLD), got.pair)
            assertEquals(listOf(NEW), got.sensors.distinct())
        }
    }

    @Test
    fun `use the other one, by hand, counts at once and stays`() {
        val juggluco = FakeJuggluco(t0, t0 + hour, old(), new())
        val at = t0 + 1200
        val got = read(juggluco) { got -> juggluco.onSecond = { if (it == at) got.source.use(NEW, got) } }
        assertEquals(listOf(100, 160), got.line)
        assertTrue(got.live.first { it.second.mgdl == 160 }.first - at <= 60)
        assertEquals(JugglucoPair(NEW, OLD), got.pair)
        assertEquals(listOf(OLD, NEW), got.sensors)
    }

    /** A Juggluco without that list still changes over, by what its live stream says. */
    @Test
    fun `without Juggluco's list the other one counts all the same`() {
        // 6 s into the minute: the first one has read last, all that its history can tell then
        val juggluco = FakeJuggluco(t0 + 6, t0 + hour, old { it < t0 + 1200 }, new())
        juggluco.lists = false
        assertEquals(listOf(100, 160), read(juggluco).line)
    }

    /** Opened again, the other one read last, and the list of both fails once: no reason to change, and nothing mixes. */
    @Test
    fun `a list that fails once changes nothing`() {
        val turns = JugglucoTurns(listOf(JugglucoTurn(OLD, t0 - 12 * 86_400L)))
        val juggluco = FakeJuggluco(t0 + 40, t0 + 1800, old(), new())
        juggluco.listFailures = 1
        val got = read(juggluco, turns)
        assertEquals(listOf(100), got.line)
        assertEquals(setOf(100), got.history.map { it.mgdl }.toSet())
        assertEquals(turns, got.turns)
    }

    /** The sensor was replaced while Sukrara was off, and this Juggluco has no list: the new one is read at once, with its history. */
    @Test
    fun `without the list a sensor replaced meanwhile counts at the next start`() {
        val juggluco = FakeJuggluco(t0, t0 + 600, old { it < t0 - 4 * hour }, new())
        juggluco.lists = false
        val got = read(juggluco, JugglucoTurns(listOf(JugglucoTurn(OLD, t0 - 12 * 86_400L))))
        assertEquals(listOf(160), got.line)
        assertTrue(got.history.any { it.mgdl == 160 && it.t.epochSecond < t0 - hour })
        assertEquals(NEW, got.turns.serial)
    }

    @Test
    fun `the other one counts also when Juggluco's list lacks it`() {
        val juggluco = FakeJuggluco(t0, t0 + hour, old { it < t0 + 1200 }, new())
        juggluco.unlisted = NEW
        val got = read(juggluco)
        assertEquals(listOf(100, 160), got.line)
        assertTrue(
            "a value a minute",
            got.live
                .map { it.second.t }
                .toSet()
                .size > 40,
        )
    }

    /** Settings › Source › Bring back your history: a page from the days of two sensors has none of the other's. */
    @Test
    fun `the read-back leaves the other one's out`() {
        val got = read(FakeJuggluco(t0, t0 + 60, old(), new()))
        val page = got.source.historyPage(t0 * 1000)
        assertEquals(setOf(100), page.readings.map { it.mgdl }.toSet())
        assertTrue(page.sent > page.readings.size || page.oldest!!.epochSecond <= t0)
    }

    /** The whole source: what the app stores, shares and judges, and the pair Settings › Sensor shows. */
    @Test
    fun `the app gets one sensor's readings`() =
        runTest {
            val juggluco = FakeJuggluco(t0, t0 + hour, old(), new())
            val clock = FakeClock(Instant.ofEpochSecond(t0))
            juggluco.onSecond = { clock.instant = Instant.ofEpochSecond(it) }
            val dispatcher = StandardTestDispatcher(testScheduler)
            var kept = JugglucoTurns()
            val manager =
                SourceManager(
                    MutableStateFlow(SensorSourceKind.Juggluco),
                    PairingStore(InMemorySecureStore()),
                    null,
                    NoRadio,
                    NoRadio,
                    juggluco = { JugglucoSource(juggluco.http, "http://127.0.0.1:1", now = { juggluco.now }) { ZoneOffset.UTC } },
                    clock = clock,
                    dispatcher = dispatcher,
                    io = dispatcher,
                    rememberTurns = { kept = it },
                )
            val got = ArrayList<Reading>()
            val job = launch { manager.readings.collect { got += it } }
            manager.start()
            runCurrent()
            assertEquals(setOf(100), got.map { it.mgdl }.toSet())
            assertEquals(JugglucoPair(OLD, NEW), manager.jugglucoPair.value)
            assertEquals(OLD, manager.sensorInfo.value?.serial)
            assertEquals(OLD, kept.serial)
            manager.stop()
            runCurrent()
            assertEquals(null, manager.jugglucoPair.value)
            job.cancel()
        }

    @Test
    fun `Juggluco's list is read by its column names, only in mg per dL`() {
        val head = "Sensorid\tnr\tUnixTime\tYYYY-mm-ddTHH:MM:SS\tTZ\tMin\tmg/dL\tRate\tChangeLabel\n"
        val row = "3MH00OLD001\t7\t1798000000\t2026-12-23T04:26:40\t1\t18725\t112\t-0.4\tFalling\n"
        val e = JugglucoSensors.parseStream(head + row + "3MH00OLD001\t8\t1798000060\tx\t1\t18726\t113\tnan\tNaN\n")!!
        assertEquals(listOf(112, 113), e.map { it.reading.mgdl })
        assertEquals(listOf(-0.4, null), e.map { it.reading.sensorRate })
        assertEquals("3MH00OLD001" to 18725, e[0].serial to e[0].lifeCount)
        assertEquals(1_798_000_000L, e[0].reading.t.epochSecond)
        assertEquals(emptyList<JugglucoEntry>(), JugglucoSensors.parseStream(head))
        assertEquals(null, JugglucoSensors.parseStream(head.replace("mg/dL", "mmol/L") + row))
        assertEquals(null, JugglucoSensors.parseStream("[]"))
        assertEquals(null, JugglucoSensors.parseStream(""))
        assertEquals(
            "/x/stream?header&mg/dL&starttime=1797998200&endtime=1798000060",
            JugglucoSource.streamPath(1_797_998_200, 1_798_000_000),
        )
    }

    /** No Bluetooth: Juggluco reads the sensors. */
    private object NoRadio : GattConnector, BleScanner {
        override val isBluetoothOn = false

        override fun connect(address: String, generation: Int, onEvent: (GattEvent) -> Unit) = error("no link")

        override fun start(filters: List<ScanSpec>, onHit: (ScanHit) -> Unit, onFailed: (Int) -> Unit) = false

        override fun stop() = Unit
    }

    private companion object {
        const val OLD = "3MH00OLD001"
        const val NEW = "3MH00NEW002"
    }
}
