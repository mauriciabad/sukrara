// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package other

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.TextView

/** Temporary (assist-voice-android): another app that listens, by the phone's speech service as every app does, again and again. */
class Other : Activity() {
    private var ears: SpeechRecognizer? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(TextView(this).apply { text = "Another app listens" })
        listen()
    }

    private fun listen() {
        ears?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        ears = r
        r.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) = Unit

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(v: Float) = Unit

                override fun onBufferReceived(b: ByteArray?) = Unit

                override fun onEndOfSpeech() = Unit

                override fun onPartialResults(b: Bundle?) = Unit

                override fun onEvent(t: Int, p: Bundle?) = Unit

                override fun onError(e: Int) = again()

                override fun onResults(b: Bundle?) = again()
            },
        )
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US"),
        )
    }

    private fun again() {
        main.postDelayed({ if (!isDestroyed) listen() }, 200)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        ears?.destroy()
        super.onDestroy()
    }
}
