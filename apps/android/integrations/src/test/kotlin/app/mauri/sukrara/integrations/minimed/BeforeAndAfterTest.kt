// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkSensor
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.minimed.MiniMedAlerts
import app.mauri.sukrara.core.model.minimed.MiniMedCheck
import app.mauri.sukrara.core.model.minimed.MiniMedMessageKind
import app.mauri.sukrara.core.model.minimed.MiniMedPicture
import app.mauri.sukrara.core.model.minimed.MiniMedSnapshot
import app.mauri.sukrara.core.model.minimed.MiniMedView
import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.integrations.nightscout.site.NsSensor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.random.Random

/** For one run: the source from before the cut and the new one say the same after every step of made-up timelines. */
@OptIn(ExperimentalCoroutinesApi::class)
class BeforeAndAfterTest {
    /** A source under the same names, whichever it is. */
    private class Side(
        val source: ReadingSource,
        val feed: MiniMedFeed.Receiver?,
        val start: (CoroutineScope) -> Unit,
        val refresh: () -> Unit,
        val leave: () -> Unit,
        val life: Flow<NsSensor?>,
        val setSource: (Boolean) -> Unit = {},
        val setOnly: (Boolean) -> Unit = {},
        val checkAgain: () -> Unit = {},
        val ensureChecked: () -> Unit = {},
        val answered: suspend () -> Unit = {},
        val page: StateFlow<MiniMedPage>? = null,
        val alarms: Flow<List<PumpAlarm>>? = null,
        val iob: Flow<IobPoint>? = null,
    )

    private class World(
        private val test: TestScope,
        private val seed: Int,
        private val make: (World) -> Side,
        /** Only what a CareLink without a phone knows. */
        private val alone: Boolean = false,
    ) {
        private val t0 = Instant.ofEpochSecond(1_797_120_000)
        val clock = FakeClock(t0, ZoneOffset.UTC)
        val store = InMemoryStateStore(MiniMedSourceState())
        val aloneStore = InMemoryStateStore(CareLinkSourceState())
        val health = MutableStateFlow<OnlineHealth?>(null)
        val answers = MutableSharedFlow<List<Reading>>()
        val grid = MutableStateFlow<Int?>(null)
        val said = MutableStateFlow<CareLinkSensor?>(null)
        val ahead = MutableStateFlow(false)
        val old = MutableStateFlow(false)
        val life = MutableStateFlow(LifeSettings(Person.Yours))
        val feed = CareLinkFeed(health, answers, grid, said, ahead, old)
        val phone = Phone(UnconfinedTestDispatcher(test.testScheduler))
        val events = mutableListOf<String>()
        val transcript = mutableListOf<String>()
        var up = 0L
        val wakes = Wakes({ clock.now().toEpochMilli() + up }) { events += "alarm $it" }

        private lateinit var scope: CoroutineScope
        private lateinit var side: Side
        private var lastPost: Pair<Instant, Map<String, MiniMedView>>? = null
        private val pictures = listOf(0xFF2A62D6, 0xFFDF0552).map { c -> MiniMedPicture.of(IntArray(64 * 64) { c.toInt() }, 64, 64)!! }

        private fun begin(heard: Boolean) {
            // a new process: nobody has said yet whether the listener is wanted
            MiniMedFeed.wanted.value = null
            scope = CoroutineScope(test.backgroundScope.coroutineContext + Job(test.backgroundScope.coroutineContext[Job]))
            side = make(this)
            side.start(scope)
            if (heard) hear()
        }

        private fun hear() {
            val s = side
            scope.launch(UnconfinedTestDispatcher(test.testScheduler)) { s.source.readings.collect { events += "readings $it" } }
            s.iob?.let { iob -> scope.launch(UnconfinedTestDispatcher(test.testScheduler)) { iob.collect { events += "iob $it" } } }
            scope.launch(UnconfinedTestDispatcher(test.testScheduler)) { s.source.status.collect { events += "status $it" } }
            scope.launch(UnconfinedTestDispatcher(test.testScheduler)) { s.source.sensor.collect { events += "sensor $it" } }
        }

        private suspend fun note(step: String) {
            test.runCurrent()
            val state =
                if (alone) {
                    "${store.data.first().lastReadingS + aloneStore.data.first().lastReadingS}"
                } else {
                    Json.encodeToString(MiniMedSourceState.serializer(), store.data.first())
                }
            transcript += "$step at ${clock.now()}: $events ${side.source.status.value} ${side.source.sensor.value}" +
                " life ${side.life.first()} page ${side.page?.value} alarms ${side.alarms?.first()} phone ${phone.done} state $state"
            events.clear()
        }

        private fun views(r: Random): Map<String, MiniMedView> {
            val value =
                mapOf(
                    "sg" to MiniMedView(true),
                    "sg_value" to MiniMedView(true, text = "${VALUES.random(r)} mg/dL"),
                    "sg_trend" to MiniMedView(r.nextInt(3) == 0, drawable = "sg_rate_1_arrow_up_white"),
                    "message_active_insulin_value" to MiniMedView(true, text = "${r.nextInt(3)}.250 U"),
                )
            val message = value + ("sg" to MiniMedView(false))
            return when (r.nextInt(16)) {
                0 -> value + ("reconnecting_to_pump" to MiniMedView(true, text = "Looking for the pump…"))
                1 -> value + ("updating" to MiniMedView(true))
                2 -> value + ("sg_value" to MiniMedView(true, text = "Over 400"))
                3 -> value + ("sg_value" to MiniMedView(true, text = "Under 40"))
                4 -> value + ("sg_value" to MiniMedView(true, text = "---"))
                5 -> value + ("sg_value" to MiniMedView(true, text = "Lorem ipsum ${r.nextInt(3)}"))
                6, 7 -> message + ("message" to MiniMedView(true, text = "Sensor getting ready"))
                8 -> message + ("message" to MiniMedView(true, text = "Sensor out of touch ${r.nextInt(100)}"))
                else -> value
            }
        }

        private fun post(
            r: Random,
            at: Instant,
            views: Map<String, MiniMedView>,
        ) {
            val shown = if (r.nextInt(4) == 0) mapOf("auto_mode_shield" to pictures.random(r)) else emptyMap()
            val snap = MiniMedSnapshot(r.nextInt(30) != 0, "STATUS_CHANNEL_ID_1", at, null, null, views, pictures = shown)
            side.feed?.posted(PKG, phone.code, snap, vocabulary(phone.code))
        }

        private fun alert(r: Random) {
            val title = listOf("Flow stuck", "Little insulin", "Pump said something ${r.nextInt(9)}", "Sensor low 65 mg/dL").random(r)
            val views = mapOf(MiniMedAlerts.HEADER to MiniMedView(true, text = title)).takeIf { r.nextInt(6) != 0 }
            val snap = MiniMedSnapshot(false, "PUMP_CHANNEL", clock.now(), null, null, views)
            side.feed?.alert(PKG, phone.code, "k${r.nextInt(3)}", snap, vocabulary(phone.code))
        }

        private suspend fun careLink(r: Random) {
            val now = clock.now().epochSecond
            val batch =
                List(r.nextInt(4)) {
                    Reading(Instant.ofEpochSecond(now - r.nextLong(-300, 4000)), VALUES.random(r), null, SourceId.CareLink)
                }
            answers.emit(batch.sortedBy { it.t })
        }

        /** What only a phone with MiniMed Mobile knows. */
        private suspend fun phoneStep(
            r: Random,
            what: Int,
        ) {
            when (what) {
                0 -> phone.access = r.nextInt(4) != 0
                1 -> phone.connected.value = r.nextInt(4) != 0
                2 -> phone.pkg = PKG.takeIf { r.nextInt(4) != 0 }
                3 -> phone.code = r.nextLong(1, 5)
                4 -> phone.result = MiniMedCheck.entries.filter { it != MiniMedCheck.Checking }.random(r)
                5 -> phone.devOptions.value = r.nextBoolean()
                6 -> phone.broken = r.nextInt(3) == 0
                7 -> side.setSource(r.nextBoolean())
                8 -> side.setOnly(r.nextInt(3) == 0)
                9 -> side.checkAgain()
                10 -> side.ensureChecked()
                11 -> side.answered()
                12 -> side.feed?.removed()
                13 -> side.feed?.refused(PKG)
                14 -> side.feed?.updated(PKG)
                15 -> side.feed?.alertRemoved("k${r.nextInt(3)}")
                16 -> side.feed?.alertsShowing(setOf("k${r.nextInt(3)}"))
                else -> alert(r)
            }
        }

        suspend fun play(steps: Int): List<String> {
            val r = Random(seed)
            begin(heard = true)
            if (alone) side.setOnly(true)
            note("start")
            repeat(steps) {
                val what = r.nextInt(100)
                when {
                    what < 30 -> {
                        clock.advance(Duration.ofSeconds(r.nextLong(1, 330)))
                        val v = views(r)
                        lastPost = clock.now() to v
                        post(r, clock.now(), v)
                    }

                    what < 33 -> {
                        lastPost?.let { (at, v) -> post(r, at, v) }
                    }

                    what < 45 -> {
                        clock.advance(Duration.ofSeconds(r.nextLong(1, 12)))
                        side.refresh()
                    }

                    what < 50 -> {
                        clock.advance(Duration.ofSeconds(r.nextLong(300, 9_000)))
                    }

                    what < 52 -> {
                        // the phone's clock is changed
                        val by = r.nextLong(-4_000, 4_000)
                        clock.advance(Duration.ofSeconds(by))
                        up -= by * 1000
                    }

                    what < 56 -> {
                        val ms = r.nextLong(500, 40_000)
                        clock.advance(Duration.ofMillis(ms))
                        test.testScheduler.advanceTimeBy(ms)
                    }

                    what < 58 -> {
                        scope.launch { wakes.rang() }
                    }

                    what < 66 -> {
                        careLink(r)
                    }

                    what < 74 -> {
                        health.value = (OnlineHealth.entries + null).random(r)
                    }

                    what < 76 -> {
                        grid.value = r.nextInt(300).takeIf { it > 60 }
                    }

                    what < 78 -> {
                        ahead.value = r.nextBoolean()
                        old.value = ahead.value && r.nextBoolean()
                    }

                    what < 80 -> {
                        val end = clock.now().epochSecond + r.nextLong(-200_000, 900_000)
                        said.value = CareLinkSensor("s${r.nextInt(3)}", end).takeIf { r.nextInt(5) != 0 }
                    }

                    what < 81 -> {
                        val start = if (r.nextBoolean()) clock.now().epochSecond - r.nextLong(0, 900_000) else 0L
                        life.value = LifeSettings(Person.entries.random(r), r.nextInt(3) * 10_080, start)
                    }

                    what < 82 -> {
                        side.leave()
                    }

                    what < 85 -> {
                        // the process ends, now and then with a post that waits, and starts again; the hub comes later or at once
                        scope.cancel()
                        test.runCurrent()
                        val heard = r.nextBoolean()
                        begin(heard)
                        if (alone) side.setOnly(true)
                        if (!heard) {
                            note("nobody hears yet")
                            careLink(r)
                            hear()
                        }
                    }

                    !alone -> {
                        phoneStep(r, r.nextInt(20))
                    }
                }
                note("$it: $what")
            }
            scope.cancel()
            return transcript
        }
    }

    private class Phone(
        override val worker: CoroutineDispatcher,
    ) : MiniMedPhone {
        var access = true
        var code = 1L
        var result = MiniMedCheck.Passed
        var pkg: String? = PKG
        var broken = false
        var done = ""
        override val connected = MutableStateFlow(true)
        override val devOptions = MutableStateFlow(false)

        override fun installed() = pkg

        override fun versionCode(pkg: String) = code

        override fun versionName(pkg: String) = "3.4.$code"

        override fun accessGranted() = if (broken) error("broken") else access

        override fun restriction() = AccessRestriction.None

        override fun vocabulary(
            pkg: String,
            versionCode: Long,
        ) = Companion.vocabulary(versionCode).takeIf { versionCode != 4L }

        override fun check(
            v: LoadedVocabulary,
            progress: (Int, Int) -> Unit,
        ): MiniMedCheckResult {
            done += "c"
            progress(1, 2)
            return MiniMedCheckResult(result, 2, 2)
        }

        override fun devOptionsOn() = devOptions.value

        override fun rebind() {
            done += "r"
        }

        override fun toggle() {
            done += "t"
        }
    }

    private fun before(w: World): Side {
        val s =
            MiniMedSourceBefore(
                w.phone,
                w.store,
                w.clock,
                w.life,
                w.feed,
                log = { w.events += "log $it" },
                onNews = { w.events += "news $it" },
                onChanged = { w.events += "changed $it" },
                wakes = w.wakes,
                elapsed = { w.clock.now().toEpochMilli() + w.up },
            )
        return Side(
            s,
            s,
            s::start,
            s::refresh,
            s::leavePerson,
            s.sensorLife,
            s::setSource,
            s::setCareLinkOnly,
            s::checkAgain,
            s::ensureChecked,
            s::unitAnswered,
            s.page,
            s.pumpAlarms,
            s.pumpIob,
        )
    }

    private fun after(w: World): Side {
        val s =
            MiniMedSource(
                w.phone,
                w.store,
                w.clock,
                w.life,
                w.feed,
                log = { w.events += "log $it" },
                onNews = { w.events += "news $it" },
                onChanged = { w.events += "changed $it" },
                wakes = w.wakes,
                elapsed = { w.clock.now().toEpochMilli() + w.up },
            )
        return Side(
            s,
            s,
            s::start,
            s::refresh,
            s::leavePerson,
            s.sensorLife,
            s::setSource,
            s::setCareLinkOnly,
            s::checkAgain,
            s::ensureChecked,
            s::unitAnswered,
            s.page,
            s.pumpAlarms,
            s.pumpIob,
        )
    }

    private fun play(
        seed: Int,
        alone: Boolean = false,
        make: (World) -> Side,
    ): List<String> {
        var said = emptyList<String>()
        runTest { said = World(this, seed, make, alone).play(STEPS) }
        return said
    }

    private fun same(
        seed: Int,
        was: List<String>,
        now: List<String>,
    ) {
        assertEquals(STEPS, was.count { ": " in it && it.first().isDigit() })
        val i = was.indices.firstOrNull { was[it] != now.getOrNull(it) }
        if (i != null) assertEquals("seed $seed, after ${was.take(i).takeLast(3)}", was[i], now.getOrNull(i))
        assertEquals(was.size, now.size)
    }

    @Test
    fun `both channels, every step the same as before the cut`() {
        val seen = mutableSetOf<String>()
        for (seed in 0 until SEEDS) {
            val was = play(seed, make = ::before)
            same(seed, was, play(seed, make = ::after))
            was.forEach { line -> WORDS.filterTo(seen) { it in line } }
        }
        assertEquals("the timelines come by all of it", WORDS.toSet(), seen)
    }

    @Test
    fun `CareLink without a phone says what the phone's source on CareLink alone said`() {
        for (seed in 0 until SEEDS) {
            val was =
                play(seed, alone = true) { w ->
                    val b = before(w)
                    Side(b.source, null, b.start, b.refresh, b.leave, b.life, setOnly = b.setOnly)
                }
            val now =
                play(seed, alone = true) { w ->
                    val s = CareLinkSource(w.feed, w.aloneStore, w.clock, w.life, log = { w.events += "log $it" })
                    Side(s, null, s::start, s::refresh, s::leavePerson, s.sensorLife)
                }
            assertTrue(was.any { "Live(" in it } && was.any { "Interrupted(" in it })
            same(seed, was, now)
        }
    }

    private companion object {
        const val PKG = "com.medtronic.diabetes.minimedmobile.eu"
        const val STEPS = 200
        const val SEEDS = 300
        val VALUES = listOf(62, 62, 62, 120, 126, 131, 250)
        val WORDS =
            listOf("source=SourceId(id=minimed)", "source=SourceId(id=carelink)", "path=Notification", "path=CareLink", "path=None") +
                listOf("Live(", "Connecting", "Interrupted(", "PumpOutOfRange", "PumpAppQuiet", "PumpAppChanged", "NotificationAccess", "SignedOut") +
                listOf("WarmingUp(", "PastEnd(", "log minimed source: IllegalStateException", "alarm 7000", "changed ", "iob ") +
                listOf("AppMissing", "\"cleared\"", "\"pending\"", "news ")

        val WORDS_OF_MINIMED =
            MiniMedVocabulary(
                mgdl = setOf("mg/dl"),
                mmol = setOf("mmol/l"),
                high = mapOf("over 400" to 400),
                low = mapOf("under 40" to 40),
                arrows = MiniMedVocabulary.ARROWS,
                messages = mapOf("sensor getting ready" to MiniMedMessageKind.WarmUp),
                alerts =
                    MiniMedAlerts.words(
                        listOf(
                            mapOf(
                                "BC_SID_INSULIN_FLOW_BLOCKED" to "Flow stuck",
                                "BC_SID_LOW_RESERVOIR_TEXT" to "Little insulin",
                                "BC_TITLE_LOW_SG" to "Sensor low %s",
                            ),
                        ),
                    ),
            )

        fun vocabulary(code: Long) = LoadedVocabulary(PKG, code, emptyMap(), WORDS_OF_MINIMED, emptyMap(), emptyList(), layout = true)
    }
}
