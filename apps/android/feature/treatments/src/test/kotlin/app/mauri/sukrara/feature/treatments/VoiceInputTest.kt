// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.assistants.UsualAmounts
import app.mauri.sukrara.core.model.assistants.Why
import app.mauri.sukrara.designsystem.form.Moment
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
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
    val listening = mutableListOf<Pair<Boolean, Boolean>>()

    override fun allowed() = allow

    override fun askForMicrophone() {
        asked++
    }

    override fun openSettings() {
        settings++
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

    private fun TestScope.voice(
        choice: VoiceChoice = on,
        locales: List<Locale> = listOf(Locale.forLanguageTag("es-ES")),
        reads: suspend () -> UsualAmounts = { usual },
    ) = VoiceInput(
        ears,
        backgroundScope,
        { form },
        host,
        { Instant.parse("2026-06-15T17:00:00Z") },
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
            form.rapid = "7"
            form.carbs = "30"
            form.note = "Pasta"
            say(voice(), "6 de rápida")
            assertEquals(listOf("6", "30", "Pasta"), listOf(form.rapid, form.carbs, form.note))
        }

    @Test fun theNextSentenceCorrects() =
        runTest {
            val v = voice()
            say(v, "8 de rápida")
            say(v, "ay perdón, quería decir 9 unidades")
            assertEquals("9", form.rapid)
            assertTrue(v.result!!.said!!.corrects)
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

    @Test fun whatIsNotUnderstoodIsSaidAndTheRestFilledIn() =
        runTest {
            val v = voice()
            say(v, "100 gramos de pasta y 6 de rápida")
            assertEquals(listOf("6", ""), listOf(form.rapid, form.carbs))
            assertEquals(
                Why.FoodWeight,
                v.result
                    ?.said
                    ?.unclear
                    ?.why,
            )
            say(v, "¿me pongo 9 de rápida?")
            assertEquals("6", form.rapid)
            assertEquals(false, host.listening.last().second)
        }

    @Test fun aLaterReadingHelpsOnlyWhereAWordWasMisheard() =
        runTest {
            val v = voice()
            say(v, "30 gramos de hidratos y Zico de rápida", "30 gramos de hidratos y 5 de rápida")
            assertEquals(listOf("5", "30"), listOf(form.rapid, form.carbs))
            assertEquals("30 gramos de hidratos y 5 de rápida", v.result?.words)
            form.fill(TreatmentFormState())
            // a no is never read away
            say(v, "no me he puesto los 9 de rápida", "me he puesto los 9 de rápida")
            assertEquals("", form.rapid)
            assertEquals(
                Why.Denied,
                v.result
                    ?.said
                    ?.unclear
                    ?.why,
            )
        }

    /** The number heard first stands: *18* never becomes an *8* because that reading is the clear one. */
    @Test fun aLaterReadingWithAnotherNumberIsNotTaken() =
        runTest {
            val v = voice()
            say(v, "18 de rapita", "8 de rápida")
            assertEquals("18 de rapita", v.result?.words)
            assertFalse(form.rapid == "8")
        }

    @Test fun anAmountThatIsNotTheUsualOneIsFilledInAndMarked() =
        runTest {
            usual = UsualAmounts(rapid = listOf(4.0, 5.0, 6.0), long = listOf(18.0, 18.0, 18.0))
            val v = voice()
            say(v, "18 de rápida", "8 de rápida")
            assertEquals("18", form.rapid)
            assertEquals(
                Why.Odd,
                v.result
                    ?.said
                    ?.unclear
                    ?.why,
            )
        }

    /** Both stay in the form, each with its own time: the button's is for the one said without, or now. */
    @Test fun twoTimesInOneSentenceStayWithTheirTreatments() =
        runTest {
            val v = voice()
            say(v, "he comido 50 gramos hace una hora y me he puesto 5 ahora")
            assertEquals(listOf("5", "50"), listOf(form.rapid, form.carbs))
            assertEquals(Moment.Now, form.moment)
            assertEquals(mapOf(TreatmentKind.Carbs to Moment.Ago(60)), form.own.toMap())
            assertEquals(emptyList<VoiceFail>(), listOfNotNull(v.result?.fail))
        }

    /** *Now* is now, whatever stood there before was: an hour ago by another sentence, or in a kept draft. */
    @Test fun whatIsSaidWithoutATimeHappensNow() =
        runTest {
            val v = voice()
            say(v, "me he puesto 6 hace una hora")
            assertEquals(Moment.Ago(60), form.moment)
            say(v, "he comido 30 gramos de hidratos")
            assertEquals(Moment.Ago(60), form.moment)
            assertEquals(mapOf(TreatmentKind.Carbs to Moment.Now), form.own.toMap())
            form.fill(TreatmentFormState())
            say(v, "me he puesto 6 hace una hora")
            say(v, "me he puesto 8")
            assertEquals("8", form.rapid)
            assertEquals(Moment.Now, form.moment)
        }

    /** Picked by hand, the time on the button is meant for what is said next. */
    @Test fun theTimePickedByHandIsForWhatIsSaidNext() =
        runTest {
            form.moment = Moment.Ago(20)
            say(voice(), "me he puesto 6")
            assertEquals(Moment.Ago(20), form.moment)
            assertTrue(form.own.isEmpty())
        }

    /** The name stays after a look at the options and *Back*: the box never says *On this phone* while Google hears. */
    @Test fun whoHearsIsStillNamedAfterALookAtTheOptions() =
        runTest {
            val v = voice(VoiceChoice(VoiceLanguage.Catalan, VoiceHears.Service))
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
            say(voice(), "hace veinte minutos me he puesto 6 y 45 gramos")
            assertEquals(Moment.Ago(20), form.moment)
            assertTrue(form.own.isEmpty())
        }

    /** What stood in the form before keeps its time: only what was said has the one that was said. */
    @Test fun aTimeSaidMovesOnlyWhatWasSaid() =
        runTest {
            form.carbs = "30"
            say(voice(), "me he puesto 6 hace una hora y cuarto")
            assertEquals(Moment.Now, form.moment)
            assertEquals(mapOf(TreatmentKind.RapidInsulin to Moment.Ago(75)), form.own.toMap())
        }

    @Test fun anAmountChangedByHandKeepsItsTimeAndTheButtonEndsIt() =
        runTest {
            say(voice(), "he comido 50 gramos hace una hora y me he puesto 5 ahora")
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
            say(voice(), "he comido 50 gramos hace una hora y me he puesto 5 ahora")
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
            say(voice(), "he comido 50 gramos hace una hora y me he puesto 5 ahora")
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

    @Test fun aRecogniserThatNeverAnswersIsLeft() =
        runTest {
            val v = voice()
            v.tap()
            runCurrent()
            // it heard the beginning, and then nothing more ever comes
            ears.hear(Heard.Ready, Heard.Words("6 de"))
            advanceTimeBy(20_100)
            assertEquals(1, ears.stops)
            advanceTimeBy(6_100)
            assertEquals(VoiceFail.Again, v.result?.fail)
            assertEquals("", form.rapid)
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
            assertEquals(VoiceResult("me he puesto 1", fail = VoiceFail.Alert, language = VoiceLanguage.Spanish), v.result)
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
            val v = voice(VoiceChoice(VoiceLanguage.Catalan, VoiceHears.Service))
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

    @Test fun changedByHandWhatWasSaidOfTheSentenceIsOver() =
        runTest {
            val v = voice()
            say(v, "100 gramos de pasta y 6 de rápida")
            v.typed()
            assertEquals(
                Why.FoodWeight,
                v.result
                    ?.said
                    ?.unclear
                    ?.why,
            )
            form.carbs = "60"
            v.typed()
            assertNull(v.result)
            assertEquals(listOf("6", "60"), listOf(form.rapid, form.carbs))
        }

    @Test fun onlyWhoHeardItIsNamed() =
        runTest {
            val v = voice()
            v.tap()
            runCurrent()
            ears.hear(Heard.Failed(VoiceFail.NoConnection))
            runCurrent()
            assertNull(v.result!!.service)
            v.chosen(VoiceChoice(VoiceLanguage.Catalan, VoiceHears.Service))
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
