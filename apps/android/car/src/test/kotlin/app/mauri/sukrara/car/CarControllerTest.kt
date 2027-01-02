// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.media.session.PlaybackState
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.TreatmentQuiet
import app.mauri.sukrara.graph.nextCardChangeAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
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
            return Covers(picture, request.song?.cover ?: DARK, accent = 1.takeIf { request.hasGlucose })
        }
    }

    private class Run(
        private val test: TestScope,
        start: Long,
    ) {
        val shelf = MemoryShelf("test")
        val car = StandInCar(test.backgroundScope, shelf)
        val watch = Watch()
        val painter = Painter()
        val log = mutableListOf<String>()
        var access = true
        val now = { start + test.testScheduler.currentTime / 1000 }

        /** One for all drives, as in the module. */
        val life = lifeOf(car)
        private var drive = Job(test.backgroundScope.coroutineContext[Job])
        var remote = NoRemote()
            private set
        var controller = newController()
            private set

        fun lifeOf(session: CardSession) = CardLife(test.backgroundScope, session, shelf) { test.testScheduler.currentTime }

        fun newController(
            life: CardLife = this.life,
            nowS: () -> Long = now,
        ) = CarController(
            scope = CoroutineScope(test.backgroundScope.coroutineContext + drive),
            life = life,
            watch = watch,
            remote = remote,
            painter = painter,
            shelf = shelf,
            access = { access },
            own = { Song("Sukrara", "Glucose", null, 0, null) },
            nowS = nowS,
            log = { log += it },
        )

        /** The switch goes off: the drive is over, and its card says goodbye. */
        fun off() {
            controller.end()
            drive.cancel()
        }

        /** And on again: another drive, which knows nothing of the one before. */
        fun on(scene: CarScene) {
            drive = Job(test.backgroundScope.coroutineContext[Job])
            remote = NoRemote()
            controller = newController()
            controller.scene(scene)
        }

        /** The number on our card in the car now; null = none, or no card. */
        val number: Int? get() = GLUCOSE[car.picture]

        /** The driver puts another card in front: the car opens no cover of ours any more. */
        fun swipedAway() {
            car.inFront = false
        }

        /** Ours is in front again: the car opens the newest. @return the number that stands until that is drawn; null = none. */
        fun swipedBack(): Int? = GLUCOSE[car.swipedBack()]
    }

    private class NoRemote : MusicRemote {
        override fun send(command: CarCommand) = Unit
    }

    /** Whatever happens in it, no new card takes over an ended one's picture. */
    private fun car(test: suspend TestScope.(Run) -> Unit) =
        runTest {
            val run = Run(this, start)
            test(run)
            assertEquals("an old card with its picture", 0, run.car.takenOver)
        }

    /** The car is there and [music] plays; what that told the session is read away. */
    private fun TestScope.driving(
        run: Run,
        music: Music? = a,
    ) {
        run.watch.now = music
        run.controller.scene(scene)
        runCurrent()
        run.car.new()
    }

    @Test fun `a music cover keeps the treatment timing without carrying other alert details`() =
        car { run ->
            val quiet = TreatmentQuiet(rapidS = 3600, carbsS = 900)
            val taken = CardStatus.Taken(TreatmentKind.RapidInsulin, start - 600, start + 3000)
            val alerts = AlertUiState(firingKinds = setOf("no_data"), status = taken, treatmentQuiet = quiet)
            run.watch.now = a

            fun update(next: AlertUiState) {
                run.controller.scene(scene.copy(glucose = scene.glucose.copy(alerts = next)))
                runCurrent()
            }

            update(alerts)
            assertEquals(
                AlertUiState(status = taken, treatmentQuiet = quiet),
                run.painter.asked
                    .single()
                    .glucose.alerts,
            )
            update(alerts.copy(firingKinds = emptySet()))
            assertEquals(1, run.painter.asked.size)
            update(alerts.copy(status = CardStatus.None, treatmentQuiet = TreatmentQuiet()))
            assertEquals(2, run.painter.asked.size)
            assertEquals(
                AlertUiState(),
                run.painter.asked
                    .last()
                    .glucose.alerts,
            )
        }

    @Test fun `the cover refreshes its treatment age before another reading`() =
        car { run ->
            val at = Instant.ofEpochSecond(start - 58)
            val dose = Treatment("rapid", TreatmentKind.RapidInsulin, 4.0, at, modifiedAt = at, origin = TreatmentOrigin.Phone)
            run.watch.now = a
            run.controller.scene(scene.copy(choices = scene.choices.copy(metrics = 2), treatments = listOf(dose)))
            runCurrent()
            assertEquals(
                start + 2,
                run.painter.asked
                    .single()
                    .step,
            )
            advanceTimeBy(4_000)
            assertEquals(
                start + 62,
                run.painter.asked
                    .last()
                    .step,
            )
        }

    @Test fun `a car that connects while music plays shows its song with the glucose`() =
        car { run ->
            run.watch.now = a
            run.controller.scene(scene)
            assertEquals("the state first, the song waits for its picture", listOf("open", "playing"), run.car.new())
            runCurrent()
            assertEquals(listOf("One +g"), run.car.new())
            assertEquals(OnCard(music = "com.music.a"), run.controller.onCard.value)
            assertEquals(one, run.car.songs.single())
        }

    @Test fun `a car that connects before the music plays has the list told again once it does`() =
        car { run ->
            driving(run, a.copy(play = paused))
            run.watch.listener!!.play(playing)
            assertEquals("at once, after the music's", listOf("playing"), run.car.new())
            passes(CarController.FRONT_MS)
            assertEquals("the same card goes on", listOf("list"), run.car.new())
            passes(CarController.SAID_AGAIN_MS.sum())
            assertEquals("Android Auto looks at the list only then", listOf("playing", "playing"), run.car.new())
            passes(20_000)
            assertEquals("once", emptyList<String>(), run.car.new())
        }

    @Test fun `a card that begins as the music plays is first on the list by itself`() =
        car { run ->
            driving(run)
            passes(CarController.FRONT_MS)
            run.watch.listener!!.song(two)
            run.watch.listener!!.play(playing.copy(positionMs = 9_000))
            passes(CarController.FRONT_MS)
            assertEquals("nor do a song and a position tell it", 0, run.car.new().count { it == "list" })
        }

    @Test fun `music that starts and stops at once tells the list only for the last start`() =
        car { run ->
            driving(run, a.copy(play = paused))
            run.watch.listener!!.play(playing)
            advanceTimeBy(CarController.FRONT_MS / 2)
            run.watch.listener!!.play(paused)
            passes(CarController.FRONT_MS)
            assertEquals(listOf("playing", "paused"), run.car.new())
            run.watch.listener!!.play(playing)
            passes(CarController.FRONT_MS)
            assertEquals(listOf("playing", "list"), run.car.new())
        }

    @Test fun `another app that starts has the list told again, and so has music after Sukrara's own card`() =
        car { run ->
            driving(run)
            run.watch.listener!!.music(b)
            passes(CarController.FRONT_MS)
            assertEquals(listOf("open", "paused", "playing", "Podcast +g", "list"), run.car.new())
            run.watch.listener!!.music(null)
            passes(CarController.FRONT_MS)
            assertEquals("Sukrara's own never", listOf("open", "paused", "Sukrara +g"), run.car.new())
            run.watch.listener!!.music(a)
            passes(CarController.FRONT_MS)
            assertEquals(listOf("open", "playing", "One +g", "list"), run.car.new())
        }

    @Test fun `a card that ends has no list told`() =
        car { run ->
            driving(run, a.copy(play = paused))
            run.watch.listener!!.play(playing)
            run.off()
            passes(CardLife.GOODBYE_MOST_MS)
            assertEquals(0, run.car.new().count { it == "list" })
        }

    @Test fun `every state follows the music's at once, none is swallowed`() =
        car { run ->
            driving(run)
            for (s in listOf(paused, playing, paused, playing)) run.watch.listener!!.play(s)
            assertEquals(listOf("paused", "playing", "paused", "playing"), run.car.new())
        }

    @Test fun `an own alarm that pauses the music for ten seconds changes nothing but the state`() =
        car { run ->
            driving(run)
            run.watch.listener!!.play(paused)
            advanceTimeBy(10_000)
            run.watch.listener!!.play(playing)
            runCurrent()
            assertEquals("the same card, the same song, started after the music: in front", listOf("paused", "playing"), run.car.new())
            assertEquals(1, run.painter.asked.size)
        }

    @Test fun `the next song waits for its picture, but not long`() =
        car { run ->
            driving(run)
            run.painter.takes = 100
            run.watch.listener!!.song(two)
            advanceTimeBy(99)
            assertEquals(emptyList<String>(), run.car.new())
            advanceTimeBy(2)
            assertEquals(listOf("Two +g"), run.car.new())

            run.painter.takes = 1_000
            run.watch.listener!!.song(one)
            advanceTimeBy(301)
            assertEquals("its own cover meanwhile", listOf("One"), run.car.new())
            assertEquals("the glucose isn't up", OnCard(), run.controller.onCard.value)
            advanceTimeBy(700)
            assertEquals(listOf("One +g"), run.car.new())
        }

    @Test fun `a song whose cover is on its way waits for it, and no dark picture goes out`() =
        car { run ->
            driving(run)
            run.watch.listener!!.song(two.copy(coverComes = true))
            passes(270)
            assertEquals("the car would keep it behind the wheel", emptyList<String>(), run.car.new())
            run.watch.listener!!.song(two.copy(cover = cover))
            runCurrent()
            assertEquals(listOf("Two +g"), run.car.new())
            passes(20_000)
            assertEquals(emptyList<String>(), run.car.new())
        }

    @Test fun `songs that are skipped while their covers are late send no dark picture`() =
        car { run ->
            driving(run)
            repeat(8) { i ->
                run.watch.listener!!.song(two.copy(title = "Skipped $i", coverComes = true))
                passes(1_000)
            }
            assertEquals("the card has the song before", emptyList<String>(), run.car.new())
            run.watch.listener!!.song(two.copy(title = "Skipped 7", cover = cover))
            runCurrent()
            assertEquals(listOf("Skipped 7 +g"), run.car.new())
        }

    @Test fun `a title that has its cover's address only a moment later waits too`() =
        car { run ->
            driving(run)
            run.painter.takes = 1_000
            run.watch.listener!!.song(two)
            passes(200)
            run.watch.listener!!.song(two.copy(coverComes = true))
            passes(2_000)
            assertEquals(emptyList<String>(), run.car.new())
        }

    @Test fun `a reading doesn't make the wait for a cover longer`() =
        car { run ->
            driving(run)
            run.watch.listener!!.song(two.copy(coverComes = true))
            passes(CarController.COVER_WAIT_MS - 1_000)
            run.controller.scene(scene.copy(glucose = glucose(130, start + 3)))
            passes(999)
            assertEquals(emptyList<String>(), run.car.new())
            passes(1)
            assertEquals(listOf("Two +g"), run.car.new())
            assertEquals(130, run.number)
        }

    @Test fun `another person's number goes at once, also while a cover is waited for`() =
        car { run ->
            driving(run)
            run.watch.listener!!.song(two.copy(coverComes = true))
            passes(500)
            run.controller.scene(scene.copy(glucose = glucose(99, start, SourceSpec.TheirSukrara)))
            assertEquals("the song before, its own cover", listOf("One"), run.car.new())
            assertNull(run.number)
            passes(CarController.COVER_WAIT_MS)
            assertEquals(listOf("Two +g"), run.car.new())
            assertEquals(99, run.number)
        }

    @Test fun `an app that never gives the cover itself is waited for once`() =
        car { run ->
            driving(run)
            run.watch.listener!!.song(two.copy(coverComes = true))
            passes(CarController.COVER_WAIT_MS - 1)
            assertEquals(emptyList<String>(), run.car.new())
            passes(1)
            assertEquals(listOf("Two +g"), run.car.new())
            run.watch.listener!!.song(two.copy(title = "Three", coverComes = true))
            runCurrent()
            assertEquals(listOf("Three +g"), run.car.new())
            run.watch.listener!!.song(one)
            runCurrent()
            assertEquals(listOf("One +g"), run.car.new())
            run.watch.listener!!.song(two.copy(coverComes = true))
            runCurrent()
            assertEquals("it gives them after all", emptyList<String>(), run.car.new())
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
            val told = run.car.new()
            assertEquals("the last one skipped to, with its picture", "Two +g", told.last())
            assertEquals("no picture of a song that was skipped", 1, told.count { it.endsWith("+g") })
        }

    @Test fun `another app that starts makes ours start again after it`() =
        car { run ->
            driving(run)
            run.watch.listener!!.music(b)
            assertEquals(listOf("open", "paused", "playing"), run.car.new())
            runCurrent()
            assertEquals(listOf("Podcast +g"), run.car.new())
            assertEquals(OnCard(music = "com.music.b"), run.controller.onCard.value)
        }

    @Test fun `without music Sukrara's own card, never playing, and the music's again`() =
        car { run ->
            driving(run)
            run.watch.listener!!.music(null)
            runCurrent()
            assertEquals(listOf("open", "paused", "Sukrara +g"), run.car.new())
            assertEquals(OnCard(own = true), run.controller.onCard.value)
            run.watch.listener!!.music(a)
            runCurrent()
            assertEquals(listOf("open", "playing", "One +g"), run.car.new())
        }

    @Test fun `with Sukrara's own card off nothing is there without music`() =
        car { run ->
            driving(run)
            run.controller.scene(scene.copy(choices = CarChoices(on = true, ownCard = false)))
            runCurrent()
            assertEquals(emptyList<String>(), run.car.new())
            run.watch.listener!!.music(null)
            runCurrent()
            assertEquals(GOODBYE, run.car.new())
            passes(CardLife.GOODBYE_MS)
            assertEquals(listOf("end"), run.car.new())
        }

    @Test fun `a reading is a new picture of the same song, a heartbeat isn't`() =
        car { run ->
            driving(run)
            val same = scene.glucose.copy(monitoringStartedAt = Instant.EPOCH, sensorOf = SourceSpec.YourSensor)
            run.controller.scene(scene.copy(glucose = same))
            runCurrent()
            assertEquals(emptyList<String>(), run.car.new())
            advanceTimeBy(60_000)
            run.controller.scene(scene.copy(glucose = glucose(130, start + 60)))
            runCurrent()
            assertEquals(listOf("One +g"), run.car.new())
        }

    @Test fun `without a new reading it is drawn again at each step of its age`() =
        car { run ->
            driving(run)
            var next = scene.glucose.nextCardChangeAt(start)
            while (next != null && next < start + 25 * 60) {
                advanceTimeBy((next - run.now()) * 1000 - 1_000)
                runCurrent()
                assertEquals("not before", emptyList<String>(), run.car.new())
                advanceTimeBy(2_000)
                runCurrent()
                assertEquals("at $next", listOf("One +g"), run.car.new())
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
            assertEquals(emptyList<String>(), run.car.new())
            advanceTimeBy(3_000)
            assertEquals(GOODBYE, run.car.new())
            assertEquals(OnCard(), run.controller.onCard.value)
            assertEquals(1, run.log.count { "no picture in time" in it })
            run.watch.listener!!.play(paused)
            run.watch.listener!!.play(playing)
            assertEquals("nothing stands", emptyList<String>(), run.car.new())
            run.painter.hangs = false
            reads(run, 130)
            assertEquals("the same card, out of its goodbye", listOf("open", "playing", "One +g"), run.car.new())
            passes(60_000)
            assertEquals(1, run.car.cards)
        }

    /** The glucose stood in front, so it comes back there. */
    @Test fun `one that comes only after the card has ended waits until the car has forgotten that`() =
        car { run ->
            driving(run)
            run.painter.hangs = true
            reads(run, 130)
            passes(30_000 + CardLife.GOODBYE_MS)
            assertEquals(GOODBYE + "end", run.car.new())
            run.painter.hangs = false
            reads(run, 131)
            assertEquals("and the page can say so", OnCard(soon = true), run.controller.onCard.value)
            passes(CardLife.REST_MS - 1)
            assertEquals(emptyList<String>(), run.car.new())
            passes(1)
            assertEquals(listOf("open", "playing", "One +g"), run.car.new())
            assertEquals(OnCard(music = "com.music.a"), run.controller.onCard.value)
        }

    @Test fun `out of sight, a card that no picture came for comes back out of sight`() =
        car { run ->
            driving(run)
            run.swipedAway()
            minutes(run, 1)
            assertEquals(listOf("One +g"), run.car.new())
            run.painter.hangs = true
            reads(run, 122)
            passes(30_000)
            assertEquals(GOODBYE, run.car.new())
            passes(CardLife.GOODBYE_MOST_MS - 1)
            assertEquals("the car opens nothing: no sooner than it might", emptyList<String>(), run.car.new())
            passes(1)
            assertEquals(listOf("end"), run.car.new())
            run.painter.hangs = false
            reads(run, 121)
            passes(CardLife.REST_MS)
            assertEquals("the driver's own card stays in front", listOf("open", "paused", "One +g"), run.car.new())
            passes(CarController.PAUSED_MS)
            assertEquals(listOf("playing"), run.car.new())
            assertNull(run.swipedBack())
            assertEquals(121, run.number)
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
            assertEquals(emptyList<String>(), run.car.new())
            advanceTimeBy(2_000)
            assertEquals(GOODBYE, run.car.new())
        }

    @Test fun `a phone that slept over the picture's step shows nothing old when it wakes`() =
        car { run ->
            var slept = 0L
            val controller = run.newController(nowS = { run.now() + slept })
            run.watch.now = a
            controller.scene(scene)
            runCurrent()
            run.car.new()
            slept = 3_600
            controller.look()
            assertEquals("before anything is drawn", GOODBYE, run.car.new())
            assertNull(run.number)
            runCurrent()
            assertEquals(listOf("open", "playing", "One +g"), run.car.new())
        }

    @Test fun `a cover that can't be drawn takes the glucose off, and is tried again`() =
        car { run ->
            driving(run)
            run.painter.broken = true
            run.controller.scene(scene.copy(glucose = glucose(62, start)))
            runCurrent()
            assertEquals(listOf("One"), run.car.new())
            run.painter.broken = false
            run.controller.look()
            runCurrent()
            assertEquals(listOf("One +g"), run.car.new())
        }

    @Test fun `another person's or source's glucose never waits for the next picture`() =
        car { run ->
            driving(run)
            run.painter.takes = 500
            run.controller.scene(scene.copy(glucose = glucose(180, start, SourceSpec.TheirSukrara)))
            assertEquals("off at once", listOf("One"), run.car.new())
            advanceTimeBy(501)
            assertEquals(listOf("One +g"), run.car.new())
            val none = GlucoseState.Initial.copy(spec = SourceSpec.TheirSukrara, service = ServiceState.Running)
            run.controller.scene(scene.copy(glucose = none))
            assertEquals("its history went", listOf("One"), run.car.new())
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
                assertEquals(GOODBYE, run.car.new())
                assertEquals(OnCard(), run.controller.onCard.value)
                passes(CardLife.GOODBYE_MS)
                assertEquals(listOf("end"), run.car.new())
                passes(CardLife.REST_MS)
                assertEquals(emptyList<String>(), run.car.new())
            }
            driving(run)
            run.controller.end()
            assertEquals(GOODBYE, run.car.new())
            assertNull(run.watch.listener)
        }

    @Test fun `the access taken away during a song ends the mirror at the next look, given back it returns`() =
        car { run ->
            driving(run)
            run.access = false
            run.controller.look()
            assertNull("no other app is listened to any more", run.watch.listener)
            runCurrent()
            assertEquals("nor is there a card of Sukrara's own", GOODBYE, run.car.new())
            run.access = true
            run.watch.allowed = false
            run.controller.look()
            runCurrent()
            assertEquals("Android refuses all the same", emptyList<String>(), run.car.new())
            run.watch.allowed = true
            run.controller.look()
            runCurrent()
            assertEquals(listOf("open", "playing", "One +g"), run.car.new())
        }

    @Test fun `a failure closes the card and ends there`() =
        car { run ->
            run.watch.now = a
            val refuses =
                object : CardSession by run.car {
                    override fun post(play: Play): Unit = error("a phone that refuses")
                }
            val broken = run.newController(run.lifeOf(refuses))
            broken.scene(scene)
            assertEquals("end", run.car.new().last())
            runCurrent()
            assertEquals(OnCard(), broken.onCard.value)
            assertEquals("no picture comes after it", emptyList<String>(), run.car.new())
        }

    @Test fun `the parked check's letters need no glucose to be allowed, and are none`() =
        car { run ->
            run.watch.now = a
            run.controller.scene(scene.copy(facts = CarFacts(PictureWay.Together)))
            runCurrent()
            assertEquals("an unchecked car", emptyList<String>(), run.car.new())
            run.controller.scene(scene.copy(facts = CarFacts(PictureWay.Together), letter = 'A'))
            runCurrent()
            assertEquals(listOf("open", "playing", "One"), run.car.new())
            assertEquals(OnCard(), run.controller.onCard.value)
            assertFalse(
                run.painter.asked
                    .last()
                    .hasGlucose,
            )
            run.controller.scene(scene.copy(facts = CarFacts(PictureWay.Together)))
            assertEquals(GOODBYE, run.car.new())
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
                run.car.songs
                    .map { it.copy(cover = null) }
                    .toSet()
            assertEquals(setOf(one.copy(cover = null), two, Song("Sukrara", "Glucose", null, 0, null)), said)
            assertTrue(run.log.none { l -> l.any(Char::isDigit) || "One" in l })
        }

    @Test fun `every picture that the car doesn't open is said, with the reading's age and nothing else`() =
        car { run ->
            run.swipedAway()
            driving(run)
            advanceTimeBy(10_001)
            run.watch.listener!!.song(two)
            advanceTimeBy(10_001)
            val said = ShadowLog.getLogsForTag(CAR_TAG).map { it.msg }
            val covers = said.map { it.split(" ")[1] }.distinct()
            val lines = said.map { l -> l.split(" ").joinToString(" ") { if (it in covers) "${covers.indexOf(it)}" else it } }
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
            assertEquals("the car holds 124, and new covers wait", List(5) { "One +g" }, run.car.new())
            passes(due - 300_000 - 1)
            assertEquals(emptyList<String>(), run.car.new())
            passes(1)
            assertEquals("can it be seen by now?", listOf("One"), run.car.new())
            passes(CardLife.GOODBYE_MS)
            assertEquals("no: the card goes, and 124 with it", listOf("end"), run.car.new())
            passes(CardLife.REST_MS - 1)
            assertEquals(emptyList<String>(), run.car.new())
            passes(1)
            assertEquals("Android Auto must not bring it to the front", listOf("open", "paused", "One +g"), run.car.new())
            passes(CarController.PAUSED_MS - 1)
            assertEquals(emptyList<String>(), run.car.new())
            passes(1)
            assertEquals("the truth again", listOf("playing"), run.car.new())
            assertEquals(OnCard(music = "com.music.a"), run.controller.onCard.value)
            assertNull("no number stands until the current one is there", run.swipedBack())
            passes(20_000)
            assertEquals(emptyList<String>(), run.car.new())
            assertEquals(119, run.number)
        }

    @Test fun `back within five minutes, a number stands for a moment that no surface has struck yet`() =
        car { run ->
            driving(run)
            run.swipedAway()
            minutes(run, 4)
            assertEquals(124, run.swipedBack())
            passes(50_000)
            minutes(run, 10)
            assertFalse("the car opens them again", "end" in run.car.new())
        }

    @Test fun `away for forty minutes, the card was replaced once`() =
        car { run ->
            driving(run)
            run.swipedAway()
            minutes(run, 40)
            val told = run.car.new()
            assertEquals(1, told.count { it == "end" })
            assertEquals(1, told.count { it == "open" })
            assertEquals("the log says it once", 1, run.log.count { "old picture" in it })
            assertNull(run.swipedBack())
            assertEquals(84, run.number)
        }

    @Test fun `without any new reading it is the same, and in sight only the cover changes`() =
        car { run ->
            driving(run)
            run.swipedAway()
            passes(due + REPLACED_MS)
            assertEquals(
                "late, struck, then replaced",
                listOf("One +g", "One +g", "One", "end", "open", "paused", "One +g", "playing"),
                run.car.new(),
            )
            run.controller.end()
            run.car.new()

            run.car.inFront = true
            reads(run, 124)
            passes(5_000)
            run.car.new()
            passes(30 * 60_000)
            assertEquals("late, struck, no readings", List(3) { "One +g" }, run.car.new())
        }

    @Test fun `a new card out of sight says paused from its first song on, however late its cover`() =
        car { run ->
            driving(run)
            run.swipedAway()
            minutes(run, 5)
            passes(due - 300_000 + CardLife.GOODBYE_MS)
            assertEquals("end", run.car.new().last())
            run.watch.listener!!.song(two.copy(coverComes = true))
            passes(CardLife.REST_MS)
            assertEquals(listOf("open", "paused"), run.car.new())
            passes(CarController.COVER_WAIT_MS)
            assertEquals("the car lists it only now", listOf("Two +g"), run.car.new())
            passes(CarController.PAUSED_MS - 1)
            assertEquals(emptyList<String>(), run.car.new())
            passes(1 + CarController.FRONT_MS)
            assertEquals("and nothing moves", listOf("playing"), run.car.new())
        }

    @Test fun `another app that starts while the card says goodbye has it in front`() =
        car { run ->
            driving(run)
            run.controller.scene(scene.copy(choices = CarChoices(on = true, ownCard = false)))
            run.watch.listener!!.music(null)
            passes(1_000)
            run.car.new()
            run.watch.listener!!.music(b)
            passes(CarController.FRONT_MS)
            assertEquals("the same card goes on", listOf("open", "playing", "Podcast +g", "list"), run.car.new())
        }

    @Test fun `a driver who comes back just as the card would go keeps it`() =
        car { run ->
            driving(run)
            run.swipedAway()
            minutes(run, 5)
            passes(due - 300_000 + 1_500)
            assertEquals("One", run.car.new().last())
            run.swipedBack()
            passes(30_000)
            assertEquals("the same card, playing all the time", listOf("One +g"), run.car.new())
            assertEquals(119, run.number)
        }

    @Test fun `what the music does meanwhile is said at once, but for the new card's first seconds`() =
        car { run ->
            driving(run)
            run.swipedAway()
            minutes(run, 5)
            run.car.new()
            run.watch.listener!!.play(paused)
            run.watch.listener!!.play(playing)
            assertEquals("a start brings it to the front, as always", listOf("paused", "playing"), run.car.new())
            passes(due - 300_000 + 1_000)
            assertEquals(listOf("list", "playing", "playing", "One"), run.car.new())
            run.watch.listener!!.play(paused)
            run.watch.listener!!.play(playing)
            assertEquals("the old one, until it ends", listOf("paused", "playing"), run.car.new())
            passes(1_000)
            run.watch.listener!!.song(two)
            passes(CardLife.REST_MS)
            assertEquals(listOf("list", "playing", "end", "open", "paused", "Two +g"), run.car.new())
            run.watch.listener!!.play(paused)
            run.watch.listener!!.play(playing)
            assertEquals(listOf("paused", "paused"), run.car.new())
            passes(CarController.PAUSED_MS)
            assertEquals("the truth again, and nothing moves", listOf("playing"), run.car.new())
            passes(CarController.FRONT_MS)
            assertEquals(emptyList<String>(), run.car.new())
        }

    @Test fun `switched off at any moment of it, nothing comes any more`() =
        car { run ->
            for ((ms, told) in listOf(0L to "One", 2_000L to "end", 12_000L to "One +g", REPLACED_MS to "playing")) {
                run.car.inFront = true
                run.watch.now = a
                reads(run, 124)
                run.swipedAway()
                passes(due + ms)
                assertEquals(told, run.car.new().last())
                run.controller.end()
                passes(60_000)
                assertEquals("$ms", if (told == "end") emptyList() else GOODBYE + "end", run.car.new())
            }
        }

    @Test fun `a car that opens no picture at all keeps the card, which shows the song's own cover`() =
        car { run ->
            run.swipedAway()
            driving(run)
            minutes(run, 10)
            assertEquals(List(10) { "One +g" }, run.car.new())
        }

    @Test fun `another person's number out of sight doesn't wait until it is old`() =
        car { run ->
            driving(run)
            run.swipedAway()
            run.controller.scene(scene.copy(glucose = glucose(180, start, SourceSpec.TheirSukrara)))
            passes(9_999)
            assertEquals(listOf("One", "One +g"), run.car.new())
            passes(1 + REPLACED_MS)
            assertEquals(listOf("One", "end", "open", "paused", "One +g", "playing"), run.car.new())
        }

    /** What is held counts, not what is up: a new song's picture is late, or a drawing failed. */
    @Test fun `nor while the song's own cover is up as the person changes`() =
        car { run ->
            driving(run)
            run.swipedAway()
            run.painter.takes = 2_000
            run.watch.listener!!.song(two)
            passes(1_000)
            assertEquals("its own cover meanwhile", listOf("Two"), run.car.new())
            run.controller.scene(scene.copy(glucose = glucose(180, run.now(), SourceSpec.TheirSukrara)))
            passes(9_999)
            assertEquals(listOf("Two +g"), run.car.new())
            assertEquals("still the first person's", 124, run.number)
            run.painter.takes = 0
            passes(1 + REPLACED_MS)
            assertEquals(listOf("Two", "end", "open", "paused", "Two +g", "playing"), run.car.new())
            assertNull(run.swipedBack())
            passes(1)
            assertEquals(180, run.number)
        }

    @Test fun `nor once it is struck`() =
        car { run ->
            driving(run)
            passes(6 * 60_000)
            run.swipedAway()
            run.car.new()
            run.controller.scene(scene.copy(glucose = glucose(180, run.now(), SourceSpec.TheirSukrara)))
            passes(9_999)
            assertFalse("end" in run.car.new())
            // more news don't put it off
            run.controller.scene(scene.copy(glucose = glucose(181, run.now(), SourceSpec.TheirSukrara)))
            passes(1 + CardLife.GOODBYE_MS)
            assertEquals("end", run.car.new().last())
        }

    @Test fun `switched off and on during the goodbye the card goes on, with the new drive's buttons`() =
        car { run ->
            driving(run)
            for (gap in listOf(400L, 1_000L, 1_700L)) {
                run.off()
                assertEquals(GOODBYE, run.car.new())
                passes(gap)
                run.on(scene.copy(glucose = glucose(124, run.now())))
                assertTrue("at once, before a picture is drawn", run.car.remote === run.remote)
                runCurrent()
                assertEquals(listOf("open", "playing", "One +g"), run.car.new())
                passes(20_000)
                assertEquals("the goodbye is taken back, and it is in front", TO_FRONT, run.car.new())
            }
            assertEquals("one card all the time", 1, run.car.cards)
        }

    @Test fun `switched on after the goodbye the next card waits, and is another`() =
        car { run ->
            driving(run)
            run.off()
            passes(CardLife.GOODBYE_MS + 1_000)
            assertEquals(GOODBYE + "end", run.car.new())
            run.on(scene)
            assertEquals(OnCard(soon = true), run.controller.onCard.value)
            passes(CardLife.REST_MS - 1_001)
            assertEquals("the car may have the old one still", emptyList<String>(), run.car.new())
            passes(1)
            assertEquals("the person's own wish: in front", listOf("open", "playing", "One +g"), run.car.new())
            assertEquals(2, run.car.cards)
        }

    @Test fun `what the car held before the switch went off and on is timed all the same`() =
        car { run ->
            driving(run)
            run.swipedAway()
            passes(100_000)
            run.off()
            passes(1_000)
            run.on(scene.copy(glucose = glucose(120, run.now())))
            runCurrent()
            assertEquals("another card is in front", 124, run.number)
            run.car.new()
            passes(due - 101_000 + CardLife.GOODBYE_MS - 1)
            assertFalse("end" in run.car.new())
            passes(1)
            assertEquals(listOf("end"), run.car.new())
            passes(CardLife.REST_MS)
            assertNull(run.swipedBack())
        }

    @Test fun `on a slow phone the number goes before the card does`() =
        car { run ->
            driving(run)
            run.car.slowMs = 2_700
            run.off()
            passes(2_699)
            assertEquals("the car hasn't got to the song's own cover", 124, run.number)
            assertEquals(GOODBYE, run.car.new())
            passes(1)
            assertNull(run.number)
            passes(CardLife.GOODBYE_MS - 1)
            assertEquals(emptyList<String>(), run.car.new())
            passes(1)
            assertEquals(listOf("end"), run.car.new())
        }

    /** Android Auto lists an ended session's card for some seconds more. */
    @Test fun `back at a card that has just ended, the driver gets the song's own cover`() =
        car { run ->
            driving(run)
            run.swipedAway()
            run.off()
            passes(CardLife.GOODBYE_MOST_MS + 1_000)
            assertEquals(GOODBYE + "end", run.car.new())
            run.swipedBack()
            assertEquals(cover, run.car.picture)
            passes(CardLife.REST_MS)
            assertNull("by then the card is gone", run.car.swipedBack())
        }

    @Test fun `Sukrara's own card is replaced too, and never plays`() =
        car { run ->
            driving(run, music = null)
            run.swipedAway()
            passes(due + REPLACED_MS)
            val told = run.car.new()
            assertEquals(1, told.count { it == "end" })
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
            assertFalse("end" in run.car.new())
            assertEquals(124, run.swipedBack())
        }

    @Test fun `Sukrara's own card stands only where the media keys can be given back`() =
        car { run ->
            run.watch.way = null
            run.controller.scene(scene)
            runCurrent()
            assertEquals("nobody knows whom they would be taken from", emptyList<String>(), run.car.new())
            assertEquals("and the page can say so", OnCard(ownWaits = true), run.controller.onCard.value)
            val keys = PendingIntent.getBroadcast(RuntimeEnvironment.getApplication(), 0, Intent("a"), PendingIntent.FLAG_IMMUTABLE)
            run.watch.way = KeyWay(keys)
            run.controller.look()
            runCurrent()
            assertEquals(listOf("open", "paused", "Sukrara +g"), run.car.new())
            assertEquals(keys, run.car.keys)
            run.watch.way = null
            run.controller.look()
            runCurrent()
            assertEquals("asked once for as long as it stands", emptyList<String>(), run.car.new())
            run.watch.listener!!.music(a.copy(keys = keys))
            assertEquals(keys, run.car.keys)
        }

    @Test fun `a phone that fails to say what plays is asked again at the next look`() =
        car { run ->
            run.watch.now = a
            run.watch.broken = true
            run.controller.scene(scene)
            runCurrent()
            assertEquals(emptyList<String>(), run.car.new())
            run.watch.broken = false
            run.controller.look()
            runCurrent()
            assertEquals(listOf("open", "playing", "One +g"), run.car.new())
        }

    @Test fun `where no glucose may stand nobody listens to the music`() =
        car { run ->
            run.watch.now = a
            run.controller.scene(scene.copy(facts = CarFacts(PictureWay.Together)))
            assertNull(run.watch.listener)
        }

    @Test fun `a goodbye that fails still counts as gone`() =
        car { run ->
            var fails = false
            val refuses =
                object : CardSession by run.car {
                    override fun post(play: Play) {
                        if (fails) error("out of memory")
                        run.car.post(play)
                    }
                }
            val controller = run.newController(run.lifeOf(refuses))
            run.watch.now = a
            controller.scene(scene)
            runCurrent()
            run.car.new()
            fails = true
            controller.scene(scene.copy(connected = false))
            passes(CardLife.GOODBYE_MOST_MS)
            assertEquals(listOf("end"), run.car.new())
            fails = false
            controller.scene(scene)
            passes(CardLife.REST_MS)
            assertEquals(listOf("open", "playing", "One +g"), run.car.new())
        }

    private companion object {
        /** The pictures that have glucose on them, and which. */
        val GLUCOSE = mutableMapOf<Bitmap?, Int?>()

        /** What a card says as it goes, before `end`: paused, and the song's own cover. */
        val GOODBYE = listOf("paused", "One")

        /** What follows a start of the music while our card was there. */
        val TO_FRONT = listOf("list", "playing", "playing")

        /** From the song's own cover on a card with an old number to the new card that says the truth. */
        const val REPLACED_MS = CardLife.GOODBYE_MS + CardLife.REST_MS + CarController.PAUSED_MS
    }
}
