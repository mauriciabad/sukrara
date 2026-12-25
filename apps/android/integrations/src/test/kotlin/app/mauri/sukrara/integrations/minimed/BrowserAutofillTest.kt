// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.content.ComponentName
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** When CareLink's sign-in says the browser won't ask the phone's password manager (#315). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class BrowserAutofillTest {
    private val other = ComponentName("org.example.passwords", "org.example.passwords.Fill")
    private val google = ComponentName("com.google.android.gms", "com.google.android.gms.autofill.service.AutofillService")

    @Test
    fun onlyAnotherPasswordManagerTheBrowserLeavesOut() {
        assertTrue(BrowserAutofill.unasked(other, 0))
        // the browser asks Android's service already
        assertFalse(BrowserAutofill.unasked(other, 1))
        // a browser that doesn't say (an older Chrome, one not built on it): never a guess
        assertFalse(BrowserAutofill.unasked(other, null))
        // Google's passwords are what the browser fills in by itself; with none on there is nothing to ask
        assertFalse(BrowserAutofill.unasked(google, 0))
        assertFalse(BrowserAutofill.unasked(null, 0))
    }

    @Test
    fun theSettingsOpenInThatBrowser() {
        val i = BrowserAutofill.settings("com.android.chrome")
        assertEquals("com.android.chrome", i.`package`)
        assertEquals(Intent.ACTION_APPLICATION_PREFERENCES, i.action)
        assertEquals(setOf(Intent.CATEGORY_DEFAULT, Intent.CATEGORY_APP_BROWSER, Intent.CATEGORY_PREFERENCE), i.categories)
    }
}
