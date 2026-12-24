// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import android.app.Activity
import android.app.Application
import android.content.Intent
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryHistoryImport
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.integrations.history.LibreViewDownloadActivity.Result
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/**
 * LibreView's page in Sukrara hands its caught file to Import history through this app's cache once (read, then gone),
 * and its result says what the person did (docs/52 "LibreView in Sukrara").
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class LibreViewDownloadTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    @get:Rule val compose = createComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val contract = LibreViewDownloadActivity.Contract()

    /** The page's file, spooled whole as it came (#302). */
    private fun spooled(text: String): ImportText.Spooled =
        HistorySpool(LibreViewDownloadActivity.part(app)).apply { add(text) }.finish()!!

    @Test fun `the caught file is taken once, whole, then gone from the page's place`() {
        assertTrue(LibreViewDownloadActivity.keep(app, spooled("Glucose Data,Generated on\r\n")))
        assertTrue(LibreViewDownloadActivity.waiting(app))
        val taken = LibreViewDownloadActivity.take(app)!!
        assertEquals("Glucose Data,Generated on\r\n", taken.reader().use { it.readText() })
        assertFalse(LibreViewDownloadActivity.inbox(app).exists())
        assertFalse(LibreViewDownloadActivity.waiting(app))
        assertNull(LibreViewDownloadActivity.take(app))
        taken.delete()
        assertFalse(taken.file.exists())
        // one left long ago is never imported by itself
        assertTrue(LibreViewDownloadActivity.keep(app, spooled("x")))
        assertFalse(LibreViewDownloadActivity.waiting(app, now = System.currentTimeMillis() + 31 * 60_000L))
        LibreViewDownloadActivity.take(app)?.delete()
    }

    /**
     * A file the page caught whose answer never reached Import history (its screen recreated): imported when Import
     * history opens, the card says so, and after *OK* the last import stays on the page.
     */
    @Test fun `a caught file Import history never got is imported when it opens, and its outcome stays`() {
        val file = javaClass.getResource("/history/libreview-us.csv")!!.readText()
        assertTrue(LibreViewDownloadActivity.keep(app, spooled(file)))
        val importer =
            HistoryImporter(
                InMemoryHistoryImport(InMemoryReadingsRepository(), InMemoryTreatmentsRepository()),
                { null },
                FakeClock(Instant.parse("2026-11-14T15:00:00Z"), ZoneId.of("America/New_York")),
                Dispatchers.Unconfined,
                log = { SentLog.line(it) },
            ).apply { start(CoroutineScope(Dispatchers.Unconfined)) }
        val model = ImportViewModel(importer, flowOf(true), flowOf(false to ""), flowOf(null), Dispatchers.Unconfined)
        compose.setContent { SukraraTheme(dark = false, dynamic = false) { ImportPage(model, openTidepool = {}) } }
        compose.waitUntil(5_000) { importer.state.value is ImportState.Done }
        compose.onNodeWithText(app.getString(R.string.in_import_done_libreview)).assertExists()
        assertFalse(LibreViewDownloadActivity.inbox(app).exists())
        compose.onNodeWithText(app.getString(R.string.in_import_ok)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.in_import_last)).assertExists()
        compose.onNodeWithText(app.getString(R.string.in_import_done_libreview)).assertExists()
    }

    @Test fun `the result says caught, browser or closed`() {
        fun result(
            code: Int,
            r: Result?,
        ) = contract.parseResult(code, r?.let { Intent().putExtra("result", it.name) })
        assertEquals(Result.Caught, result(Activity.RESULT_OK, Result.Caught))
        assertEquals(Result.Browser, result(Activity.RESULT_OK, Result.Browser))
        assertEquals(Result.Closed, result(Activity.RESULT_CANCELED, null))
        // a cancelled page never imports, whatever its extras say
        assertEquals(Result.Closed, result(Activity.RESULT_CANCELED, Result.Caught))
        assertEquals(Result.Closed, result(Activity.RESULT_OK, null))
    }

    @Test fun `the page opens LibreView, or a debug build's fake with its origin`() {
        val plain = contract.createIntent(app, LibreViewDownloadActivity.Page("ana@example.com"))
        assertEquals("ana@example.com", plain.getStringExtra("email"))
        assertNull(plain.getStringExtra("start"))
        val fake = contract.createIntent(app, LibreViewDownloadActivity.Page("", "http://127.0.0.1:8766/web/"))
        assertEquals("http://127.0.0.1:8766/web/", fake.getStringExtra("start"))
        assertEquals("http://127.0.0.1:8766", fake.getStringExtra("fake"))
    }
}
