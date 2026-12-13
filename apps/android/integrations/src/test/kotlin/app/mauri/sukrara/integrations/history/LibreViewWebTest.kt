// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.integrations.history.LibreViewWeb.Download
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * LibreView's page in Sukrara (docs/52 "LibreView in Sukrara"): which pages load inside, which downloads are taken and
 * how, and which files count as LibreView's glucose data (the repo's synthetic LibreView fixtures).
 */
class LibreViewWebTest {
    private val fake = "http://127.0.0.1:8766"

    @Test
    fun `https pages load inside, anything else never`() {
        assertTrue(LibreViewWeb.pageOk(LibreViewWeb.SITE))
        assertTrue(LibreViewWeb.pageOk("https://www.libreview.com/glucosereports"))
        // the export ends in a link to a file on another host (docs/52): it must reach the download listener
        assertTrue(LibreViewWeb.pageOk("https://bucket.example-storage.com/export.csv?X-Signature=abc"))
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
    fun `a download is a link, a page's blob or an inline file`() {
        val link = "https://bucket.example-storage.com/a.csv?sig=1"
        assertEquals(Download.Link(link), LibreViewWeb.download(link))
        val blob = "blob:https://www.libreview.com/0b1c2d3e-0000-4000-8000-000000000001"
        assertEquals(Download.Blob(blob), LibreViewWeb.download(blob))
        assertEquals(Download.Blob("blob:$fake/1"), LibreViewWeb.download("blob:$fake/1", fake))
        assertEquals(Download.Link("$fake/web/export.csv"), LibreViewWeb.download("$fake/web/export.csv", fake))
        assertEquals(Download.Refused, LibreViewWeb.download("blob:null/1"))
        assertEquals(Download.Refused, LibreViewWeb.download("http://example.com/a.csv"))
        assertEquals(Download.Refused, LibreViewWeb.download("ftp://example.com/a.csv"))
        assertEquals(Download.Refused, LibreViewWeb.download("$fake/web/export.csv"))
    }

    @Test
    fun `an inline file decodes base64 and percent-encoded, refuses what isn't one`() {
        val text = "Glucose Data,Generated on\r\nä,1+1"
        val b64 = "data:text/csv;base64," + Base64.getEncoder().encodeToString(text.toByteArray())
        assertArrayEquals(text.toByteArray(), (LibreViewWeb.download(b64) as Download.Inline).bytes)
        assertEquals("a,b\nc+d", LibreViewWeb.inline("data:text/csv,a%2Cb%0Ac+d")?.decodeToString())
        assertNull(LibreViewWeb.inline("data:text/csv;base64,@@@"))
        assertNull(LibreViewWeb.inline("data:no-comma"))
        assertEquals(Download.Refused, LibreViewWeb.download("data:text/csv;base64,%%%"))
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
