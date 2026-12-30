// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.assistants.OddAmount
import app.mauri.sukrara.core.model.assistants.SaidTreatment
import app.mauri.sukrara.core.model.assistants.UsualAmounts
import app.mauri.sukrara.core.model.assistants.Why
import app.mauri.sukrara.designsystem.form.Moment
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** What the phone would hear, said by a test: no microphone anywhere. */
internal class TestEars(
    var offers: (String) -> VoiceOffer = { VoiceOffer(OnPhone.Ready, GOOGLE) },
    override val any: Boolean = true,
) : Ears {
    private var said = Channel<Heard>(Channel.UNLIMITED)
    val listened = mutableListOf<Pair<String, VoiceHears>>()
    val downloads = mutableListOf<String>()
    var stops = 0

    /** How often it took the phone's sound back ([takeSound]), from any thread. */
    val tookSound = AtomicInteger()

    /** How often it let go for an alert ([giveWay]), and what goes wrong in it. */
    var gaveWay = 0
    var givingWay: () -> Unit = {}

    fun hear(vararg heard: Heard) = heard.forEach { said.trySend(it) }

    /** A whole sentence: its words as they come, then its [readings]. */
    fun say(vararg readings: String) = hear(Heard.Ready, Heard.Words(readings.first()), Heard.Ended, Heard.Said(readings.toList()))

    /** It fails as no recogniser should. */
    var breaks = false

    /** What the phone takes to answer. */
    var beforeOffer: suspend () -> Unit = {}

    override suspend fun offer(tag: String): VoiceOffer {
        beforeOffer()
        return offers(tag)
    }

    override fun listen(
        tag: String,
        who: VoiceHears,
    ): Flow<Heard> {
        listened += tag to who
        said = Channel(Channel.UNLIMITED)
        val mine = said
        return flow {
            if (breaks) error("a recogniser's own fault")
            for (h in mine) {
                emit(h)
                if (h is Heard.Said || h is Heard.Failed) break
            }
        }
    }

    override fun stop() {
        stops++
    }

    override fun takeSound() {
        tookSound.incrementAndGet()
    }

    override fun giveWay() {
        gaveWay++
        givingWay()
    }

    override fun download(tag: String) {
        downloads += tag
    }

    override fun close() = Unit

    companion object {
        val GOOGLE = VoiceService("Google", keeps = false)
    }
}

/** The host with the microphone given ([allow]) or not. */
internal class TestVoiceHost(
    var allow: Boolean = true,
) : VoiceHost {
    var kept: VoiceChoice? = null
    var asked = 0
    var settings = 0
    var settingsOf: String? = null
    val listening = mutableListOf<Pair<Boolean, Boolean>>()

    override fun allowed() = allow

    override fun askForMicrophone() {
        asked++
    }

    override fun openSettings(app: String?) {
        settings++
        settingsOf = app
    }

    override fun unlocked(then: () -> Unit) = then()

    override fun keep(choice: VoiceChoice) {
        kept = choice
    }

    override fun listening(
        on: Boolean,
        filled: Boolean,
        read: Boolean,
    ) {
        listening += on to filled
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceInputTest {
    private val ears = TestEars()
    private val host = TestVoiceHost()
    private val form = TreatmentFormState()
    private var usual = UsualAmounts()
    private val on = VoiceChoice(VoiceLanguage.Spanish, VoiceHears.Phone)
    private var now = Instant.parse("2026-06-15T17:00:00Z")

    private fun TestScope.voice(
        choice: VoiceChoice = on,
        locales: List<Locale> = listOf(Locale.forLanguageTag("es-ES")),
        reads: suspend () -> UsualAmounts = { usual },
    ) = VoiceInput(
        ears,
        backgroundScope,
        { form },
        host,
        { now },
        ZoneOffset.UTC,
        locales,
        locales.first(),
        reads,
    ).also { it.chosen(choice) }

    private fun TestScope.say(
        v: VoiceInput,
        vararg readings: String,
    ) {
        v.tap()
        runCurrent()
        assertTrue(v.listening)
        ears.say(*readings)
        runCurrent()
        assertFalse(v.listening)
    }

    private val amounts get() = listOf(form.rapid, form.long, form.carbs)
    private val VoiceInput.why get() = result?.said?.unclear?.why

    private fun marks(v: VoiceInput) = v.result!!.odd.map { it.kind to it.odd }

    @Test fun oneSentenceFillsInSeveralTreatments() =
        runTest {
            val v = voice()
            say(v, "Registra 18 de insulina lenta y 4 de rápida")
            assertEquals(listOf("4", "18", ""), listOf(form.rapid, form.long, form.carbs))
            assertNull(v.result?.said?.unclear)
            assertEquals(Moment.Now, form.moment)
            assertEquals(listOf(true to false, false to true), host.listening)
        }

    @Test fun halvesAndTheTimeAreFilledInAsTheFormWritesThem() =
        runTest {
            say(voice(), "me he puesto 4 y media de rápida hace 20 minutos")
            assertEquals("4,5", form.rapid)
            assertEquals(Moment.Ago(20), form.moment)
        }

    @Test fun whatIsSaidTakesTheFieldAndLeavesTheOthers() =
        runTest {
            form.carbs = "30"
            form.note = "Pasta"
            say(voice(), "6 de rápida")
            assertEquals(listOf("6", "30", "Pasta"), listOf(form.rapid, form.carbs, form.note))
        }

    /** *18 de lenta* is a sentence, *18 de lenta y 4* isn't yet, *… de rápida* is again: no field fills, empties and fills again. */
    @Test fun whileSomebodySpeaksOnlyTheWordsComeAndGo() =
        runTest {
            form.carbs = "30"
            val v = voice()
            v.tap()
            runCurrent()
            ears.hear(Heard.Ready)
            for (words in listOf("18 de lenta", "18 de lenta y 4", "18 de lenta y 4 de rápida", "18 de lenta y 14 de rápida")) {
                ears.hear(Heard.Words(words))
                runCurrent()
                assertEquals(words, v.words)
                assertEquals(words, listOf("", "", "30"), amounts)
            }
            ears.hear(Heard.Ended, Heard.Said(listOf("18 de lenta y 4 de rápida")))
            runCurrent()
            assertEquals(listOf("4", "18", "30"), amounts)
        }

    @Test fun theNextSentenceCorrects() =
        runTest {
            val v = voice()
            say(v, "8 de rápida")
            say(v, "ay perdón, quería decir 9 unidades")
            assertEquals("9", form.rapid)
            assertTrue(v.result!!.said!!.corrects)
            // nothing is known of what they take: which insulin it is was only said before
            assertEquals(listOf(TreatmentKind.RapidInsulin to OddAmount.Kind), marks(v))
        }

    /** *No, 18 de lenta* after a rapid 18: the same dose, of the other insulin. Two would be saved else. */
    @Test fun aCorrectedKindLeavesOneTreatment() =
        runTest {
            val v = voice()
            say(v, "18 de rápida")
            say(v, "no, 18 de lenta")
            assertEquals(listOf("", "18"), listOf(form.rapid, form.long))
            assertEquals(listOf(NewEntry(TreatmentKind.LongInsulin, 18.0)), form.entries)
        }

    /** Nothing of it is filled in, what was there stays with its times, and the words nobody understood are given back. */
    @Test fun aSentenceThatIsNotUnderstoodLeavesTheFormAsItWas() =
        runTest {
            val v = voice()
            say(v, "5 de rápida ahora y 18 de lenta hace una hora")
            form.note = "Pasta"
            val sentences =
                mapOf(
                    "100 gramos de pasta y 6 de rápida" to Why.Unknown,
                    "¿me pongo 9 de rápida?" to Why.Unknown,
                    "30 gramos de hidratos y 6" to Why.Kind,
                    "6 de rápida" to Why.Twice,
                    "no, eran 9" to Why.Correction,
                    "150 gramos de hidratos y 120 de rápida" to Why.Limit,
                    "" to Why.Nothing,
                )
            for ((sentence, why) in sentences) {
                say(v, sentence)
                assertEquals(sentence, why, v.why)
                assertFalse(sentence, v.result!!.changed)
                assertTrue(sentence, v.result!!.kept)
                assertEquals(sentence, listOf("5", "18", ""), amounts)
                assertEquals(sentence, Moment.Now to mapOf(TreatmentKind.LongInsulin to Moment.Ago(60)), form.moment to form.own.toMap())
                assertEquals(sentence, "Pasta", form.note)
                assertEquals(sentence, true to false, host.listening[host.listening.lastIndex - 1])
                assertEquals(sentence, false to false, host.listening.last())
            }
            say(v, "100 gramos de pasta y 6 de rápida")
            assertEquals(
                "pasta y 6 de rápida",
                v.result!!
                    .said!!
                    .unclear!!
                    .words,
            )
        }

    @Test fun aLaterReadingHelpsOnlyWhereANumberWasMisheard() =
        runTest {
            val v = voice()
            say(v, "30 gramos de hidratos y Zico de rápida", "treinta gramos de hidratos y 5 de rápida")
            assertEquals(listOf("5", "", "30"), amounts)
            assertEquals("treinta gramos de hidratos y 5 de rápida", v.result?.words)
        }

    /**
     * That a later reading is a command is no proof that it was said: it never changes a number, a kind or a *no* that was heard, and
     * never leaves one out.
     */
    @Test fun aLaterReadingThatSaysAnythingElseIsNotTaken() =
        runTest {
            val v = voice()
            val readings =
                listOf(
                    // another number, in digits and in words
                    "18 de rapita" to "8 de rápida",
                    "siete de rapita" to "seis de rápida",
                    "4.55 de rápida" to "4 de rápida",
                    "treinta gramos y Zico de rápida" to "trece gramos y 5 de rápida",
                    // the kind: a brand that was lost is no rapid insulin
                    "20 de Tokio" to "20 de rápida",
                    "6 de lenta y Zico" to "6 de lenta y 5 de rápida",
                    // a kind or an amount left out
                    "6 de rápida y lenta" to "6 de rápida",
                    "6 de rápida y Zico de lenta" to "6 de rápida",
                    // a no
                    "no me he puesto los 9 de rápida" to "me he puesto los 9 de rápida",
                    "me he puesto no de rápida" to "me he puesto 9 de rápida",
                    // understood, and it asks
                    "6 de rápida y 18" to "6 de rápida y 18 de lenta",
                )
            for ((first, later) in readings) {
                say(v, first, later)
                assertEquals(first, listOf("", "", ""), amounts)
                assertEquals(first, v.result?.words)
            }
        }

    @Test fun anAmountThatIsNotTheUsualOneIsFilledInAndMarked() =
        runTest {
            usual = UsualAmounts(rapid = listOf(4.0, 5.0, 6.0), long = listOf(18.0, 18.0, 18.0))
            val v = voice()
            say(v, "18 de rápida", "8 de rápida")
            assertEquals("18", form.rapid)
            assertEquals(Why.Odd, v.why)
            assertEquals(listOf(TreatmentKind.RapidInsulin to OddAmount.OtherInsulin), marks(v))
        }

    /** A warning is about an amount in the form: it is there as long as that is, whatever is said next, and nobody has to remember it. */
    @Test fun aWarningStaysWhileItsAmountDoes() =
        runTest {
            usual = UsualAmounts(rapid = listOf(4.0, 5.0, 6.0), long = listOf(18.0, 18.0, 18.0))
            val v = voice()
            say(v, "18 de rápida")
            say(v, "45 gramos de hidratos")
            assertEquals(listOf(TreatmentKind.RapidInsulin to OddAmount.OtherInsulin), marks(v))
            say(v, "hola")
            assertEquals(listOf(TreatmentKind.RapidInsulin to OddAmount.OtherInsulin), marks(v))
            say(v, "no, 18 de lenta")
            assertEquals(listOf("", "18", "45"), amounts)
            assertEquals(emptyList<Any>(), marks(v))
        }

    /** A pump gives no long-acting, so an amount alone is always the rapid one, and isn't marked for ever. */
    @Test fun onAPumpUnitsAloneAreNotMarked() =
        runTest {
            usual = UsualAmounts(rapid = listOf(4.0, 5.0, 6.0))
            val v = voice()
            say(v, "6 unidades")
            assertEquals(listOf(TreatmentKind.RapidInsulin to OddAmount.Kind), marks(v))
            form.fill(TreatmentFormState())
            usual = usual.copy(takesLong = false)
            say(v, "6 unidades")
            assertEquals("6", form.rapid)
            assertEquals(emptyList<Any>(), marks(v))
        }

    /** Both stay in the form, each with its own time: the button's is for the one said without, or now. */
    @Test fun twoTimesInOneSentenceStayWithTheirTreatments() =
        runTest {
            val v = voice()
            say(v, "he comido 50 gramos hace una hora y me he puesto 5 de rápida ahora")
            assertEquals(listOf("5", "50"), listOf(form.rapid, form.carbs))
            assertEquals(Moment.Now, form.moment)
            assertEquals(mapOf(TreatmentKind.Carbs to Moment.Ago(60)), form.own.toMap())
            assertEquals(emptyList<VoiceFail>(), listOfNotNull(v.result?.fail))
        }

    /** *Ahora* is now, whatever stood there before was: an hour ago by another sentence, or in a kept draft. */
    @Test fun nowIsNowWhateverTimeTheFormHas() =
        runTest {
            val v = voice()
            say(v, "18 de lenta hace una hora")
            assertEquals(Moment.Ago(60), form.moment)
            say(v, "5 de rápida ahora")
            assertEquals(listOf("5", "18", ""), amounts)
            assertEquals(Moment.Ago(60), form.moment)
            assertEquals(mapOf(TreatmentKind.RapidInsulin to Moment.Now), form.own.toMap())
            form.fill(TreatmentFormState(rapid = "6", moment = Moment.At(LocalDate.of(2026, 6, 15), 485)))
            say(v, "acabo de comer 30 gramos")
            assertEquals(mapOf(TreatmentKind.Carbs to Moment.Now), form.own.toMap())
        }

    @Test fun noNowPutsTheTimeButtonBackToNow() =
        runTest {
            val v = voice()
            say(v, "6 de rápida hace una hora")
            assertTrue(v.result!!.moved)
            say(v, "no, ahora")
            assertEquals("6", form.rapid)
            assertEquals(Moment.Now, form.moment)
            assertTrue(form.own.isEmpty())
            assertTrue(v.result!!.moved)
        }

    /** The hour was said of the rapid insulin: what comes after it without a time is of now, and its field says so. */
    @Test fun whatIsSaidAfterAnothersTimeHappensNow() =
        runTest {
            val v = voice()
            say(v, "6 de rápida hace una hora")
            say(v, "y 45 gramos de hidratos")
            assertEquals(listOf("6", "", "45"), amounts)
            assertEquals(Moment.Ago(60) to mapOf(TreatmentKind.Carbs to Moment.Now), form.moment to form.own.toMap())
            assertFalse(v.result!!.moved)
        }

    /** *18 de lenta hace una hora*, *5 de rápida*, *no, 6 de rápida*: the correction is of the one of now. */
    @Test fun aCorrectionOfWhatIsOfNowStaysNow() =
        runTest {
            val v = voice()
            say(v, "18 de lenta hace una hora")
            say(v, "5 de rápida")
            say(v, "no, 6 de rápida")
            assertEquals(listOf("6", "18", ""), amounts)
            assertEquals(Moment.Ago(60) to mapOf(TreatmentKind.RapidInsulin to Moment.Now), form.moment to form.own.toMap())
        }

    /** What it corrects keeps its hour, what it adds is of now. */
    @Test fun aCorrectionThatAddsSomethingGivesItNoOldTime() =
        runTest {
            val v = voice()
            say(v, "5 de rápida hace una hora")
            say(v, "no, 6 de rápida y 30 gramos")
            assertEquals(listOf("6", "", "30"), amounts)
            assertEquals(Moment.Ago(60) to mapOf(TreatmentKind.Carbs to Moment.Now), form.moment to form.own.toMap())
        }

    /** The hour goes with what it was said of. */
    @Test fun takenAwayTheTimeGoesWithIt() =
        runTest {
            val v = voice()
            say(v, "18 de lenta hace una hora")
            say(v, "5 de rápida")
            say(v, "quita la lenta")
            assertEquals(listOf("5", "", ""), amounts)
            assertEquals(Moment.Now to emptyMap<TreatmentKind, Moment>(), form.moment to form.own.toMap())
        }

    /** Three hours old: what is said over it now isn't of then, also after the phone was turned. */
    @Test fun aKeptDraftsTimeIsNotForWhatIsSaidOverIt() =
        runTest {
            val then = Instant.parse("2026-06-15T14:00:00Z")
            val kept = TreatmentDraft("6", "", "", "", atMs = then.toEpochMilli(), keptMs = then.toEpochMilli()).form(ZoneOffset.UTC)
            @Suppress("UNCHECKED_CAST")
            form.fill(TreatmentFormState.restored(kept.saved()))
            say(voice(), "45 gramos de hidratos")
            assertEquals(then, form.at(TreatmentKind.RapidInsulin, now, ZoneOffset.UTC))
            assertEquals(now, form.at(TreatmentKind.Carbs, now, ZoneOffset.UTC))
        }

    /** The seconds an entry came with stay in the time picker, also after *Discard*: a clock time that was said is no less said. */
    @Test fun aSaidClockTimeAfterADiscardedDraftIsNotForWhatComesNext() =
        runTest {
            val then = Instant.parse("2026-06-15T14:00:20Z")
            val kept = TreatmentDraft("6", "", "", "", atMs = then.toEpochMilli(), keptMs = then.toEpochMilli())
            form.fill(kept.form(ZoneOffset.UTC))
            form.fill(TreatmentFormState())
            val v = voice()
            say(v, "18 de lenta a las 3 de la tarde")
            say(v, "5 de rápida")
            assertEquals(now, form.at(TreatmentKind.RapidInsulin, now, ZoneOffset.UTC))
            assertEquals(mapOf(TreatmentKind.RapidInsulin to Moment.Now), form.own.toMap())
            // the draft's own dose, corrected in its kind: its hour stays its own too
            form.fill(kept.form(ZoneOffset.UTC))
            say(v, "no, 6 de lenta")
            say(v, "45 gramos de hidratos")
            assertEquals(then, form.at(TreatmentKind.LongInsulin, now, ZoneOffset.UTC))
            assertEquals(now, form.at(TreatmentKind.Carbs, now, ZoneOffset.UTC))
        }

    /** A field that is half typed takes nothing away from the others: neither their time nor their warning. */
    @Test fun aHalfTypedFieldLeavesTheOthersTheirs() =
        runTest {
            form.rapid = "6"
            form.long = "0"
            val v = voice()
            say(v, "45 gramos de hidratos hace una hora")
            assertEquals(Moment.Now to mapOf(TreatmentKind.Carbs to Moment.Ago(60)), form.moment to form.own.toMap())
            form.fill(TreatmentFormState())
            say(v, "18 de rápida")
            assertEquals(1, v.result!!.odd.size)
            for (typed in listOf("0", "0,", "0,5")) {
                form.long = typed
                v.typed()
                assertEquals(typed, 1, v.result!!.odd.size)
            }
        }

    /** *No, hace una hora* is about when: the amount is as unusual as before. */
    @Test fun aNewTimeLeavesTheWarning() =
        runTest {
            usual = UsualAmounts(rapid = listOf(4.0, 5.0, 6.0), long = listOf(18.0, 18.0, 18.0))
            val v = voice()
            say(v, "18 de rápida")
            say(v, "no, hace una hora")
            assertEquals(Moment.Ago(60), form.moment)
            assertEquals(listOf(TreatmentKind.RapidInsulin to OddAmount.OtherInsulin), marks(v))
        }

    /** *Stop* while the phone is still asked who hears: nothing begins after it. */
    @Test fun stoppedBeforeItListensItNeverDoes() =
        runTest {
            val answer = CompletableDeferred<Unit>()
            ears.beforeOffer = { answer.await() }
            val v = voice()
            v.tap()
            runCurrent()
            v.tap()
            answer.complete(Unit)
            runCurrent()
            assertTrue(ears.listened.isEmpty())
            assertFalse(v.listening)
        }

    /** A finger that came down before the hidden amount was brought into sight, and lifts later, says no yes to it. */
    @Test fun aPressBegunBeforeTheAmountWasBroughtDoesNotCount() =
        runTest {
            form.carbs = "45"
            val v = voice()
            v.press(true)
            assertEquals(TreatmentKind.Carbs, v.hidden())
            v.brought(TreatmentKind.Carbs)
            now = now.plusSeconds(2)
            assertTrue(v.unseen())
            v.press(false)
            assertFalse(v.unseen())
        }

    /** The button is for what is typed next, so it says *Now* whichever of the two was said first. */
    @Test fun ofTwoTimesTheButtonSaysNow() =
        runTest {
            for (sentence in listOf("5 de rápida ahora y 18 de lenta hace una hora", "18 de lenta hace una hora y 5 de rápida ahora")) {
                form.fill(TreatmentFormState())
                say(voice(), sentence)
                assertEquals(sentence, Moment.Now, form.moment)
                assertEquals(sentence, mapOf(TreatmentKind.LongInsulin to Moment.Ago(60)), form.own.toMap())
            }
        }

    /** *No, 5 de lenta* is about the dose an hour ago: the right insulin has its time, not the form's. */
    @Test fun aCorrectedKindKeepsItsTime() =
        runTest {
            val v = voice()
            say(v, "5 de rápida hace una hora y 45 gramos de hidratos ahora")
            assertEquals(mapOf(TreatmentKind.RapidInsulin to Moment.Ago(60)), form.own.toMap())
            say(v, "no, 5 de lenta")
            assertEquals(listOf("", "5", "45"), amounts)
            assertEquals(Moment.Now to mapOf(TreatmentKind.LongInsulin to Moment.Ago(60)), form.moment to form.own.toMap())
            // and an hour ago for both of them, which have two times: which one?
            say(v, "no, hace una hora")
            assertEquals(Why.Correction, v.why)
        }

    /** A dinner told the next morning was yesterday's. */
    @Test fun aTimeCanBeYesterdays() =
        runTest {
            now = Instant.parse("2026-06-15T08:30:00Z")
            say(voice(), "he cenado 60 gramos a las 9")
            assertEquals("60", form.carbs)
            assertEquals(Moment.At(LocalDate.of(2026, 6, 14), 21 * 60), form.moment)
            assertEquals(Instant.parse("2026-06-14T21:00:00Z"), form.at(TreatmentKind.Carbs, now, ZoneOffset.UTC))
        }

    /** Nothing is left that the hour was about: what comes next isn't an hour ago. */
    @Test fun allTakenAwayTheTimeIsNowAgain() =
        runTest {
            val v = voice()
            say(v, "6 de rápida y 18 de lenta hace una hora")
            say(v, "bórralo todo")
            assertEquals(listOf("", "", ""), amounts)
            assertEquals(Moment.Now, form.moment)
            assertTrue(v.result!!.changed)
        }

    /** Its field was emptied by hand: the next amount there isn't an hour ago, nor may its warning come back. */
    @Test fun anEmptiedFieldLeavesNoTimeBehind() =
        runTest {
            val v = voice()
            say(v, "5 de rápida ahora y 18 de lenta hace una hora")
            form.long = ""
            v.typed()
            say(v, "20 de lenta")
            assertEquals(listOf("5", "20", ""), amounts)
            assertTrue(form.own.isEmpty())
        }

    /** Picked by hand, the time on the button is meant for what is said next. */
    @Test fun theTimePickedByHandIsForWhatIsSaidNext() =
        runTest {
            form.moment = Moment.Ago(20)
            val v = voice()
            say(v, "6 de rápida")
            say(v, "y 45 gramos de hidratos")
            assertEquals(Moment.Ago(20), form.moment)
            assertTrue(form.own.isEmpty())
        }

    /** The name stays after a look at the options and *Back*: the box never says *On this phone* while Google hears. */
    @Test fun whoHearsIsStillNamedAfterALookAtTheOptions() =
        runTest {
            val v = voice(VoiceChoice(VoiceLanguage.Catalan, VoiceHears.Service, "Google"))
            v.tap()
            runCurrent()
            ears.say("hola")
            runCurrent()
            v.open()
            runCurrent()
            v.cancel()
            assertEquals("Google", v.name)
            assertEquals(VoiceHears.Service, v.hears)
        }

    /** From the tap on it is one thing that everything ends: closed while the phone is still asked who can hear, it never listens. */
    @Test fun cancelledBeforeItListensItNeverDoes() =
        runTest {
            val answer = kotlinx.coroutines.CompletableDeferred<Unit>()
            ears.beforeOffer = { answer.await() }
            val v = voice()
            v.tap()
            runCurrent()
            assertTrue(v.listening)
            assertFalse(v.ready)
            v.cancel()
            answer.complete(Unit)
            runCurrent()
            assertTrue(ears.listened.isEmpty())
            assertFalse(v.listening)
        }

    @Test fun oneTimeForAllThatWasSaidIsTheButtons() =
        runTest {
            say(voice(), "hace veinte minutos me he puesto 6 de rápida y 45 gramos")
            assertEquals(Moment.Ago(20), form.moment)
            assertTrue(form.own.isEmpty())
        }

    /** What stood in the form before keeps its time: only what was said has the one that was said. */
    @Test fun aTimeSaidMovesOnlyWhatWasSaid() =
        runTest {
            form.carbs = "30"
            say(voice(), "6 de rápida hace una hora y cuarto")
            assertEquals(Moment.Now, form.moment)
            assertEquals(mapOf(TreatmentKind.RapidInsulin to Moment.Ago(75)), form.own.toMap())
        }

    @Test fun anAmountChangedByHandKeepsItsTimeAndTheButtonEndsIt() =
        runTest {
            say(voice(), "he comido 50 gramos hace una hora y me he puesto 5 de rápida ahora")
            form.carbs = ""
            form.carbs = "55"
            assertEquals(Moment.Ago(60), form.own[TreatmentKind.Carbs])
            // nothing was picked: nothing ends
            assertFalse(form.oneTime(picked = false))
            // *Now* again, for all
            assertTrue(form.oneTime(picked = true))
            assertTrue(form.own.isEmpty())
        }

    @Test fun anotherTimeOnTheButtonIsForAll() =
        runTest {
            say(voice(), "he comido 50 gramos hace una hora y me he puesto 5 de rápida ahora")
            form.moment = Moment.Ago(10)
            assertTrue(form.oneTime(picked = false))
            assertTrue(form.own.isEmpty())
        }

    /** The rapid insulin counts from its own time, the carbs from theirs. */
    @Test fun theQuietCountsFromEachOnesTime() {
        val now = Instant.parse("2026-06-15T17:00:00Z")
        val rules = QuietRules(afterInsulinMin = 60, afterCarbsMin = 15)

        fun quiet(
            rapid: Instant,
            carbs: Instant,
        ) = QuietNote.of(rules, rapid = true, carbs = true, at = rapid, now = now, carbsAt = carbs)
        assertEquals(QuietNote(60, 5), quiet(now, now.minusSeconds(600)))
        assertEquals(QuietNote(20, 15), quiet(now.minusSeconds(2400), now))
    }

    /** A phone that kept it over the lock screen, or couldn't store it, offers each with its own time again. */
    @Test fun aKeptFormKeepsEachOnesTime() =
        runTest {
            say(voice(), "he comido 50 gramos hace una hora y me he puesto 5 de rápida ahora")
            val now = Instant.parse("2026-06-15T17:00:00Z")
            val kept = TreatmentDraft.of(form, now, ZoneOffset.UTC)!!.form(ZoneOffset.UTC)
            assertEquals(now.minusSeconds(3600), kept.at(TreatmentKind.Carbs, now, ZoneOffset.UTC))
            assertEquals(now, kept.at(TreatmentKind.RapidInsulin, now, ZoneOffset.UTC))
            val left = listOf(NewEntry(TreatmentKind.Carbs, 50.0, at = now.minusSeconds(3600)))
            val offered = TreatmentDraft.of(left, now, now)!!.form(ZoneOffset.UTC)
            assertEquals(now.minusSeconds(3600), offered.at(TreatmentKind.Carbs, now, ZoneOffset.UTC))
            @Suppress("UNCHECKED_CAST")
            assertEquals(form.own.toMap(), TreatmentFormState.restored(form.saved()).own.toMap())
        }

    @Test fun theFirstTapSaysWhoHearsAndOnlyThenAsksForTheMicrophone() =
        runTest {
            host.allow = false
            val v = voice(VoiceChoice())
            v.tap()
            runCurrent()
            assertTrue(v.options)
            assertEquals(0, host.asked)
            assertTrue(ears.listened.isEmpty())
            assertEquals(VoiceHears.Phone, v.hears)
            v.go()
            assertEquals(1, host.asked)
            assertEquals(on, host.kept)
            v.answered(false)
            assertTrue(v.refused && v.options)
            v.go()
            assertEquals(1, host.settings)
            host.allow = true
            v.answered(true)
            runCurrent()
            assertEquals(listOf("es-ES" to VoiceHears.Phone), ears.listened)
        }

    /** Catalan has no recogniser on the phone: Google is proposed, and hears nothing until *Speak* is pressed. */
    @Test fun aLanguageThePhoneDoesNotKnowIsHeardByTheServiceOnceSaidYesTo() =
        runTest {
            ears.offers = { VoiceOffer(if (it == "ca-ES") OnPhone.No else OnPhone.Ready, TestEars.GOOGLE) }
            val v = voice()
            v.open()
            runCurrent()
            v.pick(VoiceLanguage.Catalan)
            runCurrent()
            assertEquals(VoiceHears.Service, v.hears)
            assertTrue(ears.listened.isEmpty())
            assertNull(host.kept)
            v.go()
            runCurrent()
            assertEquals(listOf("ca-ES" to VoiceHears.Service), ears.listened)
            ears.say("nou unitats de ràpida fa 20 minuts")
            runCurrent()
            assertEquals("9", form.rapid)
        }

    /** Looked at and left with *Back*: who hears, and what the box says of it, is what was said yes to. */
    @Test fun whatWasOnlyLookedAtInTheOptionsIsNeverUsed() =
        runTest {
            val v = voice()
            v.open()
            runCurrent()
            v.pick(VoiceHears.Service)
            v.pick(VoiceLanguage.Catalan)
            runCurrent()
            v.cancel()
            assertEquals(VoiceHears.Phone to VoiceLanguage.Spanish, v.hears to v.language)
            v.tap()
            runCurrent()
            assertEquals(listOf("es-ES" to VoiceHears.Phone), ears.listened)
            assertEquals(VoiceHears.Phone to VoiceLanguage.Spanish, v.hears to v.language)
            assertNull(host.kept)
        }

    /** Chosen for the phone, never the service instead: the language isn't there any more, so it asks again. */
    @Test fun thePhoneNoLongerKnowingTheLanguageNeverMeansTheServiceHears() =
        runTest {
            ears.offers = { VoiceOffer(OnPhone.Download, TestEars.GOOGLE) }
            val v = voice()
            v.tap()
            runCurrent()
            assertTrue(v.options && ears.listened.isEmpty())
            assertEquals(VoiceHears.Phone, v.hears)
            v.go()
            assertEquals(listOf("es-ES"), ears.downloads)
            assertTrue(v.options && ears.listened.isEmpty())
            ears.offers = { VoiceOffer(OnPhone.Ready, TestEars.GOOGLE) }
            advanceTimeBy(2_500)
            v.go()
            runCurrent()
            assertEquals(listOf("es-ES" to VoiceHears.Phone), ears.listened)
        }

    @Test fun silenceEndsByItself() =
        runTest {
            val v = voice()
            v.tap()
            runCurrent()
            ears.hear(Heard.Ready)
            advanceTimeBy(8_100)
            assertFalse(v.listening)
            assertEquals(VoiceFail.Silence, v.result?.fail)
            assertFalse(form.hasInput)
        }

    /** The time to begin counts from when it can be said, not from the tap. */
    @Test fun aSlowStartTakesNoTimeFromTheSentence() =
        runTest {
            val v = voice()
            v.tap()
            advanceTimeBy(7_000)
            ears.hear(Heard.Ready)
            advanceTimeBy(7_000)
            assertTrue(v.listening)
            advanceTimeBy(1_100)
            assertEquals(VoiceFail.Silence, v.result?.fail)
        }

    /** It hears for so long, ten times a second as Android says it: a [voice], or the room. */
    private fun TestScope.sound(
        voice: Boolean,
        ms: Int,
    ) = repeat(ms / 100) {
        ears.hear(Heard.Level(if (voice) 0.8f else 0.1f))
        advanceTimeBy(100)
    }

    /** Somebody has said [words], half a second ago. */
    private fun TestScope.begin(
        v: VoiceInput,
        words: String,
    ) {
        form.fill(TreatmentFormState())
        v.typed()
        ears.stops = 0
        v.tap()
        runCurrent()
        ears.hear(Heard.Ready)
        sound(voice = false, ms = 500)
        ears.hear(Heard.Words(words))
        sound(voice = true, ms = 500)
    }

    /** Sentences cut in the middle of their last amount, the amount they leave, and what was said. */
    private val halves =
        listOf(
            Triple("lenta 20", SaidTreatment(TreatmentKind.LongInsulin, 20.0), "lenta 22"),
            Triple("hidratos treinta", SaidTreatment(TreatmentKind.Carbs, 30.0), "hidratos treinta y dos"),
            Triple("rápida 4", SaidTreatment(TreatmentKind.RapidInsulin, 4.0), "rápida 4 y media"),
        )

    /** The words are slower than the voice: 2.5 s without a new one is no end while somebody still speaks. */
    @Test fun whileAVoiceIsHeardTheSentenceIsNotOver() =
        runTest {
            val v = voice()
            for ((half, _, whole) in halves) {
                begin(v, half)
                sound(voice = true, ms = 4_000)
                assertEquals(half, 0, ears.stops)
                ears.hear(Heard.Words(whole))
                sound(voice = false, ms = 2_400)
                assertEquals(whole, 0, ears.stops)
                sound(voice = false, ms = 300)
                assertEquals(whole, 1, ears.stops)
                ears.hear(Heard.Said(listOf(whole)))
                runCurrent()
                assertEquals(whole, 1, amounts.count { it.isNotEmpty() })
                assertEquals(whole, emptyList<SaidTreatment>(), v.result!!.cut)
            }
            assertEquals("4,5", form.rapid)
        }

    /** A room that is never silent: after 6 s without a new word it is over, and its last amount may be half of what was said. */
    @Test fun endedWhileAVoiceIsHeardItsLastAmountIsMarked() =
        runTest {
            val v = voice()
            for ((half, amount) in halves) {
                begin(v, half)
                sound(voice = true, ms = 5_400)
                assertEquals(half, 0, ears.stops)
                sound(voice = true, ms = 300)
                assertEquals(half, 1, ears.stops)
                ears.hear(Heard.Said(listOf(half)))
                runCurrent()
                assertEquals(half, mapOf(amount.kind to amount.amount), form.amounts())
                assertEquals(half, listOf(amount), v.result!!.cut)
                assertTrue(half, v.doubts(amount.kind))
                assertFalse(half, v.result!!.more)
            }
            // of two amounts only the last one was cut into
            begin(v, "6 de rápida y lenta 20")
            sound(voice = true, ms = 6_000)
            ears.hear(Heard.Said(listOf("6 de rápida y lenta 20")))
            runCurrent()
            assertEquals(listOf(TreatmentKind.LongInsulin), v.result!!.cut.map { it.kind })
            assertFalse(v.doubts(TreatmentKind.RapidInsulin))
        }

    /** Nobody knows whether it was silent, or whether these were the last words: marked. Silent and confirmed: not. */
    @Test fun onlyASilenceAndTheLastWordsLeaveAnAmountUnmarked() =
        runTest {
            val v = voice()
            for ((half, amount) in halves) {
                // no level is ever reported
                form.fill(TreatmentFormState())
                v.typed()
                v.tap()
                runCurrent()
                ears.hear(Heard.Ready, Heard.Words(half))
                advanceTimeBy(2_600)
                ears.hear(Heard.Said(listOf(half)))
                runCurrent()
                assertEquals(half, listOf(amount), v.result!!.cut)
                // the recogniser never gives its last words, only the latest it had
                begin(v, half)
                sound(voice = false, ms = 2_700)
                assertEquals(half, 1, ears.stops)
                ears.hear(Heard.Said(listOf(half), isFinal = false))
                runCurrent()
                assertEquals(half, listOf(amount), v.result!!.cut)
                begin(v, half)
                sound(voice = false, ms = 2_700)
                assertEquals(half, 1, ears.stops)
                ears.hear(Heard.Said(listOf(half)))
                runCurrent()
                assertEquals(half, mapOf(amount.kind to amount.amount), form.amounts())
                assertEquals(half, emptyList<SaidTreatment>(), v.result!!.cut)
            }
        }

    /** Whoever ended it: the latest words before the last ones may be half of an amount, and *Anything else?* would make it look finished. */
    @Test fun withoutTheLastWordsTheAmountIsMarkedWhoeverEndedIt() =
        runTest {
            val v = voice()
            val ends = listOf<() -> Unit>({ v.tap() }, { ears.hear(Heard.Ended) })
            for (end in ends) {
                begin(v, "lenta 20")
                end()
                runCurrent()
                ears.hear(Heard.Said(listOf("lenta 20"), isFinal = false))
                runCurrent()
                assertEquals("20", form.long)
                assertEquals(listOf(TreatmentKind.LongInsulin), v.result!!.cut.map { it.kind })
                assertFalse(v.result!!.more)
            }
        }

    /** The first word shouted, or the recogniser's own beep: whoever speaks as usual after it is still a voice. */
    @Test fun aLoudStartHidesNoVoice() =
        runTest {
            val v = voice()
            begin(v, "lenta 20")
            repeat(3) {
                ears.hear(Heard.Level(1f))
                advanceTimeBy(100)
            }
            repeat(40) {
                ears.hear(Heard.Level(0.48f))
                advanceTimeBy(100)
            }
            assertEquals(0, ears.stops)
        }

    /** Told to stop, a recogniser that goes on giving words is left 6 s later: nothing of it goes in. */
    @Test fun wordsAfterTheEndBeginNoNewWait() =
        runTest {
            val v = voice()
            begin(v, "lenta 20")
            sound(voice = false, ms = 2_700)
            assertEquals(1, ears.stops)
            for (n in 1..6) {
                assertTrue("$n", v.listening)
                ears.hear(Heard.Words("lenta 20 " + "y ".repeat(n)))
                advanceTimeBy(1_000)
            }
            assertEquals(1, ears.stops)
            assertFalse(v.listening || form.hasInput)
            assertEquals(VoiceFail.Again, v.result?.fail)
        }

    /** A noise that never changes is no voice, however loud: an extractor. */
    @Test fun aLoudRoomIsNoVoice() =
        runTest {
            val v = voice()
            v.tap()
            runCurrent()
            ears.hear(Heard.Ready)
            for (level in listOf(0.4f, 0.9f, 0.7f)) {
                ears.hear(Heard.Level(level))
                advanceTimeBy(100)
            }
            ears.hear(Heard.Words("lenta 22"))
            repeat(27) {
                ears.hear(Heard.Level(0.45f))
                advanceTimeBy(100)
            }
            assertEquals(1, ears.stops)
            ears.hear(Heard.Said(listOf("lenta 22")))
            runCurrent()
            assertEquals(emptyList<SaidTreatment>(), v.result!!.cut)
        }

    /** The person's own *stop* is an end, though somebody else speaks and the last words take their time. */
    @Test fun whatThePersonEndedIsNotMarked() =
        runTest {
            val v = voice()
            begin(v, "lenta 22")
            v.tap()
            sound(voice = true, ms = 6_500)
            ears.hear(Heard.Said(listOf("lenta 22")))
            runCurrent()
            assertEquals("22", form.long)
            assertEquals(emptyList<SaidTreatment>(), v.result!!.cut)
        }

    /** The microphone closes after 20 s all the same: a sentence that only a voice in the room kept open is taken then, marked. */
    @Test fun aVoiceKeepsNoMicrophoneOpenBeyondTheLimit() =
        runTest {
            val v = voice()
            begin(v, "6 de")
            // 15.5 s of it
            for (n in 1..15) {
                ears.hear(Heard.Words("6 de rápida " + "y ".repeat(n)))
                sound(voice = true, ms = 1_000)
            }
            sound(voice = true, ms = 3_900)
            assertEquals(0, ears.stops)
            sound(voice = true, ms = 300)
            assertEquals(1, ears.stops)
            assertTrue(v.listening)
            ears.hear(Heard.Said(listOf("6 de rápida y lenta 20")))
            runCurrent()
            assertEquals(listOf("6", "20", ""), amounts)
            assertEquals(listOf(TreatmentKind.LongInsulin), v.result!!.cut.map { it.kind })
        }

    /** The mark is about an amount: it stays with it through what is said and typed next, and goes with it. */
    @Test fun theMarkOfACutAmountStaysWhileTheAmountDoes() =
        runTest {
            val v = voice()
            val mark = listOf(SaidTreatment(TreatmentKind.LongInsulin, 20.0))
            begin(v, "lenta 20")
            sound(voice = true, ms = 6_000)
            ears.hear(Heard.Said(listOf("lenta 20")))
            runCurrent()
            say(v, "qué tiempo hace")
            assertEquals(mark, v.result!!.cut)
            say(v, "6 de rápida")
            assertEquals(mark, v.result!!.cut)
            form.carbs = "30"
            v.typed()
            assertEquals(mark, v.result!!.cut)
            v.tap()
            runCurrent()
            v.cancel()
            assertEquals(mark, v.result!!.cut)
            say(v, "no, 22 de lenta")
            assertEquals("22", form.long)
            assertEquals(emptyList<SaidTreatment>(), v.result!!.cut)
        }

    /**
     * *Cancel* and an alert, before the end of the sentence, while a voice holds it open, and between that end and the last words: nothing
     * goes in, the microphone is let go, and that clock doesn't end the next sentence.
     */
    @Test fun cancelledOrCutOffByAnAlertAroundItsEndNothingGoesIn() =
        runTest {
            val v = voice()
            val until =
                mapOf<String, () -> Unit>(
                    "just before" to { sound(voice = false, ms = 2_200) },
                    "while a voice is heard" to { sound(voice = true, ms = 4_000) },
                    "after it" to {
                        sound(voice = false, ms = 2_700)
                        assertEquals(1, ears.stops)
                    },
                )
            val ends =
                mapOf<String, () -> Unit>(
                    "cancel" to { v.cancel() },
                    "alert" to {
                        v.alertAhead(true)
                        v.alertAhead(false)
                    },
                )
            for ((moment, wait) in until) {
                for ((end, stop) in ends) {
                    val what = "$end, $moment"
                    begin(v, "lenta 20")
                    val alerts = ears.gaveWay
                    wait()
                    stop()
                    assertFalse(what, v.listening)
                    assertEquals(what, if (end == "alert") alerts + 1 else alerts, ears.gaveWay)
                    ears.hear(Heard.Said(listOf("lenta 20")))
                    advanceTimeBy(10_000)
                    assertFalse(what, form.hasInput)
                    assertEquals(what, if (end == "alert") VoiceFail.Alert else null, v.result?.fail)
                    // the next one has all its time
                    begin(v, "lenta 22")
                    sound(voice = false, ms = 2_300)
                    assertEquals(what, 0, ears.stops)
                    ears.hear(Heard.Ended, Heard.Said(listOf("lenta 22")))
                    runCurrent()
                    assertEquals(what, "22", form.long)
                    assertEquals(what, emptyList<SaidTreatment>(), v.result!!.cut)
                    form.fill(TreatmentFormState())
                    v.typed()
                }
            }
        }

    /** *6 de rápida …* and a pause: the form looks done. Whoever knows how to go on isn't told, nor who has something else to read. */
    @Test fun afterOneAmountTheRestCanStillBeSaid() =
        runTest {
            val v = voice()
            say(v, "6 de rápida")
            assertTrue(v.result!!.more)
            say(v, "18 de lenta")
            assertEquals(listOf("6", "18", ""), amounts)
            assertFalse(v.result!!.more)
            val others =
                listOf(
                    "6 de rápida y 18 de lenta",
                    // it is marked: that is what there is to read
                    "9 unidades",
                    "6 de rápida, guárdalo",
                    "qué tiempo hace",
                )
            for (sentence in others) {
                form.fill(TreatmentFormState())
                v.typed()
                say(v, sentence)
                assertFalse(sentence, v.result!!.more)
            }
            form.fill(TreatmentFormState())
            say(v, "6 de rápida")
            say(v, "no, 9 de rápida")
            assertEquals("9", form.rapid)
            assertFalse(v.result!!.more)
            // over what was typed
            form.fill(TreatmentFormState())
            form.carbs = "30"
            say(v, "6 de rápida")
            assertFalse(v.result!!.more)
        }

    /** Google's hears a Catalan sentence and never says that it is over: no new word for a while ends it, and what it has then goes in. */
    @Test fun aSentenceWhoseEndNobodyNoticesIsEndedAndTaken() =
        runTest {
            val v = voice(VoiceChoice(VoiceLanguage.Catalan, VoiceHears.Service, "Google"))
            v.tap()
            runCurrent()
            ears.hear(Heard.Ready, Heard.Words("apunta 18 de lenta"))
            advanceTimeBy(2_000)
            ears.hear(Heard.Words("apunta 18 de lenta i 4 de ràpida"))
            advanceTimeBy(2_000)
            // the same words again are no new ones
            ears.hear(Heard.Words("apunta 18 de lenta i 4 de ràpida"))
            assertEquals(0, ears.stops)
            advanceTimeBy(600)
            assertEquals(1, ears.stops)
            ears.hear(Heard.Said(listOf("apunta 18 de lenta i 4 de ràpida")))
            runCurrent()
            assertEquals(listOf("4", "18", ""), amounts)
        }

    /** Words that never end, or an end without the last words: none of it is a sentence. */
    @Test fun aRecogniserThatNeverAnswersIsLeft() =
        runTest {
            val v = voice()
            v.tap()
            runCurrent()
            ears.hear(Heard.Ready)
            // somebody who goes on and on
            for (n in 1..19) {
                ears.hear(Heard.Words("6 de rápida " + "y ".repeat(n)))
                advanceTimeBy(1_000)
                assertTrue("after $n s", v.listening)
            }
            assertEquals(0, ears.stops)
            advanceTimeBy(1_100)
            assertEquals(VoiceFail.Again, v.result?.fail)
            // told that the sentence is over, it says nothing more
            v.tap()
            runCurrent()
            ears.hear(Heard.Ready, Heard.Words("6 de rápida"))
            advanceTimeBy(2_600)
            assertEquals(1, ears.stops)
            assertTrue(v.listening)
            advanceTimeBy(6_000)
            assertEquals(VoiceFail.Again to "6 de rápida", v.result?.fail to v.result?.words)
            v.tap()
            runCurrent()
            ears.hear(Heard.Ready, Heard.Words("6 de"), Heard.Ended)
            advanceTimeBy(5_000)
            // it had only paused: the wait begins anew
            ears.hear(Heard.Words("6 de rápida"))
            advanceTimeBy(5_000)
            assertTrue(v.listening)
            advanceTimeBy(1_100)
            assertEquals(VoiceFail.Again, v.result?.fail)
            assertFalse(form.hasInput)
        }

    /** The process of the alerts is this one. */
    @Test fun aRecogniserThatBreaksEndsOnlyTheListening() =
        runTest {
            ears.breaks = true
            val v = voice()
            v.tap()
            runCurrent()
            assertFalse(v.listening)
            assertEquals(VoiceFail.Again, v.result?.fail)
        }

    /** What the hand feels comes once: not again as the button is drawn anew, nor when a sentence is cancelled. */
    @Test fun eachMomentIsFeltOnce() =
        runTest {
            val v = voice()
            val felt = mutableListOf<VoiceMoment>()
            backgroundScope.launch { v.moments.collect { felt += it } }
            runCurrent()
            say(v, "6 de rápida")
            assertEquals(listOf(VoiceMoment.Ready, VoiceMoment.Filled), felt)
            v.tap()
            runCurrent()
            v.cancel()
            runCurrent()
            assertEquals(2, felt.size)
            say(v, "hola")
            assertEquals(listOf(VoiceMoment.Ready, VoiceMoment.Nothing), felt.drop(2))
        }

    /** Right before the keyboard covers it a field may stand in sight for a frame: that is not seen. */
    @Test fun aFieldInSightForAMomentIsNotSeen() =
        runTest {
            form.carbs = "45"
            val v = voice()
            v.sees(TreatmentKind.Carbs, true)
            now = now.plusMillis(100)
            v.sees(TreatmentKind.Carbs, false)
            assertEquals(TreatmentKind.Carbs, v.hidden())
            v.sees(TreatmentKind.Carbs, true)
            assertNull(v.hidden())
            now = now.plusMillis(600)
            v.sees(TreatmentKind.Carbs, false)
            assertNull(v.hidden())
        }

    /** Only the one that was named and said yes to: another app, or the same once it may use the internet, is asked about anew. */
    @Test fun anotherServiceThanTheOneSaidYesToNeverHears() =
        runTest {
            val offline = VoiceService("Whisper", keeps = true, app = "org.whisper")
            var service = offline
            ears.offers = { VoiceOffer(OnPhone.No, service) }
            val v = voice(VoiceChoice())
            v.tap()
            runCurrent()
            v.go()
            runCurrent()
            assertEquals(VoiceChoice(VoiceLanguage.Spanish, VoiceHears.Service, "offline:org.whisper"), host.kept)
            assertEquals(1, ears.listened.size)
            v.cancel()
            for (other in listOf(TestEars.GOOGLE, offline.copy(keeps = false))) {
                service = other
                v.tap()
                runCurrent()
                assertTrue(v.options)
                assertEquals(1, ears.listened.size)
                v.cancel()
            }
            // and what is stored is that yes
            assertEquals(host.kept, VoiceChoice.of(VoiceLanguage.Spanish, host.kept!!.stored))
            assertEquals(on, VoiceChoice.of(VoiceLanguage.Spanish, on.stored))
        }

    @Test fun cancelledNothingIsFilledIn() =
        runTest {
            val v = voice()
            v.tap()
            runCurrent()
            ears.hear(Heard.Ready, Heard.Words("6 de rápida"))
            runCurrent()
            v.cancel()
            ears.hear(Heard.Said(listOf("6 de rápida")))
            runCurrent()
            assertFalse(v.listening || form.hasInput)
            assertNull(v.result)
        }

    /** The form is as it was before that tap, so what is said of it is too, a warning above all. */
    @Test fun cancelledWhatWasSaidOfTheFormIsThereAgain() =
        runTest {
            usual = UsualAmounts(rapid = listOf(4.0, 5.0, 6.0), long = listOf(18.0, 18.0, 18.0))
            val v = voice()
            say(v, "18 de rápida")
            val warned = v.result
            v.tap()
            runCurrent()
            assertNull(v.result)
            v.cancel()
            assertEquals(warned, v.result)
        }

    /** The recogniser could keep the alert's sound away. Half a sentence fills in nothing: *diecio…* is no 10. */
    @Test fun anAlertEndsTheListeningAndTheWordsSoFarFillInNothing() =
        runTest {
            form.carbs = "30"
            val v = voice()
            v.tap()
            runCurrent()
            ears.hear(Heard.Ready, Heard.Words("me he puesto 1"))
            runCurrent()
            v.alertAhead(true)
            assertEquals(1, ears.gaveWay)
            assertFalse(v.listening)
            assertEquals(VoiceResult("me he puesto 1", fail = VoiceFail.Alert, language = VoiceLanguage.Spanish, kept = true), v.result)
            // over the lock screen the time begins anew: to read that nothing was filled in
            assertEquals(listOf(true to false, false to true), host.listening)
            assertTrue(v.unsaid)
            // what the recogniser still says of it comes too late
            ears.hear(Heard.Said(listOf("me he puesto 18")))
            runCurrent()
            assertEquals(listOf("", "", "30"), listOf(form.rapid, form.long, form.carbs))
        }

    /** Carbs for the low that rings are said while its alert is up. */
    @Test fun onceTheAlertSoundsItListensAgain() =
        runTest {
            val v = voice()
            v.alertAhead(true)
            v.tap()
            runCurrent()
            assertTrue(v.waits && ears.listened.isEmpty())
            assertFalse(v.listening)
            assertEquals(VoiceFail.Alert, v.result?.fail)
            v.alertAhead(false)
            say(v, "20 gramos de hidratos")
            assertEquals("20", form.carbs)
            assertNull(v.result?.fail)
            // and its repeat ends it again
            v.tap()
            runCurrent()
            v.alertAhead(true)
            assertFalse(v.listening)
            assertEquals(2, ears.gaveWay)
        }

    @Test fun aRecogniserThatFailsAsItLetsGoIsLeftAllTheSame() =
        runTest {
            ears.givingWay = { error("no service") }
            val v = voice()
            v.tap()
            runCurrent()
            v.alertAhead(true)
            assertFalse(v.listening)
            assertEquals(VoiceFail.Alert, v.result?.fail)
        }

    /** The recogniser is done and the rules read: that sentence is whole. */
    @Test fun aWholeSentenceGoesInThoughAnAlertComesAsItIsRead() =
        runTest {
            val known = CompletableDeferred<UsualAmounts>()
            val v = voice(reads = { known.await() })
            v.tap()
            runCurrent()
            ears.say("18 de lenta")
            runCurrent()
            assertTrue(v.listening)
            v.alertAhead(true)
            known.complete(UsualAmounts())
            runCurrent()
            assertEquals("18", form.long)
            assertNull(v.result?.fail)
        }

    /** The service itself may not use the microphone, or doesn't know the language: said, and not offered again and again. */
    @Test fun whoCouldNotHearIsNotAskedAgain() =
        runTest {
            val v = voice(VoiceChoice(VoiceLanguage.Catalan, VoiceHears.Service, "Google"))
            v.tap()
            runCurrent()
            ears.hear(Heard.Failed(VoiceFail.NoLanguage))
            runCurrent()
            assertTrue(v.options)
            assertEquals(VoiceFail.NoLanguage, v.cannot(VoiceHears.Service))
            v.pick(VoiceHears.Service)
            v.go()
            runCurrent()
            assertEquals(1, ears.listened.size)
            v.pick(VoiceLanguage.Spanish)
            assertNull(v.cannot(VoiceHears.Service))
        }

    /** The service has no permission for the microphone: *Speak*'s place leads to where it is given, on that service's own page. */
    @Test fun aServiceWithoutTheMicrophoneIsSentToItsPage() =
        runTest {
            ears.offers = { VoiceOffer(OnPhone.No, VoiceService("Google", keeps = false, app = "com.google.tts")) }
            val v = voice(VoiceChoice(VoiceLanguage.Catalan, VoiceHears.Service, "com.google.tts"))
            v.tap()
            runCurrent()
            ears.hear(Heard.Failed(VoiceFail.NotAllowed))
            runCurrent()
            assertTrue(v.options)
            v.go()
            assertEquals("com.google.tts", host.settingsOf)
        }

    @Test fun changedByHandWhatWasSaidOfTheSentenceIsOver() =
        runTest {
            val v = voice()
            say(v, "100 gramos de pasta y 6 de rápida")
            v.typed()
            assertEquals(Why.Unknown, v.why)
            form.carbs = "60"
            v.typed()
            assertNull(v.result)
        }

    /** The warning is about an amount in the form: typing another one doesn't take it away, changing that one does. */
    @Test fun aWarningStaysThoughAnotherAmountIsTyped() =
        runTest {
            usual = UsualAmounts(rapid = listOf(4.0, 5.0, 6.0), long = listOf(18.0, 18.0, 18.0))
            val v = voice()
            say(v, "18 de rápida")
            form.carbs = "45"
            v.typed()
            assertEquals(listOf(TreatmentKind.RapidInsulin to OddAmount.OtherInsulin), marks(v))
            assertEquals("", v.result!!.words)
            form.rapid = "8"
            v.typed()
            assertNull(v.result)
        }

    /** *Guárdalo* saves nothing, and somebody who isn't looking would think it did: that is said, in each language. */
    @Test fun anOrderToSaveIsAnsweredThatNothingIsSaved() =
        runTest {
            val v = voice()
            say(v, "6 de rápida")
            assertFalse(v.result!!.unsaved)
            // alone, over what is there: no example of what else to say
            for (order in listOf("guárdalo", "Guárdalo.", "vale, guárdalo", "guardar")) {
                say(v, order)
                assertTrue(order, v.result!!.unsaved)
                assertEquals(order, "6", form.rapid)
            }
            val sentences =
                mapOf(
                    VoiceLanguage.Spanish to "18 de lenta, guárdalo",
                    VoiceLanguage.Catalan to "18 de lenta, guarda-ho",
                    VoiceLanguage.English to "18 long, save it",
                )
            for ((language, sentence) in sentences) {
                form.fill(TreatmentFormState())
                val other = voice(VoiceChoice(language, VoiceHears.Service, "Google"))
                say(other, sentence)
                assertEquals(sentence, "18", form.long)
                assertTrue(sentence, other.result!!.unsaved)
            }
        }

    /** There *Save* can't be pressed, or something wasn't understood: that is what there is to say. */
    @Test fun anOrderToSaveOverNothingIsNoAnswer() =
        runTest {
            val v = voice()
            for (sentence in listOf("guárdalo", "me pongo 10 unidades, guárdalo", "bórralo todo", "6 de rápida y guárdalo")) {
                say(v, sentence)
                assertFalse(sentence, v.result!!.unsaved || form.hasInput)
            }
            form.carbs = "30"
            say(v, "6 de Tokio, guárdalo")
            assertFalse(v.result!!.unsaved)
            assertEquals(Why.Unknown, v.why)
        }

    @Test fun onlyWhoHeardItIsNamed() =
        runTest {
            val v = voice()
            v.tap()
            runCurrent()
            ears.hear(Heard.Failed(VoiceFail.NoConnection))
            runCurrent()
            assertNull(v.result!!.service)
            v.chosen(VoiceChoice(VoiceLanguage.Catalan, VoiceHears.Service, "Google"))
            v.tap()
            runCurrent()
            ears.hear(Heard.Failed(VoiceFail.NoConnection))
            runCurrent()
            assertEquals("Google", v.result!!.service)
        }

    @Test fun thePhonesOwnVarietyIsAskedFor() =
        runTest {
            val v = voice(locales = listOf(Locale.forLanguageTag("es-MX"), Locale.forLanguageTag("ca-ES")))
            v.tap()
            runCurrent()
            assertEquals("es-MX", ears.listened.single().first)
        }
}
