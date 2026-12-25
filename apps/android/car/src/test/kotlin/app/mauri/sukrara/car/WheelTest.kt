// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.graphics.Bitmap
import android.media.session.PlaybackState
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.valueOldAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

/**
 * *Glucose behind the wheel* (docs/58 "Behind the wheel") in a car that keeps the first picture of each title for good ([StandInWheel]). At
 * every second of every test here, what stands there is the song's own cover, or a number that is still current, of the person whose glucose
 * Sukrara has now ([Drives.look]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WheelTest {
    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()

    @Before fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Madrid"))
        Locale.setDefault(Locale.UK)
        ClockText.hour24Source = { true }
    }

    @After fun tearDown() {
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
        ClockText.hour24Source = null
    }

    /** One car and one phone, for as many drives as a test wants. */
    private class Drives(
        private val test: TestScope,
        start: String,
    ) {
        private var from = Instant.parse(start).epochSecond - test.testScheduler.currentTime / 1000
        val now: Long get() = from + test.testScheduler.currentTime / 1000

        val wheel = StandInWheel()
        val painter = Painter()
        val watch = Watch()
        var record: StateStore<CarRecord> = InMemoryStateStore(CarRecord())
        private lateinit var car: StandInCar
        private var controller: CarController? = null
        private var drive = Job()

        private var song = SONGS.first()
        private var glucose = GlucoseState.Initial.copy(service = ServiceState.Running)
        private var choices = CarChoices(on = true, wheel = true)

        /** How much later than its second a number may go, s. */
        var grace = 1L

        /** For how many seconds there was a number. */
        var seen = 0
            private set

        val number: Int? get() = Painter.WHEEL[wheel.picture]?.latest?.mgdl

        /** The car connects as [song] plays, or Sukrara starts again in it. */
        fun connects(song: Song = this.song) {
            this.song = song
            val shelf = MemoryShelf("test")
            car = StandInCar(test.backgroundScope, shelf, wheel)
            watch.now = Music("A", "com.music", song, PLAYING)
            drive = Job(test.backgroundScope.coroutineContext[Job])
            val scope = CoroutineScope(test.backgroundScope.coroutineContext + drive)
            val memory = StoredWheel(record)
            controller =
                CarController(
                    scope = scope,
                    life = CardLife(test.backgroundScope, car, shelf) { test.testScheduler.currentTime },
                    watch = watch,
                    remote = NoRemote(),
                    painter = painter,
                    shelf = shelf,
                    wheel = memory,
                    access = { true },
                    own = { Song("Sukrara", null, null, 0, null) },
                    nowS = { now },
                    log = {},
                )
            runBlocking { memory.load() }
            says()
        }

        private fun says() {
            controller?.scene(CarScene(choices, connected = true, CarFacts(), glucose))
            test.runCurrent()
        }

        fun plays(song: Song) {
            this.song = song
            watch.listener?.song(song)
            test.runCurrent()
        }

        /** A reading of [agoS] seconds ago comes. */
        fun reads(
            mgdl: Int,
            agoS: Long = 0,
            spec: SourceSpec = glucose.spec ?: SourceSpec.YourSensor,
            name: String? = glucose.name,
        ) {
            val r = Reading(Instant.ofEpochSecond(now - agoS), mgdl, null, SourceId.Libre3)
            glucose = glucose.copy(spec = spec, name = name, latest = r, recent = listOf(r))
            says()
            look()
        }

        fun chooses(choices: CarChoices) {
            this.choices = choices
            says()
            test.advanceTimeBy(painter.takes + 1)
            look()
        }

        /** The clock's own look, once a minute in the module. */
        fun looks() = controller!!.look()

        fun passes(seconds: Long) =
            repeat(seconds.toInt()) {
                test.advanceTimeBy(1_000)
                test.runCurrent()
                look()
            }

        /** Sukrara ends without a word: the music app's own card is what Android Auto has now, with the song's own title and cover. */
        fun crashes() {
            drive.cancel()
            wheel.gets(song.title, song.cover ?: DARK)
            look()
        }

        /** The phone leaves the car, which hears nothing more: what stood there stays. Sukrara can't help that (docs/58). */
        fun leaves() {
            drive.cancel()
            test.advanceTimeBy(60_000)
        }

        /** Until [time], while no car is there. */
        fun sleepsUntil(time: Long) {
            require(time > now)
            from += time - now
        }

        /** What this test is about. */
        fun look() {
            val stands = Painter.WHEEL[wheel.picture] ?: return
            val r = stands.latest!!
            val old = stands.valueOldAt(r.t.epochSecond)!!
            val at = "${wheel.title}: ${r.mgdl} of ${r.t}, at ${Instant.ofEpochSecond(now)}"
            assertTrue("an old number, $at", now < old + grace)
            assertEquals("another's number, $at", glucose.spec to glucose.name, stands.spec to stands.name)
            assertTrue("a number and the song's own title, $at", wheel.title!!.contains(" · " + ClockText.time(r.t.epochSecond) + " · "))
            assertTrue("switched off, $at", choices.on && choices.wheel)
            seen++
        }
    }

    private fun drives(
        start: String = "2026-12-25T15:45:20Z",
        test: suspend TestScope.(Drives) -> Unit,
    ) = runTest { test(Drives(this, start)) }

    @Test fun `each reading has a title of its own, with its time and date, and never its value`() =
        drives { d ->
            d.reads(124)
            d.connects()
            assertEquals("Van Gogh · 16:45 · 25 Dec 2026", d.wheel.title)
            assertEquals(124, d.number)
            d.passes(60)
            d.reads(118)
            assertEquals(118, d.number)
            assertEquals(listOf("Van Gogh · 16:45 · 25 Dec 2026", "Van Gogh · 16:46 · 25 Dec 2026"), d.wheel.titles)
        }

    @Test fun `the song that comes again within one reading brings that same number`() =
        drives { d ->
            d.reads(124)
            d.connects()
            d.plays(SONGS[1])
            assertEquals("Bohemian Rhapsody · 16:45 · 25 Dec 2026", d.wheel.title)
            d.plays(SONGS[0])
            assertEquals(124, d.number)
        }

    @Test fun `no reading for five minutes, the song's own title and cover are back`() =
        drives { d ->
            d.reads(124)
            d.connects()
            d.passes(300)
            assertEquals(124, d.number)
            d.passes(2)
            assertEquals("Van Gogh", d.wheel.title)
            assertEquals(COVER, d.wheel.picture)
            d.passes(1_200)
            assertEquals("and stay", "Van Gogh", d.wheel.title)
            d.reads(90)
            assertEquals(90, d.number)
        }

    @Test fun `the same song at the same minute of another day, or another year, brings back nothing`() =
        drives { d ->
            for (day in listOf("2026-12-25", "2026-12-26", "2027-12-25", "2027-12-26")) {
                val time = Instant.parse("${day}T16:00:20Z").epochSecond
                d.sleepsUntil(time)
                val mgdl = 100 + d.wheel.titles.size
                d.reads(mgdl)
                d.connects(SONGS[0])
                assertEquals(day, mgdl, d.number)
                d.passes(400)
                d.leaves()
            }
        }

    @Test fun `the hour that comes twice as summer time ends has no number until it is over`() =
        drives("2026-10-25T00:30:20Z") { d ->
            d.reads(124)
            d.connects()
            assertEquals("Van Gogh · 02:30 · 25 Oct 2026", d.wheel.title)
            d.leaves()
            d.sleepsUntil(Instant.parse("2026-10-25T01:30:20Z").epochSecond)
            d.reads(61)
            d.connects()
            assertEquals("02:30 again: its title had 124", "Van Gogh", d.wheel.title)
            d.passes(40)
            d.reads(60)
            assertEquals("Van Gogh · 02:31 · 25 Oct 2026", d.wheel.title)
            assertEquals(60, d.number)
        }

    @Test fun `a phone that goes to a zone further west waits until its clock is past the last title`() =
        drives { d ->
            d.reads(124)
            d.connects()
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Lisbon"))
            d.looks()
            d.passes(1)
            assertEquals("Van Gogh", d.wheel.title)
            d.passes(60)
            d.reads(120)
            assertNull(d.number)
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Madrid"))
            d.passes(60)
            d.reads(119)
            assertEquals(119, d.number)
        }

    @Test fun `another person's or source's number within the same minute has no title of its own, and waits for the next`() =
        drives { d ->
            d.reads(124)
            d.connects()
            d.passes(5)
            d.reads(61, spec = SourceSpec.TheirSukrara, name = "Ana")
            assertEquals("Van Gogh", d.wheel.title)
            d.crashes()
            d.passes(5)
            d.connects()
            assertNull("nor after a restart", d.number)
            d.passes(60)
            d.reads(60)
            assertEquals(60, d.number)
            d.passes(1)
            d.reads(150, agoS = 130, spec = SourceSpec.YourSensor, name = null)
            assertNull("a source whose newest is from before", d.number)
        }

    @Test fun `a number that is corrected goes, and the next minute's comes`() =
        drives { d ->
            d.reads(124)
            d.connects()
            d.passes(10)
            d.reads(80, agoS = 10)
            assertEquals("Van Gogh", d.wheel.title)
            d.passes(60)
            d.reads(79)
            assertEquals(79, d.number)
        }

    @Test fun `two readings in one minute, the title goes when the first of them is old`() =
        drives("2026-12-25T15:45:01Z") { d ->
            d.reads(124)
            d.connects()
            d.passes(58)
            d.reads(121)
            assertEquals("the car has the first one still", 124, d.number)
            d.plays(SONGS[1])
            assertEquals(121, d.number)
            d.plays(SONGS[0])
            d.passes(300)
            assertNull(d.number)
        }

    @Test fun `Sukrara that ends without a word leaves the music's own title, and knows its titles when it is back`() =
        drives { d ->
            d.reads(124)
            d.connects()
            d.crashes()
            assertEquals(COVER, d.wheel.picture)
            d.passes(20)
            d.connects()
            assertEquals(124, d.number)
        }

    @Test fun `what can't be written down doesn't go out`() =
        drives { d ->
            d.record =
                object : StateStore<CarRecord> {
                    override val data: Flow<CarRecord> = InMemoryStateStore(CarRecord()).data

                    override suspend fun update(transform: (CarRecord) -> CarRecord) = error("no space left")
                }
            d.reads(124)
            d.connects()
            d.passes(60)
            d.reads(120)
            assertEquals(listOf("Van Gogh"), d.wheel.titles)
            d.leaves()
            d.record =
                object : StateStore<CarRecord> {
                    override val data: Flow<CarRecord> get() = error("can't be read")

                    override suspend fun update(transform: (CarRecord) -> CarRecord) = Unit
                }
            d.connects()
            assertEquals(listOf("Van Gogh"), d.wheel.titles)
        }

    @Test fun `switched off, no monitoring, no picture in time, each gives the song's own title back`() =
        drives { d ->
            d.reads(124)
            d.connects()
            d.chooses(CarChoices(on = true))
            assertEquals("Van Gogh", d.wheel.title)
            d.chooses(CarChoices(on = true, wheel = true))
            assertEquals("the same reading's", 124, d.number)
            d.chooses(CarChoices(on = false, wheel = true))
            assertEquals("Van Gogh", d.wheel.title)
            d.passes(30)
            d.chooses(CarChoices(on = true, wheel = true))
            assertEquals(124, d.number)
            d.painter.hangs = true
            d.grace = PictureAge.GRACE_S + 1
            d.passes(300)
            d.reads(100)
            d.passes(60)
            assertEquals("Van Gogh", d.wheel.title)
        }

    @Test fun `a drawing that takes until the number is old goes out without it`() =
        drives { d ->
            d.painter.takes = 20_000
            d.reads(124, agoS = 290)
            d.connects()
            d.passes(25)
            assertEquals(listOf("Van Gogh"), d.wheel.titles)
        }

    @Test fun `without music, Sukrara's own card has no number behind the wheel`() =
        drives { d ->
            d.reads(124)
            d.chooses(CarChoices(on = true, ownCard = true, wheel = true))
            d.connects()
            assertEquals(124, d.number)
            d.watch.listener!!.music(null)
            d.passes(5)
            assertEquals("Sukrara", d.wheel.title)
        }

    @Test fun `long names that begin alike keep their time and date`() =
        drives { d ->
            d.reads(124)
            d.connects(LONG[0])
            assertEquals("Symphony No. 5 in C minor, Op. 67… · 16:45 · 25 Dec 2026", d.wheel.title)
            d.passes(60)
            d.reads(90)
            assertEquals(90, d.number)
            d.passes(60)
            d.plays(LONG[2])
            d.reads(80)
            assertEquals(80, d.number)
        }

    /**
     * Many drives at the same time of the day, with few songs, so that titles would come again all the time: readings, silences, persons,
     * corrections, crashes, switches, zones and slow phones as they come.
     */
    @Test fun `a winter of drives, and never an old number`() {
        for (seed in 1..12) {
            drives("2026-10-20T06:00:00Z") { d ->
                val any = Random(seed)
                d.painter.takes = listOf(0L, 40, 700)[seed % 3]
                // a timer's second, its slack and the slowest drawing
                d.grace = 3
                val every = listOf(60L, 300)[seed % 2]
                for (day in 1..10) {
                    d.sleepsUntil(Instant.parse("2026-10-20T06:00:00Z").epochSecond + day * 86_400L)
                    d.reads(any.nextInt(40, 300), agoS = any.nextLong(0, every))
                    d.connects(SONGS.random(any))
                    repeat(12) {
                        d.passes(any.nextLong(20, 90))
                        when (any.nextInt(20)) {
                            in 0..5 -> {
                                d.reads(any.nextInt(40, 300), any.nextLong(0, 30))
                            }

                            in 6..11 -> {
                                d.plays((SONGS + LONG).random(any))
                            }

                            12 -> {
                                d.reads(any.nextInt(40, 300), any.nextLong(0, 200), SourceSpec.TheirSukrara, "Ana")
                            }

                            13 -> {
                                d.reads(any.nextInt(40, 300), any.nextLong(0, 200), SourceSpec.YourSensor, null)
                            }

                            14 -> {
                                d.crashes().also { d.passes(4) }.also { d.connects() }
                            }

                            15 -> {
                                d
                                    .chooses(
                                        CarChoices(on = true),
                                    ).also { d.passes(9) }
                                    .also { d.chooses(CarChoices(on = true, wheel = true)) }
                            }

                            16 -> {
                                TimeZone.setDefault(TimeZone.getTimeZone(ZONES.random(any))).also { d.looks() }
                            }

                            17 -> {
                                d.passes(200)
                            }

                            else -> {
                                d.passes(5)
                            }
                        }
                    }
                    d.leaves()
                }
                assertTrue("seed $seed: a number for ${d.seen} s only", d.seen > 1_000)
            }
        }
    }

    private companion object {
        val PLAYING = Play(PlaybackState.STATE_PLAYING, 1_000, 1f, 5_000, Play.FORWARDED)
        val COVER: Bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val SONGS = listOf("Van Gogh", "Bohemian Rhapsody", "Intro.", "Intro").map { Song(it, "Ana", null, 200_000, COVER) }
        val LONG =
            listOf("I. Allegro con brio", "II. Andante con moto", "III. Scherzo")
                .map { Song("Symphony No. 5 in C minor, Op. 67: $it", "Ana", null, 200_000, COVER) }
        val ZONES = listOf("Europe/Madrid", "Europe/Lisbon", "Europe/Helsinki")
    }
}
