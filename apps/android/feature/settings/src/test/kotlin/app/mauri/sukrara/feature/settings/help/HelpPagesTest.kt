// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.support.ReportDraft
import app.mauri.sukrara.core.data.support.SupportFacts
import app.mauri.sukrara.core.model.support.ReportKind
import app.mauri.sukrara.core.model.support.ReportPlace
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.Distribution
import app.mauri.sukrara.feature.settings.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset
import app.mauri.sukrara.core.designsystem.R as DsR

/** The report's pages (#312): what they show, what a switch leaves out and the ways out of each state. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h2400dp")
class HelpPagesTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var ui by mutableStateOf(ReportUi(ReportKind.Problem, ReportDraft(), "Sukrara 0.24.0, Pixel 9"))
    private val asked = mutableListOf<String>()

    private fun show() =
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                ReportContent(
                    ui,
                    ReportActions(
                        edit = { ui = ui.copy(draft = it) },
                        addPicture = { asked += "add" },
                        coverPicture = { asked += "cover $it" },
                        removePicture = { asked += "remove $it" },
                        openAbout = { asked += "about" },
                        openActivity = { asked += "activity" },
                        openCrash = { asked += "crash" },
                        sendEmail = { asked += "email" },
                        sendOther = { asked += "other" },
                        copyAddress = { asked += "copy" },
                        delete = { asked += "delete" },
                        back = { asked += "back" },
                    ),
                )
            }
        }

    private fun text(id: Int) = compose.onNodeWithText(context.getString(id))

    @Test
    fun `the words are kept, and only then there is something to delete`() {
        show()
        compose.onNodeWithContentDescription(context.getString(R.string.st_rep_delete)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.st_rep_what)).performTextInput("It didn't ring")
        compose.waitForIdle()
        assertEquals("It didn't ring", ui.draft.words)
        compose.onNodeWithContentDescription(context.getString(R.string.st_rep_delete)).performClick()
        assertEquals(listOf("delete"), asked)
    }

    /** Writing is the field's own state: another draft (deleted, brought back) must replace it, its own echo must not. */
    @Test
    fun `a deleted draft leaves an empty box, and Undo brings the words back`() {
        show()
        val box = { compose.onNode(hasSetTextAction()) }
        box().performTextInput("It didn't ring")
        compose.waitForIdle()
        val written = ui
        ui = written.copy(draft = ReportDraft(), fresh = written.fresh + 1)
        compose.waitForIdle()
        box().assertTextContains("")
        ui = written.copy(fresh = written.fresh + 2)
        compose.waitForIdle()
        box().assertTextContains("It didn't ring")
    }

    @Test
    fun `a report agrees to what sending means right above the buttons, AI tools named`() {
        show()
        compose.onNodeWithText(context.getString(R.string.st_rep_consent), substring = true).performScrollTo().assertIsDisplayed()
        assertTrue("AI" in context.getString(R.string.st_rep_consent))
        text(R.string.st_rep_never).assertExists()
        compose.onNodeWithText(context.getString(R.string.st_rep_to, SupportContact.EMAIL)).assertExists()
        text(R.string.st_rep_email).performScrollTo().performClick()
        text(R.string.st_rep_other).performClick()
        assertEquals(listOf("email", "other"), asked)
    }

    @Test
    fun `without an email app the other way and the address are there`() {
        ui = ui.copy(email = false)
        show()
        text(R.string.st_rep_email).performScrollTo().assertIsNotEnabled()
        text(R.string.st_rep_other).assertIsEnabled()
        text(R.string.st_rep_copy_address).performClick()
        assertEquals(listOf("copy"), asked)
    }

    @Test
    fun `a follower's page says whose phone the readings come from, and consents for that person too`() {
        ui = ui.copy(follower = true, followed = "Ana")
        show()
        compose.onNodeWithText(context.getString(R.string.st_rep_following, "Ana")).assertExists()
        compose.onNodeWithText(context.getString(R.string.st_rep_consent_follower), substring = true).assertExists()
    }

    @Test
    fun `an idea takes no log, no phone and no place`() {
        ui = ui.copy(kind = ReportKind.Idea, crashAt = "Today at 3:12")
        show()
        for (id in listOf(R.string.st_rep_activity, R.string.st_rep_about, R.string.st_rep_crash, R.string.st_rep_where)) {
            text(id).assertDoesNotExist()
        }
        text(R.string.st_idea_version).assertExists()
        text(R.string.st_idea_github).assertExists()
    }

    @Test
    fun `the crash row is there only with a crash`() {
        show()
        text(R.string.st_rep_crash).assertDoesNotExist()
        ui = ui.copy(crashAt = "Today at 3:12")
        compose.waitForIdle()
        text(R.string.st_rep_crash).performScrollTo().performClick()
        assertEquals(listOf("crash"), asked)
    }

    @Test
    fun `Sukrara can't open says first not to rely on it, and the phone's storage when that is it`() {
        var full by mutableStateOf(false)
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                CannotOpenContent(
                    follower = false,
                    full = full,
                    CannotOpenActions({ asked += "try" }, { asked += "report" }, { asked += "update" }, { asked += "free" }),
                )
            }
        }
        text(R.string.st_crash_rely).assertIsDisplayed()
        text(R.string.st_crash_free).assertDoesNotExist()
        text(R.string.st_crash_try).performClick()
        text(DsR.string.ds_report_problem_action).performClick()
        text(R.string.st_crash_update).performClick()
        full = true
        compose.waitForIdle()
        text(R.string.st_crash_free).performClick()
        text(R.string.st_crash_try).performClick()
        assertEquals(listOf("try", "report", "update", "free", "try"), asked)
    }

    @Test
    fun `Check that it was sent never says sent, and has its two ways out`() {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                CheckSentContent(ReportKind.Problem, email = true, { asked += "done" }, { asked += "again" }, { asked += "back" })
            }
        }
        text(R.string.st_rep_check_text).assertExists()
        text(R.string.st_rep_done).performClick()
        text(R.string.st_rep_again).performClick()
        assertEquals(listOf("done", "again"), asked)
    }

    @Test
    fun `About this phone has no name, and the watch only when the problem is there`() {
        val facts =
            SupportFacts(
                source = "sukrara",
                follower = true,
                followed = "Ana",
                missing = listOf("AlertChannel"),
                failedSteps = listOf("Show:level NotFoundException"),
                // a follower's own phone reads no sensor, whatever was written down before
                sensor = "Libre 3",
                watches = listOf("Garmin Venu X1"),
            )
        val app = AboutPhone(context, facts, Distribution.GitHub, ReportPlace.App)
        val watch = AboutPhone(context, facts, Distribution.GitHub, ReportPlace.Watch)
        assertFalse("Ana" in app.text().joinToString() + app.summary + watch.text().joinToString())
        assertFalse("Venu" in app.text().joinToString() + app.summary)
        assertTrue("Venu" in watch.text().joinToString() && "Venu" in watch.summary)
        assertFalse("Libre" in app.text().joinToString() + app.summary)
        assertTrue("which alert step failed is there", "Show:level NotFoundException" in app.text().joinToString())
    }

    /** The email apps alone get it, with the address; every app reads the files through the clip's permission. */
    @Test
    fun `the email has the address, the words and no file that isn't in the report`() {
        val mail = ReportMail(context, ReportKind.Problem, "It didn't ring", emptyList()).email()
        assertEquals(Intent.ACTION_SENDTO, mail.selector?.action)
        assertEquals(Uri.parse("mailto:"), mail.selector?.data)
        assertEquals("with a type Android finds no email app", null, mail.type)
        assertEquals(listOf(SupportContact.EMAIL), mail.getStringArrayExtra(Intent.EXTRA_EMAIL)?.toList())
        assertEquals("It didn't ring", mail.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(null, mail.clipData)
    }

    @Test
    fun `a draft's time reads as a person says it`() {
        val now = Instant.parse("2026-12-16T10:00:00Z")

        fun words(at: String) = whenWords(context, Instant.parse(at), now, start = true, zone = ZoneOffset.UTC)
        assertTrue(words("2026-12-16T03:12:00Z").startsWith("Today at 3:12"))
        assertTrue(words("2026-12-15T23:50:00Z").startsWith("Yesterday at 11:50"))
        assertTrue(words("2026-12-12T03:12:00Z").startsWith("12 Dec"))
    }
}
