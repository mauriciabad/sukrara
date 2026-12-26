// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.assistants.Said
import app.mauri.sukrara.core.model.assistants.SaidTime
import app.mauri.sukrara.core.model.assistants.SaidTreatment
import app.mauri.sukrara.core.model.assistants.TreatmentSentence
import app.mauri.sukrara.core.model.assistants.UsualAmounts
import app.mauri.sukrara.core.model.assistants.Why
import app.mauri.sukrara.designsystem.form.Moment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** What the person chose for the microphone (schema `voice.language`, `voice.hears`); [hears] null = never turned on. */
data class VoiceChoice(
    val language: VoiceLanguage? = null,
    val hears: VoiceHears? = null,
)

/** What the last listening gave: the words as heard with what the rules read in them, or why there are none. */
data class VoiceResult(
    val words: String = "",
    val said: Said? = null,
    val fail: VoiceFail? = null,
    /** Who heard it, by name; null = this phone. */
    val service: String? = null,
    val language: VoiceLanguage = VoiceLanguage.English,
) {
    /** The kinds whose fields it changed. */
    val put: Set<TreatmentKind> get() = said?.let { s -> s.treatments.map { it.kind }.toSet() + s.removes }.orEmpty()

    /** The form isn't as it was. */
    val changed: Boolean get() = said != null && (said.treatments.isNotEmpty() || said.removes.isNotEmpty())
}

/** What the dialog's host does for the microphone. */
interface VoiceHost {
    /** Android lets Sukrara use the microphone. */
    fun allowed(): Boolean

    /** Asks for it, after the unlock over the lock screen; [VoiceInput.answered] says what came of it. */
    fun askForMicrophone()

    /** Android's page about Sukrara, where a microphone that was refused is allowed again. */
    fun openSettings()

    /** Runs [then] once the phone is unlocked (at once when it is). */
    fun unlocked(then: () -> Unit)

    fun keep(choice: VoiceChoice)

    /**
     * It listens or its options are open ([on]), or no longer; [filled] = something went into the form, [read] = the options were
     * open. The lock screen's countdown goes by it.
     */
    fun listening(
        on: Boolean,
        filled: Boolean = false,
        read: Boolean = false,
    )
}

/**
 * The microphone of the treatment form (#200): the person says what they took, the phone turns it into words ([Ears]), the
 * rules read them ([TreatmentSentence]) and [form] fills in. *Save* stays a press: nothing said is logged by itself. What
 * wasn't understood is said, with the words as they were heard, and what was is filled in all the same.
 *
 * The first tap opens [options]: what it does, the language, and who hears the voice; only then Android asks for the
 * microphone. From then on a tap listens at once.
 */
@Stable
class VoiceInput(
    private val ears: Ears,
    private val scope: CoroutineScope,
    private val form: () -> TreatmentFormState,
    private val host: VoiceHost,
    private val now: () -> Instant,
    private val zone: ZoneId,
    private val locales: List<Locale>,
    /** The app's own language, the one it starts with: of the three only it is surely the person's. */
    private val app: Locale,
    private val usual: suspend () -> UsualAmounts = { UsualAmounts() },
) {
    /** Something on this phone turns speech into words. */
    val any: Boolean = ears.any

    private var choice = VoiceChoice()

    var language by mutableStateOf(VoiceLanguage.of(app.language) ?: VoiceLanguage.English)
        private set

    /** Who hears it, as picked or proposed. */
    var hears by mutableStateOf(VoiceHears.Phone)
        private set

    /** Who can hear [language]; null = the phone hasn't said yet. */
    var offer by mutableStateOf<VoiceOffer?>(null)
        private set

    var options by mutableStateOf(false)
        private set

    /** Android didn't give the microphone. */
    var refused by mutableStateOf(false)
        private set

    var listening by mutableStateOf(false)
        private set

    /** It really listens by now (a recogniser takes a moment). */
    var ready by mutableStateOf(false)
        private set

    /** The person has stopped talking, the words are still coming. */
    var ended by mutableStateOf(false)
        private set

    var words by mutableStateOf("")
        private set

    var level by mutableFloatStateOf(0f)
        private set

    /** What the last sentence gave, until the next one. */
    var result by mutableStateOf<VoiceResult?>(null)
        private set

    /** An alert is about to sound: nothing listens for this moment ([alertAhead]). */
    var waits by mutableStateOf(false)
        private set

    private var filledAt: Instant? = null

    /** The amounts right after the last sentence: other ones are the person's own ([typed]). */
    private var filledIn: List<SaidTreatment>? = null

    /** Who was asked and couldn't, and why; until the dialog closes. */
    private val couldNot = mutableStateMapOf<Pair<VoiceLanguage, VoiceHears>, VoiceFail>()

    /** Why [who] can't hear [language], once it was tried. */
    fun cannot(who: VoiceHears): VoiceFail? = couldNot[language to who]

    /**
     * The form is in sight again (the switch, or the other side was saved): what was said there has to be seen anew before it can be
     * saved, or the second of two quick taps on the other side's *Save* would save it.
     */
    fun shown() {
        if (filledAt == null || form().said().isEmpty()) return
        filledAt = now()
        seen.clear()
    }

    /** The kinds that were said, those whose field is in sight, and those that were since they were filled in. */
    private val spoken = mutableSetOf<TreatmentKind>()
    private val inSight = mutableSetOf<TreatmentKind>()
    private val seen = mutableSetOf<TreatmentKind>()

    /** The field of [kind] came into sight, or left it (scrolled away: a small phone, large text). */
    fun sees(
        kind: TreatmentKind,
        visible: Boolean,
    ) {
        if (visible) inSight += kind else inSight -= kind
        if (visible) seen += kind
    }

    /** A spoken amount that was never in sight: *Save* brings it there instead, and it has to be seen before the next press. */
    fun hidden(): TreatmentKind? {
        val kind = form().said().map { it.kind }.firstOrNull { it in spoken && it !in seen && it !in inSight } ?: return null
        seen += kind
        filledAt = now()
        return kind
    }

    /** What was said is in the form since less than [SEEN_MS]: nobody has seen it yet, so *Save* does nothing. */
    fun unseen(): Boolean = filledAt?.let { Duration.between(it, now()).toMillis() in 0 until SEEN_MS } == true

    /** The sentence is whole, only its reading is left: it goes in whatever comes. */
    private var whole = false

    private var job: Job? = null
    private var asking: Job? = null

    /** The stored choice, once read. */
    fun chosen(stored: VoiceChoice) {
        choice = stored
        asChosen()
    }

    /** What it listens in and who hears it is what the person said yes to: what was only looked at in [options] goes. */
    private fun asChosen() {
        language = choice.language ?: VoiceLanguage.of(app.language) ?: VoiceLanguage.English
        hears = choice.hears ?: VoiceHears.Phone
    }

    /** The microphone: listens, or takes what was said so far. */
    fun tap() {
        if (listening) {
            if (!ended) ears.stop()
            return
        }
        if (choice.hears != null && host.allowed()) listen(ask = true) else open()
    }

    /** [language] and who hears it, to look at or change. */
    fun open() {
        cancel()
        refused = false
        options = true
        host.listening(true)
        look()
    }

    /** Out of [options], or out of listening with nothing filled in. */
    fun cancel() {
        asking?.cancel()
        if (options) asChosen()
        leaveOptions()
        stopped(filled = false)
    }

    private fun leaveOptions() {
        if (!options) return
        options = false
        host.listening(false, read = true)
    }

    /** An amount was changed by hand after the last sentence: what was said about that sentence is over. */
    fun typed() {
        if (result != null && !listening && form().said() != filledIn.orEmpty()) result = null
    }

    fun pick(to: VoiceLanguage) {
        if (to == language) return
        language = to
        offer = null
        look()
    }

    fun pick(to: VoiceHears) {
        hears = to
    }

    /** The options' button: downloads the language, asks for the microphone, or listens. */
    fun go() {
        val now = offer ?: return
        when {
            refused -> {
                host.openSettings()
            }

            hears == VoiceHears.Phone && now.phone == OnPhone.Download -> {
                host.unlocked { ears.download(tag()) }
            }

            !now.can(hears) || cannot(hears) != null -> {
                Unit
            }

            else -> {
                choice = VoiceChoice(language, hears)
                host.keep(choice)
                if (host.allowed()) listen() else host.askForMicrophone()
            }
        }
    }

    /** What the person answered Android. */
    fun answered(allowed: Boolean) {
        if (!options) return
        refused = !allowed
        if (allowed) listen()
    }

    /**
     * An alert is about to sound here ([ahead]), or that is decided. A recogniser can keep an alert's sound away ([Ears.giveWay]), so
     * listening ends at once and can't begin for this moment. The words so far stay to be read and fill in nothing: cut off, an 18 is
     * a 1. Then the microphone is back, with the alert still up: what was eaten for a low is said just then.
     */
    fun alertAhead(ahead: Boolean) {
        waits = ahead
        if (!ahead) return
        runCatching { ears.giveWay() }
        if (!listening || whole) return
        result = failed(VoiceFail.Alert, words)
        // over the lock screen: the time anew, to read that nothing of it is in the form
        stopped(filled = words.isNotBlank())
    }

    /** An alert cut the person off and nothing was said again: gone with the dialog, it would look logged ([VoiceFail.Alert]). */
    val unsaid: Boolean get() = result?.let { it.fail == VoiceFail.Alert && it.words.isNotBlank() } == true

    fun close() {
        cancel()
        ears.close()
    }

    private fun tag() = language.tag(locales)

    /** Who hears, by name; null = this phone. The recogniser for every app is the same whatever the language. */
    var name by mutableStateOf<String?>(null)
        private set

    private fun service(): String? = name?.takeIf { hears == VoiceHears.Service }

    private fun failed(
        why: VoiceFail,
        heard: String = "",
    ) = VoiceResult(heard, fail = why, service = service(), language = language).also { filledIn = form().said() }

    private suspend fun offered(): VoiceOffer =
        ears.offer(tag()).also {
            offer = it
            name = it.service?.name
        }

    /** Asks who can hear [language], and again while the options show: a download ends, a service is chosen in the settings. */
    private fun look() {
        asking?.cancel()
        asking =
            scope.launch {
                val first = offered()
                // what was chosen stays while it can be; else what can
                val stored = choice.hears.takeIf { choice.language == language }
                val able = { it: VoiceHears -> first.can(it) && cannot(it) == null }
                hears = stored?.takeIf(able)
                    ?: first.best.takeIf { cannot(it) == null }
                    ?: VoiceHears.entries.firstOrNull(able)
                    ?: first.best
                while (true) {
                    delay(LOOK_MS)
                    offered()
                }
            }
    }

    /** [ask]: whether who was chosen can still hear, first; the box says *One moment…* meanwhile. */
    private fun listen(ask: Boolean = false) {
        asking?.cancel()
        if (waits) {
            leaveOptions()
            result = failed(VoiceFail.Alert)
            return
        }
        options = false
        result = null
        words = ""
        whole = false
        level = 0f
        ready = false
        ended = false
        listening = true
        host.listening(true)
        job?.cancel()
        job =
            scope.launch {
                if (ask && !offered().can(hears)) {
                    stopped(filled = false)
                    open()
                    return@launch
                }
                val limit = launch { limit() }
                var last: Heard = Heard.Failed(VoiceFail.Again)
                ears.listen(tag(), hears).collect { heard ->
                    when (heard) {
                        Heard.Ready -> ready = true
                        is Heard.Level -> level = heard.of
                        is Heard.Words -> words = heard.text
                        Heard.Ended -> ended = true
                        is Heard.Said, is Heard.Failed -> last = heard
                    }
                    whole = heard is Heard.Said
                }
                limit.cancel()
                done(last)
            }
    }

    /** Silence, or a recogniser that never answers: it stops by itself, and says so. */
    private suspend fun limit() {
        delay(START_MS)
        if (words.isEmpty() && !ended) return fail(if (ready) VoiceFail.Silence else VoiceFail.Again)
        delay(SENTENCE_MS - START_MS)
        if (!ended) ears.stop()
        delay(ANSWER_MS)
        fail(VoiceFail.Again)
    }

    private fun fail(why: VoiceFail) {
        result = failed(why)
        stopped(filled = false)
    }

    private suspend fun done(last: Heard) {
        when (last) {
            is Heard.Said -> {
                val read = read(last.readings)
                result = read
                form().take(read.said, app)
                filledIn = form().said()
                if (read.changed) {
                    filledAt = now()
                    spoken += read.put
                    seen.clear()
                }
                stopped(filled = read.changed)
            }

            is Heard.Failed -> {
                stopped(filled = false)
                if (last.why == VoiceFail.NotAllowed || last.why == VoiceFail.NoLanguage) {
                    couldNot[language to hears] = last.why
                    open()
                } else {
                    result = failed(last.why)
                }
            }

            else -> {
                Unit
            }
        }
    }

    private fun stopped(filled: Boolean) {
        if (!listening) return
        listening = false
        host.listening(false, filled)
        job?.cancel()
    }

    /**
     * The likeliest reading, unless the rules find no treatment there where they understand a later one whole: a word misheard
     * (*Zico de rápida*) has its right reading further down. A no, a question or a plan is never read away, and neither is an
     * amount: a later reading that has another number where the first one heard one (*18 de rapita*, *8 de rápida*) is not taken.
     */
    private suspend fun read(readings: List<String>): VoiceResult {
        val at = LocalDateTime.ofInstant(now(), zone)
        val known = usual()
        currentCoroutineContext().ensureActive()
        val before = form().said()
        val all =
            readings.map {
                VoiceResult(it, TreatmentSentence.read(it, language.id, at, known, before), service = service(), language = language)
            }
        val first = all.first()
        if (first.said?.unclear?.why !in MISHEARD) return first
        val heard = numbers(first.words)
        val amounts =
            first.said
                ?.treatments
                .orEmpty()
                .map { it.kind to it.amount }
        return all.firstOrNull { later ->
            val why = later.said?.unclear?.why
            (why == null || why == Why.Odd) && numbers(later.words).containsAll(heard) &&
                later.said
                    ?.treatments
                    .orEmpty()
                    .map { it.kind to it.amount }
                    .containsAll(amounts)
        } ?: first
    }

    private fun numbers(text: String) = NUMBER.findAll(text).map { it.value }.toSet()

    private companion object {
        val NUMBER = Regex("\\d+(?:[.,:]\\d+)*")
        val MISHEARD = setOf(Why.Unknown, Why.Kind, Why.NoAmount, Why.Nothing)

        /** As *Log anyway* on a question asked again: a finger already on its way to *Save* doesn't save what just came. */
        const val SEEN_MS = 500L

        const val LOOK_MS = 2_000L

        /** Nothing heard in this time: it stops. */
        const val START_MS = 8_000L

        /** The longest sentence. */
        const val SENTENCE_MS = 20_000L

        /** The longest wait for the words after it. */
        const val ANSWER_MS = 6_000L
    }
}

/** What the form holds, for a correction (*no, eran 9*). */
internal fun TreatmentFormState.said(): List<SaidTreatment> =
    TreatmentForm.entries(rapid, long, carbs, "").orEmpty().map { SaidTreatment(it.kind, it.amount) }

/**
 * What was understood goes in: what a correction takes away first ([Said.removes]: *no, 18 de lenta* over 18 of rapid), then each
 * amount in its field. A time that was said is the form's when it holds for all that is in it, else its treatment's own
 * ([TreatmentFormState.own]). The rest stays.
 */
internal fun TreatmentFormState.take(
    said: Said?,
    locale: Locale,
) {
    val put = { kind: TreatmentKind, text: String ->
        when (kind) {
            TreatmentKind.RapidInsulin -> rapid = text
            TreatmentKind.LongInsulin -> long = text
            TreatmentKind.Carbs -> carbs = text
            else -> Unit
        }
    }
    val all = said?.treatments.orEmpty()
    said?.removes.orEmpty().forEach { put(it, "") }
    all.forEach { put(it.kind, TreatmentForm.amountText(it.amount, locale)) }
    val spoken = all.map { it.time?.moment() }
    val corrects = said?.corrects == true
    val times = own.toMutableMap()
    said?.removes.orEmpty().forEach(times::remove)
    // the form holds only what was said now: its time button takes the first one's time, or now
    val alone = said().all { f -> all.any { it.kind == f.kind } }
    if (spoken.any { it != null } && (null !in spoken || !corrects) && alone) {
        moment = if (null in spoken) Moment.Now else spoken.first()!!
        time.calendar = false
        time.typing = false
        saidMoment = moment
        times.clear()
    } else if (!corrects && alone && moment == saidMoment) {
        // the time there was another sentence's
        moment = Moment.Now
    }
    all.zip(spoken) { t, said ->
        // beside what stood there before, at another time: now, and its field says so
        val its = said ?: Moment.Now.takeIf { !corrects && !alone && moment != Moment.Now }
        if (its != null && its != moment) {
            times[t.kind] = its
        } else if (its != null || !corrects) {
            times -= t.kind
        }
    }
    ownTimes(times)
}

private fun SaidTime.moment(): Moment =
    when (this) {
        is SaidTime.Ago -> Moment.Ago(minutes)
        is SaidTime.At -> Moment.At(day, minute)
    }
