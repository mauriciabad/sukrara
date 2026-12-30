// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.form.Moment
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/** The smallest phone at the largest text: what was said doesn't fit, and is never saved before it was in sight (#200). */
@RunWith(RobolectricTestRunner::class)
// real text sizes: with the pretend ones everything fits
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "es-rES-w360dp-h640dp-xhdpi", application = TestTreatmentsApp::class)
class VoiceSightTest {
    @get:Rule val compose = createComposeRule()

    private var now = Instant.parse("2026-06-15T17:00:00Z")
    private val spain = Locale.forLanguageTag("es-ES")
    private val saved = mutableListOf<List<NewEntry>>()

    /** How much of a field isn't scrolled away. */
    private fun inSight(tag: String): Float =
        compose.onNodeWithTag(tag).fetchSemanticsNode().let { it.boundsInRoot.height / it.size.height }

    private fun save() {
        compose.onNodeWithTag("treatment-save").performClick()
        compose.waitForIdle()
    }

    private val ears = TestEars()
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @After fun end() = scope.cancel()

    /** The dialog over [form], which nobody has said anything into yet. */
    private fun show(form: TreatmentFormState): VoiceInput {
        val voice = VoiceInput(ears, scope, { form }, TestVoiceHost(), { now }, ZoneOffset.UTC, listOf(spain), spain)
        voice.chosen(VoiceChoice(VoiceLanguage.Spanish, VoiceHears.Phone))
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                SukraraTheme(dark = false, dynamic = false) {
                    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                        TreatmentDialogContent(
                            form = form,
                            focus = null,
                            zone = ZoneOffset.UTC,
                            now = { now },
                            onSave = { list, _ -> saved += list },
                            onCancel = {},
                            onOpenApp = {},
                            voice = voice,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        return voice
    }

    private fun say(
        voice: VoiceInput,
        sentence: String,
    ) {
        compose.runOnIdle { voice.tap() }
        compose.runOnIdle { ears.say(sentence) }
        compose.waitForIdle()
        now = now.plusSeconds(5)
    }

    /** Something is out of sight, the carbs too: *Save* brings one after the other there, waits for the eyes, and only then saves [all]. */
    private fun allIsShownFirst(all: Int) {
        var presses = 0
        while (inSight("treatment-carbs") < 0.9f) {
            save()
            assertEquals("the press only shows it", emptyList<Any>(), saved)
            save()
            assertEquals("not before it can be seen", emptyList<Any>(), saved)
            now = now.plusSeconds(1)
            assertTrue("one press for each", ++presses <= all)
        }
        assertTrue("it was out of sight", presses > 0)
        save()
        assertEquals(listOf(all), saved.map { it.size })
    }

    @Test fun anAmountBelowTheFoldIsShownBeforeItIsSaved() {
        val form = TreatmentFormState()
        say(show(form), "45 gramos de hidratos y 4 de rápida")
        assertEquals("45", form.carbs)
        // the first of them comes into sight by itself, under the words
        assertTrue("${inSight("treatment-rapid")} of the rapid", inSight("treatment-rapid") >= 0.9f)
        allIsShownFirst(2)
    }

    /** The first one was seen, the second fills in further down. */
    @Test fun whatASecondSentenceAddsBelowTheFoldIsShownToo() {
        val form = TreatmentFormState()
        val voice = show(form)
        say(voice, "4 de rápida")
        say(voice, "18 de lenta y 45 gramos de hidratos")
        assertEquals(listOf("4", "18", "45"), listOf(form.rapid, form.long, form.carbs))
        assertTrue("${inSight("treatment-long")} of the long", inSight("treatment-long") >= 0.9f)
        allIsShownFirst(3)
    }

    /** The one it fills in is brought into sight, and the first was seen: *Save* saves. */
    @Test fun whatASecondSentenceBroughtIntoSightIsSaved() {
        val voice = show(TreatmentFormState())
        say(voice, "4 de rápida")
        say(voice, "45 gramos de hidratos")
        assertTrue("${inSight("treatment-carbs")} of the carbs", inSight("treatment-carbs") >= 0.9f)
        save()
        assertEquals(listOf(2), saved.map { it.size })
    }

    /** A turned phone, a kept draft: nobody knows any more that it was said, and it is no less unseen. */
    @Test
    @Config(qualifiers = "es-rES-w360dp-h560dp-xhdpi")
    fun aFormFromBeforeIsShownToo() {
        show(TreatmentFormState(rapid = "4", carbs = "45"))
        now = now.plusSeconds(5)
        allIsShownFirst(2)
    }

    /** The calendar stands where the fields were: *Save* folds it and shows the amount, however often it is pressed. */
    @Test fun anAmountBehindTheCalendarIsShownToo() {
        val form = TreatmentFormState()
        say(show(form), "45 gramos de hidratos y 4 de rápida")
        compose.onNodeWithTag("treatment-when").performClick()
        compose.runOnIdle {
            form.moment = Moment.At(LocalDate.of(2026, 6, 15), 990)
            form.time.calendar = true
        }
        compose.waitForIdle()
        compose.onNodeWithTag("treatment-carbs").assertDoesNotExist()
        save()
        assertEquals(emptyList<Any>(), saved)
        compose.onNodeWithTag("treatment-carbs").assertExists()
        now = now.plusSeconds(1)
        while (saved.isEmpty()) {
            val shown = inSight("treatment-carbs") >= 0.9f
            save()
            if (!shown) assertEquals(emptyList<Any>(), saved)
            now = now.plusSeconds(1)
        }
        assertEquals(listOf(2), saved.map { it.size })
    }

    /** What is heard, and why it wasn't understood, stands at the top, wherever the microphone was tapped. */
    @Test fun whatWasHeardIsInSightFromTheMicrophoneBelow() {
        val voice = show(TreatmentFormState())
        compose.onNodeWithTag("treatment-voice").performScrollTo()
        say(voice, "hola buenos días")
        compose.onNodeWithTag("treatment-voice-who").assertIsDisplayed()
        compose.onNodeWithText("No se ha entendido", substring = true).assertIsDisplayed()
    }
}
