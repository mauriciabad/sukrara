// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.integrations.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/** *Not logged from your watch* on the Garmin page (#429), and the watch app's row while this phone has no key for it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h2400dp")
class NotLoggedTest {
    @get:Rule val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val now = Instant.parse("2026-12-26T10:00:00Z")

    private fun late(
        id: String,
        k: String,
        a: String,
        ago: Duration,
    ) = NotLogged(id, k, a, (now - ago).epochSecond)

    private val dose = late("a", "rapid", "4.5", Duration.ofHours(1))
    private val carbs = late("b", "carbs", "30", Duration.ofHours(2))
    private val old = late("c", "long", "14", Duration.ofDays(9))

    private fun show(
        s: GarminLinkState,
        all: List<NotLogged> = emptyList(),
        logged: MutableList<NotLogged> = ArrayList(),
        byPen: LoggedByPen? = null,
    ) {
        var kept by mutableStateOf(all)
        var asked by mutableStateOf(byPen)
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    GarminContent(
                        GarminUi(s, notLogged = kept, byPen = asked),
                        now,
                        GarminActions(
                            log = {
                                logged += it
                                kept = kept - it
                            },
                            removeNotLogged = { kept = emptyList() },
                            logAnyway = {
                                logged += it
                                asked = null
                            },
                            leaveToPen = { asked = null },
                        ),
                    )
                }
            }
        }
    }

    private fun node(
        id: Int,
        vararg args: Any,
    ) = compose.onNodeWithText(app.getString(id, *args))

    @Test
    fun aDoseIsLoggedOnlyAfterTheQuestionThatShowsIt() {
        val logged = ArrayList<NotLogged>()
        show(GarminLinkState(garminConnect = true), listOf(dose, carbs, old), logged)
        node(R.string.in_garmin_late_group).performScrollTo()
        compose.onNodeWithText(dose.words(app)).performClick()
        node(R.string.in_garmin_late_ask, dose.words(app)).assertExists()
        node(DsR.string.ds_cancel).performClick()
        assertTrue("Cancel changes nothing", logged.isEmpty())
        compose.onNodeWithText(dose.words(app)).performClick()
        node(R.string.in_garmin_late_log).performClick()
        assertEquals(listOf(dose), logged)
        compose.onNodeWithText(dose.words(app)).assertDoesNotExist()
        compose.onNodeWithText(carbs.words(app)).assertExists()
    }

    private val pen = WatchLogged.Pen(dose.t - 240, 4.0)

    @Test
    fun whatAPenLoggedIsSaidBeforeTheDoseCountsToo() {
        val logged = ArrayList<NotLogged>()
        show(GarminLinkState(garminConnect = true), listOf(dose), logged, LoggedByPen(dose, pen))
        node(R.string.in_garmin_late_pen).assertExists()
        node(R.string.in_garmin_late_pen_text, "4u", ClockText.time(pen.at)).assertExists()
        node(R.string.in_garmin_late_pen_log).performClick()
        assertEquals(listOf(dose), logged)
        node(R.string.in_garmin_late_pen).assertDoesNotExist()
    }

    @Test
    fun oneOfOverADayAgoIsOnlyRead() {
        show(GarminLinkState(garminConnect = true), listOf(old))
        assertEquals("14u long-acting insulin", old.words(app))
        compose.onNodeWithText(old.words(app)).performScrollTo().assertHasNoClickAction()
        assertFalse(old.loggable(now))
    }

    @Test
    fun removeAllTakesTheListAwayAfterAQuestion() {
        // also with the switch off: what waits for the person doesn't go with the link
        show(GarminLinkState(on = false, garminConnect = true), listOf(dose, old))
        node(R.string.in_garmin_late_remove).performScrollTo().performClick()
        node(R.string.in_garmin_late_remove_text).assertExists()
        node(DsR.string.ds_cancel).performClick()
        compose.onNodeWithText(dose.words(app)).assertExists()
        node(R.string.in_garmin_late_remove).performClick()
        // the button under the question, not the page's own
        compose.onNode(hasText(app.getString(R.string.in_garmin_late_remove)) and hasAnyAncestor(isDialog())).performClick()
        node(R.string.in_garmin_late_group).assertDoesNotExist()
        node(R.string.in_garmin_late_remove).assertDoesNotExist()
    }

    @Test
    fun whatDoesntWorkFromTheWatchIsSaidWhereTheAppIs() {
        val watch =
            GarminWatch.of(
                265L,
                "Forerunner 265",
                true,
                GarminApp.entries.flatMap { it.ids }.associateWith { AppLink(installed = it == GarminApp.App.id) },
            )
        show(GarminLinkState(garminConnect = true, answering = true, watches = listOf(watch), keyless = true, undatedMute = true))
        compose.onNodeWithText(app.getString(R.string.in_garmin_app_keyless), substring = true).assertExists()
        compose.onNodeWithText(app.getString(R.string.in_garmin_app_mute_update), substring = true).assertExists()
        // only what is wrong is in the error colour
        val said =
            compose
                .onNodeWithText(app.getString(R.string.in_garmin_app_keyless), substring = true, useUnmergedTree = true)
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .single()

        fun colourOf(id: Int): Color {
            val i = said.text.indexOf(app.getString(id))
            return said.spanStyles
                .last { i >= it.start && i < it.end }
                .item.color
        }
        assertNotEquals(colourOf(R.string.in_garmin_app_keyless), colourOf(R.string.in_garmin_app_mute_update))
    }

    @Test
    fun theNotificationNamesTheNewestFew() {
        val many = (0..5).map { late("$it", "carbs", "$it", Duration.ofMinutes(10L * it)) }
        val text = notLoggedText(app, many, now)
        assertTrue(text, text.startsWith("0g carbs, ") && "3g carbs, " in text && "4g carbs" !in text && text.endsWith(" · …"))
        assertFalse("…" in notLoggedText(app, many.take(4), now))
    }
}
