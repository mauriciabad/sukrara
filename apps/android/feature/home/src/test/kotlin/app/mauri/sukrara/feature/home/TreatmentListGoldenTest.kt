// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TrendSetting
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.testing.trended
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.home.Samples.NOW
import app.mauri.sukrara.graph.ArrowStyle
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
import java.time.Duration
import java.time.ZoneOffset
import java.util.Locale
import java.util.TimeZone
import kotlin.math.sin

/**
 * Goldens of the treatment list's states (#207): just uploaded (the check), not in LibreView yet, the upload stopped,
 * from the pen, *Sending…*, *Not sent* with *Retry*, with and without the glucose then; and the Treatments page by day.
 * Light and dark, synthetic entries and readings. Drawn into build/goldens on every run (only this class: the
 * module's other screenshots are review galleries); `verifyGoldens` compares them with goldens/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class TreatmentListGoldenTest {
    @get:Rule val compose = createComposeRule()

    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
    }

    /** A meal's rise and fall over the last 30 hours, one reading a minute, with a gap 13–14 h ago. */
    private val readings: List<Reading> =
        (0 until 30 * 60)
            .filter { it !in 13 * 60..14 * 60 }
            .map { ago ->
                val t = NOW.minus(Duration.ofMinutes(ago.toLong()))
                Reading(t, (130 + 55 * sin(ago / 70.0)).toInt(), null, SourceId.Libre3)
            }.reversed()
            .trended(TrendSetting.DEFAULT)

    private fun entry(
        id: String,
        kind: TreatmentKind,
        amount: Double,
        minutesAgo: Long,
        note: String = "",
    ) = Samples.treatment(id, kind, amount, minutesAgo).copy(note = note)

    private val entries =
        listOf(
            entry("up", TreatmentKind.RapidInsulin, 4.5, 6),
            entry("meal", TreatmentKind.Carbs, 45.0, 12, "Pasta"),
            entry("pen", TreatmentKind.RapidInsulin, 8.5, 95),
            entry("long", TreatmentKind.LongInsulin, 12.0, 180),
            entry("snack", TreatmentKind.Carbs, 15.0, 250),
            entry("walk", TreatmentKind.Note, 0.0, 13 * 60 + 30, "Walk"),
            entry("old", TreatmentKind.RapidInsulin, 3.0, 26 * 60),
        )

    private fun state(): HomeUiState {
        val glucose = Samples.wearer()
        val look = homeLook(glucose, NOW, GlucoseUnit.MGDL)
        return HomeUiState(
            glucose = glucose,
            now = NOW,
            look = look,
            reason = NoDataReason.of(glucose, look, NOW),
            banner = null,
            firstProblem = null,
            nextSetupStep = null,
            dataProblems = emptyList(),
            treatments = entries,
            history = readings,
            undo = null,
            fromPen = setOf("pen"),
            marks =
                mapOf(
                    "up" to UploadMark.Uploaded,
                    "meal" to UploadMark.Pending,
                    "pen" to UploadMark.Uploaded,
                    "snack" to UploadMark.Stopped,
                ),
            delivery = mapOf("long" to TreatmentDelivery.Pending, "snack" to TreatmentDelivery.Failed),
        )
    }

    private fun list(
        name: String,
        dark: Boolean,
    ) {
        val s = state()
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) {
                Column(Modifier.width(411.dp).background(MaterialTheme.colorScheme.background).testTag("list")) {
                    s.rows(entries.take(6)).forEach { row ->
                        TreatmentRow(
                            row,
                            NOW,
                            GlucoseUnit.MGDL,
                            ArrowStyle.TURNING,
                            onOpen = {},
                            onDelete = {},
                            onOpenUpload = {},
                            onRetry = {},
                            // the first row's entry got to LibreView a moment ago: its check shows for 3 s
                            justUploaded = row.treatment.id == "up",
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("list").captureRoboImage("build/goldens/$name.png", roborazziOptions = GOLDEN)
    }

    private fun page(
        name: String,
        dark: Boolean,
    ) {
        val s = state()
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) {
                TreatmentHistoryContent(s, HomeCallbacks(), onBack = {}, zone = ZoneOffset.UTC)
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/goldens/$name.png", roborazziOptions = GOLDEN)
    }

    /**
     * A pump user's list (docs/50 "Treatments"): her pump's bolus with its meal, one stopped short, an extended one,
     * an unconfirmed one (the ball pile) and a run of automatic doses, each with the lock; and *Pen (pump off)*'s dose.
     */
    private fun pumpList(
        name: String,
        dark: Boolean,
    ) {
        val s0 = NOW.epochSecond
        val pumped =
            listOf(
                entry("pen-off", TreatmentKind.RapidInsulin, 3.0, 20),
                entry("ext", TreatmentKind.RapidInsulin, 6.0, 70),
                entry("bolus", TreatmentKind.RapidInsulin, 6.5, 200),
                entry("bolus-meal", TreatmentKind.Carbs, 55.0, 200),
                entry("short", TreatmentKind.RapidInsulin, 2.1, 300),
            )
        val details =
            listOf(
                PumpBolusDetail("r-ext", s0 - 70 * 60, "ext", 6.0, 6.0, 3.0, 120, BolusEnd.Completed),
                PumpBolusDetail("r-bolus", s0 - 200 * 60, "bolus", 6.5, 6.5, ended = BolusEnd.Completed),
                PumpBolusDetail("r-short", s0 - 300 * 60, "short", 2.1, 4.0, ended = BolusEnd.Cancelled),
                PumpBolusDetail("r-u", s0 - 40 * 60, null, 1.5, 1.5, unconfirmed = true),
            )
        val doses = listOf(140, 135, 130, 125, 120, 110, 100, 95, 90).map { AutoDose(s0 - it * 60L, 0.25, true) }
        val pump = PumpState(doses = doses, boluses = details)
        val s =
            state().copy(
                treatments = pumped,
                fromPen = emptySet(),
                marks = emptyMap(),
                delivery = emptyMap(),
                fromPump = PumpRowsOf.named(pump, pumped) + "bolus-meal",
                pumpBoluses = PumpRowsOf.details(pump),
                pumpRows = PumpRowsOf.rows(pump, pumped, NOW.minus(Duration.ofDays(1)), NOW, ZoneOffset.UTC),
            )
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) {
                Column(Modifier.width(411.dp).background(MaterialTheme.colorScheme.background).testTag("list")) {
                    s.listRows().forEach { item ->
                        when (item) {
                            is ListRow.Entry -> {
                                TreatmentRow(item.row, NOW, GlucoseUnit.MGDL, ArrowStyle.TURNING, {}, {}, {}, {})
                            }

                            is ListRow.Pile -> {
                                PumpPileRow(item.pile, NOW, onOpen = {})
                            }

                            is ListRow.Run -> {
                                PumpRunRow(item.run, NOW, onOpen = {})
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("list").captureRoboImage("build/goldens/$name.png", roborazziOptions = GOLDEN)
    }

    @Test fun pumpListLight() = pumpList("treatment-list-pump-light", dark = false)

    @Test fun pumpListDark() = pumpList("treatment-list-pump-dark", dark = true)

    @Test fun listLight() = list("treatment-list-light", dark = false)

    @Test fun listDark() = list("treatment-list-dark", dark = true)

    @Test fun pageLight() = page("treatment-history-light", dark = false)

    @Test fun pageDark() = page("treatment-history-dark", dark = true)
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
