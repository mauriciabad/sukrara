// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import android.app.Activity
import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.integrations.history.LibreViewDownloadActivity.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * LibreView's page in Sukrara hands its caught file to Import history through this app's cache once (read, then gone),
 * and its result says what the person did (docs/52 "LibreView in Sukrara").
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LibreViewDownloadTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val contract = LibreViewDownloadActivity.Contract()

    @Test fun `the caught file is read once, then gone`() {
        LibreViewDownloadActivity.inbox(app).writeText("Glucose Data,Generated on\r\n")
        assertEquals("Glucose Data,Generated on\r\n", LibreViewDownloadActivity.take(app))
        assertFalse(LibreViewDownloadActivity.inbox(app).exists())
        assertNull(LibreViewDownloadActivity.take(app))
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
