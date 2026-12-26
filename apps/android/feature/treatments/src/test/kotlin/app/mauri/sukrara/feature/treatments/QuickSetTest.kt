// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.Manifest
import android.content.Intent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.KindFacts
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.PenNearEntry
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpGlucose
import app.mauri.sukrara.core.model.pump.PumpPerson
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.model.pump.QuickSide
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.designsystem.form.Moment
import app.mauri.sukrara.graph.GraphSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The quick actions dialog over the log, for a pump user (#315): which side it opens on, a set change saved, undone,
 * corrected and deleted, the two sides saved one after the other, and what the lock screen's countdown keeps.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = TestTreatmentsApp::class)
class QuickSetTest {
    private val app = ApplicationProvider.getApplicationContext<TestTreatmentsApp>()
    private val now get() = app.treatments.clock.now()

    @get:Rule val compose = createEmptyComposeRule()

    private fun pump(
        id: String,
        rank: PumpRank,
        model: String = "minimed_780g",
    ) = PumpState(
        source = PumpSourceInfo(id, model, PumpAlgorithm.Pump, PumpCaps(true, true, true, false, false, true), rank, 300, 0),
        boluses = listOf(PumpBolusDetail("b", now.minusSeconds(300).epochSecond, treatment = "t", delivered = 3.0)),
    )

    @Before fun aPumpIsLinked() {
        app.glucose.value = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor)
        app.pump.value = pump("synthetic", PumpRank.Pump)
        runBlocking { MySetsSetting.update(app.settings) { listOf(QUICK) } }
    }

    /** What the hub gives for [own] beside the glucose shown now: its own rule ([PumpPerson]), not the test's. */
    private fun attached(own: PumpState) {
        val spec = app.glucose.value.spec!!
        app.pump.value = own.takeIf { PumpPerson.shows(it.source!!.id, PumpGlucose(spec.person, spec.kind)) } ?: PumpState.None
    }

    /** This phone follows someone who lets it add treatments. */
    private fun following() {
        app.glucose.value = GlucoseState.Initial.copy(spec = SourceSpec.TheirSukrara)
        app.writer.value = TreatmentWriter("ana", throughOutbox = true)
    }

    private fun open(
        source: QuickSource = QuickSource.Widget,
        extras: Intent.() -> Unit = {},
        test: (ActivityScenario<QuickTreatmentActivity>) -> Unit,
    ) = ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, source).apply(extras)).use {
        compose.waitForIdle()
        test(it)
    }

    private fun side(scenario: ActivityScenario<QuickTreatmentActivity>): QuickSide {
        var s = QuickSide.Treatment
        scenario.onActivity { s = it.side }
        return s
    }

    private fun opensOn(
        source: QuickSource = QuickSource.Widget,
        extras: Intent.() -> Unit = {},
    ): QuickSide {
        var s = QuickSide.Treatment
        open(source, extras) { s = side(it) }
        return s
    }

    /** What the log shows, newest version of each. */
    private fun log(): List<Treatment> =
        runBlocking { app.repo.changedSince(Instant.EPOCH) }
            .map { it.treatment }
            .filter { !it.deleted }
            .sortedBy { it.kind }

    private fun logged(
        at: Instant = now.minusSeconds(3600),
        type: String = QUICK.id,
    ): Treatment =
        runBlocking {
            app.treatments.log
                .add(
                    listOf(NewEntry(TreatmentKind.SiteChange, 0.0, "", SiteSet(type, 3))),
                    at,
                ).single()
        }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    @Test fun itOpensOnTreatmentInCarbs() =
        open {
            compose.onNodeWithTag("quick-treatment").assertIsOn()
            compose.onNodeWithTag("treatment-carbs").assertIsFocused()
        }

    @Test fun aNewReservoirOpensItOnSet() {
        app.refill = now.minusSeconds(1320).epochSecond
        open {
            compose.onNodeWithTag("quick-set").assertIsOn()
            compose.onNodeWithText("With the new reservoir", substring = true).assertExists()
            tap("treatment-save")
            assertEquals(now.minusSeconds(1320), log().single().at)
        }
    }

    /** Only evidence opens *Set*, and nothing comes before a low, an alert or a treatment she asked for. */
    @Test fun whatKeepsItOnTreatment() {
        app.refill = now.minusSeconds(1320).epochSecond
        assertEquals(QuickSide.Set, opensOn(QuickSource.Notification))
        assertEquals(QuickSide.Set, opensOn(QuickSource.Tile))
        assertEquals(QuickSide.Set, opensOn(QuickSource.Home) { putExtra(NavTargets.EXTRA_FROM_APP, true) })
        assertEquals("Eat carbs", QuickSide.Treatment, opensOn { putExtra(NavTargets.EXTRA_TREATMENT, true) })
        assertEquals("an alert's Treatment", QuickSide.Treatment, opensOn { putExtra(NavTargets.EXTRA_ALERT_KIND, "high") })
        assertEquals("after a pen read", QuickSide.Treatment, opensOn { putExtra(NavTargets.EXTRA_AT, now.toEpochMilli()) })
        assertEquals("the kept draft's notification", QuickSide.Treatment, opensOn(QuickSource.Draft))
        app.facts = KindFacts(62, 70.0, emptySet())
        assertEquals("low", QuickSide.Treatment, opensOn())
        app.facts = KindFacts(250, 70.0, setOf("high"))
        assertEquals("an alert rings", QuickSide.Treatment, opensOn())
        app.facts = KindFacts.NONE
        app.treatments.keepDraft(TreatmentDraft.of(TreatmentFormState(carbs = "15"), now, ZoneOffset.UTC)!!, "15g carbs")
        assertEquals("a draft is offered", QuickSide.Treatment, opensOn())
        app.treatments.dropDraft()
        app.refill = now.minus(Duration.ofHours(12)).epochSecond
        assertEquals("12 h later", QuickSide.Treatment, opensOn())
        // a set due or late says so on its badge, nothing more
        app.refill = null
        logged(now.minus(Duration.ofDays(5)))
        assertEquals("late", QuickSide.Treatment, opensOn())
    }

    @Test fun aSetChangeSavedAndUndone() =
        open { scenario ->
            tap("quick-set")
            compose.onNodeWithTag("treatment-set").assertTextContains("Quick-set")
            tap("treatment-save")
            assertEquals(SiteSet(QUICK.id, 3), log().single().site)
            compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag("treatment-saved").assertExists() }.isSuccess }
            compose.onNodeWithText("Set changed", substring = true).assertExists()
            compose.onNodeWithText("· Quick-set, 3 days", substring = true).assertExists()
            compose.onNodeWithText("Undo").performClick()
            compose.onNodeWithText("Undone").assertExists()
            assertTrue(log().isEmpty())
            assertFalse(side(scenario) == QuickSide.Treatment)
        }

    /** Logged under 6 h ago: the same entry corrected, never a second one. */
    @Test fun theChangeJustLoggedIsCorrected() {
        val t = logged()
        open {
            tap("quick-set")
            compose.onNodeWithText("Logged", substring = true).assertExists()
            compose.onNodeWithTag("treatment-note").performTextInput("left arm")
            tap("treatment-save")
            val now = log().single()
            assertEquals(t.id to "left arm", now.id to now.note)
            assertEquals("its time stays", t.at, now.at)
            assertEquals("its set too", t.site, now.site)
        }
    }

    @Test fun theChangeJustLoggedIsDeletedAndBroughtBack() {
        val t = logged()
        open {
            tap("quick-set")
            compose.onNodeWithText("Open Sukrara").assertExists()
            tap("treatment-delete")
            assertTrue(log().isEmpty())
            compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag("treatment-saved").assertExists() }.isSuccess }
            compose.onNodeWithText("Undo").performClick()
            assertEquals(t.id, log().single().id)
        }
    }

    /**
     * The phone can't store it (no room): it says so, never *Set changed*, the badge keeps counting from the old set, and
     * what she chose is still there to save once there is room.
     */
    @Test fun aSetChangeThatCantBeStoredStaysToSaveAgain() =
        open { scenario ->
            tap("quick-set")
            compose.onNodeWithTag("treatment-note").performTextInput("left arm")
            app.full = true
            tap("treatment-save")
            compose.onNodeWithText("Set change not saved. Try again.").assertExists()
            compose.onNodeWithText("Set changed", substring = true).assertDoesNotExist()
            compose.onNodeWithTag("treatment-note").assertTextContains("left arm")
            assertEquals(QuickSide.Set, side(scenario))
            assertTrue(log().isEmpty())
            assertNull(
                "no badge for a set that isn't logged",
                app.treatments.sets.now.value!!
                    .part(now),
            )
            app.full = false
            tap("treatment-save")
            assertEquals("left arm", log().single().note)
            compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag("treatment-saved").assertExists() }.isSuccess }
            compose.onNodeWithText("Set changed", substring = true).assertExists()
        }

    /** Correcting and deleting the change just logged the same: it stays as it was until the phone stores it. */
    @Test fun aCorrectionThatCantBeStoredChangesNothing() {
        val t = logged()
        open {
            tap("quick-set")
            compose.onNodeWithTag("treatment-note").performTextInput("belly")
            app.full = true
            tap("treatment-save")
            compose.onNodeWithText("Set change not saved. Try again.").assertExists()
            tap("treatment-delete")
            compose.onNodeWithText("Set change not deleted. Try again.").assertExists()
            assertEquals(t, log().single())
            app.full = false
            tap("treatment-save")
            assertEquals("belly", log().single().note)
        }
    }

    /** #324: an entry opened from a list. Refused, the sheet says so and keeps what was typed; nothing says *Changed*. */
    @Test fun anEditThatCantBeStoredStaysToSaveAgain() {
        val t = carbs()
        open(QuickSource.Home, { putExtra(NavTargets.EXTRA_TREATMENT_ID, t.id) }) {
            compose.onNodeWithTag("treatment-note").performTextInput("pizza")
            app.full = true
            tap("treatment-save")
            compose.onNodeWithText("Treatment not saved. Try again.").assertExists()
            compose.onNodeWithText("Changed", substring = true).assertDoesNotExist()
            compose.onNodeWithTag("treatment-note").assertTextContains("pizza")
            assertEquals(t, log().single())
            app.full = false
            tap("treatment-save")
            assertEquals("pizza", log().single().note)
            compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag("treatment-saved").assertExists() }.isSuccess }
            compose.onNodeWithText("Changed", substring = true).assertExists()
        }
    }

    /** The same for *Delete*, and for *Undo* on its snackbar: said as done only once it is stored. */
    @Test fun aDeleteOrUndoThatCantBeStoredIsSaid() {
        val t = carbs()
        open(QuickSource.Home, { putExtra(NavTargets.EXTRA_TREATMENT_ID, t.id) }) {
            app.full = true
            tap("treatment-delete")
            compose.onNodeWithText("Treatment not deleted. Try again.").assertExists()
            assertEquals(t, log().single())
            app.full = false
            tap("treatment-delete")
            assertTrue(log().isEmpty())
            compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag("treatment-saved").assertExists() }.isSuccess }
            app.full = true
            compose.onNodeWithText("Undo").performClick()
            compose.onNodeWithText("Not undone. Try again.").assertExists()
            assertTrue(log().isEmpty())
            app.full = false
            compose.onNodeWithText("Undo").performClick()
            compose.onNodeWithText("Undone").assertExists()
            assertEquals(t.id, log().single().id)
        }
    }

    private fun carbs(): Treatment =
        runBlocking {
            app.treatments.log
                .add(listOf(NewEntry(TreatmentKind.Carbs, 30.0, "")), now.minusSeconds(600))
                .single()
        }

    /** A treatment typed beside it is offered again as any other (*Treatment not saved*), on *Treatment*. */
    @Test fun aTreatmentThatCantBeStoredIsOfferedAgain() {
        app.refill = now.minusSeconds(600).epochSecond
        open(extras = { putExtra(NavTargets.EXTRA_TREATMENT, true) }) {
            compose.onNodeWithTag("treatment-carbs").performTextInput("15")
            app.full = true
            tap("treatment-save")
        }
        app.full = false
        open {
            compose.onNodeWithTag("quick-treatment").assertIsOn()
            compose.onNodeWithTag("treatment-carbs").assertTextContains("15")
        }
    }

    /** The set stored, then the carbs refused: only the carbs are offered again, and the set shows as logged. */
    @Test fun theSetStoredNeverComesBackAsUnsaved() {
        open {
            compose.onNodeWithTag("treatment-carbs").performTextInput("15")
            tap("quick-set")
            tap("treatment-save")
            app.full = true
            tap("treatment-save")
        }
        app.full = false
        assertEquals(listOf(TreatmentKind.SiteChange), log().map { it.kind })
        val draft = runBlocking { app.treatments.draft() }!!
        assertEquals("15" to "", draft.carbs to draft.note)
        open {
            compose.onNodeWithTag("treatment-carbs").assertTextContains("15")
            tap("quick-set")
            compose.onNodeWithText("Logged", substring = true).assertExists()
            tap("quick-treatment")
            tap("treatment-save")
        }
        assertEquals(1, log().count { it.kind == TreatmentKind.SiteChange })
        assertEquals(1, log().count { it.kind == TreatmentKind.Carbs })
    }

    /** The carbs stored, then the set refused: it stays in the dialog, and the carbs aren't offered again. */
    @Test fun theTreatmentStoredNeverComesBackAsUnsaved() =
        open { scenario ->
            tap("quick-set")
            compose.onNodeWithTag("treatment-note").performTextInput("belly")
            tap("quick-treatment")
            compose.onNodeWithTag("treatment-carbs").performTextInput("15")
            tap("treatment-save")
            app.full = true
            tap("treatment-save")
            compose.onNodeWithText("Set change not saved. Try again.").assertExists()
            assertEquals(QuickSide.Set, side(scenario))
            assertNull(runBlocking { app.treatments.draft() })
            app.full = false
            tap("treatment-save")
            assertEquals(setOf(TreatmentKind.Carbs, TreatmentKind.SiteChange), log().map { it.kind }.toSet())
            assertEquals(2, log().size)
        }

    /**
     * She chose a pump and no pump data shows (none linked, or an EasyView account's, which shows beside nobody's glucose
     * until somebody says whose it is): her own word is enough for *Set*, not for the cursor (no boluses come in by themselves).
     */
    @Test fun herOwnWordIsEnoughForTheSet() {
        attached(pump("medtrum", PumpRank.Online, "medtrum_nano"))
        assertNull(app.pump.value.source)
        runBlocking { GraphSettings.choosePump(app.settings, PumpSystem.Medtrum) }
        open {
            compose.onNodeWithTag("treatment-rapid").assertIsFocused()
            tap("quick-set")
            tap("treatment-save")
            assertEquals(TreatmentKind.SiteChange, log().single().kind)
        }
    }

    private fun sets(vararg sets: MySet) = runBlocking { MySetsSetting.update(app.settings) { sets.toList() } }

    /** The + opens Settings' list over the dialog, which stays; back from it, the set that is new is the chosen one. */
    @Test fun aSetAddedFromHereIsChosen() {
        sets(QUICK, EXTENDED)
        open { scenario ->
            tap("quick-set")
            tap("treatment-set")
            tap("set-add")
            assertEquals(
                NavTargets.ADD_SET_ACTIVITY,
                Shadows
                    .shadowOf(app)
                    .nextStartedActivity.component
                    ?.className,
            )
            scenario.onActivity { assertFalse("the dialog waits under it", it.isFinishing) }
            sets(QUICK, EXTENDED, BLUE)
            compose.waitForIdle()
            compose.onNode(hasText("The blue one") and hasAnyAncestor(hasTestTag("set-cards"))).assertIsSelected()
            // taken out again there: the one used last is back
            sets(QUICK, EXTENDED)
            compose.waitForIdle()
            compose.onNode(hasText("Quick-set") and hasAnyAncestor(hasTestTag("set-cards"))).assertIsSelected()
            sets(QUICK, EXTENDED, BLUE)
            compose.waitForIdle()
            tap("treatment-save")
            assertEquals(SiteSet(BLUE.id, 4), log().single().site)
        }
    }

    /** The first set, from the card that says what it is good for. */
    @Test fun theFirstSetAddedFromHere() {
        sets()
        open {
            tap("quick-set")
            tap("set-add")
            sets(EXTENDED)
            compose.waitForIdle()
            compose.onNodeWithTag("treatment-set").assertTextContains("Extended")
            tap("treatment-save")
            assertEquals(SiteSet(EXTENDED.id, 7), log().single().site)
        }
    }

    /** 6 h later it is a new change again. */
    @Test fun anOlderChangeStays() {
        runBlocking {
            val old = logged(now.minus(Duration.ofHours(30)))
            // written then, not now
            app.repo.replace(app.repo.get(old.id)!!.let { it.copy(treatment = it.treatment.copy(modifiedAt = old.at)) })
        }
        open {
            tap("quick-set")
            compose.onNodeWithText("Next change", substring = true).assertExists()
            tap("treatment-save")
            assertEquals(2, log().size)
        }
    }

    /** *Save* saves the side shown; the other one, still holding something, shows instead of closing. */
    @Test fun oneSideAfterTheOther() =
        open { scenario ->
            compose.onNodeWithTag("treatment-carbs").performTextInput("15")
            tap("quick-set")
            tap("treatment-save")
            assertEquals(listOf(TreatmentKind.SiteChange), log().map { it.kind })
            assertEquals(QuickSide.Treatment, side(scenario))
            compose.onNodeWithTag("treatment-carbs").assertTextContains("15")
            tap("treatment-save")
            assertEquals(setOf(TreatmentKind.Carbs, TreatmentKind.SiteChange), log().map { it.kind }.toSet())
            compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag("treatment-saved").assertExists() }.isSuccess }
            compose.onNodeWithText("Saved: 15g carbs", substring = true).assertExists()
            compose.onNodeWithText("Set changed", substring = true).assertExists()
            compose.onNodeWithText("Undo").performClick()
            assertTrue("Undo takes back all it says", log().isEmpty())
        }

    /** A set picked but not saved is something still held; *Cancel* then says what was saved. */
    @Test fun theTreatmentFirst() =
        open { scenario ->
            tap("quick-set")
            compose.onNodeWithTag("treatment-note").performTextInput("belly")
            tap("quick-treatment")
            compose.onNodeWithTag("treatment-carbs").performTextInput("15")
            tap("treatment-save")
            assertEquals(QuickSide.Set, side(scenario))
            compose.onNodeWithTag("treatment-note").assertTextContains("belly")
            compose.onNodeWithText("Cancel").performClick()
            compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag("treatment-saved").assertExists() }.isSuccess }
            compose.onNodeWithText("Saved: 15g carbs").assertExists()
            assertEquals(listOf(TreatmentKind.Carbs), log().map { it.kind })
        }

    /** The treatment first, then the set: a side is empty once it is saved, so each is in the log once and the dialog goes. */
    @Test fun bothSidesAreSavedOnceEach() =
        open { scenario ->
            tap("quick-set")
            compose.onNodeWithTag("treatment-note").performTextInput("belly")
            tap("quick-treatment")
            compose.onNodeWithTag("treatment-carbs").performTextInput("15")
            tap("treatment-save")
            assertEquals(QuickSide.Set, side(scenario))
            scenario.onActivity { assertFalse("the treatment saved is no longer in the form", it.form.hasInput) }
            tap("treatment-save")
            compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag("treatment-saved").assertExists() }.isSuccess }
            assertEquals(listOf(TreatmentKind.Carbs, TreatmentKind.SiteChange), log().map { it.kind }.sortedBy { it.name })
        }

    /** The second tap of a double tap finds the first one's save going on, or an empty side: never the same treatment twice. */
    @Test fun aDoubleTapSavesTheTreatmentOnce() =
        open {
            compose.onNodeWithTag("treatment-carbs").performTextInput("15")
            compose.onNodeWithTag("treatment-save").performTouchInput { doubleClick() }
            compose.waitForIdle()
            assertEquals(listOf(TreatmentKind.Carbs), log().map { it.kind })
        }

    /**
     * *Never saved unseen* (#200), across the two sides: what was said on *Treatment* is shown again once the set is saved, and the
     * second of two quick taps on *Save* finds it there. It has to be seen again first.
     */
    @Test fun aSpokenAmountShownAgainIsNotSavedByTheSecondTap() {
        val ears = TestEars()
        QuickTreatmentActivity.ears = { ears }
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        app.treatments.keepVoice(VoiceChoice(VoiceLanguage.Spanish, VoiceHears.Phone))
        try {
            open { scenario ->
                tap("treatment-voice")
                compose.waitUntil(5_000) { ears.listened.isNotEmpty() }
                ears.say("15 gramos de hidratos")
                compose.waitUntil(5_000) { compose.onAllNodesWithTag("treatment-heard").fetchSemanticsNodes().isNotEmpty() }
                (app.treatments.clock as FakeClock).advance(Duration.ofSeconds(20))
                tap("quick-set")
                compose.onNodeWithTag("treatment-note").performTextInput("belly")
                tap("treatment-save")
                assertEquals(QuickSide.Treatment, side(scenario))
                tap("treatment-save")
                assertEquals(listOf(TreatmentKind.SiteChange), log().map { it.kind })
                (app.treatments.clock as FakeClock).advance(Duration.ofSeconds(1))
                tap("treatment-save")
                assertEquals(listOf(TreatmentKind.Carbs, TreatmentKind.SiteChange), log().map { it.kind }.sortedBy { it.name })
            }
        } finally {
            QuickTreatmentActivity.ears = ::PhoneEars
        }
    }

    @Test fun aRotationKeepsBothSides() =
        open { scenario ->
            compose.onNodeWithTag("treatment-carbs").performTextInput("15")
            tap("quick-set")
            compose.onNodeWithTag("treatment-note").performTextInput("belly")
            scenario.recreate()
            compose.waitForIdle()
            compose.onNodeWithTag("quick-set").assertIsOn()
            compose.onNodeWithTag("treatment-note").assertTextContains("belly")
            tap("quick-treatment")
            compose.onNodeWithTag("treatment-carbs").assertTextContains("15")
        }

    /** Back folds the time first, the next one closes: over another app, and in the app's sheet (a window of its own). */
    @Test fun backFoldsTheTimeFirst() {
        for (source in listOf(QuickSource.Widget, QuickSource.Home)) {
            open(source) { scenario ->
                tap("treatment-when")
                compose.onNodeWithTag("treatment-time").assertExists()
                Espresso.pressBack()
                compose.waitForIdle()
                compose.onNodeWithTag("treatment-time").assertDoesNotExist()
                compose.onNodeWithTag("treatment-dialog").assertExists()
                var dialog: QuickTreatmentActivity? = null
                scenario.onActivity { dialog = it }
                assertFalse("$source: folded only", dialog!!.isFinishing)
                Espresso.pressBackUnconditionally()
                compose.waitUntil("$source closes", 5_000) { dialog!!.isFinishing }
            }
        }
    }

    /** A set change logged days late, its time unfolded through a rotation. */
    @Test fun aSetChangeOfAnotherDay() =
        open { scenario ->
            tap("quick-set")
            tap("treatment-when")
            compose.onNode(hasText("Yesterday") and hasAnyAncestor(hasTestTag("moment-days"))).performClick()
            scenario.recreate()
            compose.waitForIdle()
            compose.onNodeWithTag("time-wheels").assertExists()
            val day = LocalDate.ofInstant(now, app.treatments.clock.zone).minusDays(4)
            scenario.onActivity { it.setForm.moment = Moment.At(day, 20 * 60 + 14) }
            compose.waitForIdle()
            tap("treatment-save")
            assertEquals(
                day.atTime(20, 14).atZone(app.treatments.clock.zone).toInstant(),
                log().single().at,
            )
        }

    /** The countdown keeps a typed treatment as a draft also from *Set*; a set change nobody saved is gone. */
    @Test fun theCountdownKeepsTheTreatmentOnly() {
        assertEquals("15", runOut(carbs = "15")?.carbs)
        app.treatments.dropDraft()
        assertNull(runOut(carbs = null))
        assertTrue("nothing is logged without Save", log().isEmpty())
    }

    private fun runOut(carbs: String?): TreatmentDraft? {
        val keyguard = Shadows.shadowOf(app.getSystemService(android.app.KeyguardManager::class.java))
        keyguard.setKeyguardLocked(true)
        compose.mainClock.autoAdvance = false

        fun settle() {
            repeat(40) { compose.mainClock.advanceTimeByFrame() }
            compose.waitForIdle()
        }
        try {
            ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Widget)).use {
                settle()
                carbs?.let { c -> compose.onNodeWithTag("treatment-carbs").performTextInput(c) }
                compose.onNodeWithTag("quick-set").performClick()
                settle()
                compose.onNodeWithTag("treatment-note").performTextInput("belly")
                ShadowSystemClock.advanceBy(Duration.ofSeconds(130))
                settle()
            }
        } finally {
            keyguard.setKeyguardLocked(false)
            compose.mainClock.autoAdvance = true
        }
        return runBlocking { app.treatments.draft() }
    }

    /**
     * Someone who follows a person and wears a pump of her own: a treatment here is the other person's, so her pump, and
     * her having chosen one, change nothing in it.
     */
    @Test fun aFollowersOwnPumpIsNotTheirs() {
        following()
        attached(pump("omnipod5", PumpRank.PhoneApp, "omnipod_5"))
        runBlocking { GraphSettings.choosePump(app.settings, PumpSystem.Omnipod5) }
        assertNull(app.treatments.sets.now.value)
        assertFalse(app.treatments.pumpLinked.value)
        assertTrue("they may take long-acting", runBlocking { app.treatments.usual() }.takesLong)
        val dose = listOf(NewEntry(TreatmentKind.RapidInsulin, 3.0))
        assertEquals("not a bolus of theirs", emptyList<Any>(), app.treatments.pumpDuplicates(dose, null))
        open {
            compose.onNodeWithTag("quick-switch").assertDoesNotExist()
            compose.onNodeWithText("Add treatment").assertExists()
            compose.onNodeWithTag("treatment-rapid").assertIsFocused()
        }
        // the same pump on her own glucose is hers
        app.glucose.value = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor)
        app.writer.value = TreatmentWriter(null, throughOutbox = false)
        assertFalse("a pump chosen, not linked yet", runBlocking { app.treatments.usual() }.takesLong)
        attached(pump("omnipod5", PumpRank.PhoneApp, "omnipod_5"))
        assertTrue(app.treatments.pumpLinked.value)
        assertFalse(runBlocking { app.treatments.usual() }.takesLong)
        open { compose.onNodeWithTag("quick-set").assertTextContains("Pod") }
    }

    /** #389: one question for what a pen logged and what the pump gave; *Log anyway* stores all that is typed, once. */
    @Test fun aPensDoseAndThePumpsBolusInOneQuestion() {
        val pen = PenNearEntry("pen-1", 2.0, now.minusSeconds(900).epochSecond)
        app.penLog = listOf(LoggedAlready(TreatmentKind.RapidInsulin, pen))
        open {
            compose.onNodeWithTag("treatment-rapid").performTextInput("4")
            compose.onNodeWithTag("treatment-carbs").performTextInput("45")
            tap("treatment-save")
            compose.onNodeWithText("Your pen logged 2u rapid insulin at", substring = true).assertExists()
            compose.onNodeWithText("Your pump gave 3u rapid insulin at", substring = true).assertExists()
            compose.onNodeWithText("Log anyway").performClick()
            compose.waitForIdle()
            val stored = runBlocking { app.repo.changedSince(Instant.EPOCH) }.map { it.treatment.kind to it.treatment.amount }
            assertEquals(2, stored.size)
            assertEquals(setOf(TreatmentKind.RapidInsulin to 4.0, TreatmentKind.Carbs to 45.0), stored.toSet())
        }
    }

    /** The wearer's pump, through what they share: the follower logs their set change, on its way to them. */
    @Test fun aFollowerLogsTheWearersSetChange() {
        following()
        attached(pump("sukrara", PumpRank.Sukrara))
        assertEquals(1, app.treatments.pumpDuplicates(listOf(NewEntry(TreatmentKind.RapidInsulin, 3.0)), null).size)
        open {
            compose.onNodeWithTag("treatment-carbs").assertIsFocused()
            tap("quick-set")
            tap("treatment-save")
            val stored = runBlocking { app.repo.changedSince(Instant.EPOCH) }.single()
            assertEquals(TreatmentKind.SiteChange to TreatmentDelivery.Pending, stored.treatment.kind to stored.delivery)
            compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag("treatment-saved").assertExists() }.isSuccess }
            compose.onNodeWithText("Will be sent to their phone", substring = true).assertExists()
        }
        // her own entry: hers to correct
        open {
            tap("quick-set")
            compose.onNodeWithText("Logged", substring = true).assertExists()
        }
    }

    /** A pump known only from the wearer's log (a set change in it), none shared; the follower's own still isn't theirs. */
    @Test fun aFollowerKnowsThePumpFromTheLog() {
        following()
        attached(pump("omnipod5", PumpRank.PhoneApp, "omnipod_5"))
        logged(now.minus(Duration.ofDays(2)))
        open {
            compose.onNodeWithTag("quick-set").assertTextContains("Set")
            compose.onNodeWithTag("treatment-rapid").assertIsFocused()
        }
    }

    /** A pen user's dialog is as it was. */
    @Test fun aPenUserHasNoSwitch() {
        app.pump.value = PumpState()
        app.refill = now.minusSeconds(600).epochSecond
        open {
            compose.onNodeWithTag("quick-switch").assertDoesNotExist()
            compose.onNodeWithText("Add treatment").assertExists()
            compose.onNodeWithTag("treatment-rapid").assertIsFocused()
        }
    }
}
