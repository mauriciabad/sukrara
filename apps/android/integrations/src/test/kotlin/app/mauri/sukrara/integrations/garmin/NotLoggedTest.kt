// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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

/**
 * *Not logged from your watch* (#429) as each make of watch's page has it: the same list, from one piece of code. The tests run on every
 * page that has it ([NotLoggedTest], `PebbleNotLoggedTest`).
 */
abstract class NotLoggedOnAPage {
    @get:Rule val compose = createComposeRule()

    protected val app: android.app.Application = ApplicationProvider.getApplicationContext()
    protected val now: Instant = Instant.parse("2026-12-26T10:00:00Z")

    protected fun late(
        id: String,
        k: String,
        a: String,
        ago: Duration,
        watch: WatchKind = WatchKind.Garmin,
    ) = NotLogged(id, k, a, (now - ago).epochSecond, watch)

    // from both makes: every page lists what any watch sent
    private val dose = late("a", "rapid", "4.5", Duration.ofHours(1), WatchKind.Pebble)
    private val carbs = late("b", "carbs", "30", Duration.ofHours(2))
    protected val old = late("c", "long", "14", Duration.ofDays(9))

    /** The page, its main switch [on] or off. */
    @Composable
    protected abstract fun Page(
        on: Boolean,
        late: NotLoggedUi,
        actions: NotLoggedActions,
    )

    private var kept by mutableStateOf(NotLoggedUi())
    private val logged = ArrayList<NotLogged>()

    protected fun show(
        vararg all: NotLogged,
        byPen: LoggedByPen? = null,
        on: Boolean = true,
    ) {
        kept = NotLoggedUi(all.toList(), byPen)
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Page(
                        on,
                        kept,
                        NotLoggedActions(
                            log = {
                                logged += it
                                kept = NotLoggedUi(kept.all - it)
                            },
                            removeAll = { kept = NotLoggedUi() },
                            logAnyway = {
                                logged += it
                                kept = NotLoggedUi(kept.all - it)
                            },
                            leaveToPen = { kept = NotLoggedUi(kept.all) },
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

    private fun row(e: NotLogged) = compose.onNodeWithText(e.words(app))

    @Test
    fun withNoneThePageSaysNothingOfIt() {
        show()
        for (id in listOf(R.string.in_garmin_late_group, R.string.in_garmin_late_footer, R.string.in_garmin_late_remove)) {
            node(id).assertDoesNotExist()
        }
    }

    @Test
    fun aDoseIsLoggedOnlyAfterTheQuestionThatShowsIt() {
        show(dose, carbs, old)
        node(R.string.in_garmin_late_group).performScrollTo()
        row(dose).performScrollTo().performClick()
        node(R.string.in_garmin_late_ask, dose.words(app)).assertExists()
        node(DsR.string.ds_cancel).performClick()
        assertTrue("Cancel changes nothing", logged.isEmpty())
        row(dose).performClick()
        node(R.string.in_garmin_late_log).performClick()
        assertEquals(listOf(dose), logged)
        row(dose).assertDoesNotExist()
        row(carbs).assertExists()
    }

    private val pen = WatchLogged.Pen(dose.t - 240, 4.0)

    @Test
    fun whatAPenLoggedIsSaidBeforeTheDoseCountsToo() {
        show(dose, carbs, byPen = LoggedByPen(dose, pen))
        node(R.string.in_garmin_late_pen).assertExists()
        node(R.string.in_garmin_late_pen_text, "4u", ClockText.time(pen.at)).assertExists()
        node(R.string.in_garmin_late_pen_log).performClick()
        assertEquals(listOf(dose), logged)
        node(R.string.in_garmin_late_pen).assertDoesNotExist()
    }

    @Test
    fun cancelLeavesTheDoseToThePen() {
        show(dose, byPen = LoggedByPen(dose, pen))
        node(DsR.string.ds_cancel).performClick()
        node(R.string.in_garmin_late_pen).assertDoesNotExist()
        assertTrue(logged.isEmpty())
        row(dose).assertExists()
    }

    /** Logged on the other page, or taken back on the watch, while its question is open here. */
    @Test
    fun aQuestionGoesWithItsEntry() {
        show(dose, carbs)
        row(dose).performScrollTo().performClick()
        node(R.string.in_garmin_late_ask, dose.words(app)).assertExists()
        kept = NotLoggedUi(listOf(carbs))
        compose.waitForIdle()
        compose.onNode(isDialog()).assertDoesNotExist()
        row(dose).assertDoesNotExist()
        row(carbs).assertExists()
    }

    @Test
    fun oneOfOverADayAgoIsOnlyRead() {
        show(old)
        row(old).performScrollTo().assertHasNoClickAction()
        assertFalse(old.loggable(now))
    }

    @Test
    fun removeAllTakesTheListAwayAfterAQuestion() {
        // also with the switch off: what waits for the person doesn't go with the link
        show(dose, old, on = false)
        node(R.string.in_garmin_late_remove).performScrollTo().performClick()
        node(R.string.in_garmin_late_remove_text).assertExists()
        node(DsR.string.ds_cancel).performClick()
        row(dose).assertExists()
        node(R.string.in_garmin_late_remove).performClick()
        // the button under the question, not the page's own
        compose.onNode(hasText(app.getString(R.string.in_garmin_late_remove)) and hasAnyAncestor(isDialog())).performClick()
        node(R.string.in_garmin_late_group).assertDoesNotExist()
        node(R.string.in_garmin_late_remove).assertDoesNotExist()
    }
}

/** *Not logged from your watch* on the Garmin page, and the watch app's row while this phone has no key for it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h2400dp")
class NotLoggedTest : NotLoggedOnAPage() {
    @Composable
    override fun Page(
        on: Boolean,
        late: NotLoggedUi,
        actions: NotLoggedActions,
    ) = GarminContent(GarminUi(GarminLinkState(on = on, garminConnect = true), late = late), now, GarminActions(late = actions))

    @Test
    fun anEntryIsWrittenAsThePhoneWritesATreatment() = assertEquals("14u long-acting insulin", old.words(app))

    @Test
    fun whatDoesntWorkFromTheWatchIsSaidWhereTheAppIs() {
        val watch =
            GarminWatch.of(
                265L,
                "Forerunner 265",
                true,
                GarminApp.entries.flatMap { it.ids }.associateWith { AppLink(installed = it == GarminApp.App.id) },
            )
        val link = GarminLinkState(garminConnect = true, answering = true, watches = listOf(watch), keyless = true, undatedMute = true)
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) { GarminContent(GarminUi(link), now, GarminActions()) }
            }
        }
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
