// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * The phone's two recognisers ([VoiceHears]), main thread only. What they really do was measured on Android 16
 * (docs/69 evidence, "The microphone on Android"):
 * the last words come with scores in a *partial* result and the final one may be empty; one made right after another was
 * destroyed says it lost its server; silence may never end. So each is made once and kept until [close], and the caller has
 * a time limit of its own.
 */
internal class PhoneEars(
    private val context: Context,
) : Ears {
    private val made = mutableMapOf<VoiceHears, SpeechRecognizer>()
    private var listening: SpeechRecognizer? = null

    private val device: Boolean by lazy { runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false) }
    private val service: VoiceService? by lazy { runCatching { service() }.getOrNull() }

    override val any: Boolean get() = device || service != null

    /** The recogniser chosen for every app, by the name people know it by. */
    private fun service(): VoiceService? {
        val all = context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        val chosen =
            Settings.Secure
                .getString(context.contentResolver, CHOSEN)
                ?.let(ComponentName::unflattenFromString)
                ?.packageName
        val app = (all.firstOrNull { it.serviceInfo.packageName == chosen } ?: return null).serviceInfo.applicationInfo
        val pm = context.packageManager
        val name = if (app.packageName.startsWith("com.google.")) "Google" else pm.getApplicationLabel(app).toString()
        return VoiceService(
            name,
            keeps =
                pm.checkPermission(Manifest.permission.INTERNET, app.packageName) != PackageManager.PERMISSION_GRANTED,
        )
    }

    private fun recogniser(who: VoiceHears): SpeechRecognizer =
        made.getOrPut(who) {
            when (who) {
                VoiceHears.Phone -> SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                VoiceHears.Service -> SpeechRecognizer.createSpeechRecognizer(context)
            }
        }

    private fun ask(tag: String): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)

    override suspend fun offer(tag: String): VoiceOffer = VoiceOffer(if (device) onPhone(tag) else OnPhone.No, service)

    private suspend fun onPhone(tag: String): OnPhone =
        withTimeoutOrNull(ASK_MS) {
            suspendCancellableCoroutine { next ->
                val answer = { it: OnPhone -> if (next.isActive) next.resume(it) }
                runCatching {
                    recogniser(VoiceHears.Phone).checkRecognitionSupport(
                        ask(tag),
                        context.mainExecutor,
                        object : RecognitionSupportCallback {
                            override fun onSupportResult(support: RecognitionSupport) =
                                answer(
                                    when {
                                        support.installedOnDeviceLanguages.has(tag) -> OnPhone.Ready
                                        support.pendingOnDeviceLanguages.has(tag) -> OnPhone.Coming
                                        support.supportedOnDeviceLanguages.has(tag) -> OnPhone.Download
                                        else -> OnPhone.No
                                    },
                                )

                            override fun onError(error: Int) = answer(OnPhone.No)
                        },
                    )
                }.onFailure { answer(OnPhone.No) }
            }
        } ?: OnPhone.No

    private fun List<String>.has(tag: String) = any { it.replace('_', '-').equals(tag, ignoreCase = true) }

    override fun listen(
        tag: String,
        who: VoiceHears,
    ): Flow<Heard> =
        callbackFlow {
            runCatching { start(tag, who, again = true) }.onFailure { end(Heard.Failed(VoiceFail.Again)) }
            awaitClose {
                listening?.cancel()
                listening = null
            }
        }

    private fun ProducerScope<Heard>.end(last: Heard) {
        trySend(last)
        close()
    }

    /** [again]: a recogniser that fails before it is ready is made anew, once. */
    private fun ProducerScope<Heard>.start(
        tag: String,
        who: VoiceHears,
        again: Boolean,
    ) {
        val scope: CoroutineScope = this
        val r = recogniser(who)
        listening = r
        r.setRecognitionListener(
            object : RecognitionListener {
                private var ready = false
                private var ended = false
                private var words = emptyList<String>()

                override fun onReadyForSpeech(params: Bundle?) {
                    ready = true
                    trySend(Heard.Ready)
                }

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) {
                    trySend(Heard.Level(((rmsdB + QUIET_DB) / (QUIET_DB + LOUD_DB)).coerceIn(0f, 1f)))
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    ended = true
                    trySend(Heard.Ended)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val said = partialResults.readings().ifEmpty { return }
                    words = said
                    trySend(Heard.Words(said.first()))
                    // with scores these are the last ones: the final result only repeats them, or comes empty, seconds later
                    if (ended && partialResults?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES) != null) end(Heard.Said(said))
                }

                override fun onResults(results: Bundle?) {
                    val said = results.readings().ifEmpty { words }
                    end(if (said.isEmpty()) Heard.Failed(VoiceFail.Silence) else Heard.Said(said))
                }

                override fun onError(error: Int) {
                    if (!ready && again && error in LOST) {
                        scope.launch {
                            made.remove(who)?.destroy()
                            delay(AGAIN_MS)
                            runCatching { start(tag, who, again = false) }.onFailure { end(Heard.Failed(VoiceFail.Again)) }
                        }
                        return
                    }
                    // cut off in the middle (the network went) it is no sentence: a 1 may have been an 18
                    end(if (ended && words.isNotEmpty()) Heard.Said(words) else Heard.Failed(why(error)))
                }

                override fun onEvent(
                    eventType: Int,
                    params: Bundle?,
                ) = Unit
            },
        )
        r.startListening(ask(tag))
    }

    private fun Bundle?.readings(): List<String> =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter { it.isNotBlank() }

    override fun stop() {
        listening?.stopListening()
    }

    override fun download(tag: String) {
        runCatching { recogniser(VoiceHears.Phone).triggerModelDownload(ask(tag)) }
    }

    override fun close() {
        listening = null
        made.values.forEach { it.destroy() }
        made.clear()
    }

    internal companion object {
        /** `Settings.Secure.VOICE_RECOGNITION_SERVICE`, which the SDK hides. */
        private const val CHOSEN = "voice_recognition_service"
        private const val ASK_MS = 3_000L
        private const val AGAIN_MS = 300L

        /** [RecognitionListener.onRmsChanged] says from about -2 (silence) to 10 dB. */
        private const val QUIET_DB = 2f
        private const val LOUD_DB = 10f

        private val LOST =
            setOf(SpeechRecognizer.ERROR_SERVER_DISCONNECTED, SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT)

        internal fun why(error: Int): VoiceFail =
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceFail.Silence

                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                SpeechRecognizer.ERROR_SERVER,
                -> VoiceFail.NoConnection

                SpeechRecognizer.ERROR_AUDIO -> VoiceFail.NoMicrophone

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> VoiceFail.NotAllowed

                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> VoiceFail.NoLanguage

                else -> VoiceFail.Again
            }
    }
}
