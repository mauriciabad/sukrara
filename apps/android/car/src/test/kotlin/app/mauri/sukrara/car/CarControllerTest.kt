// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.media.session.PlaybackState
import android.net.Uri
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.graph.nextCardChangeAt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Instant

/** When the card says what: scripts of the music, the car and the glucose against what our session was told, in order (#366). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CarControllerTest {
    private val start = Instant.parse("2026-12-24T14:32:00Z").epochSecond

    private val playing = Play(PlaybackState.STATE_PLAYING, 1_000, 1f, 5_000, Play.FORWARDED)
    private val paused = playing.copy(state = PlaybackState.STATE_PAUSED, speed = 0f)
    private val cover = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
    private val one = Song("One", "Ana", "First", 200_000, cover)
    private val two = Song("Two", "Ana", "First", 180_000, null)
    private val a = Music("A", "com.music.a", one, playing)
    private val b = Music("B", "com.music.b", Song("Podcast", "Ben", null, 0, null), playing)

    private val apart = CarFacts(PictureWay.Apart)
    private val scene = CarScene(CarChoices(on = true, ownCard = true), connected = true, facts = apart, glucose = glucose(124, start))

    private fun glucose(
        mgdl: Int,
        at: Long,
        spec: SourceSpec = SourceSpec.YourSensor,
    ): GlucoseState {
        val r = Reading(Instant.ofEpochSecond(at), mgdl, null, SourceId.Libre3)
        return GlucoseState.Initial.copy(spec = spec, latest = r, recent = listOf(r), service = ServiceState.Running)
    }

    /** What the session was told, one line each: `playing`, `One +g` (with glucose), `One` (its own cover), `close`, `drop`. */
    private class Card(
        private val shelf: Shelf,
    ) : CardSession {
        val told = mutableListOf<String>()
        val songs = mutableListOf<Song>()
        var keys: PendingIntent? = null
        var buttons: MusicRemote? = null

        override fun open(
            tap: PendingIntent?,
            keys: PendingIntent?,
            remote: MusicRemote,
        ) {
            told += "open"
            this.keys = keys
            buttons = remote
        }

        override fun post(play: Play) {
            told += if (play.active) "playing" else "paused"
        }

        override fun post(
            song: Song,
            pictures: CarPictures,
        ) {
            songs += song
            told += song.title + if (shelf.pictures[pictures.address] in GLUCOSE) " +g" else ""
        }

        override fun close() {
            told += "close"
        }

        /** The next one is another session: the car has no picture of it. */
        override fun drop() {
            told += "drop"
            shelf.holds = null
        }

        fun new(): List<String> = told.toList().also { told.clear() }
    }

    private class Shelf : CoverShelf {
        val pictures = mutableMapOf<Uri, Bitmap>()

        /** The car opens every picture, as for a card in front; [blind] = none from now on. */
        var blind = false

        /** The last one it opened of this session. */
        var holds: Bitmap? = null
        override val opened = MutableSharedFlow<Uri>(extraBufferCapacity = 99)

        override fun put(picture: Bitmap): Uri =
            Uri.parse("content://test/${pictures.size}").also {
                pictures[it] = picture
                if (!blind) carOpens(it)
            }

        fun carOpens(address: Uri) {
            holds = pictures[address]
            opened.tryEmit(address)
        }

        override fun clear() = pictures.clear()
    }

    private class Watch : MusicWatch {
        var now: Music? = null
        var allowed = true
        var broken = false
        var calls = false
        var way: KeyWay? = KeyWay(null)
        var listener: MusicWatch.Listener? = null

        override fun wakes() = way

        override fun inCall() = calls

        override fun start(listener: MusicWatch.Listener): Boolean {
            if (broken) error("a phone that fails")
            if (!allowed) return false
            this.listener = listener
            listener.music(now)
            return true
        }

        override fun stop() {
            listener = null
        }
    }

    /** Draws in [takes] ms; [broken] = it can't; [hangs] = never comes back. */
    private class Painter : CoverPainter {
        var takes = 0L
        var broken = false
        var hangs = false
        val asked = mutableListOf<CoverRequest>()

        override suspend fun paint(request: CoverRequest): Covers? {
            asked += request
            if (hangs) awaitCancellation()
            delay(takes)
            if (broken) return null
            val picture = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            if (request.hasGlucose) GLUCOSE[picture] = request.glucose.latest?.mgdl
            return Covers(picture, request.song?.cover ?: DARK, accent = 1)
        }
    }

    private class Run(
        test: TestScope,
        start: Long,
    ) {
        val shelf = Shelf()
        val card = Card(shelf)
        val watch = Watch()
        val painter = Painter()
        val log = mutableListOf<String>()
        val sent = mutableListOf<CarCommand>()
        var access = true
        val now = { start + test.testScheduler.currentTime / 1000 }
        val controller =
            CarController(
                scope = test.backgroundScope,
                session = card,
                watch = watch,
                remote =
                    object : MusicRemote {
                        override fun send(command: CarCommand) {
                            sent += command
                        }
                    },
                painter = painter,
                shelf = shelf,
                access = { access },
                own = OwnCard({ Song("Sukrara", "Glucose", null, 0, null) }, { null }),
                nowS = now,
                log = { log += it },
                elapsedMs = { test.testScheduler.currentTime },
            )

        /** The driver puts another card in front: the car opens no cover of ours any more. */
        fun swipedAway() {
            shelf.blind = true
        }

        /** Ours is in front again: the car opens the newest. @return the number that stands until that is drawn; null = none. */
        fun swipedBack(): Int? {
            val first = shelf.holds
            shelf.blind = false
            shelf.carOpens(shelf.pictures.keys.last())
            return GLUCOSE[first]
        }
    }

    private fun car(test: suspend TestScope.(Run) -> Unit) = runTest { test(Run(this, start)) }

    /** The car is there and [music] plays; what that told the session is read away. */
    private fun TestScope.driving(
        run: Run,
        music: Music? = a,
    ) {
        run.watch.now = music
        run.controller.scene(scene)
        runCurrent()
        run.card.new()
    }

    @Test fun `a car that connects while music plays shows its song with the glucose`() =
        car { run ->
            run.watch.now = a
            run.controller.scene(scene)
            assertEquals("the state first, the song waits for its picture", listOf("open", "playing"), run.card.new())
            runCurrent()
            assertEquals(listOf("One +g"), run.card.new())
            assertEquals(OnCard(music = "com.music.a"), run.controller.onCard.value)
            assertEquals(one, run.card.songs.single())
        }

    @Test fun `every state follows the music's at once, none is swallowed`() =
        car { run ->
            driving(run)
            for (s in listOf(paused, playing, paused, playing)) run.watch.listener!!.play(s)
            assertEquals(listOf("paused", "playing", "paused", "playing"), run.card.new())
        }

    @Test fun `an own alarm that pauses the music for ten seconds changes nothing but the state`() =
        car { run ->
            driving(run)
            run.watch.listener!!.play(paused)
            advanceTimeBy(10_000)
            run.watch.listener!!.play(playing)
            runCurrent()
            assertEquals("the same card, the same song, started after the music: in front", listOf("paused", "playing"), run.card.new())
            assertEquals(1, run.painter.asked.size)
        }

    @Test fun `the next song waits for its picture, but not long`() =
        car { run ->
            driving(run)
            run.painter.takes = 100
            run.watch.listener!!.song(two)
            advanceTimeBy(99)
            assertEquals(emptyList<String>(), run.card.new())
            advanceTimeBy(2)
            assertEquals(listOf("Two +g"), run.card.new())

            run.painter.takes = 1_000
            run.watch.listener!!.song(one)
            advanceTimeBy(301)
            assertEquals("its own cover meanwhile", listOf("One"), run.card.new())
            assertEquals("the glucose isn't up", OnCard(), run.controller.onCard.value)
            advanceTimeBy(700)
            assertEquals(listOf("One +g"), run.card.new())
        }

    @Test fun `songs skipped quickly never bring back an old one`() =
        car { run ->
            driving(run)
            run.painter.takes = 200
            repeat(5) { i ->
                run.watch.listener!!.song(if (i % 2 == 0) two else one)
                advanceTimeBy(150)
            }
            advanceTimeBy(1_000)
            val told = run.card.new()
            assertEquals("the last one skipped to, with its picture", "Two +g", told.last())
            assertEquals("no picture of a song that was skipped", 1, told.count { it.endsWith("+g") })
        }

    @Test fun `another app that starts makes ours start again after it`() =
        car { run ->
            driving(run)
            run.watch.listener!!.music(b)
            assertEquals(listOf("open", "paused", "playing"), run.card.new())
            runCurrent()
            assertEquals(listOf("Podcast +g"), run.card.new())
            assertEquals(OnCard(music = "com.music.b"), run.controller.onCard.value)
        }

    @Test fun `without music Sukrara's own card, never playing, and the music's again`() =
        car { run ->
            driving(run)
            run.watch.listener!!.music(null)
            runCurrent()
            assertEquals(listOf("open", "paused", "Sukrara +g"), run.card.new())
            assertEquals(OnCard(own = true), run.controller.onCard.value)
            run.watch.listener!!.music(a)
            runCurrent()
            assertEquals(listOf("open", "playing", "One +g"), run.card.new())
        }

    @Test fun `with Sukrara's own card off nothing is there without music`() =
        car { run ->
            driving(run)
            run.controller.scene(scene.copy(choices = CarChoices(on = true, ownCard = false)))
            runCurrent()
            assertEquals(emptyList<String>(), run.card.new())
            run.watch.listener!!.music(null)
            runCurrent()
            assertEquals(listOf("close"), run.card.new())
        }

    @Test fun `a reading is a new picture of the same song, a heartbeat isn't`() =
        car { run ->
            driving(run)
            val same = scene.glucose.copy(monitoringStartedAt = Instant.EPOCH, sensorOf = SourceSpec.YourSensor)
            run.controller.scene(scene.copy(glucose = same))
            runCurrent()
            assertEquals(emptyList<String>(), run.card.new())
            advanceTimeBy(60_000)
            run.controller.scene(scene.copy(glucose = glucose(130, start + 60)))
            runCurrent()
            assertEquals(listOf("One +g"), run.card.new())
        }

    @Test fun `without a new reading it is drawn again at each step of its age`() =
        car { run ->
            driving(run)
            var next = scene.glucose.nextCardChangeAt(start)
            while (next != null && next < start + 25 * 60) {
                advanceTimeBy((next - run.now()) * 1000 - 1_000)
                runCurrent()
                assertEquals("not before", emptyList<String>(), run.card.new())
                advanceTimeBy(2_000)
                runCurrent()
                assertEquals("at $next", listOf("One +g"), run.card.new())
                next = scene.glucose.nextCardChangeAt(run.now())
                assertEquals(
                    next,
                    run.painter.asked
                        .last()
                        .step,
                )
            }
            assertTrue("struck at 5 minutes and no readings at 20 are steps", run.painter.asked.size >= 3)
        }

    @Test fun `a picture that is due and never comes closes the card, one that comes later brings it back`() =
        car { run ->
            driving(run)
            run.painter.hangs = true
            val step = scene.glucose.nextCardChangeAt(start)!!
            advanceTimeBy((step - start) * 1000 + 29_000)
            assertEquals(emptyList<String>(), run.card.new())
            advanceTimeBy(3_000)
            assertEquals(listOf("close"), run.card.new())
            assertEquals(OnCard(), run.controller.onCard.value)
            assertEquals(1, run.log.count { "no picture in time" in it })
            run.watch.listener!!.play(paused)
            run.watch.listener!!.play(playing)
            assertEquals("nothing stands", emptyList<String>(), run.card.new())
            run.painter.hangs = false
            run.controller.scene(scene.copy(glucose = glucose(130, run.now())))
            runCurrent()
            assertEquals(listOf("open", "playing", "One +g"), run.card.new())
        }

    @Test fun `a new reading whose picture never comes closes the card too`() =
        car { run ->
            driving(run)
            run.painter.hangs = true
            run.controller.scene(scene.copy(glucose = glucose(62, start)))
            advanceTimeBy(20_000)
            // more news must not put it off
            run.controller.scene(scene.copy(glucose = glucose(61, start)))
            advanceTimeBy(9_000)
            assertEquals(emptyList<String>(), run.card.new())
            advanceTimeBy(2_000)
            assertEquals(listOf("close"), run.card.new())
        }

    @Test fun `a phone that slept over the picture's step shows nothing old when it wakes`() =
        car { run ->
            var slept = 0L
            val card = run.card
            val controller =
                CarController(
                    backgroundScope,
                    card,
                    run.watch,
                    object : MusicRemote {
                        override fun send(command: CarCommand) = Unit
                    },
                    run.painter,
                    run.shelf,
                    { true },
                    OwnCard({ two }, { null }),
                    { run.now() + slept },
                    {},
                )
            run.watch.now = a
            controller.scene(scene)
            runCurrent()
            card.new()
            slept = 3_600
            controller.look()
            assertEquals("before anything is drawn", "close", card.new().first())
            runCurrent()
            assertEquals(listOf("open", "playing", "One +g"), card.new())
        }

    @Test fun `a cover that can't be drawn takes the glucose off, and is tried again`() =
        car { run ->
            driving(run)
            run.painter.broken = true
            run.controller.scene(scene.copy(glucose = glucose(62, start)))
            runCurrent()
            assertEquals(listOf("One"), run.card.new())
            run.painter.broken = false
            run.controller.look()
            runCurrent()
            assertEquals(listOf("One +g"), run.card.new())
        }

    @Test fun `another person's or source's glucose never waits for the next picture`() =
        car { run ->
            driving(run)
            run.painter.takes = 500
            run.controller.scene(scene.copy(glucose = glucose(180, start, SourceSpec.TheirSukrara)))
            assertEquals("off at once", listOf("One"), run.card.new())
            advanceTimeBy(501)
            assertEquals(listOf("One +g"), run.card.new())
            val none = GlucoseState.Initial.copy(spec = SourceSpec.TheirSukrara, service = ServiceState.Running)
            run.controller.scene(scene.copy(glucose = none))
            assertEquals("its history went", listOf("One"), run.card.new())
        }

    @Test fun `off, no car, no monitoring and no access each take the card away`() =
        car { run ->
            for (gone in listOf(
                scene.copy(choices = CarChoices(on = false)),
                scene.copy(connected = false),
                scene.copy(glucose = scene.glucose.copy(service = ServiceState.NotRunning)),
                scene.copy(facts = CarFacts(PictureWay.Together)),
            )) {
                driving(run)
                run.controller.scene(gone)
                assertEquals(listOf("close"), run.card.new())
                assertEquals(OnCard(), run.controller.onCard.value)
                runCurrent()
                assertEquals(emptyList<String>(), run.card.new())
            }
            driving(run)
            run.controller.end()
            assertEquals(listOf("close"), run.card.new())
            assertNull(run.watch.listener)
        }

    @Test fun `the access taken away during a song ends the mirror at the next look, given back it returns`() =
        car { run ->
            driving(run)
            run.access = false
            run.controller.look()
            assertNull("no other app is listened to any more", run.watch.listener)
            runCurrent()
            assertEquals("nor is there a card of Sukrara's own", listOf("close"), run.card.new())
            run.access = true
            run.watch.allowed = false
            run.controller.look()
            runCurrent()
            assertEquals("Android refuses all the same", emptyList<String>(), run.card.new())
            run.watch.allowed = true
            run.controller.look()
            runCurrent()
            assertEquals(listOf("open", "playing", "One +g"), run.card.new())
        }

    @Test fun `a failure closes the card and ends there`() =
        car { run ->
            run.watch.now = a
            val broken =
                CarController(
                    backgroundScope,
                    object : CardSession by run.card {
                        override fun post(play: Play): Unit = error("a phone that refuses")
                    },
                    run.watch,
                    object : MusicRemote {
                        override fun send(command: CarCommand) = Unit
                    },
                    run.painter,
                    run.shelf,
                    { true },
                    OwnCard({ one }, { null }),
                    run.now,
                    {},
                )
            broken.scene(scene)
            assertEquals("close", run.card.new().last())
            runCurrent()
            assertEquals(OnCard(), broken.onCard.value)
            assertEquals("no picture comes after it", emptyList<String>(), run.card.new())
        }

    @Test fun `the parked check's letters need no glucose to be allowed, and are none`() =
        car { run ->
            run.watch.now = a
            run.controller.scene(scene.copy(facts = CarFacts(PictureWay.Together)))
            runCurrent()
            assertEquals("an unchecked car", emptyList<String>(), run.card.new())
            run.controller.scene(scene.copy(facts = CarFacts(PictureWay.Together), letter = 'A'))
            runCurrent()
            assertEquals(listOf("open", "playing", "One"), run.card.new())
            assertEquals(OnCard(), run.controller.onCard.value)
            assertFalse(
                run.painter.asked
                    .last()
                    .hasGlucose,
            )
            run.controller.scene(scene.copy(facts = CarFacts(PictureWay.Together)))
            assertEquals(listOf("close"), run.card.new())
        }

    @Test fun `no word of the song is changed, and none has the value`() =
        car { run ->
            driving(run)
            run.controller.scene(scene.copy(glucose = glucose(130, start)))
            runCurrent()
            run.watch.listener!!.song(two)
            runCurrent()
            run.watch.listener!!.music(null)
            runCurrent()
            val said =
                run.card.songs
                    .map { it.copy(cover = null) }
                    .toSet()
            assertEquals(setOf(one.copy(cover = null), two, Song("Sukrara", "Glucose", null, 0, null)), said)
            assertTrue(run.log.none { l -> l.any(Char::isDigit) || "One" in l })
        }

    @Test fun `every picture that the car doesn't open is said, with the reading's age and nothing else`() =
        car { run ->
            run.shelf.blind = true
            driving(run)
            advanceTimeBy(10_001)
            run.watch.listener!!.song(two)
            advanceTimeBy(10_001)
            val lines = ShadowLog.getLogsForTag(CAR_TAG).map { it.msg }
            assertEquals(
                listOf(
                    "cover 0 posted, reading 0 s old",
                    "cover 0 not opened after 10 s",
                    "cover 1 posted, reading 10 s old",
                    "cover 1 not opened after 10 s",
                ),
                lines,
            )
            assertEquals("the person's log hears of it once", listOf("the car hasn't opened the cover's address"), run.log)
        }

    private fun TestScope.passes(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    private fun TestScope.reads(
        run: Run,
        mgdl: Int,
    ) {
        run.controller.scene(scene.copy(glucose = glucose(mgdl, run.now())))
        runCurrent()
    }

    /** Swiped away while 124 was current; the next reading has come, and the new card waits with it. What that told is read away. */
    private fun TestScope.waiting(run: Run) {
        driving(run)
        run.swipedAway()
        passes(60_000)
        reads(run, 120)
        passes(18_000)
        assertEquals(listOf("One +g", "One", "drop", "open", "paused", "One", "One +g"), run.card.new())
    }

    @Test fun `swiped away for two minutes, no old number stands when the driver swipes back`() =
        car { run ->
            driving(run)
            run.swipedAway()
            passes(60_000)
            reads(run, 120)
            assertEquals(listOf("One +g"), run.card.new())
            passes(9_999)
            assertEquals("a card in front may take a moment", emptyList<String>(), run.card.new())
            passes(1)
            assertEquals("the car holds 124: is the driver back by now?", listOf("One"), run.card.new())
            passes(2_000)
            assertEquals("no: the card goes, and 124 with it", listOf("drop"), run.card.new())
            passes(CarController.FORGET_MS - 1)
            assertEquals(emptyList<String>(), run.card.new())
            passes(1)
            assertEquals("behind the driver's card, and without a number", listOf("open", "paused", "One"), run.card.new())
            passes(2_000)
            assertEquals(listOf("One +g"), run.card.new())
            assertEquals(OnCard(music = "com.music.a"), run.controller.onCard.value)
            passes(45_000)
            reads(run, 118)
            passes(20_000)
            assertEquals("a new cover, and nothing is replaced again", listOf("One +g"), run.card.new())

            assertNull("no number of ours until the newest is there", run.swipedBack())
            runCurrent()
            assertEquals("perhaps they only pass by", emptyList<String>(), run.card.new())
            passes(CarController.PASSING_MS)
            assertEquals("asked once more, and it is in front", listOf("One +g", "playing"), run.card.new())
            assertEquals(118, GLUCOSE[run.shelf.holds])
            passes(40_000)
            reads(run, 115)
            passes(20_000)
            assertEquals("as before it was left", listOf("One +g"), run.card.new())
        }

    @Test fun `away for forty minutes, the card was replaced once`() =
        car { run ->
            driving(run)
            run.swipedAway()
            for (i in 1..40) {
                passes(60_000)
                reads(run, 124 - i)
            }
            passes(20_000)
            val told = run.card.new()
            assertEquals(1, told.count { it == "drop" })
            assertEquals(1, told.count { it == "open" })
            assertFalse("it never took the front", "playing" in told)
            assertEquals("the log says it once", 1, run.log.count { "another card" in it })
            assertNull(run.swipedBack())
            passes(CarController.PASSING_MS)
            assertEquals(84, GLUCOSE[run.shelf.holds])
            assertEquals("playing", run.card.new().last())
        }

    @Test fun `without any new reading it is the picture's own next step that counts`() =
        car { run ->
            driving(run)
            run.swipedAway()
            passes((scene.glucose.nextCardChangeAt(start)!! - start) * 1000 - 1_000)
            assertEquals("still what every surface shows", emptyList<String>(), run.card.new())
            passes(20_000)
            assertEquals(listOf("One +g", "One", "drop", "open", "paused", "One", "One +g"), run.card.new())
        }

    @Test fun `back and forth quickly nothing is replaced`() =
        car { run ->
            driving(run)
            repeat(5) {
                run.swipedAway()
                passes(5_000)
                assertEquals("the current one, at once", 124, run.swipedBack())
                passes(1_000)
            }
            assertEquals(emptyList<String>(), run.card.new())
            run.swipedAway()
            reads(run, 120)
            passes(9_000)
            assertEquals("for a moment the one before, whose successor is seconds old", 124, run.swipedBack())
            passes(30_000)
            assertEquals(listOf("One +g"), run.card.new())
        }

    @Test fun `a swipe over the waiting card to the next one doesn't bring it to the front`() =
        car { run ->
            waiting(run)
            run.swipedBack()
            runCurrent()
            run.swipedAway()
            passes(30_000)
            assertEquals("asked, and nobody opened it", listOf("One +g"), run.card.new())
            reads(run, 117)
            passes(18_000)
            assertEquals(
                "the car holds 120 since then: once more, and it waits again",
                listOf("One +g", "One", "drop", "open", "paused", "One", "One +g"),
                run.card.new(),
            )
            run.swipedBack()
            passes(CarController.PASSING_MS)
            assertEquals(listOf("One +g", "playing"), run.card.new())
        }

    @Test fun `a car that takes long for every cover isn't asked without end`() =
        car { run ->
            waiting(run)

            fun opensAfter(ms: Long) {
                passes(ms)
                run.shelf.carOpens(
                    run.shelf.pictures.keys
                        .last(),
                )
                runCurrent()
            }
            opensAfter(6_000)
            passes(CarController.PASSING_MS)
            opensAfter(6_000)
            passes(CarController.PASSING_MS)
            assertEquals("asked, and asked again after a late answer", listOf("One +g", "One +g"), run.card.new())
            opensAfter(6_000)
            passes(20_000)
            assertEquals("the second late answer is one", listOf("playing"), run.card.new())
        }

    @Test fun `a car that loads a new card's first cover though nobody looks at it holds no number`() =
        car { run ->
            driving(run)
            run.swipedAway()
            reads(run, 120)
            passes(15_500)
            run.shelf.blind = false
            passes(1_000)
            run.swipedAway()
            passes(2_000)
            assertEquals(listOf("One +g", "One", "drop", "open", "paused", "One", "One +g"), run.card.new())
            assertNull(GLUCOSE[run.shelf.holds])
            reads(run, 117)
            passes(20_000)
            assertEquals("nothing old is held: nothing is replaced", listOf("One +g"), run.card.new())
        }

    @Test fun `another song alone makes no number old`() =
        car { run ->
            driving(run)
            run.swipedAway()
            run.watch.listener!!.song(two)
            passes(20_000)
            assertEquals(listOf("Two +g"), run.card.new())
            reads(run, 120)
            passes(18_000)
            assertEquals(listOf("Two +g", "Two", "drop", "open", "paused", "Two", "Two +g"), run.card.new())
            run.watch.listener!!.song(one)
            passes(20_000)
            assertEquals("the waiting card has the new song too", listOf("One +g"), run.card.new())
        }

    @Test fun `music that pauses and goes on while the driver has another card in front leaves it there`() =
        car { run ->
            waiting(run)
            for (s in listOf(paused, playing, paused, playing)) run.watch.listener!!.play(s)
            assertEquals(List(4) { "paused" }, run.card.new())
            run.watch.listener!!.play(paused)
            run.card.new()
            run.swipedBack()
            passes(CarController.PASSING_MS)
            assertEquals("ours again: the truth, which is paused", listOf("One +g", "paused"), run.card.new())
            run.watch.listener!!.play(playing)
            assertEquals(listOf("playing"), run.card.new())
        }

    @Test fun `paused by hand on the other card, it stays in front as the music goes on`() =
        car { run ->
            driving(run)
            run.swipedAway()
            run.watch.listener!!.play(paused)
            passes(60_000)
            reads(run, 120)
            passes(18_000)
            assertEquals("paused", run.card.new().first())
            run.watch.listener!!.play(playing)
            assertEquals(listOf("paused"), run.card.new())

            // passed on the way to another card, which gives the car a number again, and paused once more
            run.swipedBack()
            runCurrent()
            run.swipedAway()
            run.watch.listener!!.play(paused)
            passes(30_000)
            reads(run, 117)
            passes(18_000)
            run.card.new()
            run.watch.listener!!.play(playing)
            assertEquals("it goes on waiting", listOf("paused"), run.card.new())
        }

    @Test fun `a driver who comes back just as the card would go keeps it`() =
        car { run ->
            driving(run)
            run.swipedAway()
            reads(run, 120)
            passes(10_500)
            assertEquals(listOf("One +g", "One"), run.card.new())
            run.swipedBack()
            passes(30_000)
            assertEquals("the same card, playing all the time", listOf("One +g"), run.card.new())
            assertEquals(120, GLUCOSE[run.shelf.holds])
        }

    @Test fun `an app that begins a new session for each song leaves the driver's card in front`() =
        car { run ->
            waiting(run)
            run.watch.listener!!.music(a.copy(session = "A2"))
            assertEquals(listOf("open", "paused", "paused"), run.card.new())
            run.watch.listener!!.song(two)
            passes(20_000)
            assertEquals(listOf("Two +g"), run.card.new())
        }

    @Test fun `another music app that starts just after a reading doesn't bring the old number with it`() =
        car { run ->
            driving(run)
            run.swipedAway()
            reads(run, 120)
            passes(6_000)
            run.watch.listener!!.music(b)
            passes(1_999)
            assertEquals(listOf("One +g", "One"), run.card.new())
            passes(10_000)
            assertEquals("a new card in front, with the glucose at once", listOf("drop", "open", "playing", "Podcast +g"), run.card.new())
        }

    @Test fun `an alarm while away doesn't bring the old number to the front as the music goes on`() =
        car { run ->
            driving(run)
            run.swipedAway()
            passes(60_000)
            run.painter.takes = 600
            run.controller.scene(scene.copy(glucose = glucose(62, run.now())))
            passes(200)
            // the alarm of that reading, before its cover is drawn
            run.watch.listener!!.play(paused)
            passes(5_800)
            assertEquals(listOf("paused", "One +g"), run.card.new())
            run.watch.listener!!.play(playing)
            assertEquals("it isn't waited for the ten seconds, and ours doesn't start", listOf("One"), run.card.new())
            passes(20_000)
            assertEquals("the driver's card stays", listOf("drop", "open", "paused", "One", "One +g"), run.card.new())
            assertNull(run.swipedBack())
            passes(CarController.PASSING_MS)
            assertEquals(62, GLUCOSE[run.shelf.holds])
        }

    @Test fun `after a call the glucose comes back with the music, and no old number with it`() =
        car { run ->
            driving(run)
            run.watch.calls = true
            run.watch.listener!!.play(paused)
            run.swipedAway()
            passes(60_000)
            reads(run, 120)
            run.watch.calls = false
            passes(18_000)
            assertEquals(listOf("paused", "One +g", "One", "drop", "open", "paused", "One", "One +g"), run.card.new())
            run.watch.listener!!.play(playing)
            assertNull(run.swipedBack())
            assertEquals(listOf("playing"), run.card.new())
        }

    @Test fun `another music app that starts brings the glucose in front again`() =
        car { run ->
            waiting(run)
            run.watch.listener!!.music(b)
            runCurrent()
            assertEquals(listOf("open", "paused", "playing", "Podcast +g"), run.card.new())
            run.watch.listener!!.play(paused)
            run.watch.listener!!.play(playing)
            assertEquals(listOf("paused", "playing"), run.card.new())
        }

    @Test fun `switched off while away, nothing comes any more`() =
        car { run ->
            waiting(run)
            run.controller.scene(scene.copy(choices = CarChoices(on = false)))
            passes(60_000)
            assertEquals(listOf("close"), run.card.new())

            run.shelf.blind = false
            driving(run)
            run.swipedAway()
            reads(run, 110)
            passes(12_500)
            assertEquals(listOf("One +g", "One", "drop"), run.card.new())
            run.controller.end()
            passes(60_000)
            assertEquals("not even the new one that was due", emptyList<String>(), run.card.new())
        }

    @Test fun `an app over the whole screen replaces nothing, the covers are opened`() =
        car { run ->
            driving(run)
            for (i in 1..10) {
                passes(60_000)
                reads(run, 124 - i)
            }
            assertEquals(List(10) { "One +g" }, run.card.new())
        }

    @Test fun `a car that opens no picture at all keeps the card, which shows the song's own cover`() =
        car { run ->
            run.shelf.blind = true
            driving(run)
            for (i in 1..10) {
                passes(60_000)
                reads(run, 124 - i)
            }
            assertEquals(List(10) { "One +g" }, run.card.new())
        }

    @Test fun `what is pressed always reaches the music, and play on a card that says paused brings the truth`() =
        car { run ->
            driving(run)
            run.swipedAway()
            reads(run, 120)
            passes(10_500)
            assertEquals("the old card is about to end", "One", run.card.new().last())
            run.card.buttons!!.send(CarCommand.Pause)
            run.card.buttons!!.send(CarCommand.Play)
            assertEquals(listOf<CarCommand>(CarCommand.Pause, CarCommand.Play), run.sent)
            passes(8_000)
            assertEquals("which said playing: nobody was misled", listOf("drop", "open", "paused", "One", "One +g"), run.card.new())
            run.card.buttons!!.send(CarCommand.Next)
            assertEquals(emptyList<String>(), run.card.new())
            run.card.buttons!!.send(CarCommand.Play)
            assertEquals(listOf("playing"), run.card.new())
            assertEquals(listOf(CarCommand.Next, CarCommand.Play), run.sent.takeLast(2))
        }

    @Test fun `the bench can see what happens without it, and with no card until the music starts`() =
        car { run ->
            run.watch.now = a
            for ((away, told) in listOf(AwayCard.Stays to emptyList<String>(), AwayCard.Gone to listOf("One", "drop"))) {
                val s = scene.copy(facts = apart.copy(away = away))
                run.shelf.blind = false
                run.controller.scene(s)
                runCurrent()
                run.swipedAway()
                run.controller.scene(s.copy(glucose = glucose(120, run.now())))
                runCurrent()
                run.card.new()
                passes(60_000)
                assertEquals("$away", told, run.card.new())
                run.watch.listener!!.play(paused)
                run.card.new()
                run.watch.listener!!.play(playing)
                runCurrent()
                val again = if (away == AwayCard.Stays) listOf("playing") else listOf("open", "playing", "One +g")
                assertEquals("$away", again, run.card.new())
                run.controller.end()
                run.card.new()
            }
        }

    @Test fun `Sukrara's own card stands only where the media keys can be given back`() =
        car { run ->
            run.watch.way = null
            run.controller.scene(scene)
            runCurrent()
            assertEquals("nobody knows whom they would be taken from", emptyList<String>(), run.card.new())
            assertEquals("and the page can say so", OnCard(ownWaits = true), run.controller.onCard.value)
            val keys = PendingIntent.getBroadcast(RuntimeEnvironment.getApplication(), 0, Intent("a"), PendingIntent.FLAG_IMMUTABLE)
            run.watch.way = KeyWay(keys)
            run.controller.look()
            runCurrent()
            assertEquals(listOf("open", "paused", "Sukrara +g"), run.card.new())
            assertEquals(keys, run.card.keys)
            run.watch.way = null
            run.controller.look()
            runCurrent()
            assertEquals("asked once for as long as it stands", emptyList<String>(), run.card.new())
            run.watch.listener!!.music(a.copy(keys = keys))
            assertEquals(keys, run.card.keys)
        }

    @Test fun `a phone that fails to say what plays is asked again at the next look`() =
        car { run ->
            run.watch.now = a
            run.watch.broken = true
            run.controller.scene(scene)
            runCurrent()
            assertEquals(emptyList<String>(), run.card.new())
            run.watch.broken = false
            run.controller.look()
            runCurrent()
            assertEquals(listOf("open", "playing", "One +g"), run.card.new())
        }

    @Test fun `where no glucose may stand nobody listens to the music`() =
        car { run ->
            run.watch.now = a
            run.controller.scene(scene.copy(facts = CarFacts(PictureWay.Together)))
            assertNull(run.watch.listener)
        }

    @Test fun `a goodbye that fails still counts as gone`() =
        car { run ->
            var fails = true
            val controller =
                CarController(
                    backgroundScope,
                    object : CardSession by run.card {
                        override fun close() {
                            run.card.close()
                            if (fails) error("out of memory")
                        }
                    },
                    run.watch,
                    object : MusicRemote {
                        override fun send(command: CarCommand) = Unit
                    },
                    run.painter,
                    run.shelf,
                    { true },
                    OwnCard({ one }, { null }),
                    run.now,
                    {},
                )
            run.watch.now = a
            controller.scene(scene)
            runCurrent()
            run.card.new()
            controller.scene(scene.copy(connected = false))
            assertEquals("once, not at every look", listOf("close"), run.card.new())
            fails = false
            controller.scene(scene)
            runCurrent()
            assertEquals(listOf("open", "playing", "One +g"), run.card.new())
        }

    private companion object {
        /** The pictures that have glucose on them, and which. */
        val GLUCOSE = mutableMapOf<Bitmap?, Int?>()
    }
}
