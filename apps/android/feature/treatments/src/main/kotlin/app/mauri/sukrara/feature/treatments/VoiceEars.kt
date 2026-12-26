// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import kotlinx.coroutines.flow.Flow
import java.util.Locale

/** A language the microphone listens in: those the rules read ([app.mauri.sukrara.core.model.assistants.TreatmentSentence]). */
enum class VoiceLanguage(
    /** The rules' code, and the schema's (`voice.language`). */
    val id: String,
    private val tag: String,
    /** Its own name, the same whatever the app's language is. */
    val label: String,
    /** What the texts tell the person to say, in this language whatever the app's is. */
    val sentence: Int,
    /** The words that make a number an amount, for the rules. */
    val rapid: String,
) {
    Spanish("es", "es-ES", "Español", R.string.voice_sentence_es, "de rápida"),
    Catalan("ca", "ca-ES", "Català", R.string.voice_sentence_ca, "de ràpida"),
    English("en", "en-US", "English", R.string.voice_sentence_en, "rapid"),
    ;

    /** What the recogniser is asked for: this phone's own variety when the person has one (`es-MX`). */
    fun tag(locales: List<Locale>): String =
        locales.firstOrNull { it.language == id && it.country.isNotEmpty() }?.let { "${it.language}-${it.country}" } ?: tag

    companion object {
        fun of(id: String): VoiceLanguage? = entries.firstOrNull { it.id == id }
    }
}

/** Who turns the voice into words. */
enum class VoiceHears {
    /** Android's recogniser on the device: it works without the internet (what Android asks of it: its CDD, 9.8.6). */
    Phone,

    /** The recogniser the phone uses for every app (its settings' *Voice input*): Google's sends the sound to Google. */
    Service,
}

/** What the phone's own recogniser says of a language. */
enum class OnPhone { Ready, Coming, Download, No }

/** The phone's recogniser for every app: its [name], whether it [keeps] the sound here (it may not use the internet), and its [app]. */
data class VoiceService(
    val name: String,
    val keeps: Boolean,
    val app: String = name,
) {
    /** What the person says yes to: another app, or the same one once it may use the internet, is asked about anew. */
    val id: String get() = if (keeps) "offline:$app" else app
}

/** Who can hear one language on this phone. */
data class VoiceOffer(
    val phone: OnPhone = OnPhone.No,
    val service: VoiceService? = null,
) {
    fun can(who: VoiceHears): Boolean = if (who == VoiceHears.Phone) phone == OnPhone.Ready else service != null

    /** Nobody asked for yet: this phone if it ever can, else the service. */
    val best: VoiceHears get() = if (phone != OnPhone.No || service == null) VoiceHears.Phone else VoiceHears.Service
}

enum class VoiceFail {
    Silence,
    NoConnection,
    NoMicrophone,
    NotAllowed,
    NoLanguage,

    /** It gave way to an alert's sound ([VoiceInput.alertAhead]). */
    Alert,
    Again,
}

/** What comes of listening, in this order; [Said] or [Failed] is the last. */
sealed interface Heard {
    /** It listens from now on. */
    data object Ready : Heard

    /** How loud it is, 0 to 1. */
    data class Level(
        val of: Float,
    ) : Heard

    /** The words so far: they still change. */
    data class Words(
        val text: String,
    ) : Heard

    /** The person stopped talking; the words are still coming. */
    data object Ended : Heard

    /**
     * What was said, the likeliest reading first. [isFinal]: the recogniser gave these as its last words, after [Ears.stop] if it was told
     * to; else they are only the latest it had, and more may have been on its way.
     */
    data class Said(
        val readings: List<String>,
        val isFinal: Boolean = true,
    ) : Heard

    data class Failed(
        val why: VoiceFail,
    ) : Heard
}

/** What turns speech into words: the phone's recognisers ([PhoneEars]); tests and pictures give the words themselves. */
interface Ears {
    /** Something on this phone turns speech into words, whatever the language. */
    val any: Boolean

    suspend fun offer(tag: String): VoiceOffer

    /** Listens while it is collected; one at a time. */
    fun listen(
        tag: String,
        who: VoiceHears,
    ): Flow<Heard>

    /** Listens no more, and gives what was said so far. */
    fun stop()

    /**
     * An alert is about to sound: the phone's sound is taken back from whoever listened, also where that one hangs. From any thread, and
     * nobody waits for it: the screen may be busy just then.
     */
    fun takeSound()

    /** The same, and lets go of the microphone here and now. What was said so far is lost. */
    fun giveWay()

    /** Asks Android to download [tag] for its own recogniser: Android's dialog says how big it is and asks. */
    fun download(tag: String)

    fun close()
}
