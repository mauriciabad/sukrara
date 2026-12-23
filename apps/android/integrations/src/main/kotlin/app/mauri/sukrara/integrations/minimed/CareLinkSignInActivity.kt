// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.browser.auth.AuthTabIntent
import androidx.browser.customtabs.CustomTabsClient
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * CareLink's sign-in page (docs/51 D5): Medtronic's page in the system browser's **Auth Tab** (androidx.browser, Chrome
 * 137+), which hands back the redirect to `com.medtronic.carepartner:` without any intent filter (no clash with the
 * CareLink Connect app; the scheme is never declared in a manifest); where the browser has no Auth Tab, a **WebView** in
 * this activity catches the redirect itself, and its cookies and storage are cleared after. The browser brings the
 * password manager, the captcha and the email code as Medtronic made them; Sukrara never sees the password.
 *
 * Started with [Contract] (the page and the scheme from [CareLinkChannel.begin]); its result is the URL the page came
 * back with, null when the person closed it. https pages only (http only to this phone's loopback or the emulator's host:
 * a debug build's fake, `tools/carelink-probe/fake.py`).
 */
class CareLinkSignInActivity : ComponentActivity() {
    private lateinit var authTab: ActivityResultLauncher<Intent>
    private var launched = false
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        authTab =
            AuthTabIntent.registerActivityResultLauncher(this) { r ->
                done(if (r.resultCode == AuthTabIntent.RESULT_OK) r.resultUri?.toString() else null)
            }
        val url = intent.getStringExtra(EXTRA_URL)
        val scheme = intent.getStringExtra(EXTRA_SCHEME)
        if (url == null || scheme.isNullOrEmpty() || !pageOk(url)) {
            done(null)
            return
        }
        launched = savedInstanceState?.getBoolean(LAUNCHED) ?: false
        val browser = if (intent.getBooleanExtra(EXTRA_WEBVIEW, false)) null else authTabBrowser(this)
        if (browser != null) {
            if (!launched) {
                launched = true
                val b = AuthTabIntent.Builder()
                // no session kept in the browser: each sign-in asks for the password (as the Mac's)
                if (CustomTabsClient.isEphemeralBrowsingSupported(this, browser)) b.setEphemeralBrowsingEnabled(true)
                val tab = b.build()
                tab.intent.setPackage(browser)
                tab.launch(authTab, Uri.parse(url), scheme)
            }
        } else {
            setContent {
                SukraraTheme {
                    WebSignIn(
                        url,
                        stringResource(R.string.in_carelink_signin_title),
                        { it.scheme.equals(scheme, ignoreCase = true) },
                        ::done,
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(LAUNCHED, launched)
    }

    private fun done(callback: String?) {
        if (done) return
        done = true
        if (callback !=
            null
        ) {
            setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_CALLBACK, callback))
        } else {
            setResult(Activity.RESULT_CANCELED)
        }
        finish()
    }

    /** The page CareLink's channel gave, as [CareLinkChannel.begin] says it, to open here. */
    data class Page(
        val url: String,
        val scheme: String,
        /** The WebView even where an Auth Tab could open (a debug walk of the fallback). */
        val webView: Boolean = false,
    )

    /** Opens the page; the URL it came back with, null when the person closed it. */
    class Contract : ActivityResultContract<Page, String?>() {
        override fun createIntent(
            context: Context,
            input: Page,
        ): Intent =
            Intent(context, CareLinkSignInActivity::class.java)
                .putExtra(EXTRA_URL, input.url)
                .putExtra(EXTRA_SCHEME, input.scheme)
                .putExtra(EXTRA_WEBVIEW, input.webView)

        override fun parseResult(
            resultCode: Int,
            intent: Intent?,
        ): String? = if (resultCode == Activity.RESULT_OK) intent?.getStringExtra(EXTRA_CALLBACK) else null
    }

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_SCHEME = "scheme"
        private const val EXTRA_WEBVIEW = "webview"
        private const val EXTRA_CALLBACK = "callback"
        private const val LAUNCHED = "launched"

        /** The browser that opens an Auth Tab (the default one, if it can), null = none: the WebView. */
        fun authTabBrowser(context: Context): String? =
            CustomTabsClient.getPackageName(context, null)?.takeIf { CustomTabsClient.isAuthTabSupported(context, it) }

        /** https, or http only to this phone's loopback or the emulator's host (a debug build's fake). */
        fun pageOk(url: String): Boolean {
            val u = runCatching { Uri.parse(url) }.getOrNull() ?: return false
            return when (u.scheme?.lowercase()) {
                "https" -> true
                "http" -> u.host in LOCAL
                else -> false
            }
        }

        private val LOCAL = setOf("127.0.0.1", "localhost", "10.0.2.2")

        /** Cookies and web storage of the WebView's sign-in, gone (nothing of Medtronic's page is kept). */
        fun clear(view: WebView?) {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            view?.clearCache(true)
            view?.clearHistory()
        }
    }
}

/**
 * A sign-in page in a WebView (CareLink's fallback, Tandem Source's page): the service's page under [title] with a close
 * button; the redirect [catches] is caught before it loads and handed to [done] (null: closed). Its cookies and storage
 * are cleared before and after: nothing of the service's page is kept.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WebSignIn(
    url: String,
    title: String,
    catches: (Uri) -> Boolean,
    done: (String?) -> Unit,
) {
    val holder = remember { arrayOfNulls<WebView>(1) }
    // Back inside the site goes back a page of it; on its first page the activity closes with the system's own motion
    var inside by remember { mutableStateOf(false) }
    BackHandler(enabled = inside) { holder[0]?.goBack() }
    DisposableEffect(Unit) {
        onDispose {
            CareLinkSignInActivity.clear(holder[0])
            holder[0]?.destroy()
        }
    }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = { done(null) }) {
                        Icon(
                            painterResource(DsR.drawable.ds_ic_close),
                            contentDescription = stringResource(R.string.in_carelink_signin_close),
                        )
                    }
                },
            )
        },
    ) { padding ->
        AndroidView(
            // the page shrinks above the keyboard (the fields and its button stay reachable)
            modifier =
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding()
                    .fillMaxSize(),
            factory = { context -> signInWebView(context, url, catches, done) { inside = it }.also { holder[0] = it } },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun signInWebView(
    context: Context,
    url: String,
    catches: (Uri) -> Boolean,
    done: (String?) -> Unit,
    onHistory: (canGoBack: Boolean) -> Unit,
): WebView =
    WebView(context).apply {
        // a fresh sign-in: nothing left from an earlier one
        CareLinkSignInActivity.clear(this)
        // the service's page (Medtronic's Auth0, Tandem's sign-in) needs JavaScript and storage; nothing of Sukrara's is exposed to it
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        webViewClient =
            object : WebViewClient() {
                override fun doUpdateVisitedHistory(
                    view: WebView,
                    url: String?,
                    isReload: Boolean,
                ) = onHistory(view.canGoBack())

                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean {
                    val u = request.url
                    if (catches(u)) {
                        done(u.toString())
                        return true
                    }
                    // https only (a debug build's fake: loopback); anything else never loads here
                    return !CareLinkSignInActivity.pageOk(u.toString())
                }
            }
        loadUrl(url)
    }
