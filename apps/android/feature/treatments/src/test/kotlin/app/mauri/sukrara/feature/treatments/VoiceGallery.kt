// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.assistants.UsualAmounts
import app.mauri.sukrara.core.model.pump.QuickSide
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

/** Every state of the form's microphone for the UX review (made-up words, no microphone), in Spanish, light and dark. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "es-rES-w411dp-h891dp-xxhdpi", application = TestTreatmentsApp::class)
class VoiceGallery {
    @get:Rule val compose = createComposeRule()

    private val spain = Locale.forLanguageTag("es-ES")

    /** The app's own language: how amounts are written. */
    private val app get() = Locale.getDefault()

    private class Shot(
        val name: String,
        val offer: VoiceOffer = VoiceOffer(OnPhone.Ready, TestEars.GOOGLE),
        val any: Boolean = true,
        val choice: VoiceChoice = VoiceChoice(VoiceLanguage.Spanish, VoiceHears.Phone),
        val usual: UsualAmounts = UsualAmounts(),
        val lock: Boolean = false,
        val pump: Boolean = false,
        val scale: Float = 1f,
        val allow: Boolean = true,
        val now: Instant = Instant.parse("2026-06-15T17:00:00Z"),
        val go: VoiceInput.(TestEars) -> Unit = {},
    )

    private fun said(vararg words: String): VoiceInput.(TestEars) -> Unit =
        { ears ->
            tap()
            ears.say(*words)
        }

    /** The app ends it, and nobody says whether it was silent. */
    private fun cut(words: String): VoiceInput.(TestEars) -> Unit =
        { ears ->
            tap()
            ears.hear(Heard.Ready, Heard.Words(words))
            Thread.sleep(2_800)
            ears.hear(Heard.Said(listOf(words)))
        }

    private val hearing: VoiceInput.(TestEars) -> Unit = { ears ->
        tap()
        ears.hear(Heard.Ready, Heard.Level(0.7f), Heard.Words("6 de rápida y 18"))
    }

    private val shots =
        listOf(
            Shot("1-idle"),
            Shot("2-first-time", choice = VoiceChoice()) { tap() },
            Shot("2-first-time-download", VoiceOffer(OnPhone.Download, TestEars.GOOGLE), choice = VoiceChoice()) { tap() },
            Shot("2-first-time-downloading", VoiceOffer(OnPhone.Coming, TestEars.GOOGLE), choice = VoiceChoice()) { tap() },
            Shot("2-catalan-google", VoiceOffer(OnPhone.No, TestEars.GOOGLE), choice = VoiceChoice()) {
                tap()
                pick(VoiceLanguage.Catalan)
            },
            Shot("2-another-app", VoiceOffer(OnPhone.No, VoiceService("Whisper", keeps = true)), choice = VoiceChoice()) { tap() },
            Shot("2-refused", allow = false, choice = VoiceChoice()) {
                tap()
                go()
                answered(false)
            },
            Shot("3-listening") { ears ->
                tap()
                ears.hear(Heard.Ready)
            },
            Shot("3-listening-words", go = hearing),
            Shot("3-listening-google", choice = VoiceChoice(VoiceLanguage.Catalan, VoiceHears.Service, "Google")) { ears ->
                tap()
                ears.hear(Heard.Ready, Heard.Words("apunta sis de ràpida i 30 grams d'hidrats"))
            },
            Shot("3-waiting") { ears ->
                tap()
                ears.hear(Heard.Ready, Heard.Words("6 de rápida y 18 lenta"), Heard.Ended)
            },
            Shot("4-filled", go = said("6 de rápida y 18 lenta hace 20 minutos")),
            Shot("4-one-amount", go = said("6 de rápida")),
            Shot("8-large-one-amount", scale = 1.5f, go = said("6 de rápida")),
            Shot("4-cut", go = cut("6 de rápida y lenta 20")),
            Shot("4-not-understood", go = said("100 gramos de pasta y 6 de rápida")),
            Shot("4-not-a-treatment", go = said("qué tiempo hace")),
            Shot("4-of-what", go = said("6 de rápida y 18")),
            Shot("4-when", go = said("he cenado 60 gramos")),
            Shot("4-two-times", go = said("5 de rápida ahora y 18 de lenta hace una hora")),
            Shot("8-large-two-times", scale = 2f, go = said("5 de rápida ahora y 18 de lenta hace una hora")),
            Shot("4-yesterday", now = Instant.parse("2026-06-15T08:30:00Z"), go = said("he cenado 60 gramos a las 9")),
            Shot("3-one-moment") { tap() },
            Shot("4-fails-over-a-form") { ears ->
                said("6 de rápida y 18 de lenta")(ears)
                said("no, eran 9")(ears)
            },
            Shot("4-corrected") { ears ->
                said("18 de rápida")(ears)
                said("no, 18 de lenta")(ears)
            },
            Shot("4-twice") { ears ->
                said("6 de rápida")(ears)
                said("y 4 de rápida")(ears)
            },
            Shot("4-save-it", go = said("6 de rápida y 18 de lenta, guárdalo")),
            Shot("4-only-the-amount", go = said("45 gramos y 6 unidades")),
            Shot("4-heard-as-a-time", go = said("4:30 de rápida")),
            Shot(
                "4-not-usual",
                usual = UsualAmounts(rapid = listOf(4.0, 5.0, 6.0), long = listOf(18.0, 18.0, 18.0)),
                go = said("12 de rápida y 45 gramos de hidratos"),
            ),
            Shot(
                "8-large-not-usual",
                usual = UsualAmounts(rapid = listOf(4.0, 5.0, 6.0), long = listOf(18.0, 18.0, 18.0)),
                scale = 1.5f,
                go = said("12 de rápida y 45 gramos de hidratos"),
            ),
            Shot("8-large-not-understood", scale = 1.5f, go = said("100 gramos de pasta y 6 de rápida")),
            Shot(
                "4-other-insulin",
                usual = UsualAmounts(rapid = listOf(4.0, 5.0, 6.0), long = listOf(18.0, 18.0, 18.0)),
                go = said("18 de rápida"),
            ),
            Shot("4-silence") { ears ->
                tap()
                ears.hear(Heard.Ready, Heard.Failed(VoiceFail.Silence))
            },
            Shot("4-no-connection", choice = VoiceChoice(VoiceLanguage.Catalan, VoiceHears.Service, "Google")) { ears ->
                tap()
                ears.hear(Heard.Failed(VoiceFail.NoConnection))
            },
            Shot("4-alert") { ears ->
                tap()
                ears.hear(Heard.Ready, Heard.Words("me he tomado 1"))
                alertAhead(true)
            },
            Shot(
                "4-google-cannot",
                VoiceOffer(OnPhone.No, TestEars.GOOGLE),
                choice = VoiceChoice(VoiceLanguage.Catalan, VoiceHears.Service, "Google"),
            ) { ears ->
                tap()
                ears.hear(Heard.Failed(VoiceFail.NotAllowed))
            },
            Shot("5-no-recogniser", VoiceOffer(), any = false),
            Shot("6-lock-idle", lock = true),
            Shot("6-lock-listening", lock = true, go = hearing),
            Shot("6-lock-first-time", lock = true, choice = VoiceChoice()) { tap() },
            Shot("7-pump-listening", pump = true, go = hearing),
            Shot("7-pump-filled", pump = true, go = said("45 gramos de hidratos y 4 de rápida")),
            Shot("8-large-first-time", scale = 1.5f, choice = VoiceChoice()) { tap() },
            Shot("8-large-listening", scale = 1.5f, go = hearing),
        )

    @Test fun gallery() = draw("")

    /** The smallest phone the app is drawn for. */
    @Test
    @Config(qualifiers = "es-rES-w360dp-h640dp-xhdpi")
    fun small() = draw("-small")

    /** The texts in English, of a sentence in Spanish: what to say is in the language that is listened to. */
    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp-xxhdpi")
    fun english() = draw("-en", listOf("2-first-time", "2-catalan-google", "3-listening", "4-", "8-large-not-usual"))

    private fun draw(
        size: String,
        only: List<String> = listOf(""),
    ) {
        val chosen = shots.filter { s -> only.any(s.name::startsWith) }
        var shot by mutableStateOf(chosen.first())
        var dark by mutableStateOf(false)
        val scopes = mutableListOf<CoroutineScope>()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, shot.scale)) {
                SukraraTheme(dark = dark, dynamic = false) {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)).padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        key(shot, dark) {
                            val form = remember { TreatmentFormState() }
                            val set = remember { TreatmentFormState.set().also { it.sets = TWO_SETS } }
                            val voice = remember { voice(shot, form, scopes) }
                            TreatmentDialogContent(
                                form = form,
                                // spoken to, no field has the cursor
                                focus = TreatmentKind.RapidInsulin.takeIf { voice.result == null && !voice.listening },
                                zone = ZoneOffset.UTC,
                                now = { shot.now },
                                onSave = { _, _ -> },
                                onCancel = {},
                                onOpenApp = if (shot.lock) null else ({}),
                                lock = LockInfo(8, onUnlock = {}, spokenSeconds = 10, fraction = { 0.8f }).takeIf { shot.lock },
                                quiet = QuietRules(afterInsulinMin = 60, afterCarbsMin = 15),
                                quick = if (shot.pump) QuickActions(QuickSide.Treatment, {}, set, part = setPart(2)) else null,
                                voice = voice,
                            )
                        }
                    }
                }
            }
        }
        try {
            for (s in chosen) {
                for (isDark in listOf(false, true)) {
                    shot = s
                    dark = isDark
                    compose.waitForIdle()
                    val theme = if (isDark) "dark" else "light"
                    compose.onRoot().captureRoboImage("build/outputs/roborazzi/voice$size-${s.name}-$theme.png")
                }
            }
        } finally {
            scopes.forEach { it.cancel() }
        }
    }

    private fun voice(
        shot: Shot,
        form: TreatmentFormState,
        scopes: MutableList<CoroutineScope>,
    ): VoiceInput {
        val ears = TestEars({ shot.offer }, shot.any)
        val scope = CoroutineScope(Dispatchers.Unconfined).also(scopes::add)
        val voice =
            VoiceInput(ears, scope, { form }, TestVoiceHost(shot.allow), { shot.now }, ZoneOffset.UTC, listOf(spain), app) { shot.usual }
        voice.chosen(shot.choice)
        shot.go(voice, ears)
        return voice
    }
}
