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

        override fun open(
            tap: PendingIntent?,
            keys: PendingIntent?,
            remote: MusicRemote,
        ) {
            told += "open"
            this.keys = keys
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
        var way: KeyWay? = KeyWay(null)
        var listener: MusicWatch.Listener? = null

        override fun wakes() = way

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
        var access = true
        val now = { start + test.testScheduler.currentTime / 1000 }
        val controller =
            CarController(
                scope = test.backgroundScope,
                session = card,
                watch = watch,
                remote =
                    object : MusicRemote {
                        override fun send(command: CarCommand) = Unit
                    },
                painter = painter,
                shelf = shelf,
                access = { access },
                own = OwnCard({ Song("Sukrara", "Glucose", null, 0, null) }, { null }),
                nowS = now,
                log = { log += it },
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

    /** A reading each minute from the next one on, down from 123: [n] of them. */
    private fun TestScope.minutes(
        run: Run,
        n: Int,
    ) {
        for (i in 1..n) {
            passes(60_000)
            reads(run, 124 - i)
        }
    }

    /** 124 is struck at 301 s, and the car had 10 s more to open a newer cover. */
    private val due = 311_000L

    @Test fun `out of sight the card is replaced once the number on it is struck everywhere, not before`() =
        car { run ->
            driving(run)
            run.swipedAway()
            minutes(run, 5)
            assertEquals("the car holds 124, and new covers wait", List(5) { "One +g" }, run.card.new())
            passes(due - 300_000 - 1)
            assertEquals(emptyList<String>(), run.card.new())
            passes(1)
            assertEquals("can it be seen by now?", listOf("One"), run.card.new())
            passes(CardSession.GOODBYE_MS)
            assertEquals("no: the card goes, and 124 with it", listOf("drop"), run.card.new())
            passes(CarController.FORGET_MS - 1)
            assertEquals(emptyList<String>(), run.card.new())
            passes(1)
            assertEquals("Android Auto must not bring it to the front", listOf("open", "paused", "One +g"), run.card.new())
            passes(CarController.PAUSED_MS - 1)
            assertEquals(emptyList<String>(), run.card.new())
            passes(1)
            assertEquals("the truth again", listOf("playing"), run.card.new())
            assertEquals(OnCard(music = "com.music.a"), run.controller.onCard.value)
            assertNull("no number stands until the current one is there", run.swipedBack())
            passes(20_000)
            assertEquals(emptyList<String>(), run.card.new())
            assertEquals(119, GLUCOSE[run.shelf.holds])
        }

    @Test fun `back within five minutes, a number stands for a moment that no surface has struck yet`() =
        car { run ->
            driving(run)
            run.swipedAway()
            minutes(run, 4)
            assertEquals(124, run.swipedBack())
            passes(50_000)
            minutes(run, 10)
            assertFalse("the car opens them again", "drop" in run.card.new())
        }

    @Test fun `away for forty minutes, the card was replaced once`() =
        car { run ->
            driving(run)
            run.swipedAway()
            minutes(run, 40)
            val told = run.card.new()
            assertEquals(1, told.count { it == "drop" })
            assertEquals(1, told.count { it == "open" })
            assertEquals("the log says it once", 1, run.log.count { "old picture" in it })
            assertNull(run.swipedBack())
            assertEquals(84, GLUCOSE[run.shelf.holds])
        }

    @Test fun `without any new reading it is the same, and in sight only the cover changes`() =
        car { run ->
            driving(run)
            run.swipedAway()
            passes(due + 9_000)
            assertEquals(
                "late, struck, then replaced",
                listOf("One +g", "One +g", "One", "drop", "open", "paused", "One +g", "playing"),
                run.card.new(),
            )
            run.controller.end()
            run.card.new()

            run.shelf.blind = false
            run.controller.scene(scene.copy(glucose = glucose(124, run.now())))
            runCurrent()
            run.card.new()
            passes(30 * 60_000)
            assertEquals("late, struck, no readings", List(3) { "One +g" }, run.card.new())
        }

    @Test fun `a driver who comes back just as the card would go keeps it`() =
        car { run ->
            driving(run)
            run.swipedAway()
            minutes(run, 5)
            passes(due - 300_000 + 1_500)
            assertEquals("One", run.card.new().last())
            run.swipedBack()
            passes(30_000)
            assertEquals("the same card, playing all the time", listOf("One +g"), run.card.new())
            assertEquals(119, GLUCOSE[run.shelf.holds])
        }

    @Test fun `what the music does meanwhile is said at once, but for the new card's first seconds`() =
        car { run ->
            driving(run)
            run.swipedAway()
            minutes(run, 5)
            run.card.new()
            run.watch.listener!!.play(paused)
            run.watch.listener!!.play(playing)
            assertEquals("a start brings it to the front, as always", listOf("paused", "playing"), run.card.new())
            passes(due - 300_000 + 1_000)
            assertEquals(listOf("One"), run.card.new())
            run.watch.listener!!.play(paused)
            run.watch.listener!!.play(playing)
            assertEquals("the old one, until it ends", listOf("paused", "playing"), run.card.new())
            passes(1_000)
            run.watch.listener!!.song(two)
            passes(CarController.FORGET_MS)
            assertEquals(listOf("drop", "open", "paused", "Two +g"), run.card.new())
            run.watch.listener!!.play(paused)
            run.watch.listener!!.play(playing)
            assertEquals(listOf("paused", "paused"), run.card.new())
            passes(CarController.PAUSED_MS)
            assertEquals(listOf("playing"), run.card.new())
        }

    @Test fun `switched off at any moment of it, nothing comes any more`() =
        car { run ->
            for ((ms, told) in listOf(0L to "One", 2_000L to "drop", 6_000L to "One +g", 9_000L to "playing")) {
                run.shelf.blind = false
                run.watch.now = a
                run.controller.scene(scene.copy(glucose = glucose(124, run.now())))
                runCurrent()
                run.swipedAway()
                passes(due + ms)
                assertEquals(told, run.card.new().last())
                run.controller.end()
                passes(60_000)
                assertEquals("$ms", if (told == "drop") emptyList<String>() else listOf("close"), run.card.new())
            }
        }

    @Test fun `a car that opens no picture at all keeps the card, which shows the song's own cover`() =
        car { run ->
            run.shelf.blind = true
            driving(run)
            minutes(run, 10)
            assertEquals(List(10) { "One +g" }, run.card.new())
        }

    @Test fun `another person's number out of sight doesn't wait until it is old`() =
        car { run ->
            driving(run)
            run.swipedAway()
            run.controller.scene(scene.copy(glucose = glucose(180, start, SourceSpec.TheirSukrara)))
            passes(9_999)
            assertEquals(listOf("One", "One +g"), run.card.new())
            passes(9_001)
            assertEquals(listOf("One", "drop", "open", "paused", "One +g", "playing"), run.card.new())
        }

    @Test fun `Sukrara's own card is replaced too, and never plays`() =
        car { run ->
            driving(run, music = null)
            run.swipedAway()
            passes(due + 9_000)
            val told = run.card.new()
            assertEquals(1, told.count { it == "drop" })
            assertEquals("Sukrara +g", told.last { it.startsWith("Sukrara") })
            assertFalse("playing" in told)
        }

    @Test fun `the bench can see what stands there without it`() =
        car { run ->
            run.watch.now = a
            run.controller.scene(scene.copy(facts = apart.copy(replaces = false)))
            runCurrent()
            run.swipedAway()
            passes(due + 60_000)
            assertFalse("drop" in run.card.new())
            assertEquals(124, run.swipedBack())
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
