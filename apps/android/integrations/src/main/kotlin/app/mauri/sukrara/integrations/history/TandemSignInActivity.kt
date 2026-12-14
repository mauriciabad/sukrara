// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.integrations.minimed.CareLinkSignInActivity
import app.mauri.sukrara.integrations.minimed.WebSignIn

/**
 * Tandem Source's sign-in page (docs/54 I6): Tandem's own page in a WebView (CareLink's sign-in page, [WebSignIn]), where
 * the person signs in as on Tandem Source's site; the redirect back to Tandem Source ([TandemSignIn.redirect]) is caught
 * before it loads and its URL handed back. An Auth Tab can't catch it: that redirect is Tandem's https address, not a
 * scheme of Sukrara's. Sukrara never sees the password; the page's cookies and storage are cleared before and after.
 *
 * Started with [Contract]; its result is the URL the page came back with, null when the person closed it. https pages
 * only (http only to this phone's loopback or the emulator's host: a debug build's `TANDEM` fake).
 */
class TandemSignInActivity : ComponentActivity() {
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL)
        val redirect = intent.getStringExtra(EXTRA_REDIRECT)?.let(Uri::parse)
        if (url == null || redirect == null || !CareLinkSignInActivity.pageOk(url)) {
            done(null)
            return
        }
        setContent {
            SukraraTheme {
                WebSignIn(url, stringResource(R.string.in_tandem_title), { isRedirect(it, redirect) }, ::done)
            }
        }
    }

    private fun done(callback: String?) {
        if (done) return
        done = true
        if (callback != null) {
            setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_CALLBACK, callback))
        } else {
            setResult(Activity.RESULT_CANCELED)
        }
        finish()
    }

    /** Opens [TandemSignIn.page]; the URL it came back with, null when the person closed it. */
    class Contract : ActivityResultContract<TandemSignIn, String?>() {
        override fun createIntent(
            context: Context,
            input: TandemSignIn,
        ): Intent =
            Intent(context, TandemSignInActivity::class.java)
                .putExtra(EXTRA_URL, input.page)
                .putExtra(EXTRA_REDIRECT, input.redirect)

        override fun parseResult(
            resultCode: Int,
            intent: Intent?,
        ): String? = if (resultCode == Activity.RESULT_OK) intent?.getStringExtra(EXTRA_CALLBACK) else null
    }

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_REDIRECT = "redirect"
        private const val EXTRA_CALLBACK = "callback"

        /** [u] is the sign-in's way back: the redirect's scheme, host, port and path. */
        fun isRedirect(
            u: Uri,
            redirect: Uri,
        ): Boolean =
            u.scheme.equals(redirect.scheme, ignoreCase = true) &&
                u.host.equals(redirect.host, ignoreCase = true) &&
                u.port == redirect.port &&
                u.path == redirect.path
    }
}
