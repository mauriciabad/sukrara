// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.os.Looper
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
    private fun heard(says: ShadowSpeechRecognizer.() -> Unit): List<Heard> {
        val all = mutableListOf<Heard>()
        scope.launch { ears.listen("es-ES", VoiceHears.Phone).collect { all += it } }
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
        assertEquals(Heard.Said(listOf("18 de lenta")), said.last())
        assertEquals(Heard.Failed(VoiceFail.Silence), heard { triggerOnResults(Bundle()) }.last())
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
}
