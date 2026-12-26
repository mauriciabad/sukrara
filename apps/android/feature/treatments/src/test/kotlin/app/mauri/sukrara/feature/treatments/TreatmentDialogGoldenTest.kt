// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.PenNearEntry
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.QuickSide
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetWord
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.designsystem.form.Moment
import app.mauri.sukrara.designsystem.sheet.SukraraSheet
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.graph.ClockText
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.TimeZone

/**
 * Goldens of the Add treatment dialog and its lock-screen version (#181: the owner's "huge step backwards" from the
 * PoC): the title with the *When* chip, the kind markers in the labels, the labels on the outline, the units, the
 * quiet line and the action row (*Open Sukrara* / *Unlock* at the start, the countdown ring on *Cancel*). Synthetic
 * entries; the dialog surface only. Drawn into build/goldens on every run (only this class: the
 * module's other screenshots are review galleries); `verifyGoldens` compares them with goldens/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = TestTreatmentsApp::class)
class TreatmentDialogGoldenTest {
    @get:Rule val compose = createComposeRule()

    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()
    private val now = Instant.parse("2026-06-15T12:30:00Z")

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
    }

    @After
    fun tearDown() {
        ClockText.hour24Source = null
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
    }

    private fun shot(
        name: String,
        dark: Boolean,
        form: TreatmentFormState,
        lock: LockInfo? = null,
        quick: QuickActions? = null,
        row: SetRowContext = SetRowContext(onAddSet = {}),
        open: Boolean = false,
        cards: Boolean = false,
    ) {
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) {
                Box(Modifier.width(411.dp)) {
                    TreatmentDialogContent(
                        form = form,
                        focus = TreatmentKind.RapidInsulin,
                        zone = ZoneOffset.UTC,
                        now = { now },
                        onSave = { _, _ -> },
                        onCancel = {},
                        onOpenApp = if (lock == null) ({}) else null,
                        lock = lock,
                        quiet = QuietRules(afterInsulinMin = 60, afterCarbsMin = 30),
                        onDelete = if (quick?.side == QuickSide.Set && quick.set.storedSet != null) ({}) else null,
                        quick = quick,
                        setRow = row,
                    )
                }
            }
        }
        compose.waitForIdle()
        if (open) compose.onNodeWithTag("treatment-when").performClick()
        if (cards) compose.onNodeWithTag("treatment-set").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("treatment-dialog").captureRoboImage("build/goldens/$name.png", roborazziOptions = GOLDEN)
    }

    private fun filled() =
        TreatmentFormState(
            rapid = "4.5",
            carbs = "45",
            note = "Pasta",
            moment = Moment.of(now.minusSeconds(1200), ZoneOffset.UTC),
        )

    private fun lock() = LockInfo(12, onUnlock = {}, spokenSeconds = 15, fraction = { 0.6f })

    @Test fun filledLight() = shot("treatment-dialog-light", dark = false, filled())

    @Test fun emptyDark() = shot("treatment-dialog-empty-dark", dark = true, TreatmentFormState())

    @Test fun lockLight() = shot("treatment-dialog-lock-light", dark = false, TreatmentFormState(carbs = "15"), lock())

    @Test fun lockDark() = shot("treatment-dialog-lock-dark", dark = true, TreatmentFormState(carbs = "15"), lock())

    /** A pump user's quick actions (#315): the switch in the title's place, its badge as the card has it. */
    private fun quick(
        side: QuickSide,
        days: Int?,
        set: TreatmentFormState = TreatmentFormState.set(),
        sets: SetChoice = ONE_SET,
        word: SetWord = SetWord.Set,
    ) = QuickActions(
        side,
        {},
        set.also { it.sets = sets },
        word,
        days?.let {
            setPart(
                it,
                if (word ==
                    SetWord.Set
                ) {
                    SiteLook.Set
                } else {
                    SiteLook.Pod
                },
            )
        },
    )

    @Test fun quickTreatmentLight() =
        shot("quick-treatment-light", dark = false, TreatmentFormState(carbs = "15"), quick = quick(QuickSide.Treatment, 2))

    @Test fun quickTreatmentDark() =
        shot("quick-treatment-dark", dark = true, TreatmentFormState(), quick = quick(QuickSide.Treatment, 2))

    @Test fun quickSetDueLight() = shot("quick-set-due-light", dark = false, TreatmentFormState(), quick = quick(QuickSide.Set, 0))

    @Test fun quickSetLateDark() =
        shot("quick-set-late-dark", dark = true, TreatmentFormState(), quick = quick(QuickSide.Set, -1, sets = TWO_SETS))

    private val three = SetChoice(listOf(EXTENDED, QUICK, BLUE), EXTENDED.id)

    /** Her sets as cards: two share the width, three scroll under the dialog's edge (the last one cut, so it shows). */
    @Test fun quickSetCardsLight() =
        shot("quick-set-cards-light", dark = false, TreatmentFormState(), quick = quick(QuickSide.Set, 0, sets = TWO_SETS), cards = true)

    @Test
    @Config(qualifiers = "+es-w411dp")
    fun quickSetCardsSpanishDark() =
        shot("quick-set-cards-es-dark", dark = true, TreatmentFormState(), quick = quick(QuickSide.Set, -1, sets = three), cards = true)

    @Test fun quickNoSetLight() =
        shot("quick-set-none-light", dark = false, TreatmentFormState(), quick = quick(QuickSide.Set, null, sets = NO_SET))

    @Test fun quickPodLight() =
        shot(
            "quick-set-pod-light",
            dark = false,
            TreatmentFormState(),
            quick = quick(QuickSide.Set, 1, sets = SetChoice(listOf(MySet("omnipod-5", 3)), "omnipod-5"), word = SetWord.Pod),
            row = SetRowContext(pod = true, onAddSet = {}),
        )

    /** A change logged under 6 h ago: corrected or deleted here. */
    private fun logged() =
        TreatmentFormState.editing(
            Treatment(
                "a",
                TreatmentKind.SiteChange,
                0.0,
                now.minusSeconds(2160),
                "Left arm",
                now,
                origin = TreatmentOrigin.Phone,
                site = SiteSet(EXTENDED.id, 7),
            ),
            Locale.US,
            ZoneOffset.UTC,
        )

    @Test fun quickCorrectDark() =
        shot("quick-set-correct-dark", dark = true, TreatmentFormState(), quick = quick(QuickSide.Set, 7, logged(), TWO_SETS))

    @Test fun quickLockLight() =
        shot("quick-set-lock-light", dark = false, TreatmentFormState(), lock(), quick = quick(QuickSide.Set, 0))

    @Test
    @Config(qualifiers = "+es-w328dp")
    fun quickSpanishSmall() =
        shot("quick-set-es-light", dark = false, TreatmentFormState(), quick = quick(QuickSide.Set, -1, sets = TWO_SETS))

    /** The time unfolded under the title line (#315): *Now* with its minutes, a clock time, another day on *Set*. */
    private fun time(
        name: String,
        moment: Moment,
        dark: Boolean = false,
        side: QuickSide = QuickSide.Treatment,
        open: Boolean = true,
    ) {
        ClockText.hour24Source = { true }
        val form = TreatmentFormState(carbs = "45", moment = moment)
        val set = TreatmentFormState.set(moment)
        shot(name, dark, if (side == QuickSide.Set) TreatmentFormState() else form, quick = quick(side, 2, set), open = open)
    }

    private val day = LocalDate.of(2026, 6, 15)

    @Test fun timeNowLight() = time("quick-time-now-light", Moment.Now)

    @Test fun timeClockDark() = time("quick-time-clock-dark", Moment.At(day, 12 * 60 + 10), dark = true)

    @Test fun timeSetLight() = time("quick-time-set-light", Moment.At(day.minusDays(3), 20 * 60 + 14), side = QuickSide.Set)

    /** Later than now and folded: the chip is red and *Save* off. */
    @Test fun timeLaterLight() = time("quick-time-later-light", Moment.At(day, 15 * 60 + 30), open = false)

    private fun penDose(
        units: Double,
        secondsAgo: Long,
        kind: TreatmentKind = TreatmentKind.RapidInsulin,
    ) = LoggedAlready(kind, PenNearEntry("p$secondsAgo", units, now.minusSeconds(secondsAgo).epochSecond))

    /**
     * *Already logged by your pen?* over the dialog (the owner's 0.14.3 report: it sat flat on the card, no scrim): the
     * whole screen as the quick dialog's window shows it, its own scrim behind the card and the question's over both.
     */
    private fun penQuestion(
        name: String,
        dark: Boolean,
        near: List<LoggedAlready> = listOf(penDose(5.5, 1080)),
        again: Boolean = false,
    ) {
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) {
                Box(
                    // the app's background behind the quick dialog's scrim
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = DIALOG_DIM)),
                    contentAlignment = Alignment.Center,
                ) {
                    TreatmentDialogContent(
                        form = TreatmentFormState(rapid = "5.5"),
                        focus = TreatmentKind.RapidInsulin,
                        zone = ZoneOffset.UTC,
                        now = { now },
                        onSave = { _, _ -> },
                        onCancel = {},
                        onOpenApp = {},
                        quiet = QuietRules(afterInsulinMin = 60, afterCarbsMin = 30),
                        modifier = Modifier.padding(16.dp),
                    )
                    PenDuplicateDialog(near, onCancel = {}, onLog = {}, again = again)
                }
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/goldens/$name.png", roborazziOptions = GOLDEN)
    }

    @Test fun penQuestionLight() = penQuestion("treatment-pen-question-light", dark = false)

    @Test fun penQuestionDark() = penQuestion("treatment-pen-question-dark", dark = true)

    /** A dose that came while the question was open: asked again, with every dose the typed ones could be. */
    @Test fun penQuestionAgain() =
        penQuestion(
            "treatment-pen-question-again-light",
            dark = false,
            near = listOf(penDose(5.5, 1080), penDose(2.0, 300), penDose(14.0, 60, TreatmentKind.LongInsulin)),
            again = true,
        )

    /** *Already given by your pump?*: a pen dose near a pump bolus (nothing counted twice without asking). */
    @Test fun pumpQuestionLight() {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    val bolus = PenNearEntry("pump", 3.0, now.minusSeconds(600).epochSecond)
                    PenDuplicateDialog(listOf(LoggedAlready(TreatmentKind.RapidInsulin, bolus, pump = true)), onCancel = {}, onLog = {})
                }
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/goldens/treatment-pump-question-light.png", roborazziOptions = GOLDEN)
    }

    /** #207: an entry opened from a list: the form as the app's bottom sheet, *Delete* a bin beside the title. */
    private fun sheet(
        name: String,
        dark: Boolean,
    ) {
        val t = Treatment("a", TreatmentKind.Carbs, 45.0, now.minusSeconds(1200), "Pasta", now, origin = TreatmentOrigin.Phone)
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    SukraraSheet(onDismiss = {}) {
                        TreatmentDialogContent(
                            form = TreatmentFormState.editing(t, java.util.Locale.US, ZoneOffset.UTC),
                            focus = TreatmentKind.RapidInsulin,
                            zone = ZoneOffset.UTC,
                            now = { now },
                            onSave = { _, _ -> },
                            onCancel = {},
                            quiet = QuietRules(afterInsulinMin = 60, afterCarbsMin = 30),
                            sheet = true,
                            onDelete = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/goldens/$name.png", roborazziOptions = GOLDEN)
    }

    /** Home's + for a pump user: the same two sides in the app's sheet, words only on its buttons. */
    @Test fun quickSheetLight() {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    SukraraSheet(onDismiss = {}) {
                        TreatmentDialogContent(
                            form = TreatmentFormState(),
                            focus = TreatmentKind.Carbs,
                            zone = ZoneOffset.UTC,
                            now = { now },
                            onSave = { _, _ -> },
                            onCancel = {},
                            sheet = true,
                            onDelete = {},
                            quick = quick(QuickSide.Set, 7, logged(), TWO_SETS),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/goldens/quick-sheet-correct-light.png", roborazziOptions = GOLDEN)
    }

    @Test fun sheetLight() = sheet("treatment-sheet-edit-light", dark = false)

    @Test fun sheetDark() = sheet("treatment-sheet-edit-dark", dark = true)
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
