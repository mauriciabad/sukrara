// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Looper
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.RoundedFont
import app.mauri.sukrara.graph.WheelTitle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** What the module knows of the car, and that nothing of it runs without one or with the switch off (#366). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [33, 36],
    shadows = [
        SessionWatchTest.Phone::class, SessionWatchTest.Player::class, SessionWatchTest.Controls::class,
        AndroidCardSessionTest.Told::class,
    ],
)
class CarModuleTest {
    /** Android Auto's side of `CarConnection`. */
    class Auto : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            args: Array<out String>?,
            sort: String?,
        ): Cursor {
            asked++
            if (fails > 0) {
                fails--
                error("an Android Auto that fails")
            }
            return MatrixCursor(arrayOf(AndroidCarLink.STATE)).apply { addRow(arrayOf(screen)) }
        }

        override fun getType(uri: Uri): String? = null

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri? = null

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            args: Array<out String>?,
        ) = 0

        override fun delete(
            uri: Uri,
            selection: String?,
            args: Array<out String>?,
        ) = 0
    }

    private val app: Application = RuntimeEnvironment.getApplication()
    private val choices = MutableStateFlow(CarChoices())
    private val facts = MutableStateFlow(CarFacts(PictureWay.Apart))
    private val clock = FakeClock()
    private val glucose =
        Reading(clock.instant, 124, null, SourceId.Libre3).let { r ->
            MutableStateFlow(
                GlucoseState.Initial.copy(
                    spec = SourceSpec.YourSensor,
                    latest = r,
                    recent = listOf(r),
                    service = ServiceState.Running,
                ),
            )
        }
    private val record = InMemoryStateStore(CarRecord())
    private val log = mutableListOf<String>()
    private var looked = 0
    private var allowed = false
    private val access =
        object : MusicAccess {
            override val listener = ComponentName(app, "Listener")

            override fun granted(): Boolean {
                looked++
                return allowed
            }

            override fun restriction() = AccessRestriction.Restricted

            override fun openPage() = Unit

            override fun openAppInfo() = Unit
        }

    @Before fun setUp() {
        asked = 0
        screen = 0
        fails = 0
        SessionWatchTest.Phone.forget()
        AndroidCardSessionTest.Told.forget()
        RoundedFont.init(app)
        Robolectric.setupContentProvider(Auto::class.java, AndroidCarLink.AUTHORITY)
    }

    private fun TestScope.module() =
        CarModule(
            context = app,
            scope = backgroundScope,
            dispatchers = TestDispatchers(StandardTestDispatcher(testScheduler)),
            clock = clock,
            from =
                CarInflow(
                    choices = choices,
                    glucose = glucose,
                    treatments = flowOf(emptyList()),
                    config = flowOf(GraphConfig()),
                    stored = emptyFlow(),
                    older = emptyFlow(),
                    pump = flowOf(PumpState.None),
                    ticks = emptyFlow(),
                    facts = facts,
                ),
            record = record,
            access = access,
            log = { log += it },
            looper = Looper::getMainLooper,
        ).also {
            it.start()
            runCurrent()
        }

    /** Android Auto says that something changed, then what. */
    private fun TestScope.screen(now: Int) {
        screen = now
        app.sendBroadcast(Intent(AndroidCarLink.UPDATED))
        settle()
    }

    /** The car thread is the main one here; it and the test's own clock hand work to each other until both are done. */
    private fun TestScope.settle() =
        repeat(8) {
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
        }

    /** The car thread's time passes. */
    private fun TestScope.passes(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        settle()
    }

    private val sessions = app.getSystemService(MediaSessionManager::class.java)

    private fun plays(pkg: String): MediaController {
        val c = MediaController(app, MediaSession(app, pkg).sessionToken)
        shadowOf(c).setPackageName(pkg)
        shadowOf(c).setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f, 1).build())
        shadowOf(c).setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Song").build())
        shadowOf(sessions).addController(c)
        return c
    }

    private val told get() = AndroidCardSessionTest.Told
    private val pressed get() = SessionWatchTest.pressed

    private fun address(): Uri = Uri.parse(told.words!!.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI))

    @Test fun `a whole drive, from the car that connects to the card that is gone`() =
        runTest {
            allowed = true
            choices.value = CarChoices(on = true)
            plays("com.music")
            val port = module().port
            assertEquals("no car, no card", emptyList<String>(), told.told)
            screen(AndroidCarLink.PROJECTION)
            assertEquals("com.music", port.state.value.onMusicOf)
            assertEquals(PlaybackState.STATE_PLAYING, told.last!!.state)
            assertEquals("Song", told.words!!.getString(MediaMetadata.METADATA_KEY_TITLE))
            assertTrue("active" in told.told)
            val shelf = CarCoverProvider.shelf!!
            val glucose = address()
            assertTrue(shelf.has(glucose))
            told.buttons!!.onSkipToNext()
            assertEquals(listOf("next"), pressed)

            screen(0)
            assertNull(port.state.value.onMusicOf)
            assertFalse("nobody may open the glucose any more", shelf.has(glucose))
            assertEquals(PlaybackState.STATE_PAUSED, told.last!!.state)
            told.buttons!!.onSkipToNext()
            assertEquals("while it says goodbye its buttons are the music's", listOf("next", "next"), pressed)
            passes(CardLife.GOODBYE_MS + 100)
            assertEquals(listOf("inactive", "released"), told.told.takeLast(2))
            assertTrue("a car that asks late still gets the song's own cover", shelf.has(address()))
            passes(CardLife.REST_MS)
            assertFalse(shelf.has(address()))
        }

    @Test fun `off and on again at once, the buttons still reach the music`() =
        runTest {
            allowed = true
            choices.value = CarChoices(on = true)
            plays("com.music")
            module()
            screen(AndroidCarLink.PROJECTION)
            choices.value = CarChoices(on = false)
            settle()
            assertEquals("a goodbye", PlaybackState.STATE_PAUSED, told.last!!.state)
            passes(500)
            choices.value = CarChoices(on = true)
            settle()
            assertEquals(PlaybackState.STATE_PLAYING, told.last!!.state)
            told.buttons!!.onSkipToNext()
            told.buttons!!.onPause()
            assertEquals(listOf("next", "pause"), pressed)
            passes(CardLife.GOODBYE_MOST_MS * 2)
            // released: the one that has the list of players told again, not ours
            val ends = told.told.filter { it.endsWith("active") || it == "released" }
            assertEquals("the same card, which stays", listOf("active", "released"), ends)
        }

    @Test fun `on again once the card has ended, the next one waits until Android Auto has forgotten that`() =
        runTest {
            allowed = true
            choices.value = CarChoices(on = true)
            plays("com.music")
            val port = module().port
            screen(AndroidCarLink.PROJECTION)
            choices.value = CarChoices(on = false)
            settle()
            passes(CardLife.GOODBYE_MS + 100)
            assertEquals("released", told.told.last())
            told.told.clear()
            choices.value = CarChoices(on = true)
            settle()
            assertTrue("and the page can say so", port.state.value.soon)
            passes(CardLife.REST_MS - 200)
            assertEquals(emptyList<String>(), told.told)
            passes(200)
            assertEquals(listOf("state ${PlaybackState.STATE_PLAYING}", "song", "active"), told.told)
            assertFalse(port.state.value.soon)
            assertEquals("com.music", port.state.value.onMusicOf)
            passes(CardLife.REST_MS)
            assertTrue("its cover stays on the shelf", CarCoverProvider.shelf!!.has(address()))
            told.buttons!!.onSkipToNext()
            assertEquals(listOf("next"), pressed)
        }

    @Test fun `a card that holds an old number out of sight is replaced, and the buttons reach the music all the time`() =
        runTest {
            fun reads(
                mgdl: Int,
                ageS: Long,
            ) {
                val now = Reading(clock.instant.minusSeconds(ageS), mgdl, null, SourceId.Libre3)
                glucose.value = glucose.value.copy(latest = now, recent = listOf(now))
            }

            fun new() = told.told.toList().also { told.told.clear() }
            allowed = true
            choices.value = CarChoices(on = true)
            plays("com.music")
            reads(124, ageS = 295)
            module()
            screen(AndroidCarLink.PROJECTION)
            assertTrue("the car opens it", CarCoverProvider.shelf!!.open(address()) != null)
            settle()
            reads(120, ageS = 0)
            settle()
            new()
            // 124 is struck in 6 s, and nobody opens the next cover
            passes(6_000 + CarController.OPENED_WITHIN_MS + 100)
            assertEquals("the glucose goes first, and it still says what the music says", listOf("song"), new())
            assertFalse(told.words!!.containsKey(AndroidCardSession.ACCENT))
            told.buttons!!.onPause()
            passes(CardLife.GOODBYE_MS)
            assertEquals(listOf("inactive", "released"), new())
            passes(CardLife.REST_MS)
            assertEquals("another one, with the glucose", listOf("state ${PlaybackState.STATE_PAUSED}", "song", "active"), new())
            assertTrue(told.words!!.containsKey(AndroidCardSession.ACCENT))
            told.buttons!!.onSkipToNext()
            passes(CarController.PAUSED_MS)
            assertEquals(listOf("state ${PlaybackState.STATE_PLAYING}"), new())
            told.buttons!!.onSkipToNext()
            assertEquals(listOf("pause", "next", "next"), pressed)
        }

    /** The real session, picture and record; what a car makes of it is [WheelTest]'s. */
    @Test fun `with a number behind the wheel the title has its time and date, written down before it goes out`() =
        runTest {
            fun title() = told.words!!.getString(MediaMetadata.METADATA_KEY_TITLE)

            fun bitmap() = told.words!!.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            allowed = true
            choices.value = CarChoices(on = true)
            plays("com.music")
            module()
            screen(AndroidCarLink.PROJECTION)
            assertEquals("off until it is turned on", "Song", title())
            assertSame(DARK, bitmap())
            assertNull(record.data.first().wheel)
            choices.value = CarChoices(on = true, wheel = true)
            settle()
            val t = clock.instant.epochSecond
            assertEquals("Song · " + WheelTitle.stamp(t), title())
            assertNotSame(DARK, bitmap())
            assertEquals(
                t to 124,
                record.data
                    .first()
                    .wheel
                    ?.let { it.t to it.mgdl },
            )
            choices.value = CarChoices(on = false, wheel = true)
            settle()
            assertEquals("the goodbye", "Song", title())
            assertSame(DARK, bitmap())
        }

    @Test fun `switched on after an Android Auto that ended without a word, no card stays`() =
        runTest {
            allowed = true
            plays("com.music")
            val port = module().port
            screen(AndroidCarLink.PROJECTION)
            // it is gone, and says nothing
            screen = 0
            choices.value = CarChoices(on = true)
            settle()
            assertFalse(port.state.value.connected)
            assertNull(port.state.value.onMusicOf)
            passes(CardLife.GOODBYE_MS + 100)
            assertFalse("no session is left", "active" in told.told && "released" !in told.told)
        }

    @Test fun `where no glucose may stand nothing is listened to and no session is made`() =
        runTest {
            allowed = true
            facts.value = CarFacts(PictureWay.Together)
            choices.value = CarChoices(on = true)
            val music = plays("com.music")
            val port = module().port
            val before = looked
            screen(AndroidCarLink.PROJECTION)
            assertTrue(port.state.value.connected)
            assertEquals(emptyList<String>(), told.told)
            assertEquals(emptyList<Any>(), shadowOf(music).callbacks)
            assertEquals("nor is the access asked for", before, looked)
            port.showLetter('A')
            settle()
            assertTrue("the bench's letter needs no glucose", "active" in told.told)
            assertNull(port.state.value.onMusicOf)
        }

    @Test fun `a car that connects and goes is known, and remembered`() =
        runTest {
            val port = module().port
            assertFalse(port.state.value.connected || port.state.value.everConnected)
            screen(AndroidCarLink.PROJECTION)
            assertTrue(port.state.value.connected && port.state.value.everConnected)
            assertTrue(record.data.first().seen)
            screen(0)
            assertFalse(port.state.value.connected)
            assertTrue("home's tip shows now", port.state.value.everConnected)
            screen(1)
            assertFalse("a car's own Android is no phone in a car", port.state.value.connected)
        }

    @Test fun `an Android Auto that fails is no car`() =
        runTest {
            val port = module().port
            fails = 1
            screen(AndroidCarLink.PROJECTION)
            assertFalse("not known yet", port.state.value.connected)
            testScheduler.advanceTimeBy(AndroidCarLink.AGAIN_MS + 1)
            settle()
            assertTrue("one failure is nothing", port.state.value.connected)
            fails = 2
            screen(AndroidCarLink.PROJECTION)
            assertTrue(port.state.value.connected)
            testScheduler.advanceTimeBy(AndroidCarLink.AGAIN_MS + 1)
            settle()
            assertFalse("two are", port.state.value.connected)
        }

    /** Whether opening Sukrara answers an alert hangs on it (SPEC §4). */
    @Test fun `a tap in a car is possible from its connection until our last card is gone, and unknown until Android Auto answers`() =
        runTest {
            /** Both clocks: the phone's, and that of what waits. */
            fun seconds(n: Long) =
                repeat(n.toInt()) {
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
                    testScheduler.advanceTimeBy(1_000)
                    runCurrent()
                }
            fails = 2
            val port = module().port
            settle()
            assertNull("it failed once", port.carMayTap.value)
            seconds(AndroidCarLink.AGAIN_MS / 1000 + 1)
            assertNull("twice: that is no word of there being no car", port.carMayTap.value)
            // out of a car nothing is asked as the screen comes on, but it isn't known that this is out of one
            app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
            settle()
            assertEquals("never in a car, so at once", false, port.carMayTap.value)
            screen(AndroidCarLink.PROJECTION)
            assertEquals(true, port.carMayTap.value)
            screen(0)
            assertFalse(port.state.value.connected)
            seconds(CarModule.TAPS_MS / 1000 - 2)
            assertEquals("our card may still be there", true, port.carMayTap.value)
            screen(AndroidCarLink.PROJECTION)
            seconds(CarModule.TAPS_MS / 1000 * 2)
            assertEquals("back, and it stays", true, port.carMayTap.value)
            screen(0)
            // asleep for longer: the first look after it knows
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CarModule.TAPS_MS))
            seconds(1)
            assertEquals(false, port.carMayTap.value)
            // an Android Auto that fails in the car: never "no car"
            screen(AndroidCarLink.PROJECTION)
            fails = 2
            screen(AndroidCarLink.PROJECTION)
            seconds(AndroidCarLink.AGAIN_MS / 1000 + 1)
            assertFalse(port.state.value.connected)
            assertEquals(true, port.carMayTap.value)
            seconds(CarModule.TAPS_MS / 1000 + 1)
            assertNull(port.carMayTap.value)
        }

    @Test fun `a goodbye that never came is noticed as the phone's screen goes off, and out of a car that asks nothing`() =
        runTest {
            val port = module().port
            settle()
            val questions = asked
            app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
            settle()
            assertEquals("it would start Android Auto each time", questions, asked)
            screen(AndroidCarLink.PROJECTION)
            assertTrue(port.state.value.connected)
            screen = 0
            app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            settle()
            assertFalse("without a word from Android Auto", port.state.value.connected)
        }

    @Test fun `switched off, a connected car is all that is looked at`() =
        runTest {
            val port = module().port
            screen(AndroidCarLink.PROJECTION)
            val before = looked
            val questions = asked
            testScheduler.advanceTimeBy(3_600_000)
            runCurrent()
            assertEquals("the access", before, looked)
            assertEquals("Android Auto", questions, asked)
            assertFalse(port.state.value.ownCard)
        }

    @Test fun `the access is read again when a page comes back`() =
        runTest {
            val port = module().port
            assertEquals(false to AccessRestriction.Restricted, port.state.value.let { it.access to it.restriction })
            allowed = true
            port.refresh()
            runCurrent()
            assertTrue(port.state.value.access)
            assertFalse("no Android Auto on this phone", port.state.value.installed)
        }

    private companion object {
        var asked = 0
        var screen = 0
        var fails = 0
    }
}
