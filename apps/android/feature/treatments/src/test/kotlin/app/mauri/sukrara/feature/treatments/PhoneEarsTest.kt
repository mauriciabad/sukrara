// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSpeechRecognizer
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** What the phone's recogniser takes from an alert is given back without it (#200): it may hang. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class PhoneEarsTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val ears = PhoneEars(ctx)
    private val scope = CoroutineScope(Dispatchers.Main.immediate)

    @Before fun set() = ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)

    @After fun end() {
        scope.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        ears.close()
    }

    private fun asked() = shadowOf(audio).lastAudioFocusRequest?.audioFocusRequest

    /** Asked for on another thread: Android may take long to answer. */
    private fun askedSoon(): Int? {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (asked() == null && System.nanoTime() < until) Thread.sleep(10)
        return asked()?.focusGain
    }

    /**
     * Android leaves the alert's sound out only while whoever asked last wants nobody else to sound. This way of asking lets others
     * sound, and unlike `MAY_DUCK` it never turns down what sounds already.
     */
    @Test fun `an alert takes the phone's sound from a recogniser that listened`() {
        scope.launch { ears.listen("es-ES", VoiceHears.Phone).collect { } }
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(asked())
        ears.giveWay()
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, askedSoon())
    }

    /** The main thread, which is this one, does nothing meanwhile: it may be drawing. */
    @Test fun `the sound is taken from any thread`() {
        scope.launch { ears.listen("es-ES", VoiceHears.Phone).collect { } }
        shadowOf(Looper.getMainLooper()).idle()
        thread { ears.takeSound() }.join()
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, askedSoon())
    }

    @Test fun `nothing is taken where nobody listened`() {
        ears.takeSound()
        ears.giveWay()
        assertNull(asked())
    }

    /** What came of listening once the recogniser did [says]. */
    private fun heard(
        who: VoiceHears = VoiceHears.Phone,
        says: ShadowSpeechRecognizer.() -> Unit,
    ): List<Heard> {
        val all = mutableListOf<Heard>()
        scope.launch { ears.listen("es-ES", who).collect { all += it } }
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer()).says()
        shadowOf(Looper.getMainLooper()).idle()
        return all
    }

    private fun words(
        vararg readings: String,
        scores: Boolean = false,
    ) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(*readings))
        if (scores) putFloatArray(SpeechRecognizer.CONFIDENCE_SCORES, FloatArray(readings.size) { 0.9f })
    }

    @Test fun `the last words are the sentence, with all their readings`() {
        val all =
            heard {
                triggerOnReadyForSpeech(Bundle())
                triggerOnPartialResults(words("6 de"))
                triggerOnEndOfSpeech()
                triggerOnPartialResults(words("6 de Zico", "6 de rápida", scores = true))
            }
        assertEquals(listOf(Heard.Ready, Heard.Words("6 de"), Heard.Ended, Heard.Words("6 de Zico")), all.dropLast(1))
        assertEquals(Heard.Said(listOf("6 de Zico", "6 de rápida")), all.last())
    }

    /** Measured: the final result comes empty, the words are in what came before. */
    @Test fun `a final result without words is what was heard before it`() {
        val said =
            heard {
                triggerOnReadyForSpeech(Bundle())
                triggerOnPartialResults(words("18 de lenta"))
                triggerOnEndOfSpeech()
                triggerOnResults(Bundle())
            }
        assertEquals(Heard.Said(listOf("18 de lenta"), isFinal = false), said.last())
        assertEquals(Heard.Failed(VoiceFail.Silence), heard { triggerOnResults(Bundle()) }.last())
    }

    /** *Lenta 20* on the screen, the rest on its way: only what comes after the stop, with scores or as the result, is the last word. */
    @Test fun `words from before the stop are not the last ones`() {
        val ways =
            listOf<Pair<Heard.Said, ShadowSpeechRecognizer.() -> Unit>>(
                // Google's, of a Catalan sentence (measured)
                Heard.Said(listOf("lenta 22")) to {
                    triggerOnPartialResults(words("lenta 22", scores = true))
                    triggerOnResults(Bundle())
                },
                Heard.Said(listOf("lenta 22")) to { triggerOnResults(words("lenta 22")) },
                Heard.Said(listOf("lenta 20"), isFinal = false) to { triggerOnResults(Bundle()) },
                Heard.Said(listOf("lenta 22"), isFinal = false) to {
                    triggerOnPartialResults(words("lenta 22"))
                    triggerOnResults(Bundle())
                },
            )
        for ((said, comes) in ways) {
            for (scores in listOf(false, true)) {
                val all =
                    heard {
                        triggerOnReadyForSpeech(Bundle())
                        triggerOnPartialResults(words("lenta 20", scores = scores))
                        ears.stop()
                        comes()
                    }
                assertEquals(said, all.last())
            }
        }
    }

    /** Google's, without a connection, says of Catalan that it doesn't exist: that is the connection, unless there is one. */
    @Test fun `without a network a language that the service doesn't know is no connection`() {
        val unknown = SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
        assertEquals(VoiceFail.NoConnection, PhoneEars.why(unknown, VoiceHears.Service, isOffline = true))
        val fails = { who: VoiceHears -> heard(who) { triggerOnError(unknown) }.last() }
        chooses("com.google.android.tts", "Google", internet = true)
        assertEquals(Heard.Failed(VoiceFail.NoLanguage), fails(VoiceHears.Service))
        shadowOf(ctx.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        assertEquals(Heard.Failed(VoiceFail.NoConnection), fails(VoiceHears.Service))
        // whoever may not use the internet needs no connection: it doesn't know the language, nor does the phone
        chooses("org.futo.voiceinput", "FUTO Voice Input")
        assertEquals(Heard.Failed(VoiceFail.NoLanguage), fails(VoiceHears.Service))
        assertEquals(Heard.Failed(VoiceFail.NoLanguage), fails(VoiceHears.Phone))
    }

    /** The connection goes as the person ends: *lenta 2* may have been *lenta 22*. Only words with their scores are the last ones. */
    @Test fun `half a sentence is none, though the person had finished it`() {
        for ((error, why) in listOf(
            SpeechRecognizer.ERROR_NETWORK to VoiceFail.NoConnection,
            SpeechRecognizer.ERROR_SERVER to VoiceFail.NoConnection,
            SpeechRecognizer.ERROR_NO_MATCH to VoiceFail.Silence,
        )) {
            val cut =
                heard {
                    triggerOnReadyForSpeech(Bundle())
                    triggerOnPartialResults(words("lenta 2"))
                    triggerOnEndOfSpeech()
                    triggerOnError(error)
                }
            assertEquals(Heard.Failed(why), cut.last())
        }
        // what had its scores went on: those are no last words any more
        val more =
            heard {
                triggerOnReadyForSpeech(Bundle())
                triggerOnPartialResults(words("lenta 2", scores = true))
                triggerOnPartialResults(words("lenta 22"))
                triggerOnEndOfSpeech()
                triggerOnError(SpeechRecognizer.ERROR_NETWORK)
            }
        assertEquals(Heard.Failed(VoiceFail.NoConnection), more.last())
        val whole =
            heard {
                triggerOnReadyForSpeech(Bundle())
                triggerOnPartialResults(words("lenta 22", scores = true))
                triggerOnEndOfSpeech()
                triggerOnError(SpeechRecognizer.ERROR_NETWORK)
            }
        assertEquals(Heard.Said(listOf("lenta 22")), whole.last())
    }

    /** Google's says *language not available* where there is no connection: that comes back, and is no reason to give it up. */
    @Test fun `a language that is not there now is a download on the phone and a connection for the service`() {
        val gone = SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
        assertEquals(VoiceFail.NoConnection, PhoneEars.why(gone, VoiceHears.Service))
        assertEquals(VoiceFail.NoLanguage, PhoneEars.why(gone, VoiceHears.Phone))
        for (who in VoiceHears.entries) {
            assertEquals(
                VoiceFail.NoLanguage,
                PhoneEars.why(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, who),
            )
        }
    }

    /** The phone has the speech service [app] with this [label], and uses it for every app. */
    private fun chooses(
        app: String,
        label: String?,
        internet: Boolean = false,
    ) {
        val pm = shadowOf(ctx.packageManager)
        val component = ComponentName(app, "$app.Recognition")
        pm.installPackage(
            PackageInfo().apply {
                packageName = app
                if (internet) requestedPermissions = arrayOf(Manifest.permission.INTERNET)
                applicationInfo =
                    ApplicationInfo().apply {
                        packageName = app
                        nonLocalizedLabel = label
                    }
            },
        )
        pm.addServiceIfNotPresent(component)
        pm.addIntentFilterForService(component, IntentFilter(RecognitionService.SERVICE_INTERFACE))
        Settings.Secure.putString(ctx.contentResolver, "voice_recognition_service", component.flattenToString())
    }

    private fun service() = runBlocking { ears.offer("ca-ES") }.service

    /** Who hears is said before it is used, whatever Android knows of it: never nothing, and *Google* only for Google's. */
    @Test fun `whoever hears has a name, and only Google is called Google`() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(false)
        assertNull(service())
        chooses("com.google.android.tts", "Speech Recognition and Synthesis from Google")
        assertEquals("Google", service()?.name)
        chooses("org.futo.voiceinput", "FUTO Voice Input")
        assertEquals("FUTO Voice Input", service()?.name)
        val unnamed =
            mapOf(
                "org.without.name" to null,
                "org.with.blanks" to "  ",
                "org.pretends" to "google",
                "com.google.pretends" to "Google",
            )
        for ((app, label) in unnamed) {
            chooses(app, label)
            assertEquals("Another app on this phone ($app)", service()?.name)
        }
        // gone from the phone since: nobody is offered, so the options open and nothing hears
        shadowOf(ctx.packageManager).removePackage("com.google.pretends")
        assertNull(service())
    }
}
