// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.QuickSide
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetWord
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.designsystem.form.Moment
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.graph.PumpCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs

/** Her sets, as the dialog reads them ([SetChoice]). */
internal val EXTENDED = MySet("minimed-extended", 7)
internal val QUICK = MySet("minimed-quick-set", 3)
internal val BLUE = MySet("own-1a2b3c4d", 4, "The blue one", "pod")
internal val NO_SET = SetChoice(emptyList(), null)
internal val ONE_SET = SetChoice(listOf(EXTENDED), EXTENDED.id)
internal val TWO_SETS = SetChoice(listOf(QUICK, EXTENDED), EXTENDED.id)

/** The card's badge for a set with [days] left. */
internal fun setPart(
    days: Int,
    look: SiteLook = SiteLook.Set,
) = PumpCard.Part(PartKind.Site, look = look, days = days)

/**
 * The quick actions dialog of a pump user (#315): *Treatment* | *Set* where the title was, each side with the dialog to
 * itself, its own fields and time; the pen user's dialog has neither. Synthetic data.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = TestTreatmentsApp::class)
class QuickActionsTest {
    @get:Rule val compose = createComposeRule()

    /** Wednesday. */
    private val now = Instant.parse("2026-12-16T11:54:00Z")
    private val treatment = TreatmentFormState()
    private var set by mutableStateOf(TreatmentFormState.set())
    private var side by mutableStateOf(QuickSide.Treatment)
    private val saved = mutableListOf<Pair<NewEntry, Instant?>>()
    private val calls = mutableListOf<String>()

    /** This phone has her list: the + after the cards. */
    private var adds = true

    @Before fun setUp() = Locale.setDefault(Locale.US)

    private fun show(
        width: Dp = 379.dp,
        sets: SetChoice = ONE_SET,
        part: PumpCard.Part? = setPart(2),
        word: SetWord = SetWord.Set,
        pump: Boolean = true,
        reservoir: Instant? = null,
        lock: LockInfo? = null,
        fontScale: Float = 1f,
        height: Dp? = null,
    ) {
        compose.setContent {
            set.sets = sets
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                SukraraTheme(dark = false, dynamic = false) {
                    Box(Modifier.width(width).let { if (height != null) it.height(height) else it }) {
                        TreatmentDialogContent(
                            form = treatment,
                            focus = TreatmentKind.Carbs,
                            zone = ZoneOffset.UTC,
                            now = { now },
                            onSave = { list, at -> list.forEach { saved += it to at } },
                            onCancel = { calls += "cancel" },
                            onOpenApp = if (lock == null) ({ calls += "open" }) else null,
                            lock = lock,
                            onDelete = if (side == QuickSide.Set && set.storedSet != null) ({ calls += "delete" }) else null,
                            quick = if (pump) QuickActions(side, { side = it }, set, word, part) else null,
                            setRow =
                                SetRowContext(
                                    reservoir = reservoir,
                                    onAddSet =
                                        (
                                            {
                                                calls += "add"
                                                Unit
                                            }
                                        ).takeIf { adds },
                                ),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun box(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun Float.dp() = with(compose.density) { toDp() }

    private fun toSet() {
        compose.onNodeWithTag("quick-set").performClick()
        compose.waitForIdle()
    }

    private val title = { SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle) }

    @Test fun aPenUserSeesNoSwitch() {
        show(pump = false)
        compose.onNodeWithTag("quick-switch").assertDoesNotExist()
        compose.onNodeWithText("Add treatment").assertExists()
        compose.onNode(title()).assertDoesNotExist()
    }

    /** The same form as a pen user's, at its height; the switch has the title's place. */
    @Test fun theSidesTakeThePenUsersHeight() {
        show(pump = true)
        compose.onNodeWithText("Add treatment").assertDoesNotExist()
        compose.onNodeWithText("Rapid").assertExists()
        compose.onNodeWithText("Long").assertExists()
        assertEquals(308f, box("treatment-dialog").height.dp().value, 1f)
        val chip = box("treatment-when")
        assertTrue(abs(chip.center.y - box("quick-switch").center.y) < 2f)
        toSet()
        assertEquals("Set is as tall", 308f, box("treatment-dialog").height.dp().value, 1f)
        compose.onNodeWithTag("treatment-rapid").assertDoesNotExist()
    }

    @Test fun talkBackHearsTheSidesInFull() {
        show(part = setPart(0))
        compose.onNodeWithTag("quick-treatment").assertIsOn()
        compose.onNodeWithContentDescription("Set change, due today").assertIsOff()
        assertEquals("Add treatment", compose.onNode(title()).fetchSemanticsNode().config[SemanticsProperties.PaneTitle])
        toSet()
        compose.onNodeWithContentDescription("Set change, due today").assertIsOn()
        assertEquals("Set change", compose.onNode(title()).fetchSemanticsNode().config[SemanticsProperties.PaneTitle])
    }

    @Test fun aPodIsCalledAPod() {
        show(part = setPart(-1, SiteLook.Pod), word = SetWord.Pod)
        compose.onNodeWithText("Pod").assertExists()
        compose.onNodeWithContentDescription("Pod change, 1 day late").assertExists()
    }

    /** One set: its name and the next change, nothing to choose; *Save* is ready and records it with its days. */
    @Test fun oneSetSaves() {
        show()
        toSet()
        compose.onNodeWithTag("treatment-set").assertTextContains("Extended")
        compose.onNodeWithText("Next change Wed 23 Dec").assertExists()
        compose.onNodeWithTag("treatment-set").performClick()
        compose.onNodeWithTag("set-cards").assertDoesNotExist()
        compose.onNodeWithTag("treatment-note").performTextInput("left arm")
        compose.onNodeWithTag("treatment-save").assertIsEnabled().performClick()
        assertEquals(NewEntry(TreatmentKind.SiteChange, 0.0, "left arm", SiteSet(EXTENDED.id, 7)) to null, saved.single())
    }

    private fun card(name: String) = compose.onNode(hasText(name) and hasAnyAncestor(hasTestTag("set-cards")))

    /** Several: a tap turns the box into the cards, the one used last chosen; picking one folds them, and the day follows. */
    @Test fun anotherSetIsPicked() {
        show(sets = TWO_SETS)
        toSet()
        compose.onNodeWithTag("treatment-set").assertTextContains("Extended").performClick()
        compose.onNodeWithTag("treatment-set").assertDoesNotExist()
        card("Extended").assertIsSelected().assertTextContains("7 days")
        card("Quick-set").assertTextContains("3 days").performClick()
        compose.onNodeWithTag("set-cards").assertDoesNotExist()
        compose.onNodeWithText("Next change Sat 19 Dec").assertExists()
        compose.onNodeWithTag("treatment-save").performClick()
        assertEquals(SiteSet(QUICK.id, 3), saved.single().first.site)
        // the chosen one folds them too
        compose.onNodeWithTag("treatment-set").performClick()
        card("Quick-set").assertIsSelected().performClick()
        compose.onNodeWithTag("treatment-set").assertTextContains("Quick-set").performClick()
        compose.onNodeWithContentDescription("Add infusion set").performClick()
        assertEquals(listOf("add"), calls)
    }

    /** The cards, the time and the note: one is open at a time. */
    @Test fun oneThingIsOpenAtATime() {
        show(sets = TWO_SETS)
        toSet()
        compose.onNodeWithTag("treatment-set").performClick()
        compose.onNodeWithTag("treatment-when").performClick()
        compose.onNodeWithTag("set-cards").assertDoesNotExist()
        compose.onNodeWithTag("treatment-time").assertExists()
        compose.onNodeWithTag("treatment-set").performClick()
        compose.onNodeWithTag("treatment-time").assertDoesNotExist()
        compose.onNodeWithTag("set-cards").assertExists()
        compose.onNodeWithTag("treatment-note").performClick()
        compose.onNodeWithTag("set-cards").assertDoesNotExist()
        assertTrue("nothing was chosen", !set.touched)
    }

    /** A custom set keeps its name, its days and its drawing, whatever is chosen. */
    @Test fun aCustomSetByItsName() {
        show(sets = SetChoice(listOf(BLUE, EXTENDED), BLUE.id))
        toSet()
        compose.onNodeWithTag("treatment-set").assertTextContains("The blue one")
        compose.onNodeWithText("Next change Sun 20 Dec").assertExists()
        compose.onNodeWithTag("treatment-set").performClick()
        card("The blue one").assertIsSelected().assertTextContains("4 days")
        card("The blue one").performClick()
        compose.onNodeWithTag("treatment-save").performClick()
        assertEquals(SiteSet(BLUE.id, 4), saved.single().first.site)
    }

    /** Where her list isn't (a follower's phone) there is no +, and with no set known only the plain box. */
    @Test fun withoutHerListNothingIsAdded() {
        adds = false
        show(sets = TWO_SETS)
        toSet()
        compose.onNodeWithTag("treatment-set").performClick()
        compose.onNodeWithTag("set-add").assertDoesNotExist()
    }

    @Test fun withoutHerListNorASet() {
        adds = false
        show(sets = NO_SET, part = null)
        toSet()
        compose.onNodeWithTag("set-add").assertDoesNotExist()
        compose.onNodeWithTag("treatment-set").assertTextContains("Infusion set")
        compose.onNodeWithTag("treatment-save").assertIsEnabled()
    }

    /** No set added: no number, the way to add one, and the change still saves (without a set or days). */
    @Test fun noSetAddedStillSaves() {
        show(sets = NO_SET, part = null)
        compose.onNodeWithContentDescription("Set change").assertExists()
        toSet()
        compose.onNodeWithTag("set-add").performClick()
        assertEquals(listOf("add"), calls)
        compose.onNodeWithTag("treatment-set-line").assertDoesNotExist()
        compose.onNodeWithTag("treatment-save").performClick()
        assertEquals(SiteSet(null, null), saved.single().first.site)
    }

    /** Correcting a change whose set left her list: its card stays, with the days it was logged with. */
    @Test fun aSetNoLongerOnHerListKeepsItsCard() {
        val at = now.minusSeconds(3600)
        val t =
            Treatment("a", TreatmentKind.SiteChange, 0.0, at, "", at, origin = TreatmentOrigin.Phone, site = SiteSet("minimed-sure-t", 5))
        set = TreatmentFormState.editing(t, Locale.US, ZoneOffset.UTC)
        show(sets = ONE_SET)
        toSet()
        compose.onNodeWithTag("treatment-set").assertTextContains("Sure-T").performClick()
        card("Sure-T").assertIsSelected().assertTextContains("5 days")
        card("Extended").performClick()
        assertEquals(SiteSet(EXTENDED.id, 7), set.set)
    }

    /** A change logged under 6 h ago: corrected here, never a second one; *Delete* where *Open Sukrara* was. */
    @Test fun theChangeJustLoggedIsCorrected() {
        val at = now.minusSeconds(3600)
        val t = Treatment("a", TreatmentKind.SiteChange, 0.0, at, "", at, origin = TreatmentOrigin.Phone, site = SiteSet(EXTENDED.id, 7))
        set = TreatmentFormState.editing(t, Locale.US, ZoneOffset.UTC)
        show(sets = TWO_SETS, part = setPart(7))
        compose.onNodeWithText("Open Sukrara").assertExists()
        toSet()
        compose.onNodeWithText("Logged", substring = true).assertExists()
        compose.onNodeWithText("· next Wed 23 Dec", substring = true).assertExists()
        compose.onNodeWithText("Open Sukrara").assertExists()
        compose.onNodeWithTag("treatment-save").assertIsNotEnabled()
        compose.onNodeWithTag("treatment-set").performClick()
        card("Quick-set").performClick()
        compose.onNodeWithTag("treatment-save").assertIsEnabled().performClick()
        assertEquals(SiteSet(QUICK.id, 3) to at, saved.single().let { it.first.site to it.second })
        compose.onNodeWithTag("treatment-delete").performClick()
        assertEquals(listOf("delete"), calls)
    }

    /** Over the lock screen *Unlock* keeps its place: a touch in a pocket never deletes. */
    @Test fun overTheLockScreenNothingDeletes() {
        val t = Treatment("a", TreatmentKind.SiteChange, 0.0, now, "", now, origin = TreatmentOrigin.Phone, site = SiteSet(EXTENDED.id, 7))
        set = TreatmentFormState.editing(t, Locale.US, ZoneOffset.UTC)
        side = QuickSide.Set
        show(lock = LockInfo(7, onUnlock = { calls += "unlock" }))
        compose.onNodeWithTag("treatment-delete").assertDoesNotExist()
        compose.onNodeWithTag("treatment-unlock").performClick()
        assertEquals(listOf("unlock"), calls)
    }

    /** A new reservoir's time, said under the set until another time is picked. */
    @Test fun withTheNewReservoir() {
        val refill = now.minusSeconds(1320)
        set = TreatmentFormState.set(Moment.of(refill, ZoneOffset.UTC))
        side = QuickSide.Set
        show(reservoir = refill)
        compose.onNodeWithText("With the new reservoir · next Wed 23 Dec").assertExists()
        compose.onNodeWithText("22 min ago").assertExists()
        assertTrue("its time alone isn't something she typed", !set.touched)
        compose.runOnIdle { set.moment = Moment.Now }
        compose.onNodeWithText("Next change Wed 23 Dec").assertExists()
        compose.onNodeWithText("Now").assertExists()
    }

    /** Each side keeps what was typed and its own time. */
    @Test fun theSidesKeepTheirOwn() {
        show()
        compose.onNodeWithTag("treatment-carbs").performTextInput("15")
        compose.runOnIdle { treatment.moment = Moment.Ago(16) }
        compose.onNodeWithText("16 min ago").assertExists()
        toSet()
        compose.onNodeWithText("Now").assertExists()
        compose.onNodeWithTag("treatment-note").performTextInput("belly")
        compose.onNodeWithTag("quick-treatment").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("16 min ago").assertExists()
        compose.onNodeWithTag("treatment-carbs").assertTextContains("15")
        compose.onNode(hasText("belly")).assertDoesNotExist()
        compose.onNodeWithTag("treatment-save").performClick()
        assertEquals(listOf(TreatmentKind.Carbs), saved.map { it.first.kind })
        toSet()
        compose.onNodeWithTag("treatment-note").assertTextContains("belly")
    }

    /** The set's time is its own: the treatment's stays where it was. */
    @Test fun theSetHasItsOwnWhen() {
        show()
        toSet()
        compose.onNodeWithTag("treatment-when").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("30 minutes ago").performClick()
        compose.waitForIdle()
        assertEquals(Moment.Ago(30), set.moment)
        assertEquals(Moment.Now, treatment.moment)
        compose.onNodeWithText("30 min ago").assertExists()
    }

    /** The fields scroll between the title and the buttons: both stay in sight however little room there is. */
    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun theButtonsStayInSight() {
        // a note longer than the room left over the number pad of a 360 × 640 phone
        treatment.carbs = "15"
        treatment.note = "a long walk after dinner, then a snack because it was going down quickly again"
        show(width = 328.dp, height = 296.dp)
        val dialog = box("treatment-dialog")
        assertTrue("$dialog fits", dialog.height.dp() <= 297.dp)

        fun fixed() = listOf(box("quick-switch"), box("treatment-save"))
        val before = fixed()
        assertTrue("Save inside the dialog", before[1].bottom <= dialog.bottom)
        compose.onNodeWithTag("treatment-note").performScrollTo()
        assertEquals("title and buttons stay", before, fixed())
    }

    /** Where not one field would fit between them, everything scrolls together: nothing is out of reach. */
    @Test
    @Config(qualifiers = "w640dp-h360dp-land-xxhdpi")
    fun withHardlyAnyRoomEverythingScrolls() {
        show(width = 500.dp, height = 140.dp)
        compose.onNodeWithTag("treatment-carbs").performScrollTo()
        compose.onNodeWithTag("treatment-save").performScrollTo()
        assertTrue(box("treatment-save").bottom <= box("treatment-dialog").bottom + 1f)
    }

    @Test
    @Config(qualifiers = "+es-w360dp-h640dp")
    fun spanishOnASmallPhone() {
        show(width = 328.dp, part = setPart(-1))
        val line = box("quick-switch")
        val chip = box("treatment-when")
        assertTrue("$chip beside $line", abs(chip.center.y - line.center.y) < 2f && chip.left >= line.right)
        assertTrue("nothing past the edge", chip.right <= box("treatment-dialog").right)
        // a longer time takes a line of its own, at the end
        compose.runOnIdle { treatment.moment = Moment.Ago(16) }
        compose.waitForIdle()
        val below = box("treatment-when")
        assertTrue("$below under $line", below.top >= box("quick-switch").bottom - 1f)
        compose.onNodeWithText("Equipo").assertExists()
    }

    /** With the largest text the switch fills its line and the chip has its own. */
    @Test fun theLargestText() {
        show(fontScale = 2f)
        // the switch and the time share the line or stand under each other, never over, inside the 331 dp there are
        val sw = box("quick-switch")
        val chip = box("treatment-when")
        assertTrue("$sw $chip", chip.top >= sw.bottom - 1f || chip.left >= sw.right)
        assertTrue("$sw $chip", (maxOf(sw.right, chip.right) - sw.left).dp().value <= 332f)
        toSet()
        compose.onNodeWithTag("treatment-save").assertIsEnabled()
    }

    @Test fun howTheSwitchAndTheChipShareTheLine() {
        // a 280 dp line: the switch's words 150, its badge 40 or 22 without the icon, the chip's arrow 20
        fun fit(
            chip: Int,
            words: Int = 150,
            large: Boolean = false,
        ) = QuickFit.of(280.dp, chip.dp, 20.dp, words.dp, 40.dp, 22.dp, large)
        assertEquals(QuickFit(line = true, mark = true), fit(chip = 70))
        assertEquals(QuickFit(line = true, mark = false), fit(chip = 80))
        assertEquals(QuickFit(line = true, mark = false, arrow = false), fit(chip = 100))
        assertEquals(QuickFit(line = false, mark = false), fit(chip = 120))
        assertEquals(QuickFit(line = false, mark = false, wide = true), fit(chip = 120, words = 240, large = true))
        assertEquals(QuickFit(line = false, mark = false, badge = false, wide = true), fit(chip = 120, words = 270))
    }
}
