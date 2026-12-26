// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.content.Context
import android.media.AudioManager
import android.os.Looper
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
}
