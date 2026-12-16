// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.support

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.support.ReportKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ReportFilesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val files = ReportFiles(context)

    private fun picture(name: String) = files.picture(ReportKind.Problem, name).apply { parentFile!!.mkdirs() }.also { it.writeText("x") }

    @Test
    fun `a draft is kept with its pictures, an idea beside it`() {
        picture("a.png")
        files.save(ReportKind.Problem, ReportDraft("It rang late", pictures = listOf("a.png", "gone.png"), at = 5))
        files.save(ReportKind.Idea, ReportDraft("Bigger numbers"))
        assertEquals(listOf("a.png"), files.draft(ReportKind.Problem)!!.pictures)
        assertEquals("Bigger numbers", files.draft(ReportKind.Idea)!!.words)
    }

    @Test
    fun `a page opened and left leaves no draft`() {
        files.save(ReportKind.Problem, ReportDraft(activity = false))
        assertNull(files.draft(ReportKind.Problem))
        assertFalse(File(context.filesDir, "support/draft-problem").exists())
    }

    @Test
    fun `a deleted draft comes back with undo, whole, and only until then`() {
        picture("a.png")
        files.save(ReportKind.Problem, ReportDraft("words", pictures = listOf("a.png")))
        assertTrue(files.putAside(ReportKind.Problem))
        assertNull(files.draft(ReportKind.Problem))
        assertTrue(files.restore(ReportKind.Problem))
        assertEquals(listOf("a.png"), files.draft(ReportKind.Problem)!!.pictures)
        files.putAside(ReportKind.Problem)
        files.forgetAside()
        assertFalse(files.restore(ReportKind.Problem))
    }

    @Test
    fun `done leaves nothing of the report on the phone`() {
        picture("a.png")
        files.save(ReportKind.Problem, ReportDraft("words", pictures = listOf("a.png"), handed = true))
        files.sending.mkdirs()
        File(files.sending, "Sukrara report.txt").writeText("x")
        files.delete(ReportKind.Problem)
        val left = File(context.filesDir, "support").walk().filter { it.isFile }.toList()
        assertEquals(emptyList<File>(), left)
    }

    @Test
    fun `what the phone is is known after a restart, and a damaged file reads as nothing known`() {
        val facts = SupportFacts(source = "sensor", sensor = "Libre 3", missing = listOf("AlertChannel"))
        assertTrue(files.saveFacts(facts))
        assertEquals(facts, ReportFiles(context).facts())
        File(context.filesDir, "support/facts.json").writeText("{")
        assertEquals(SupportFacts(), files.facts())
    }
}
