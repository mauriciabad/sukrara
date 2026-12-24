// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import app.mauri.sukrara.integrations.history.OpenedFile.Refusal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.time.Instant
import java.time.ZoneId

/**
 * A CSV opened with Sukrara (#299, docs/52 "Open with Sukrara"): only another app's `content:` CSV is taken (never an
 * extra, a `file:` URI or Sukrara's own provider), it imports at once on Import history's card, and a phone that may not
 * import (no source yet, someone else's glucose, an import running) says why and never reads it. Synthetic data only.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class OpenedFileTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    @get:Rule val compose = createComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val own = "app.mauri.sukrara"
    private val view = Intent.ACTION_VIEW

    @Test fun `only another app's content URI of a CSV type is taken`() {
        assertTrue(OpenedFile.accepts(view, "content", "text/csv", "com.android.chrome", own))
        assertTrue(OpenedFile.accepts(view, "content", "text/comma-separated-values", "com.android.providers.media.module", own))
        // a provider Sukrara can't see is another app's
        assertTrue(OpenedFile.accepts(view, "content", "TEXT/CSV; charset=utf-8", null, own))
        // Sukrara's own provider (its export), a file path, a web link, another action, another type: never
        assertFalse(OpenedFile.accepts(view, "content", "text/csv", own, own))
        assertFalse(OpenedFile.accepts(view, "file", "text/csv", null, own))
        assertFalse(OpenedFile.accepts(view, "https", "text/csv", null, own))
        assertFalse(OpenedFile.accepts(Intent.ACTION_SEND, "content", "text/csv", null, own))
        assertFalse(OpenedFile.accepts(null, "content", "text/csv", null, own))
        for (type in listOf("application/octet-stream", "text/plain", "application/vnd.ms-excel", "*/*", "image/png", "", null)) {
            assertFalse(type.toString(), OpenedFile.accepts(view, "content", type, null, own))
        }
    }

    @Test fun `the intent's URI only, never its extras`() {
        val uri = Uri.parse("content://com.android.chrome.FileProvider/downloads/Sample_glucose.csv")
        val opened =
            Intent(view)
                .setDataAndType(uri, "text/csv")
                .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://${app.packageName}.export/export/x.csv"))
        assertEquals(uri, OpenedFile.of(app, opened))
        assertNull(OpenedFile.of(app, Intent(view).setDataAndType(Uri.parse("file:///data/data/$own/files/x.csv"), "text/csv")))
        // Sukrara's own provider (Export data's), as the system resolves it
        assertNull(
            OpenedFile.of(app, Intent(view).setDataAndType(Uri.parse("content://${app.packageName}.export/export/x.csv"), "text/csv")),
        )
        assertNull(OpenedFile.of(app, Intent(view).putExtra(Intent.EXTRA_STREAM, uri).setType("text/csv")))
        assertNull(OpenedFile.of(app, null))
    }

    @Test fun `who may import, by Import history's rules`() {
        assertNull(OpenedFile.decide(setUp = true, wearer = true, running = false))
        assertEquals(Refusal.NotSetUp, OpenedFile.decide(setUp = false, wearer = false, running = false))
        assertEquals(Refusal.NotYours, OpenedFile.decide(setUp = true, wearer = false, running = false))
        assertEquals(Refusal.NotYours, OpenedFile.decide(setUp = true, wearer = false, running = true))
        assertEquals(Refusal.Busy, OpenedFile.decide(setUp = true, wearer = true, running = true))
    }

    // the page: Import history with a file opened

    private val clock = FakeClock(Instant.parse("2026-11-14T15:00:00Z"), ZoneId.of("America/New_York"))
    private val readings = InMemoryReadingsRepository()
    private val file = Uri.parse("content://com.android.chrome.FileProvider/downloads/libreview-us.csv")
    private var read = false

    /** The file as Chrome's provider would hand it over; [read] says whether Sukrara opened it. */
    private fun offer() {
        val bytes = javaClass.getResource("/history/libreview-us.csv")!!.readBytes()
        val stream =
            object : InputStream() {
                private val inner = ByteArrayInputStream(bytes)

                override fun read(): Int = inner.read().also { read = true }

                override fun read(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ): Int = inner.read(b, off, len).also { read = true }
            }
        shadowOf(app.contentResolver).registerInputStream(file, stream)
    }

    private fun page(
        wearer: Boolean = true,
        setUp: Boolean = true,
        tidepool: suspend (suspend (app.mauri.sukrara.integrations.tidepool.TidepoolClient) -> Unit) -> Unit? = { null },
    ): Pair<HistoryImporter, MutableStateFlow<Uri?>> {
        val importer =
            HistoryImporter(
                InMemoryHistoryImport(readings, InMemoryTreatmentsRepository()),
                tidepool,
                clock,
                Dispatchers.Unconfined,
                log = { SentLog.line(it) },
            ).apply { start(CoroutineScope(Dispatchers.Unconfined)) }
        val opened = MutableStateFlow<Uri?>(null)
        val model =
            ImportViewModel(
                importer,
                flowOf(wearer),
                flowOf(false to ""),
                flowOf(null),
                Dispatchers.Unconfined,
                setUp = flowOf(setUp),
                openedFile = opened,
            )
        compose.setContent { SukraraTheme(dark = false, dynamic = false) { ImportPage(model, openTidepool = {}) } }
        return importer to opened
    }

    private fun text(id: Int) = app.getString(id)

    @Test fun `a wearer's opened file is imported at once`() {
        offer()
        val (importer, opened) = page()
        opened.value = file
        compose.waitUntil(5_000) { importer.state.value is ImportState.Done }
        compose.onNodeWithText(text(R.string.in_import_done_libreview)).assertExists()
        assertNull(opened.value)
        assertTrue(readings.all.isNotEmpty())
    }

    @Test fun `someone else's glucose is said once and nothing is read`() {
        offer()
        val (importer, opened) = page(wearer = false)
        opened.value = file
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.in_import_opened_title)).assertExists()
        assertEquals(1, compose.onAllNodesWithText(text(R.string.in_import_follower)).fetchSemanticsNodes().size)
        assertFalse(read)
        assertEquals(ImportState.Idle, importer.state.value)
        // OK: the follower's note as before
        compose.onNodeWithText(text(R.string.in_import_ok)).performClick()
        compose.onNodeWithText(text(R.string.in_import_opened_title)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.in_import_follower)).assertExists()
    }

    @Test fun `before setup it says set up first and reads nothing`() {
        offer()
        val (_, opened) = page(wearer = false, setUp = false)
        opened.value = file
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.in_import_opened_title)).assertExists()
        compose.onNodeWithText(text(R.string.in_import_setup_first), substring = true).assertExists()
        assertFalse(read)
    }

    @Test fun `while another import runs it says so, reads nothing, and OK puts it away`() {
        offer()
        val (importer, opened) = page(tidepool = { awaitCancellation() })
        importer.launchTidepool()
        compose.waitUntil(5_000) { importer.state.value is ImportState.Running }
        opened.value = file
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.in_import_opened_busy)).assertExists()
        assertFalse(read)
        assertNull(opened.value)
        compose.onNodeWithText(text(R.string.in_import_ok)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.in_import_opened_busy)).assertDoesNotExist()
        importer.stop()
    }
}
