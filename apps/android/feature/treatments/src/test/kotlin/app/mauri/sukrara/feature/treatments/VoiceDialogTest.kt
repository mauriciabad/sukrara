// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.Manifest
import android.app.KeyguardManager
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.designsystem.form.Moment
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * The microphone in the real dialog (#200): **what was said is never saved without the person seeing it**. Nothing that can be
 * said, and no way out of the dialog but *Save*, puts anything in the log; and *Save* does nothing until what was said has
 * been on the screen for a moment.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], qualifiers = "es-rES-w411dp-h891dp-xxhdpi", application = TestTreatmentsApp::class)
class VoiceDialogTest {
    private val app = ApplicationProvider.getApplicationContext<TestTreatmentsApp>()
    private val ears = TestEars()

    @get:Rule val compose = createEmptyComposeRule()

    @Before fun set() {
        QuickTreatmentActivity.ears = { ears }
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        app.glucose.value = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor)
        app.treatments.keepVoice(VoiceChoice(VoiceLanguage.Spanish, VoiceHears.Phone))
    }

    @After fun back() {
        QuickTreatmentActivity.ears = ::PhoneEars
        locked(false)
    }

    private fun locked(on: Boolean) = shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(on)

    private fun log() =
        runBlocking { app.repo.since(Instant.EPOCH).first() }.filter { !it.deleted }.map { it.kind to it.amount }

    private fun open(run: (ActivityScenario<QuickTreatmentActivity>) -> Unit) =
        ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Widget)).use {
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("treatment-voice").fetchSemanticsNodes().isNotEmpty() }
            run(it)
        }

    private fun listen() {
        ears.listened.clear()
        compose.onNodeWithTag("treatment-voice").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            ears.listened.isNotEmpty() &&
                compose.onAllNodesWithTag("treatment-listening").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun say(vararg readings: String) {
        listen()
        ears.say(*readings)
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("treatment-heard").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun save() = compose.onNodeWithTag("treatment-save").performClick()

    private fun aMomentLater() = (app.treatments.clock as FakeClock).advance(Duration.ofSeconds(1))

    @Test fun whatWasSaidIsSavedOnlyByAPressOnSaveOnceItWasSeen() =
        open {
            say("6 de rápida y 18 lenta")
            assertEquals(emptyList<Any>(), log())
            compose.onNodeWithTag("treatment-rapid").assertIsDisplayed()
            compose.onNodeWithText("18").assertIsDisplayed()
            // a finger already on its way
            save()
            compose.waitForIdle()
            assertEquals(emptyList<Any>(), log())
            aMomentLater()
            save()
            compose.waitForIdle()
            assertEquals(listOf(TreatmentKind.LongInsulin to 18.0, TreatmentKind.RapidInsulin to 6.0), log().sortedBy { it.first.name })
        }

    /** What came with the second sentence has been seen no more than that of the first: a press on its way saves neither. */
    @Test fun aSecondSentenceHasToBeSeenToo() =
        open {
            say("6 de rápida")
            aMomentLater()
            say("y 18 de lenta")
            save()
            compose.waitForIdle()
            assertEquals(emptyList<Any>(), log())
            aMomentLater()
            save()
            compose.waitForIdle()
            assertEquals(listOf(TreatmentKind.LongInsulin to 18.0, TreatmentKind.RapidInsulin to 6.0), log().sortedBy { it.first.name })
        }

    /** The finger is on *Save* already as the sentence fills the form in, and leaves it seconds later: that was no yes to it. */
    @Test fun aFingerThatWaitsOnSaveDoesNotSaveWhatComesInUnderIt() =
        open { scenario ->
            scenario.onActivity { it.form.carbs = "30" }
            listen()
            ears.hear(Heard.Ready, Heard.Words("9 unidades"))
            compose.waitForIdle()
            compose.onNodeWithTag("treatment-save").performTouchInput { down(center) }
            ears.say("9 unidades")
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("treatment-heard").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("treatment-save").assertIsEnabled()
            aMomentLater()
            compose.onNodeWithTag("treatment-save").performTouchInput { up() }
            compose.waitForIdle()
            assertEquals(emptyList<Any>(), log())
            save()
            compose.waitForIdle()
            assertEquals(2, log().size)
        }

    /** *Stop* is in the box, and a finger that taps where the microphone was hits a field: that takes the words too, and loses none. */
    @Test fun aTapOnAFieldWhileItListensTakesTheWords() =
        open { scenario ->
            listen()
            ears.hear(Heard.Ready, Heard.Words("9 unidades"))
            compose.waitForIdle()
            compose.onNodeWithTag("treatment-carbs").performTouchInput { click() }
            compose.waitForIdle()
            assertEquals(1, ears.stops)
            scenario.onActivity { assertTrue(it.voice!!.listening) }
            ears.hear(Heard.Said(listOf("9 unidades")))
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("treatment-heard").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("9").assertIsDisplayed()
        }

    /** *No, eran 9* over two amounts asks which: the 6 is still there and could be saved, so that is said. */
    @Test fun aSentenceThatFailsOverAFilledFormSaysThatTheFormStands() =
        open {
            say("6 de rápida y 18 de lenta")
            compose.onNodeWithText("El formulario sigue como estaba.").assertDoesNotExist()
            say("no, eran 9")
            compose.onNodeWithText("El formulario sigue como estaba.").assertIsDisplayed()
            compose.onNodeWithText("18").assertIsDisplayed()
        }

    /** What deserves a look has it at its field, for the eyes and for a screen reader that goes over the fields. */
    @Test fun anAmountToLookAtIsMarkedAtItsField() =
        open { scenario ->
            say("9 unidades")
            compose.onNodeWithContentDescription("Comprueba la cantidad", useUnmergedTree = true).assertIsDisplayed()
            scenario.onActivity { it.form.rapid = "8" }
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Comprueba la cantidad", useUnmergedTree = true).assertDoesNotExist()
        }

    /** *Lenta 20* may be half of a 22 where the app ended it and nobody knows whether it was silent: marked at its field and in the box. */
    @Test fun anAmountThatMayBeCutOffIsMarked() =
        open {
            listen()
            ears.hear(Heard.Ready, Heard.Words("lenta 20"))
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idleFor(2_600, TimeUnit.MILLISECONDS)
            assertEquals(1, ears.stops)
            ears.hear(Heard.Said(listOf("lenta 20")))
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("treatment-heard").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("¿20u de lenta? Puede que la frase se haya cortado").assertIsDisplayed()
            compose.onNodeWithContentDescription("Comprueba la cantidad", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("20").assertIsDisplayed()
        }

    /** *6 de rápida …*, a pause, and the form looks done: it says that the rest can still be said, until there is a second amount. */
    @Test fun afterOneAmountTheFormAsksForMore() =
        open {
            say("6 de rápida")
            compose.onNodeWithText("¿Algo más? Toca el micrófono.").assertIsDisplayed()
            compose.onNodeWithTag("treatment-voice").assertIsDisplayed()
            say("18 de lenta")
            compose.onNodeWithText("¿Algo más? Toca el micrófono.").assertDoesNotExist()
            compose.onNodeWithText("6").assertIsDisplayed()
            compose.onNodeWithText("18").assertIsDisplayed()
        }

    /** *Guárdalo* is answered: whoever says it and looks away would think it logged. */
    @Test fun anOrderToSaveSaysThatNothingIsSavedYet() =
        open {
            say("6 de rápida, guárdalo")
            compose.onNodeWithText("Aún no está guardado. Pulsa Guardar.").assertIsDisplayed()
            aMomentLater()
            say("vale, guárdalo")
            compose.onNodeWithText("Aún no está guardado. Pulsa Guardar.").assertIsDisplayed()
            compose.onNodeWithText("No se ha entendido", substring = true).assertDoesNotExist()
            aMomentLater()
            assertEquals(emptyList<Any>(), log())
        }

    /** A dinner told the next morning: the day stands beside the hour, on the time button and in a field with a time of its own. */
    @Test fun aTimeOfYesterdaySaysSo() {
        (app.treatments.clock as FakeClock).instant = Instant.parse("2026-01-15T08:30:00Z")
        open {
            say("he cenado 60 gramos a las 9")
            compose.onNodeWithText("Ayer 21:00", useUnmergedTree = true).assertIsDisplayed()
        }
        open {
            say("6 de rápida")
            say("he cenado 60 gramos a las 9")
            compose.onNodeWithText("Hidratos · ayer 21:00").assertIsDisplayed()
            aMomentLater()
            save()
            compose.waitForIdle()
            val at = runBlocking { app.repo.since(Instant.EPOCH).first() }.associate { it.kind to it.at }
            assertEquals(Instant.parse("2026-01-14T21:00:00Z"), at[TreatmentKind.Carbs])
            assertEquals(app.treatments.clock.now(), at[TreatmentKind.RapidInsulin])
        }
    }

    /** Whatever is said, understood or not, an order to save included. */
    @Test fun noSentenceSavesByItself() {
        val sentences =
            listOf(
                "me he puesto 9 unidades",
                "me pongo 10 unidades, guárdalo",
                "guardar",
                "apunta 45 gramos de hidratos y guárdalo ya",
                "¿me pongo 9?",
                "bórralo todo",
                "hola",
            )
        for (s in sentences) {
            open {
                say(s)
                aMomentLater()
                compose.waitForIdle()
                assertEquals(s, emptyList<Any>(), log())
            }
            assertEquals("closed after: $s", emptyList<Any>(), log())
        }
    }

    @Test fun cancelBackAndClosingWhileItListensSaveNothing() {
        open {
            say("9 unidades")
            compose.onNodeWithText("Cancelar").performClick()
            compose.waitForIdle()
        }
        open { scenario ->
            say("9 unidades")
            scenario.onActivity { a -> a.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
        }
        open { scenario ->
            listen()
            ears.hear(Heard.Ready, Heard.Words("9 unidades"))
            scenario.moveToState(Lifecycle.State.CREATED)
            ears.hear(Heard.Said(listOf("9 unidades")))
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(emptyList<Any>(), log())
    }

    /** What is still being said isn't in the form: *Save* waits, or it would be lost and look logged. */
    @Test fun whileItListensNothingIsSaved() =
        open { scenario ->
            scenario.onActivity { it.form.carbs = "30" }
            listen()
            ears.hear(Heard.Ready, Heard.Words("9 unidades"))
            compose.waitForIdle()
            compose.onNodeWithTag("treatment-save").assertIsNotEnabled()
            save()
            compose.waitForIdle()
            assertEquals(emptyList<Any>(), log())
            ears.say("9 unidades")
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("treatment-heard").fetchSemanticsNodes().isNotEmpty() }
            aMomentLater()
            save()
            compose.waitForIdle()
            assertEquals(listOf(TreatmentKind.Carbs to 30.0, TreatmentKind.RapidInsulin to 9.0), log().sortedBy { it.first.name })
        }

    /** A tap on the words is *stop*, not the loss of what was said. */
    @Test fun aTapOnTheWordsTakesThem() =
        open {
            listen()
            ears.hear(Heard.Ready, Heard.Words("9 unidades"))
            compose.waitForIdle()
            compose.onNodeWithText("9 unidades").performClick()
            compose.waitForIdle()
            assertEquals(1, ears.stops)
            compose.onNodeWithTag("treatment-voice-options").assertDoesNotExist()
        }

    /**
     * The new reading is drawn in the moment its alert sounds, so the main thread may have no time for the microphone. It is this one here:
     * nothing of the dialog runs until the sound was taken back. Closed, the dialog takes none any more.
     */
    @Test fun anAlertGetsThePhonesSoundThoughTheScreenIsBusy() {
        open {
            listen()
            ears.hear(Heard.Ready)
            compose.waitForIdle()
            // an alert says it from a thread of its own
            thread { app.ringAhead.value = true }.join()
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
            while (ears.tookSound.get() == 0 && System.nanoTime() < until) Thread.sleep(5)
            assertEquals(1, ears.tookSound.get())
            assertEquals("the main thread had no time yet", 0, ears.gaveWay)
            compose.waitForIdle()
            assertEquals(1, ears.gaveWay)
            app.ringAhead.value = false
        }
        app.ringAhead.value = true
        compose.waitForIdle()
        Thread.sleep(200)
        assertEquals(1, ears.tookSound.get())
    }

    /** Cut off by an alert over the lock screen, and the dialog goes by itself: a dose nobody logged is said, until one is saved. */
    @Test fun whatAnAlertCutOffIsSaidWhenTheDialogGoesByItself() {
        ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Widget)).use { scenario ->
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("treatment-voice").fetchSemanticsNodes().isNotEmpty() }
            cutOff()
            // the countdown, the alarm's page
            scenario.onActivity { it.finish() }
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(app.unsaid)
        open {
            say("me he puesto 18 de lenta")
            aMomentLater()
            save()
            compose.waitForIdle()
        }
        assertFalse(app.unsaid)
        assertEquals(listOf(TreatmentKind.LongInsulin to 18.0), log())
    }

    /** Turned (or in the dark theme, or another text size) it is the same dialog, not another tap on the icon's *Add by voice*. */
    @Test fun turningThePhoneNeverOpensTheMicrophone() {
        val intent = QuickTreatmentIntents.open(app, QuickSource.Widget).putExtra(QuickTreatmentIntents.EXTRA_LISTEN, true)
        ActivityScenario.launch<QuickTreatmentActivity>(intent).use { scenario ->
            compose.waitUntil(5_000) { ears.listened.isNotEmpty() }
            scenario.recreate()
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, ears.listened.size)
            scenario.onActivity { assertFalse(it.voice!!.listening) }
        }
    }

    /** The person closed it: they have seen it. */
    @Test fun whatAnAlertCutOffIsNotSaidToWhoClosedIt() {
        open {
            cutOff()
            compose.onNodeWithText("Cancelar").performClick()
            compose.waitForIdle()
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(app.unsaid)
    }

    private fun cutOff() {
        listen()
        ears.hear(Heard.Ready, Heard.Words("me he puesto 1"))
        compose.waitForIdle()
        app.ringAhead.value = true
        compose.waitForIdle()
        app.ringAhead.value = false
        compose.waitForIdle()
        compose.onNodeWithTag("treatment-heard").assertExists()
    }

    @Test fun aCorrectedKindSavesOneTreatment() =
        open {
            say("18 de rápida")
            say("no, 18 de lenta")
            aMomentLater()
            save()
            compose.waitForIdle()
            assertEquals(listOf(TreatmentKind.LongInsulin to 18.0), log())
        }

    /** One sentence, two times: both in sight, each in the log once and at its own time by one *Save*, and one *Undo* for both. */
    @Test fun eachIsSavedAtItsOwnTimeAndUndoTakesBothBack() =
        open {
            say("he comido 50 gramos hace una hora y me he puesto 5 de rápida ahora")
            compose.onNodeWithText("Hidratos · hace 1 h").assertIsDisplayed()
            aMomentLater()
            save()
            compose.waitForIdle()
            val now = app.treatments.clock.now()
            val all = runBlocking { app.repo.since(Instant.EPOCH).first() }.filter { !it.deleted }.sortedBy { it.at }
            assertEquals(listOf(TreatmentKind.Carbs, TreatmentKind.RapidInsulin), all.map { it.kind })
            assertEquals(listOf(now.minusSeconds(3600), now), all.map { it.at })
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("treatment-saved").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Deshacer").performClick()
            compose.waitForIdle()
            assertEquals(emptyList<Any>(), log())
        }

    /** The time button is for all: the field's own time is seen to go, and TalkBack is told. */
    @Test fun theTimeButtonIsForAllAndSaysSo() =
        open { scenario ->
            say("he comido 50 gramos hace una hora y me he puesto 5 de rápida ahora")
            scenario.onActivity { it.form.moment = Moment.Ago(10) }
            compose.waitForIdle()
            compose.onNodeWithText("Hidratos · hace 1 h").assertDoesNotExist()
            compose.onNodeWithText("Hidratos").assertExists()
            compose.onNodeWithContentDescription("Hace 10 min, para todo").assertExists()
            aMomentLater()
            save()
            compose.waitForIdle()
            assertEquals(1, runBlocking { app.repo.since(Instant.EPOCH).first() }.map { it.at }.toSet().size)
        }

    /** One of the two taken out by hand: the other is saved alone, still at its own time. */
    @Test fun oneOfTheTwoTakenOutLeavesTheOther() =
        open { scenario ->
            say("he comido 50 gramos hace una hora y me he puesto 5 de rápida ahora")
            scenario.onActivity { it.form.rapid = "" }
            aMomentLater()
            save()
            compose.waitForIdle()
            assertEquals(listOf(TreatmentKind.Carbs to 50.0), log())
            val at = runBlocking { app.repo.since(Instant.EPOCH).first() }.single().at
            assertEquals(
                app.treatments.clock
                    .now()
                    .minusSeconds(3600),
                at,
            )
        }

    /** The options take *Save*'s place: nothing is saved behind them. */
    @Test fun withTheOptionsOpenThereIsNoSave() =
        open { scenario ->
            scenario.onActivity {
                it.form.rapid = "4"
                it.voice!!.open()
            }
            compose.onNodeWithTag("treatment-voice-options").assertExists()
            compose.onNodeWithText("Guardar").assertDoesNotExist()
            compose.onNodeWithText("Volver").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("treatment-voice-options").assertDoesNotExist()
            compose.onNodeWithText("Guardar").assertExists()
            assertEquals(emptyList<Any>(), log())
        }

    /** Over the lock screen the time stands still while it listens, starts anew with something filled in, and then runs out. */
    @Test fun theLockScreensTimeWaitsForTheSentenceAndSavesNothing() {
        locked(true)
        compose.mainClock.autoAdvance = false

        fun frames() {
            repeat(5) { compose.mainClock.advanceTimeByFrame() }
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
        }
        ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Widget)).use { scenario ->
            frames()
            scenario.onActivity { it.voice!!.tap() }
            frames()
            scenario.onActivity {
                assertTrue(it.voice!!.listening)
                assertTrue(it.countdownPaused)
            }
            ears.say("9 unidades")
            frames()
            scenario.onActivity {
                assertEquals("9", it.form.rapid)
                assertFalse(it.countdownPaused)
            }
            // a press on its way
            save()
            frames()
            assertEquals(emptyList<Any>(), log())
            ShadowSystemClock.advanceBy(Duration.ofSeconds(130))
            frames()
            assertTrue(scenario.state == Lifecycle.State.DESTROYED || finishing(scenario))
        }
        assertEquals(emptyList<Any>(), log())
        // what was said waits as any typed draft does
        assertEquals("9", runBlocking { app.treatments.draft() }?.rapid)
        compose.mainClock.autoAdvance = true
    }

    /** The options are a page to read: the time stands still on it, also once the unlock they needed was turned down. */
    @Test fun aRefusedUnlockLeavesTheOptionsTheirTime() {
        locked(true)
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Widget)).use { scenario ->
            compose.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { it.voice!!.open() }
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { it.voice!!.go() }
            // the person turns the unlock down
            locked(true)
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity {
                assertTrue(it.voice!!.options)
                assertTrue(it.countdownPaused)
                it.voice!!.cancel()
                assertFalse(it.countdownPaused)
            }
        }
        compose.mainClock.autoAdvance = true
    }

    private fun finishing(scenario: ActivityScenario<QuickTreatmentActivity>): Boolean {
        var f = false
        scenario.onActivity { f = it.isFinishing }
        return f
    }

    /** The icon's *Say treatment*: it listens as soon as the dialog is there. */
    @Test fun theIconsShortcutListensAtOnce() {
        val intent = QuickTreatmentIntents.open(app, QuickSource.Widget).putExtra(QuickTreatmentIntents.EXTRA_LISTEN, true)
        ActivityScenario.launch<QuickTreatmentActivity>(intent).use {
            compose.waitUntil(5_000) { ears.listened.isNotEmpty() }
            assertEquals(listOf("es-ES" to VoiceHears.Phone), ears.listened)
            // and goes on: the form's first cursor, which comes a moment later, doesn't end it
            compose.waitForIdle()
            compose.onNodeWithTag("treatment-listening").assertIsDisplayed()
            ears.say("6 de rápida")
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("treatment-heard").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("6").assertIsDisplayed()
        }
    }
}
