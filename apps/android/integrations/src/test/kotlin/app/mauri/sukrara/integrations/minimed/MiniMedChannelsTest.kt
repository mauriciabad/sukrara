// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkSensor
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.minimed.MiniMedCheck
import app.mauri.sukrara.core.model.minimed.MiniMedMessageKind
import app.mauri.sukrara.core.model.minimed.MiniMedPath
import app.mauri.sukrara.core.model.minimed.MiniMedSnapshot
import app.mauri.sukrara.core.model.minimed.MiniMedView
import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.random.Random

/**
 * Where MiniMed's two channels meet (docs/51): who speaks for the source while both do, while one is silent and with
 * CareLink alone, whose readings go on, what each says of the sensor, and what a restart in between keeps.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MiniMedChannelsTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    /** On the 5-min grid of the epoch. */
    private val t0 = Instant.ofEpochSecond(1_797_120_000)
    private val clock = FakeClock(t0, ZoneOffset.UTC)
    private val store = InMemoryStateStore(MiniMedSourceState())

    // what CareLink's channel says
    private val health = MutableStateFlow<OnlineHealth?>(null)
    private val answers = MutableSharedFlow<List<Reading>>()
    private val grid = MutableStateFlow<Int?>(null)
    private val said = MutableStateFlow<CareLinkSensor?>(null)
    private val ahead = MutableStateFlow(false)
    private val old = MutableStateFlow(false)
    private val life = MutableStateFlow(LifeSettings(Person.Yours))

    private val logged = mutableListOf<String>()
    private val news = mutableListOf<Long>()

    private val words =
        MiniMedVocabulary(
            mgdl = setOf("mg/dl"),
            mmol = setOf("mmol/l"),
            high = emptyMap(),
            low = emptyMap(),
            arrows = MiniMedVocabulary.ARROWS,
            messages = mapOf("sensor getting ready" to MiniMedMessageKind.WarmUp),
        )
    private val vocabulary = LoadedVocabulary(PKG, 1, emptyMap(), words, emptyMap(), emptyList(), layout = true)

    private inner class Phone(
        override val worker: CoroutineDispatcher,
    ) : MiniMedPhone {
        var checks = 0
        var broken = false
        override val connected = MutableStateFlow(true)
        override val devOptions: Flow<Boolean> = MutableStateFlow(false)

        override fun installed() = PKG

        override fun versionCode(pkg: String) = 1L

        override fun versionName(pkg: String) = "3.4.1"

        override fun accessGranted(): Boolean {
            if (broken) error("broken")
            return true
        }

        override fun restriction() = AccessRestriction.None

        override fun vocabulary(
            pkg: String,
            versionCode: Long,
        ) = vocabulary

        override fun check(
            v: LoadedVocabulary,
            progress: (Int, Int) -> Unit,
        ): MiniMedCheckResult {
            checks++
            return MiniMedCheckResult(MiniMedCheck.Passed, 2, 2)
        }

        override fun devOptionsOn() = false

        override fun rebind() = Unit

        override fun toggle() = Unit
    }

    /** The source in one process; [end] ends it, the store stays. */
    private inner class Process(
        private val test: TestScope,
        heard: Boolean = true,
    ) {
        private val scope = CoroutineScope(test.backgroundScope.coroutineContext + Job(test.backgroundScope.coroutineContext[Job]))
        val phone = Phone(UnconfinedTestDispatcher(test.testScheduler))
        val got = mutableListOf<Reading>()
        val source =
            MiniMedSource(
                phone,
                store,
                clock,
                life,
                CareLinkFeed(health, answers, grid, said, ahead, old),
                log = {
                    logged += it
                    SentLog.line(it)
                },
                onNews = { news += it },
            )

        init {
            source.start(scope)
            if (heard) hear()
            test.runCurrent()
        }

        fun hear() {
            scope.launch(UnconfinedTestDispatcher(test.testScheduler)) { source.readings.collect { got += it } }
        }

        fun end() = scope.cancel()

        val status get() = source.status.value
        val sensor get() = source.sensor.value
        val path get() = source.page.value.health.path

        suspend fun lifeStart() = source.sensorLife.first()?.start

        /** MiniMed posts [views] [afterS] later. */
        fun post(
            afterS: Long,
            views: Map<String, MiniMedView>,
        ) {
            clock.advance(Duration.ofSeconds(afterS))
            hand(clock.now(), views)
        }

        fun hand(
            at: Instant,
            views: Map<String, MiniMedView>,
        ) {
            source.posted(PKG, 1, MiniMedSnapshot(true, "STATUS_CHANNEL_ID_1", at, null, null, views), vocabulary)
            test.runCurrent()
        }

        /** Time goes on, and the source looks. */
        fun later(s: Long) {
            clock.advance(Duration.ofSeconds(s))
            source.refresh()
            test.runCurrent()
        }

        fun glucose(
            afterS: Long,
            mgdl: Int,
        ) {
            post(afterS, value(mgdl))
            later(6)
        }

        suspend fun answer(vararg r: Reading) {
            answers.emit(r.toList())
            test.runCurrent()
        }
    }

    private fun value(mgdl: Int) =
        mapOf(
            "sg" to MiniMedView(true),
            "sg_value" to MiniMedView(true, text = "$mgdl mg/dL"),
            "reconnecting_to_pump" to MiniMedView(false),
            "message" to MiniMedView(false),
        )

    private fun reconnecting() = value(137) + ("reconnecting_to_pump" to MiniMedView(true, text = "Looking for the pump…"))

    private fun warmUp() =
        value(137) + ("sg" to MiniMedView(false)) + ("message" to MiniMedView(true, text = "Sensor getting ready"))

    private fun at(s: Long): Instant = t0.plusSeconds(s)

    private fun careLink(
        s: Long,
        mgdl: Int,
    ) = Reading(at(s), mgdl, null, SourceId.CareLink)

    @Test
    fun `while both speak the notification is the source and CareLink's readings join its own`() =
        runTest {
            health.value = OnlineHealth.Live
            val p = Process(this)
            p.glucose(65, 120)
            val own = Reading(t0, 120, 0.0, SourceId.MiniMed)
            assertEquals(listOf(own), p.got)
            assertEquals(MiniMedPath.Notification, p.path)
            p.answer(careLink(-300, 118), careLink(0, 120))
            assertEquals(listOf(own, careLink(-300, 118), careLink(0, 120)), p.got)
            assertEquals(SourceStatus.Live(t0), p.status)
            assertEquals("CareLink's own is no news for CareLink", 1, news.size)
            // the newest reading is the newest of the two
            p.answer(careLink(240, 124))
            assertEquals(MiniMedPath.Notification, p.path)
            assertEquals(SourceStatus.Live(at(240)), p.status)
            assertEquals(at(240).epochSecond, store.data.first().lastReadingS)
            p.answer()
            assertEquals("an empty answer changes nothing", 4, p.got.size)
        }

    @Test
    fun `with the notification silent CareLink is the source, and with both silent the notification says why`() =
        runTest {
            health.value = OnlineHealth.Live
            val p = Process(this)
            p.glucose(65, 120)
            p.later(420)
            assertEquals(MiniMedPath.CareLink, p.path)
            assertEquals(MiniMedChannelState.NotPosting, p.source.page.value.health.quietNotification)
            assertEquals(SourceStatus.Live(t0), p.status)
            p.answer(careLink(300, 131))
            assertEquals(SourceStatus.Live(at(300)), p.status)
            for (h in OnlineHealth.entries + null) {
                health.value = h
                runCurrent()
                if (h in FLOWING) {
                    assertEquals("$h", MiniMedPath.CareLink, p.path)
                    assertEquals("$h", SourceStatus.Live(at(300)), p.status)
                } else {
                    assertEquals("$h", MiniMedPath.None, p.path)
                    assertEquals("$h", SourceStatus.Interrupted(at(300), SourceProblem.PumpAppQuiet), p.status)
                    assertEquals(h.takeIf { it != OnlineHealth.Connecting }, p.source.page.value.health.quietCareLink)
                }
            }
            // MiniMed posts again: CareLink's silence is a quiet line
            health.value = OnlineHealth.SignedOut
            p.glucose(174, 140)
            assertEquals(MiniMedPath.Notification, p.path)
            assertEquals(OnlineHealth.SignedOut, p.source.page.value.health.quietCareLink)
            assertEquals(SourceStatus.Live(p.got.last().t), p.status)
            assertEquals(listOf(120, 131, 140), p.got.map { it.mgdl })
        }

    @Test
    fun `CareLink alone says what each of its states means`() =
        runTest {
            val p = Process(this)
            p.source.setCareLinkOnly(true)
            runCurrent()
            for (h in OnlineHealth.entries + null) {
                health.value = h
                runCurrent()
                val problem = h?.problem
                assertEquals("$h", if (problem == null) SourceStatus.Connecting else SourceStatus.Interrupted(t0, problem), p.status)
            }
            p.answer(careLink(-60, 131))
            for (h in OnlineHealth.entries + null) {
                health.value = h
                runCurrent()
                val expected =
                    when {
                        h in FLOWING -> SourceStatus.Live(at(-60))
                        h == null || h == OnlineHealth.Connecting -> SourceStatus.Connecting
                        else -> SourceStatus.Interrupted(at(-60), h.problem)
                    }
                assertEquals("$h", expected, p.status)
                assertEquals("$h", null, p.source.page.value.health.notification)
                assertEquals("$h", SensorState.Active(endsAt = null), p.sensor)
            }
            assertEquals(emptyList<Long>(), news)
            assertEquals("nothing of MiniMed Mobile is checked", 0, p.phone.checks)
        }

    @Test
    fun `switched to CareLink alone, a post is not read, and is once the notification is back`() =
        runTest {
            health.value = OnlineHealth.SignedOut
            val p = Process(this)
            p.post(65, reconnecting())
            assertEquals(SourceStatus.Interrupted(at(65), SourceProblem.PumpOutOfRange), p.status)
            p.source.setCareLinkOnly(true)
            runCurrent()
            // no reading yet: since the last post, read before the switch
            assertEquals(SourceStatus.Interrupted(at(65), SourceProblem.SignedOut), p.status)
            p.glucose(300, 120)
            assertEquals(emptyList<Reading>(), p.got)
            assertEquals(at(65).epochSecond, store.data.first().lastPostS)
            p.source.setCareLinkOnly(false)
            p.hand(at(365), value(120))
            p.later(6)
            assertEquals(listOf(at(300)), p.got.map { it.t })
            assertEquals(SourceStatus.Live(at(300)), p.status)
        }

    @Test
    fun `CareLink's old readings are left out only beside the notification`() =
        runTest {
            ahead.value = true
            old.value = true
            val p = Process(this)
            p.answer(careLink(0, 62))
            assertEquals(emptyList<Reading>(), p.got)
            assertEquals("nor are they the newest", 0L, store.data.first().lastReadingS)
            p.source.setCareLinkOnly(true)
            p.answer(careLink(0, 62))
            assertEquals(listOf(careLink(0, 62)), p.got)
            p.source.setCareLinkOnly(false)
            p.answer(careLink(300, 60))
            assertEquals(1, p.got.size)
        }

    @Test
    fun `CareLink's grid places the notification's readings, unless this phone's clock is behind it`() =
        runTest {
            grid.value = 30
            ahead.value = true
            val p = Process(this)
            // both posts come 80 s after the pump's reading; by itself a first one says 65
            p.glucose(110, 120)
            assertEquals(listOf(at(45)), p.got.map { it.t })
            ahead.value = false
            runCurrent()
            p.glucose(294, 126)
            assertEquals(listOf(at(45), at(330)), p.got.map { it.t })
        }

    @Test
    fun `MiniMed's warm-up message holds until a reading of either, and CareLink alone doesn't know it`() =
        runTest {
            health.value = OnlineHealth.SignedOut
            val p = Process(this)
            p.post(65, warmUp())
            val warming = SensorState.WarmingUp(readyAt = null, saidAt = at(65))
            assertEquals(warming, p.sensor)
            assertEquals(SourceStatus.Connecting, p.status)
            p.source.setCareLinkOnly(true)
            runCurrent()
            assertEquals(SensorState.Active(endsAt = null), p.sensor)
            assertEquals(SourceStatus.Interrupted(at(65), SourceProblem.SignedOut), p.status)
            p.source.setCareLinkOnly(false)
            health.value = OnlineHealth.Live
            runCurrent()
            assertEquals(warming, p.sensor)
            // the old sensor's last one, then the new one's first
            p.answer(careLink(0, 118))
            assertEquals(warming, p.sensor)
            assertEquals(SourceStatus.Live(t0), p.status)
            p.answer(careLink(66, 131))
            assertEquals(SensorState.Active(endsAt = null), p.sensor)
        }

    @Test
    fun `the sensor's end is CareLink's, with the person's wear length and start`() =
        runTest {
            val wear = 7L * 86_400
            life.value = LifeSettings(Person.Yours, wearMin = 7 * 24 * 60)
            val p = Process(this)
            assertEquals(null, p.lifeStart())
            for (alone in listOf(false, true)) {
                p.source.setCareLinkOnly(alone)
                val end = at(3 * 86_400L)
                said.value = CareLinkSensor("s1", end.epochSecond)
                runCurrent()
                assertEquals(SensorState.Active(end, "s1"), p.sensor)
                assertEquals(end.minusSeconds(wear), p.lifeStart())
                // past it, never ended: the hub says that
                said.value = CareLinkSensor("s1", at(-86_400).epochSecond)
                runCurrent()
                assertEquals(SensorState.PastEnd(at(-86_400), "s1"), p.sensor)
                said.value = null
                life.value = LifeSettings(Person.Yours, 7 * 24 * 60, manualStartS = t0.epochSecond - 86_400)
                runCurrent()
                assertEquals(at(-86_400 + wear), (p.sensor as SensorState.Active).endsAt)
                life.value = LifeSettings(Person.Yours, wearMin = 7 * 24 * 60)
                runCurrent()
                assertEquals(SensorState.Active(endsAt = null), p.sensor)
            }
        }

    @Test
    fun `a restart goes on where the last process was, with the same saved words`() =
        runTest {
            health.value = OnlineHealth.Live
            val before = Process(this)
            before.glucose(65, 120)
            before.answer(careLink(240, 124))
            // the next post hasn't settled when the process ends
            before.post(294, value(126))
            before.end()
            assertEquals(listOf(120, 124), before.got.map { it.mgdl })
            assertEquals(SAVED, Json.encodeToString(MiniMedSourceState.serializer(), store.data.first()))

            val p = Process(this)
            assertEquals("the newest reading is known at once", SourceStatus.Live(at(240)), p.status)
            p.later(6)
            assertEquals(listOf(Reading(at(300), 126, 0.0, SourceId.MiniMed)), p.got)
            assertEquals(SourceStatus.Live(at(300)), p.status)
            p.hand(at(365), value(126))
            p.later(6)
            assertEquals("the post handed again", 1, p.got.size)
            assertEquals("the version is checked already", 0, p.phone.checks)
            p.end()

            // CareLink alone from the start, signed out meanwhile
            health.value = OnlineHealth.SignedOut
            val alone = Process(this)
            alone.source.setCareLinkOnly(true)
            runCurrent()
            assertEquals(SourceStatus.Interrupted(at(300), SourceProblem.SignedOut), alone.status)
        }

    @Test
    fun `before the listener is bound for the first time the source connects, also with CareLink signed out`() =
        runTest {
            health.value = OnlineHealth.SignedOut
            val p = Process(this)
            p.phone.connected.value = false
            runCurrent()
            assertEquals(SourceStatus.Connecting, p.status)
            p.source.setCareLinkOnly(true)
            runCurrent()
            assertEquals(SourceStatus.Interrupted(t0, SourceProblem.SignedOut), p.status)
            p.source.setCareLinkOnly(false)
            p.phone.connected.value = true
            runCurrent()
            assertEquals(SourceStatus.Interrupted(t0, SourceProblem.PumpAppQuiet), p.status)
        }

    @Test
    fun `what fails in one turn is noted, and the next one goes on`() =
        runTest {
            health.value = OnlineHealth.Live
            val p = Process(this)
            p.phone.broken = true
            p.answer(careLink(0, 118))
            assertEquals(listOf(careLink(0, 118)), p.got)
            assertEquals(SourceStatus.Connecting, p.status)
            assertTrue(logged.toString(), logged.any { it == "minimed source: IllegalStateException" })
            p.phone.broken = false
            p.later(30)
            assertEquals(SourceStatus.Live(t0), p.status)
        }

    @Test
    fun `readings nobody took yet wait, and go with the person they are of`() =
        runTest {
            val p = Process(this, heard = false)
            p.answer(careLink(0, 118))
            p.source.leavePerson()
            p.answer(careLink(300, 131))
            p.hear()
            runCurrent()
            assertEquals(listOf(careLink(300, 131)), p.got)
        }

    /** The source a PC has beside the phone's, over one long made-up timeline. */
    @Test
    fun `CareLink without a phone says the same as the phone's source on CareLink alone`() =
        runTest {
            val r = Random(1)
            val phone = Process(this)
            phone.source.setCareLinkOnly(true)
            val own = InMemoryStateStore(CareLinkSourceState())
            val pc = CareLinkSource(CareLinkFeed(health, answers, grid, said, ahead, old), own, clock, life)
            val got = mutableListOf<Reading>()
            pc.start(backgroundScope)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { pc.readings.collect { got += it } }
            runCurrent()
            val seen = mutableSetOf<String?>()
            repeat(3_000) { step ->
                val now = clock.now().epochSecond
                when (r.nextInt(6)) {
                    0 -> health.value = (OnlineHealth.entries + null).random(r)
                    1 -> phone.answer(careLink(now - t0.epochSecond - r.nextLong(-300, 4_000), r.nextInt(40, 400)))
                    2 -> said.value = CareLinkSensor("s${r.nextInt(3)}", now + r.nextLong(-200_000, 900_000)).takeIf { r.nextInt(5) != 0 }
                    3 -> life.value = LifeSettings(Person.Yours, r.nextInt(3) * 10_080, now - r.nextLong(0, 900_000))
                    4 -> old.value = r.nextBoolean()
                    else -> clock.advance(Duration.ofSeconds(r.nextLong(1, 600)))
                }
                pc.refresh()
                phone.later(0)
                assertEquals("step $step", phone.status to phone.sensor, pc.status.value to pc.sensor.value)
                assertEquals("step $step", phone.got, got)
                assertEquals("step $step", store.data.first().lastReadingS, own.data.first().lastReadingS)
                seen += phone.status::class.simpleName
            }
            assertEquals(setOf("Connecting", "Live", "Interrupted"), seen)
        }

    private companion object {
        const val PKG = "com.medtronic.diabetes.minimedmobile.eu"
        val FLOWING = setOf(OnlineHealth.Live, OnlineHealth.Late, OnlineHealth.WarmingUp)

        /** `minimed-source` as an installed Sukrara has it: a post waiting, both channels' newest reading. */
        const val SAVED =
            """{"checks":[{"pkg":"com.medtronic.diabetes.minimedmobile.eu","versionCode":1,"versionName":"3.4.1",""" +
                """"check":"passed","passed":2,"total":2,"atS":1797120065}],"lastPostS":1797120365,"lastState":"Value",""" +
                """"sinceS":1797120065,"unit":"mgdl","lastReadingS":1797120240,"lastSlotS":1797120000,"lastSlotMgdl":120,""" +
                """"pending":{"t":1797120365,"state":"Value","mgdl":126,"arrows":0},""" +
                """"shown":"auto_mode_shield=- plgm_state=- message_icon=-"}"""
    }
}
