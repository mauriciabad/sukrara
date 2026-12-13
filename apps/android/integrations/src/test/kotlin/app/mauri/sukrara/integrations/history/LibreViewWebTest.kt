// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.integrations.history.LibreViewWeb.Outcome
import app.mauri.sukrara.integrations.history.LibreViewWeb.Poll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant

/**
 * LibreView's page in Sukrara (docs/52 "LibreView in Sukrara", "LibreView's real download"): which pages load inside,
 * which downloads are taken (the page's own blob) and how they are read back, the log line, and which files count as
 * LibreView's glucose data (the repo's synthetic LibreView fixtures).
 */
class LibreViewWebTest {
    private val fake = "http://127.0.0.1:8766"

    @Test
    fun `https pages load inside, anything else never`() {
        assertTrue(LibreViewWeb.pageOk(LibreViewWeb.SITE))
        assertTrue(LibreViewWeb.pageOk("https://www.libreview.com/glucosereports"))
        // LibreView's help pages
        assertTrue(LibreViewWeb.pageOk("https://pat.libreview.io/articles/complete-2FA"))
        assertFalse(LibreViewWeb.pageOk("http://www.libreview.com"))
        assertFalse(LibreViewWeb.pageOk("sukrara:join#x"))
        assertFalse(LibreViewWeb.pageOk("intent://x#Intent;end"))
        assertFalse(LibreViewWeb.pageOk("javascript:alert(1)"))
        assertFalse(LibreViewWeb.pageOk("file:///data/data/app.mauri.sukrara/x"))
        assertFalse(LibreViewWeb.pageOk("https://user:pass@www.libreview.com"))
        assertFalse(LibreViewWeb.pageOk("not a url"))
    }

    @Test
    fun `the debug fake's origin loads only when it is the fake`() {
        assertFalse(LibreViewWeb.pageOk("http://127.0.0.1:8766/web/"))
        assertTrue(LibreViewWeb.pageOk("http://127.0.0.1:8766/web/", fake))
        assertFalse(LibreViewWeb.pageOk("http://127.0.0.1:9999/web/", fake))
        assertFalse(LibreViewWeb.pageOk("http://10.0.2.2:8766/web/", fake))
    }

    @Test
    fun `only a blob the page itself made is taken`() {
        val page = "https://www.libreview.com/glucosereports"
        // LibreView's download (docs/52 "LibreView's real download"): a blob: of the page's own origin
        assertTrue(LibreViewWeb.pageBlob("blob:https://www.libreview.com/0b1c2d3e-0000-4000-8000-000000000001", page))
        assertTrue(LibreViewWeb.pageBlob("BLOB:https://WWW.libreview.com/1", page))
        assertTrue(LibreViewWeb.pageBlob("blob:$fake/1", "$fake/web/", fake))
        // another frame's blob, an opaque one, a link, a data: link, no page, a page that doesn't load here
        assertFalse(LibreViewWeb.pageBlob("blob:https://www.google.com/1", page))
        assertFalse(LibreViewWeb.pageBlob("blob:null/1", page))
        assertFalse(LibreViewWeb.pageBlob("https://www.libreview.com/export.csv", page))
        assertFalse(LibreViewWeb.pageBlob("data:text/csv;base64,QQ==", page))
        assertFalse(LibreViewWeb.pageBlob("blob:https://www.libreview.com/1", null))
        assertFalse(LibreViewWeb.pageBlob("blob:$fake/1", "$fake/web/"))
        assertFalse(LibreViewWeb.pageBlob("blob:http://www.libreview.com/1", "http://www.libreview.com/"))
    }

    @Test
    fun `the page's export request is told apart, only LibreView's POST`() {
        assertTrue(LibreViewWeb.exportRequest("https://api-eu.libreview.io/export", "POST"))
        assertTrue(LibreViewWeb.exportRequest("https://api.libreview.io/export/", "post"))
        assertTrue(LibreViewWeb.exportRequest("https://www.libreview.com/api/export?x=1", "POST"))
        assertTrue(LibreViewWeb.exportRequest("$fake/web/export", "POST", fake))
        // its preflight, a GET, another path, another host, cleartext, the fake without being the fake
        assertFalse(LibreViewWeb.exportRequest("https://api-eu.libreview.io/export", "OPTIONS"))
        assertFalse(LibreViewWeb.exportRequest("https://api-eu.libreview.io/export", "GET"))
        assertFalse(LibreViewWeb.exportRequest("https://api-eu.libreview.io/exports", "POST"))
        assertFalse(LibreViewWeb.exportRequest("https://api-eu.libreview.io/glucoseHistory", "POST"))
        assertFalse(LibreViewWeb.exportRequest("https://libreview.io.example.com/export", "POST"))
        assertFalse(LibreViewWeb.exportRequest("https://example.com/export", "POST"))
        assertFalse(LibreViewWeb.exportRequest("http://api.libreview.io/export", "POST"))
        assertFalse(LibreViewWeb.exportRequest("$fake/web/export", "POST"))
        assertFalse(LibreViewWeb.exportRequest("https://api.libreview.io/export", null))
    }

    @Test
    fun `the read back quotes the URL and the key, asynchronously, and asks for parts`() {
        val read = LibreViewWeb.readScript("blob:https://www.libreview.com/a'b\"c", "sukraraFile1")
        assertTrue(read, read.contains("fetch(\"blob:https://www.libreview.com/a'b\\\"c\")"))
        assertTrue(read.contains("var k=\"sukraraFile1\""))
        // never a synchronous request: LibreView's pages forbid them (Permissions-Policy: sync-xhr=())
        assertFalse(read.contains("XMLHttpRequest"))
        val poll = LibreViewWeb.pollScript("sukraraFile1", 2048)
        assertTrue(poll, poll.contains("substr(2048,${LibreViewWeb.PART_CHARS})"))
        assertTrue(LibreViewWeb.dropScript("sukraraFile1").contains("delete window[\"sukraraFile1\"]"))
    }

    @Test
    fun `the read back's answers`() {
        assertEquals(Poll.Waiting, LibreViewWeb.poll("""{"s":"wait"}"""))
        assertEquals(Poll.Part(5L, "Gluco"), LibreViewWeb.poll("""{"s":"part","n":5,"t":"Gluco"}"""))
        assertEquals(Poll.Failed("TypeError"), LibreViewWeb.poll("""{"s":"error","e":"TypeError"}"""))
        assertEquals(Poll.Failed("gone"), LibreViewWeb.poll("""{"s":"gone"}"""))
        assertEquals(Poll.Failed("no answer"), LibreViewWeb.poll("null"))
        assertEquals(Poll.Failed("no answer"), LibreViewWeb.poll(null))
        assertEquals(Poll.Failed("bad answer"), LibreViewWeb.poll("""{"s":"part","t":"x"}"""))
        assertEquals(Poll.Failed("bad answer"), LibreViewWeb.poll("""{"s":"other"}"""))
        // told without decoding: still reading, and whether another part may follow
        assertTrue(LibreViewWeb.waiting("""{"s":"wait"}"""))
        assertFalse(LibreViewWeb.waiting("""{"s":"gone"}"""))
        assertFalse(LibreViewWeb.full("""{"s":"error","e":"TypeError"}"""))
        assertFalse(LibreViewWeb.full("""{"s":"part","n":5,"t":"Gluco"}"""))
        assertTrue(LibreViewWeb.full("""{"s":"part","n":9999999,"t":"${"a".repeat(LibreViewWeb.PART_CHARS)}"}"""))
    }

    @Test
    fun `a download's log line says its scheme, host, type and outcome, never its path, query or contents`() {
        assertEquals(
            "download scheme=blob host=www.libreview.com type=text/csv outcome=caught chars=816668",
            LibreViewWeb.logLine(
                "blob:https://www.libreview.com/0b1c2d3e-0000-4000-8000-000000000001",
                "text/csv",
                Outcome.Caught,
                "chars=816668",
            ),
        )
        val link = LibreViewWeb.logLine("https://files.example.com/Ana_Person_glucose.csv?X-Signature=secret", null, Outcome.Refused)
        assertEquals("download scheme=https host=files.example.com type=? outcome=refused", link)
        val data = LibreViewWeb.logLine("data:text/csv;base64,R2x1Y29zZSBEYXRh", "text/csv; charset=utf-8", Outcome.Refused)
        assertEquals("download scheme=data type=text/csv outcome=refused", data)
        assertEquals(
            "download scheme=blob host=www.libreview.com type=text/csv outcome=unread TypeError",
            LibreViewWeb.logLine("blob:https://www.libreview.com/1", "text/csv", Outcome.Unread, "TypeError"),
        )
        for (line in listOf(link, data)) {
            assertFalse(line, line.contains("Signature") || line.contains("Ana") || line.contains("R2x1"))
        }
    }

    @Test
    fun `the import's log line says its outcome and counts only`() {
        val t = ImportTally(readings = 8591, entries = 180, alreadyHere = 12, outsidePeriod = 331_245, skipped = 40)
        assertEquals(
            "import outcome=done added=8771 readings=8591 treatments=180 already=12 left-out=331245 skipped=40",
            LibreViewWeb.importLine(ImportState.Done(ImportSource.LibreView, t, Instant.EPOCH)),
        )
        assertEquals(
            "import outcome=failed why=UnknownDates added=0 readings=0 treatments=0 already=0 left-out=0 skipped=0",
            LibreViewWeb.importLine(ImportState.Failed(ImportSource.File, ImportFailure.UnknownDates("13/31/2026 08:00"), ImportTally())),
        )
    }

    @Test
    fun `LibreView's files are glucose files, other downloads aren't`() {
        val dir = File(javaClass.classLoader!!.getResource("history/libreview-us.csv")!!.toURI()).parentFile
        val files = dir.listFiles { f -> f.name.startsWith("libreview-") }.orEmpty()
        assertEquals(4, files.size)
        for (f in files) assertTrue(f.name, LibreViewWeb.glucoseFile(HistoryCsv.decode(f.readBytes())))
        assertFalse(LibreViewWeb.glucoseFile("%PDF-1.4\n% a report\n"))
        assertFalse(LibreViewWeb.glucoseFile("<!doctype html><html><body>Sign in</body></html>"))
        assertFalse(LibreViewWeb.glucoseFile("a,b,c\n1,2,3\n"))
        assertFalse(LibreViewWeb.glucoseFile(""))
    }
}
