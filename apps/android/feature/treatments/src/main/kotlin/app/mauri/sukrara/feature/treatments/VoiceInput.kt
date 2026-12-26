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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** What the person chose for the microphone (schema `voice.language`, `voice.hears`); [hears] null = never turned on. */
data class VoiceChoice(
    val language: VoiceLanguage? = null,
    val hears: VoiceHears? = null,
    /** The one said yes to ([VoiceService.id]), with [VoiceHears.Service]. */
    val service: String? = null,
) {
    /** `voice.hears`. */
    val stored: String get() = if (hears == VoiceHears.Phone) PHONE else service.orEmpty()

    companion object {
        private const val PHONE = "phone"

        fun of(
            language: VoiceLanguage?,
            stored: String,
        ) = when (stored) {
            "" -> VoiceChoice(language)
            PHONE -> VoiceChoice(language, VoiceHears.Phone)
            else -> VoiceChoice(language, VoiceHears.Service, stored)
        }
    }
}

/** What is felt of the microphone, once each. */
enum class VoiceMoment { Ready, Filled, Nothing }

/** What the last listening gave: the words as heard with what the rules read in them, or why there are none. */
data class VoiceResult(
    val words: String = "",
    val said: Said? = null,
    val fail: VoiceFail? = null,
    /** Who heard it, by name; null = this phone. */
    val service: String? = null,
    val language: VoiceLanguage = VoiceLanguage.English,
    /** The amounts in the form that deserve a second look: this sentence's, and an earlier one's while they stand. */
    val odd: List<SaidTreatment> = emptyList(),
    /** The last amount of a sentence that may have been cut off, while it stands in the form: *lenta 20* may be half of a 22. */
    val cut: List<SaidTreatment> = emptyList(),
    /** One amount and no more, here or in the form: somebody who only paused is told that the rest can still be said. */
    val more: Boolean = false,
    /** It moved the form's time. */
    val moved: Boolean = false,
    /** Nothing came of it, and there is something in the form: that stands as it was. */
    val kept: Boolean = false,
    /** It ended with *guárdalo* and the form has something to save: only the press does it, and that is said. */
    val unsaved: Boolean = false,
) {
    /** The kinds whose fields it changed. */
    val put: Set<TreatmentKind> get() = filledIn + said?.removes.orEmpty()

    /** The kinds it gave an amount. */
    val filledIn: Set<TreatmentKind> get() =
        said
            ?.treatments
            .orEmpty()
            .map { it.kind }
            .toSet()

    /** Nothing was filled in, and there is a reason to read. */
    val failed: Boolean get() = fail != null || (said != null && !changed)

    /** The form isn't as it was. */
    val changed: Boolean get() = said != null && (said.treatments.isNotEmpty() || said.removes.isNotEmpty())
}

/** What the dialog's host does for the microphone. */
interface VoiceHost {
    /** Android lets Sukrara use the microphone. */
    fun allowed(): Boolean

    /** Asks for it, after the unlock over the lock screen; [VoiceInput.answered] says what came of it. */
    fun askForMicrophone()

    /** Android's page about [app] (null = Sukrara), where a microphone that was refused is allowed again. */
    fun openSettings(app: String? = null)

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
 * rules read them ([TreatmentSentence]) and [form] fills in, once the sentence is over: while somebody speaks only the words come and
 * go. *Save* stays a press: nothing said is logged by itself. A sentence that isn't understood leaves the form as it was, and why is said.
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

    private val told = MutableSharedFlow<VoiceMoment>(extraBufferCapacity = 4)

    /** What just happened, for the hand: never again when the screen is only drawn anew. */
    val moments: SharedFlow<VoiceMoment> = told

    private var filledAt: Instant? = null

    /** The amounts right after the last sentence: other ones are the person's own ([typed]). */
    private var filledIn: Map<TreatmentKind, Double> = emptyMap()

    /** What the box said before this listening: it is there again if nothing comes of it ([cancel]). */
    private var before: VoiceResult? = null

    /** Who was asked and couldn't, and why; until the dialog closes. */
    private val couldNot = mutableStateMapOf<Pair<VoiceLanguage, VoiceHears>, VoiceFail>()

    /** Why [who] can't hear [language], once it was tried. */
    fun cannot(who: VoiceHears): VoiceFail? = couldNot[language to who]

    /**
     * The form is in sight again (the switch, or the other side was saved): what was said there has to be seen anew before it can be
     * saved, or the second of two quick taps on the other side's *Save* would save it.
     */
    fun shown() {
        if (filledAt != null && form().amounts().isNotEmpty()) filled()
    }

    private fun filled(kinds: Collection<TreatmentKind> = TreatmentKind.entries) {
        filledAt = now()
        early = pressing
        refilled(kinds)
    }

    /** Amounts of [kinds] came in by themselves (a sentence, a kept draft): each has to be in sight before it is saved ([hidden]). */
    fun refilled(kinds: Collection<TreatmentKind> = TreatmentKind.entries) {
        seen -= kinds.toSet()
        kinds.forEach { if (it in inSight) inSight[it] = now() }
    }

    /** The kinds whose field is in sight, since when, and those that were long enough since the form last filled in by itself. */
    private val inSight = mutableMapOf<TreatmentKind, Instant>()
    private val seen = mutableSetOf<TreatmentKind>()

    /** The field of [kind] is in sight, or not any more (scrolled away, under the keyboard: a small phone, large text). */
    fun sees(
        kind: TreatmentKind,
        visible: Boolean,
    ) {
        if (visible) {
            inSight.getOrPut(kind) { now() }
        } else {
            // a moment before the keyboard came up isn't seen
            inSight.remove(kind)?.let { if (Duration.between(it, now()).toMillis() >= SEEN_MS) seen += kind }
        }
    }

    fun isInSight(kind: TreatmentKind): Boolean = kind in inSight

    /**
     * An amount that was never in sight: *Save* brings it there instead ([brought]). Whoever put it there: a turned phone or a kept
     * draft doesn't know any more what was said, and a typed one was seen.
     */
    fun hidden(): TreatmentKind? = form().amounts().keys.firstOrNull { it !in seen && it !in inSight }

    /** The hidden one stands there now, as much of it as there is room for: from here on it can be seen, and the next press saves. */
    fun brought(kind: TreatmentKind) {
        seen += kind
        filledAt = now()
        early = pressing
    }

    /** A finger is on *Save*, and it came down before what it would save could be seen. */
    private var pressing = false
    private var early = false

    /** A finger comes down on *Save*, greyed or not ([down]), or has left it. */
    fun press(down: Boolean) {
        pressing = down
        early = down && isNew()
    }

    /** What was said is in the form since less than [SEEN_MS], or since the finger lies on *Save*: nobody said yes to it, so it does nothing. */
    fun unseen(): Boolean = early || isNew()

    private fun isNew() = filledAt?.let { Duration.between(it, now()).toMillis() in 0 until SEEN_MS } == true

    /** The sentence is whole, only its reading is left: it goes in whatever comes. */
    private var whole = false

    /** The person has said that it is over ([tap]). */
    private var asked = false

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
            // nothing hears yet: a recogniser that is only asked for would begin after it
            if (!ready) {
                cancel()
            } else if (!ended) {
                asked = true
                ears.stop()
            }
            return
        }
        if (choice.hears != null && host.allowed()) listen() else open()
    }

    /** [language] and who hears it, to look at or change. */
    fun open() {
        cancel()
        refused = false
        options = true
        host.listening(true)
        look()
    }

    /** Out of [options], or out of listening with nothing filled in: the form and what is said of it are as they were. */
    fun cancel() {
        asking?.cancel()
        if (options) asChosen()
        leaveOptions()
        if (listening) result = before
        stopped(filled = false)
    }

    private fun leaveOptions() {
        if (!options) return
        options = false
        host.listening(false, read = true)
    }

    /** An amount was changed by hand after the last sentence: what was said about that sentence is over, a warning only with its amount. */
    fun typed() {
        val old = result ?: return
        if (listening || form().amounts() == filledIn) return
        val odd = old.odd.standing()
        val cut = old.cut.standing()
        result =
            if (odd.isEmpty() && cut.isEmpty()) {
                null
            } else {
                VoiceResult(service = old.service, language = old.language, odd = odd, cut = cut)
            }
        filledIn = form().amounts()
    }

    /** The warnings whose amount is still the one in the form. */
    private fun List<SaidTreatment>?.standing(): List<SaidTreatment> = orEmpty().filter { form().amounts()[it.kind] == it.amount }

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

            // the service itself may not use the microphone
            hears == VoiceHears.Service && cannot(hears) == VoiceFail.NotAllowed -> {
                host.openSettings(now.service?.app)
            }

            hears == VoiceHears.Phone && now.phone == OnPhone.Download -> {
                host.unlocked { ears.download(tag()) }
            }

            !now.can(hears) || cannot(hears) != null -> {
                Unit
            }

            else -> {
                choice = VoiceChoice(language, hears, now.service?.id?.takeIf { hears == VoiceHears.Service })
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
    ) = VoiceResult(
        heard,
        fail = why,
        service = service(),
        language = language,
        // the warnings of earlier sentences
        odd = before?.odd.standing(),
        cut = before?.cut.standing(),
        kept = holds(),
    ).also { filledIn = form().amounts() }

    private fun holds() = form().entries?.isNotEmpty() == true

    private suspend fun offered(): VoiceOffer =
        ears.offer(tag()).also {
            offer = it
            name = it.service?.name
        }

    /** The phone's service is still the one the person said yes to: another one may send the voice somewhere else. */
    private fun VoiceOffer.isChosen(who: VoiceHears?) = who != VoiceHears.Service || service?.id == choice.service

    /** Asks who can hear [language], and again while the options show: a download ends, a service is chosen in the settings. */
    private fun look() {
        asking?.cancel()
        asking =
            scope.launch {
                val first = offered()
                // what was chosen stays while it can be; else what can
                val stored = choice.hears.takeIf { choice.language == language && first.isChosen(it) }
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

    private fun listen() {
        asking?.cancel()
        before = result
        if (waits) {
            leaveOptions()
            result = failed(VoiceFail.Alert)
            return
        }
        options = false
        result = null
        words = ""
        whole = false
        asked = false
        level = 0f
        ready = false
        ended = false
        listening = true
        host.listening(true)
        job?.cancel()
        job =
            scope.launch {
                try {
                    hear()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // the process of the alerts is this one: a recogniser's or a rule's slip ends here
                    fail(VoiceFail.Again)
                }
            }
    }

    /** Whether who was said yes to can still hear, first; the box says *One moment…* meanwhile. */
    private suspend fun hear() =
        coroutineScope {
            if (!offered().let { it.can(hears) && it.isChosen(hears) }) {
                result = before
                stopped(filled = false)
                open()
                return@coroutineScope
            }
            // whatever a recogniser does, no microphone stays open
            val most =
                launch {
                    delay(START_MS + SENTENCE_MS + ANSWER_MS)
                    fail(VoiceFail.Again)
                }
            val silence = Silence()
            var limit = launch { limit(silence) }
            var quiet: Job? = null
            var last: Heard = Heard.Failed(VoiceFail.Again)
            // this clock has said that it is over, once; and it ended somebody's sentence that way
            var isOver = false
            var isCut = false
            ears.listen(tag(), hears).collect { heard ->
                when (heard) {
                    Heard.Ready -> {
                        ready = true
                        told.tryEmit(VoiceMoment.Ready)
                    }

                    is Heard.Level -> {
                        level = heard.of
                        silence.heard(heard.of, this)
                    }

                    is Heard.Words -> {
                        // Google's doesn't notice the end of a Catalan sentence: a silence is one, as a tap on *stop*
                        if (heard.text != words && !isOver) {
                            quiet?.cancel()
                            quiet =
                                launch {
                                    val isSilent = silence.await()
                                    if (ended) return@launch
                                    isOver = true
                                    isCut = !asked && !isSilent
                                    limit.cancel()
                                    ears.stop()
                                    answer()
                                }
                        }
                        words = heard.text
                    }

                    Heard.Ended -> {
                        ended = true
                    }

                    is Heard.Said, is Heard.Failed -> {
                        last = heard
                    }
                }
                // the time to begin counts from when it listens, the wait for the last words from the last ones
                if (heard == Heard.Ready || (ended && heard !is Heard.Level)) {
                    limit.cancel()
                    limit = launch { if (ended) answer() else limit(silence) }
                }
                whole = heard is Heard.Said
            }
            limit.cancel()
            most.cancel()
            quiet?.cancel()
            silence.over()
            // whoever ended it: without the recogniser's last words more may have been on its way
            done(last, isCut || (last as? Heard.Said)?.isFinal == false)
        }

    /**
     * The end of a sentence that the recogniser doesn't notice: no new word for a while, and no voice. While one is still heard only the
     * words are slow (a connection), and *lenta 20* may be half of a 22. How loud a voice is differs from phone to phone and from room to
     * room, so it is measured against the quietest and the loudest of the same sentence.
     */
    private class Silence {
        private var low = 1f
        private var high = 0f

        /** Runs for as long as a voice was heard just now. */
        private var voice: Job? = null
        private var wait: Job? = null

        /** Some recognisers don't say how loud it is. */
        private val isKnown get() = high - low >= VOICE_LEVEL

        fun heard(
            level: Float,
            scope: CoroutineScope,
        ) {
            low = minOf(low, level)
            high = maxOf(high, level)
            // nearer to the silence: after a shout an ordinary voice is still one
            if (!isKnown || level < low + (high - low) / 3) return
            voice?.cancel()
            voice = scope.launch { delay(QUIET_MS) }
        }

        /** Until it is over. False: a voice was heard to the last, or nobody knows. */
        suspend fun await(): Boolean {
            delay(QUIET_MS)
            var isSilent = false
            coroutineScope {
                wait =
                    launch {
                        withTimeoutOrNull(VOICE_MS - QUIET_MS) {
                            while (voice?.isActive == true) voice?.join()
                            isSilent = isKnown
                        }
                    }
            }
            return isSilent
        }

        /** Waits no longer for a voice to end; false = nothing did. */
        fun giveUp(): Boolean = wait?.takeIf { it.isActive }?.cancel() != null

        fun over() {
            voice?.cancel()
        }
    }

    /**
     * Nothing heard, or no end: it stops by itself, and says so. The words so far fill in nothing: cut off, a 2 may be a 22. Where only a
     * voice in the room kept it open the sentence is taken, and its last amount marked.
     */
    private suspend fun limit(silence: Silence) {
        delay(START_MS)
        if (words.isEmpty()) return fail(if (ready) VoiceFail.Silence else VoiceFail.Again)
        delay(SENTENCE_MS - START_MS)
        if (!silence.giveUp()) fail(VoiceFail.Again)
    }

    /** The person is done, and the last words never come. */
    private suspend fun answer() {
        delay(ANSWER_MS)
        fail(VoiceFail.Again)
    }

    private fun fail(why: VoiceFail) {
        result = failed(why, words)
        told.tryEmit(VoiceMoment.Nothing)
        stopped(filled = false)
    }

    private suspend fun done(
        last: Heard,
        isCut: Boolean,
    ) {
        when (last) {
            is Heard.Said -> {
                val read = read(last.readings)
                val time = form().moment
                form().take(read.said, app)
                filledIn = form().amounts()
                val fresh = read.said?.treatments.orEmpty()
                // *no, hace una hora* gives the same amount again, which is no less unusual
                val odd =
                    before?.odd.standing().filter { old ->
                        fresh.none { it.kind == old.kind && (it.odd != null || read.said?.corrects != true) }
                    } + fresh.filter { it.odd != null }
                val cut = (before?.cut.standing() + listOfNotNull(fresh.lastOrNull().takeIf { isCut })).distinctBy { it.kind }
                val unsaved = holds() && SaveOrder.isIn(read)
                result =
                    read.copy(
                        odd = odd,
                        cut = cut,
                        more = isFirst(read) && odd.isEmpty() && cut.isEmpty() && !unsaved,
                        moved = form().moment != time,
                        kept = !read.changed && holds(),
                        unsaved = unsaved,
                    )
                if (read.changed) filled(read.put)
                told.tryEmit(if (read.changed) VoiceMoment.Filled else VoiceMoment.Nothing)
                stopped(filled = read.changed)
            }

            is Heard.Failed -> {
                stopped(filled = false)
                if (last.why == VoiceFail.NotAllowed || last.why == VoiceFail.NoLanguage) {
                    result = before
                    couldNot[language to hears] = last.why
                    open()
                } else {
                    result = failed(last.why)
                    told.tryEmit(VoiceMoment.Nothing)
                }
            }

            else -> {
                Unit
            }
        }
    }

    /** One amount, and nothing before it: with a second one the person knows that they can go on. */
    private fun isFirst(read: VoiceResult) = read.filledIn.size == 1 && read.said?.corrects == false && form().amounts().size == 1

    private fun stopped(filled: Boolean) {
        if (!listening) return
        listening = false
        ready = false
        host.listening(false, filled)
        job?.cancel()
    }

    /**
     * The likeliest reading. Where the rules stop at a word that nobody knows, a later reading may have heard a number there (*Zico de
     * rápida*, *5 de rápida*): it is taken when that is all that differs. That another reading is a command is no proof that it was said,
     * so it never changes nor leaves out a number, a kind or a *no* that was heard.
     */
    private suspend fun read(readings: List<String>): VoiceResult {
        val at = LocalDateTime.ofInstant(now(), zone)
        val known = usual()
        currentCoroutineContext().ensureActive()
        val before = form().said()

        fun said(text: String) = TreatmentSentence.read(text, language.id, at, known, before)

        fun result(text: String) = VoiceResult(text, said(text), service = service(), language = language)
        val first = result(readings.first())
        val unclear = first.said?.unclear
        if (unclear?.why != Why.Unknown) return first

        // *5* and *cinco* are the same amount; any other word is its letters
        fun meaning(word: String): Any =
            TreatmentSentence
                .read("$word ${language.rapid}", language.id, at)
                .treatments
                .singleOrNull()
                ?.amount ?: word.lowercase()
        val heard = first.words.pieces()
        val stuck = heard.size - unclear.words.pieces().size
        val all = heard.map(::meaning)
        val word = all.getOrNull(stuck) as? String ?: return first
        if (word == "no" || word.any(Char::isDigit)) return first
        return readings.drop(1).firstNotNullOfOrNull { text ->
            val later = text.pieces().map(::meaning)
            val isAllElse = later.size == all.size && later.indices.all { if (it == stuck) later[it] is Double else later[it] == all[it] }
            if (isAllElse) result(text).takeIf { it.changed } else null
        } ?: first
    }

    private fun String.pieces() = split(SPACES).filter { it.isNotEmpty() }

    private companion object {
        val SPACES = Regex("[\\s\\p{Z}]+")

        /** As *Log anyway* on a question asked again: a finger already on its way to *Save* doesn't save what just came. */
        const val SEEN_MS = 500L

        const val LOOK_MS = 2_000L

        /** Nothing heard in this time: it stops. */
        const val START_MS = 8_000L

        /** No new word and no voice in this time: the sentence is over, whether the recogniser noticed or not. */
        const val QUIET_MS = 2_500L

        /** No new word in this time: it is over though a voice is heard, which may be somebody else's. */
        const val VOICE_MS = 6_000L

        /** Between silence and a voice there is at least this much ([Heard.Level]). */
        const val VOICE_LEVEL = 0.2f

        /** The longest sentence. */
        const val SENTENCE_MS = 20_000L

        /** The longest wait for the words after it. */
        const val ANSWER_MS = 6_000L
    }
}

/**
 * *Guárdalo*, *save it*: what the rules read as the end of a sentence (`closing` in contracts/assistants/sentences) and only a press on
 * *Save* does. Somebody who isn't looking would think it logged.
 */
internal object SaveOrder {
    private const val WORDS = "(?:guarda|apunta|anota|registra)lo|(?:guarda|apunta|anota|registra|desa) ho|(?:save|log) (?:it|that)"
    private val last = Regex("(?:.* )?(?:$WORDS)")
    private val alone = Regex("(?:(?:vale|val|si|ok|okay|yes|venga|bueno) )?(?:$WORDS|guardar|desar|save)")
    private val accents = Regex("\\p{Mn}+")
    private val others = Regex("[^a-z0-9]+")

    private fun plain(text: String) =
        others.replace(accents.replace(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD), ""), " ").trim()

    /** The sentence ended with it. */
    fun ends(text: String): Boolean = last.matches(plain(text))

    /** It said nothing else. */
    fun isAll(text: String): Boolean = alone.matches(plain(text))

    /** It was understood and ended with it, or it was nothing else. */
    fun isIn(r: VoiceResult): Boolean = isAll(r.words) || (r.changed && ends(r.words))
}

/** The amounts in the form, also beside one that isn't an amount yet (*0,*). */
internal fun TreatmentFormState.amounts(): Map<TreatmentKind, Double> =
    mapOf(TreatmentKind.RapidInsulin to rapid, TreatmentKind.LongInsulin to long, TreatmentKind.Carbs to carbs)
        .mapValues { (kind, text) ->
            (TreatmentForm.parse(text, grams = kind == TreatmentKind.Carbs) as? TreatmentForm.Amount.Valid)?.value
        }.mapNotNull { (kind, amount) -> amount?.let { kind to it } }
        .toMap()

/** What the form holds, each with its time, for a correction (*no, eran 9*). */
internal fun TreatmentFormState.said(): List<SaidTreatment> =
    amounts().map { (kind, amount) -> SaidTreatment(kind, amount, (own[kind] ?: moment).said()) }

/**
 * What was understood goes in: what a correction takes away first ([Said.removes]: *no, 18 de lenta* over 18 of rapid), then each amount
 * in its field, each at its time: the one that was said; else the one it had; else, new here, now where the form's time was said of
 * something else ([TreatmentFormState.isTimeOfOthers]), or the one the person has set. The form's button says the time of all where they
 * have one, and *Now* where a sentence about all of them gave them several; the others say theirs at their field.
 */
internal fun TreatmentFormState.take(
    said: Said?,
    locale: Locale,
) {
    if (said == null || (said.treatments.isEmpty() && said.removes.isEmpty())) return
    val times = amounts().keys.associateWith { own[it] ?: moment }.toMutableMap()
    val put = { kind: TreatmentKind, text: String ->
        when (kind) {
            TreatmentKind.RapidInsulin -> rapid = text
            TreatmentKind.LongInsulin -> long = text
            TreatmentKind.Carbs -> carbs = text
            else -> Unit
        }
    }
    said.removes.forEach {
        put(it, "")
        times -= it
    }
    said.treatments.forEach { t ->
        put(t.kind, TreatmentForm.amountText(t.amount, locale))
        times[t.kind] = t.time?.moment() ?: times[t.kind] ?: if (isTimeOfOthers) Moment.Now else moment
    }
    val all = times.values.distinctBy { it.shown() }
    val isAboutAll = said.treatments.any { it.time != null } && said.treatments.map { it.kind }.containsAll(times.keys)
    val button =
        when {
            all.isEmpty() -> if (isTimeOfOthers) Moment.Now else moment
            all.size == 1 -> all.single()
            isAboutAll -> if (Moment.Now in all) Moment.Now else times.getValue(said.treatments.first().kind)
            else -> moment
        }
    if (button.shown() != moment.shown()) {
        moment = button
        saidMoment = moment
        time.calendar = false
        time.typing = false
    }
    ownTimes(times.filterValues { it.shown() != button.shown() })
}

/** A time as the person reads it: without the seconds an entry came with. */
internal fun Moment.shown(): Moment = if (this is Moment.At) copy(own = null) else this

private fun SaidTime.moment(): Moment =
    when (this) {
        SaidTime.Now -> Moment.Now
        is SaidTime.Ago -> Moment.Ago(minutes)
        is SaidTime.At -> Moment.At(day, minute)
    }

private fun Moment.said(): SaidTime =
    when (this) {
        Moment.Now -> SaidTime.Now
        is Moment.Ago -> SaidTime.Ago(minutes)
        is Moment.At -> SaidTime.At(day, minute)
    }
