// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.PendingIntent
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
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.robolectric.annotation.Config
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
    private val scene = CarScene(CarChoices(on = true), connected = true, facts = apart, glucose = glucose(124, start))

    private fun glucose(
        mgdl: Int,
        at: Long,
        spec: SourceSpec = SourceSpec.YourSensor,
    ): GlucoseState {
        val r = Reading(Instant.ofEpochSecond(at), mgdl, null, SourceId.Libre3)
        return GlucoseState.Initial.copy(spec = spec, latest = r, recent = listOf(r), service = ServiceState.Running)
    }

    /** What the session was told, one line each: `playing A`, `One +g` (with glucose), `One` (its own cover), `close`. */
    private class Card(
        private val shelf: Shelf,
    ) : CardSession {
        val told = mutableListOf<String>()
        val songs = mutableListOf<Song>()

        override fun open(
            tap: PendingIntent?,
            remote: MusicRemote,
        ) {
            told += "open"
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

        fun new(): List<String> = told.toList().also { told.clear() }
    }

    private class Shelf : CoverShelf {
        val pictures = mutableMapOf<Uri, Bitmap>()
        override val opened = MutableStateFlow<Uri?>(null)

        override fun put(picture: Bitmap): Uri = Uri.parse("content://test/${pictures.size}").also { pictures[it] = picture }

        override fun clear() = pictures.clear()
    }

    private class Watch : MusicWatch {
        var now: Music? = null
        var allowed = true
        var listener: MusicWatch.Listener? = null

        override fun start(listener: MusicWatch.Listener): Boolean {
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
            val picture = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).also { if (request.hasGlucose) GLUCOSE += it }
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
            run.controller.scene(scene.copy(glucose = scene.glucose.copy(monitoringStartedAt = Instant.EPOCH)))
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
                scene.copy(facts = CarFacts()),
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
            assertEquals("Sukrara's own needs no access", listOf("open", "paused", "Sukrara +g"), run.card.new())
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
            run.controller.scene(scene.copy(facts = CarFacts()))
            runCurrent()
            assertEquals("an unchecked car", emptyList<String>(), run.card.new())
            run.controller.scene(scene.copy(facts = CarFacts(), letter = 'A'))
            runCurrent()
            assertEquals(listOf("open", "playing", "One"), run.card.new())
            assertEquals(OnCard(), run.controller.onCard.value)
            assertFalse(
                run.painter.asked
                    .last()
                    .hasGlucose,
            )
            run.controller.scene(scene.copy(facts = CarFacts()))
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

    @Test fun `a cover's address that the car never opens is said once, without the song`() =
        car { run ->
            driving(run)
            advanceTimeBy(10_001)
            assertEquals(listOf("the car hasn't opened the cover's address"), run.log)
            run.watch.listener!!.song(two)
            advanceTimeBy(10_001)
            assertEquals(1, run.log.size)
        }

    private companion object {
        /** The pictures that have glucose on them. */
        val GLUCOSE = mutableSetOf<Bitmap>()
    }
}
