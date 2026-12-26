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
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.testing.FakeClock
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

    /** What is still being said isn't in the form, so *Save* saves what is seen there, and stops listening. */
    @Test fun savingWhileItListensSavesOnlyWhatIsInTheForm() =
        open { scenario ->
            scenario.onActivity { it.form.carbs = "30" }
            listen()
            ears.hear(Heard.Ready, Heard.Words("9 unidades"))
            compose.waitForIdle()
            save()
            compose.waitForIdle()
            ears.hear(Heard.Said(listOf("9 unidades")))
            compose.waitForIdle()
            assertEquals(listOf(TreatmentKind.Carbs to 30.0), log())
        }

    /** An alert's sound comes first; then the carbs for it can be said, with the alert still up. */
    @Test fun anAlertEndsTheListeningAndGreysTheMicrophoneForAMoment() =
        open {
            listen()
            ears.hear(Heard.Ready, Heard.Words("me he tomado 1"))
            compose.waitForIdle()
            app.ringAhead.value = true
            compose.waitForIdle()
            compose.onNodeWithTag("treatment-listening").assertDoesNotExist()
            compose.onNodeWithTag("treatment-heard").assertExists()
            compose.onNodeWithText("«me he tomado 1»").assertExists()
            compose.onNodeWithTag("treatment-voice").assertIsNotEnabled()
            aMomentLater()
            save()
            compose.waitForIdle()
            assertEquals("half a sentence", emptyList<Any>(), log())
            app.ringAhead.value = false
            compose.waitForIdle()
            compose.onNodeWithTag("treatment-voice").assertIsEnabled()
            ears.listened.clear()
            listen()
            ears.say("15 gramos de hidratos")
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("treatment-listening").fetchSemanticsNodes().isEmpty() }
            aMomentLater()
            save()
            compose.waitForIdle()
            assertEquals(listOf(TreatmentKind.Carbs to 15.0), log())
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

    @Test fun aCorrectedKindSavesOneTreatment() =
        open {
            say("18 de rápida")
            compose.waitForIdle()
            ears.listened.clear()
            listen()
            ears.say("no, 18 de lenta")
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("treatment-listening").fetchSemanticsNodes().isEmpty() }
            aMomentLater()
            save()
            compose.waitForIdle()
            assertEquals(listOf(TreatmentKind.LongInsulin to 18.0), log())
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
            ShadowSystemClock.advanceBy(Duration.ofSeconds(130))
            frames()
            assertTrue(scenario.state == Lifecycle.State.DESTROYED || finishing(scenario))
        }
        assertEquals(emptyList<Any>(), log())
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
