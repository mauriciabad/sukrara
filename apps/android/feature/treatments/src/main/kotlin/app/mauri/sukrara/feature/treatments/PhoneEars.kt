// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import app.mauri.sukrara.feature.treatments.VoiceHears.Phone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.thread
import kotlin.coroutines.resume

/**
 * The phone's two recognisers ([VoiceHears]), main thread only but for [takeSound]. What they really do was measured on Android 16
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

    /** It has given its last words, and since it was told to [stop]: *lenta 20* from before that may still become a 22. */
    private var isFinal = false

    /** One of them has listened, so it may still have the phone's sound to itself ([takeSound]). */
    @Volatile private var used = false

    private val device: Boolean by lazy { runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false) }

    override val any: Boolean get() = device || service() != null

    /** The recogniser chosen for every app, by the name people know it by. */
    private fun service(): VoiceService? = runCatching { chosen() }.getOrNull()

    private fun chosen(): VoiceService? {
        val all = context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        val chosen =
            Settings.Secure
                .getString(context.contentResolver, CHOSEN)
                ?.let(ComponentName::unflattenFromString)
                ?.packageName
        val app = (all.firstOrNull { it.serviceInfo.packageName == chosen } ?: return null).serviceInfo.applicationInfo
        val pm = context.packageManager
        val label = runCatching { pm.getApplicationLabel(app).toString().trim() }.getOrDefault("")
        val name =
            when {
                app.packageName in GOOGLE -> {
                    GOOGLES_NAME
                }

                // without a name of its own, or with Google's: it is still said that it is another app, and which
                label.isEmpty() || label == app.packageName || label.equals(GOOGLES_NAME, ignoreCase = true) -> {
                    context.getString(R.string.voice_other_app, app.packageName)
                }

                else -> {
                    label
                }
            }
        val keeps = pm.checkPermission(Manifest.permission.INTERNET, app.packageName) != PackageManager.PERMISSION_GRANTED
        return VoiceService(name, keeps, app.packageName)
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

    override suspend fun offer(tag: String): VoiceOffer = VoiceOffer(if (device) onPhone(tag) else OnPhone.No, service())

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
        isFinal = false
        used = true
        r.setRecognitionListener(
            object : RecognitionListener {
                private var ready = false
                private var ended = false
                private var words = emptyList<String>()

                /** The last ones, by their scores: only these stand though it fails afterwards. */
                private var last = emptyList<String>()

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
                    last = if (partialResults?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES) == null) emptyList() else said
                    isFinal = last.isNotEmpty()
                    if (ended && isFinal) end(Heard.Said(said))
                }

                override fun onResults(results: Bundle?) {
                    val own = results.readings()
                    val said = own.ifEmpty { words }
                    end(if (said.isEmpty()) Heard.Failed(VoiceFail.Silence) else Heard.Said(said, isFinal || own.isNotEmpty()))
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
                    // cut off, the words so far are no sentence, though the person had finished it: a 2 may have been a 22
                    val isOffline = who == VoiceHears.Service && isOffline()
                    end(if (ended && last.isNotEmpty()) Heard.Said(last, isFinal) else Heard.Failed(why(error, who, isOffline)))
                }

                override fun onEvent(
                    eventType: Int,
                    params: Bundle?,
                ) = Unit
            },
        )
        r.startListening(ask(tag))
    }

    /** No network at all, and who hears needs one. */
    private fun isOffline(): Boolean =
        runCatching {
            context.getSystemService(ConnectivityManager::class.java).activeNetwork == null && service()?.keeps == false
        }.getOrDefault(false)

    private fun Bundle?.readings(): List<String> =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter { it.isNotBlank() }

    override fun stop() {
        isFinal = false
        listening?.stopListening()
    }

    /**
     * From 0.1 s after it starts until it ends a recogniser may have the phone's sound to itself (`AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`:
     * Google's does), and Android plays no notification's sound then, not an alarm's either (docs/15 "Has it rung?"). Told to stop, it
     * gives that back in its own time, and one that hangs never does. So the sound is asked of Android too: whoever asked last has it,
     * and this way of asking lets others play. Never `MAY_DUCK`, which would turn an alert down that sounds already. On a thread of its
     * own, since Android may take long to answer.
     */
    override fun takeSound() {
        if (!used) return
        runCatching {
            thread(isDaemon = true, name = "the microphone gives way") {
                runCatching {
                    val audio = context.getSystemService(AudioManager::class.java)
                    val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()
                    val asked =
                        AudioFocusRequest
                            .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                            .setAudioAttributes(sound)
                            .setOnAudioFocusChangeListener(Asks(), Handler(Looper.getMainLooper()))
                            .build()
                    audio.requestAudioFocus(asked)
                    runCatching { Thread.sleep(GIVES_WAY_MS) }
                    audio.abandonAudioFocusRequest(asked)
                }
            }
        }
    }

    /** The sound once more after the end: a recogniser that was only just starting may have asked for it in between. */
    override fun giveWay() {
        runCatching { listening?.cancel() }
        listening = null
        takeSound()
    }

    /** Android knows who asks by this object: a new one each time, or the end of one would end the next too. */
    private class Asks : AudioManager.OnAudioFocusChangeListener {
        override fun onAudioFocusChange(focusChange: Int) = Unit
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

        /** Google's apps with a recogniser, by the name people know it by. */
        private val GOOGLE = setOf("com.google.android.tts", "com.google.android.googlequicksearchbox")
        private const val GOOGLES_NAME = "Google"
        private const val ASK_MS = 3_000L
        private const val AGAIN_MS = 300L

        /** Until Android has decided about the alert's sound. */
        private const val GIVES_WAY_MS = 3_000L

        /** [RecognitionListener.onRmsChanged] says from about -2 (silence) to 10 dB. */
        private const val QUIET_DB = 2f
        private const val LOUD_DB = 10f

        private val LOST =
            setOf(SpeechRecognizer.ERROR_SERVER_DISCONNECTED, SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT)

        internal fun why(
            error: Int,
            who: VoiceHears,
            isOffline: Boolean = false,
        ): VoiceFail =
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceFail.Silence

                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                SpeechRecognizer.ERROR_SERVER,
                -> VoiceFail.NoConnection

                SpeechRecognizer.ERROR_AUDIO -> VoiceFail.NoMicrophone

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> VoiceFail.NotAllowed

                // without a connection Google's falls back to the phone's own, which has no Catalan (measured)
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> if (isOffline) VoiceFail.NoConnection else VoiceFail.NoLanguage

                // *known, but not available now*: on the phone it has to be downloaded, and Google's says it without a connection (measured)
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> if (who == Phone) VoiceFail.NoLanguage else VoiceFail.NoConnection

                else -> VoiceFail.Again
            }
    }
}
