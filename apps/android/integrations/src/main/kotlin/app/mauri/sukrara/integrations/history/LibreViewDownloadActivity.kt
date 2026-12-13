// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.mauri.sukrara.designsystem.banner.NoticeAction
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.motion.Swap
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.integrations.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * LibreView's website inside Sukrara (docs/52 "LibreView in Sukrara", #299): the person signs in, types LibreView's code,
 * ticks its captcha and taps *Download glucose data*, all themselves; the file that download hands the browser is taken
 * here ([LibreViewWeb.download]) instead of landing in Downloads, checked ([LibreViewWeb.glucoseFile]), left in this
 * app's cache ([inbox]) and the page closes: Import history imports it at once. Nothing on the page is scripted, filled or
 * clicked by Sukrara; a `blob:` download is read back from the page (the one script run, after the person's download).
 *
 * The page's cookies and storage are cleared when it opens and when it closes (no LibreView session, form or password is
 * kept by Sukrara). Its result: [Result.Caught], [Result.Browser] (the person chose their own browser: Import history
 * shows the file's steps) or [Result.Closed]. Handles rotation and dark mode itself, so the captcha isn't lost.
 */
class LibreViewDownloadActivity : ComponentActivity() {
    private var view: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val email = intent.getStringExtra(EXTRA_EMAIL).orEmpty()
        val fake = intent.getStringExtra(EXTRA_FAKE)
        val start = intent.getStringExtra(EXTRA_START)?.takeIf { LibreViewWeb.pageOk(it, fake) } ?: LibreViewWeb.SITE
        if (savedInstanceState == null) inbox(this).delete()
        setContent {
            SukraraTheme {
                LibreViewPage(
                    email = email,
                    start = start,
                    fake = fake,
                    made = { view = it },
                    caught = { done(Result.Caught) },
                    browser = {
                        open(this, LibreViewWeb.SITE)
                        done(Result.Browser)
                    },
                    close = { done(Result.Closed) },
                )
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            clear(view)
            view?.destroy()
            view = null
        }
        super.onDestroy()
    }

    private fun done(result: Result) {
        if (isFinishing) return
        setResult(
            if (result ==
                Result.Closed
            ) {
                Activity.RESULT_CANCELED
            } else {
                Activity.RESULT_OK
            },
            Intent().putExtra(EXTRA_RESULT, result.name),
        )
        finish()
    }

    /** How the page ended. */
    enum class Result {
        /** LibreView's glucose file is in [inbox]: import it. */
        Caught,

        /** The person went to their own browser: the file's steps, *Choose the file*. */
        Browser,

        /** Closed (the close button, Back on LibreView's first page): nothing. */
        Closed,
    }

    /** What the page opens with: the app's LibreView account (the steps' *sign in as*), and a debug build's fake. */
    data class Page(
        val email: String = "",
        /** A debug build's `LIBREVIEW_WEB` fake (its start page; `scheme://host:port` may load inside): null = LibreView. */
        val fake: String? = null,
    )

    class Contract : ActivityResultContract<Page, Result>() {
        override fun createIntent(
            context: Context,
            input: Page,
        ): Intent =
            Intent(context, LibreViewDownloadActivity::class.java)
                .putExtra(EXTRA_EMAIL, input.email)
                .apply {
                    input.fake?.let {
                        putExtra(EXTRA_START, it)
                        putExtra(EXTRA_FAKE, origin(it))
                    }
                }

        override fun parseResult(
            resultCode: Int,
            intent: Intent?,
        ): Result =
            intent
                ?.getStringExtra(EXTRA_RESULT)
                ?.let { r -> Result.entries.firstOrNull { it.name == r } }
                ?.takeIf { resultCode == Activity.RESULT_OK }
                ?: Result.Closed
    }

    companion object {
        private const val EXTRA_EMAIL = "email"
        private const val EXTRA_START = "start"
        private const val EXTRA_FAKE = "fake"
        private const val EXTRA_RESULT = "result"

        /** Where the caught file waits for Import history (this app's cache; deleted once read, and when the page opens). */
        fun inbox(context: Context): File = File(context.cacheDir, "libreview-download.csv")

        /** Reads and deletes [inbox]: the caught file's text, null when there is none. */
        fun take(context: Context): String? {
            val f = inbox(context)
            return try {
                if (f.exists()) f.readText() else null
            } finally {
                f.delete()
            }
        }

        /** Cookies, web storage and cache of the page, gone (nothing of LibreView's session is kept). */
        fun clear(view: WebView?) {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            view?.clearCache(true)
            view?.clearFormData()
            view?.clearHistory()
        }

        private fun origin(url: String): String? =
            runCatching { Uri.parse(url) }.getOrNull()?.let { u ->
                u.scheme?.let { s -> u.host?.let { h -> "$s://$h${if (u.port >= 0) ":${u.port}" else ""}" } }
            }
    }
}

/** What the strip above LibreView's page says. */
private sealed interface Strip {
    /** Sign in, then *Download glucose data*. */
    data object Guide : Strip

    /** The file is being taken. */
    data object Taking : Strip

    /** It didn't come through (no internet, LibreView stopped it): tap *Download glucose data* again. */
    data object Failed : Strip

    /** The download wasn't LibreView's glucose data (a PDF report): tap *Download glucose data*. */
    data object NotGlucose : Strip

    /** LibreView didn't open (no internet, LibreView down): *Try again*. */
    data object NoPage : Strip
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LibreViewPage(
    email: String,
    start: String,
    fake: String?,
    made: (WebView) -> Unit,
    caught: () -> Unit,
    browser: () -> Unit,
    close: () -> Unit,
) {
    val holder = remember { arrayOfNulls<WebView>(1) }
    var strip by remember { mutableStateOf<Strip>(Strip.Guide) }
    var progress by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val context = LocalContext.current
    BackHandler {
        val w = holder[0]
        if (w != null && w.canGoBack()) w.goBack() else close()
    }
    LaunchedEffect(strip) {
        if (strip == Strip.Failed || strip == Strip.NotGlucose) haptics.reject()
    }
    val take: (LibreViewWeb.Download, String) -> Unit = { download, userAgent ->
        if (strip != Strip.Taking) {
            strip = Strip.Taking
            scope.launch {
                val view = holder[0]
                val text =
                    when (download) {
                        is LibreViewWeb.Download.Link -> withContext(Dispatchers.IO) { fetch(download.url, userAgent) }
                        is LibreViewWeb.Download.Blob -> view?.let { readBlob(it, download.url) }
                        is LibreViewWeb.Download.Inline -> HistoryCsv.decode(download.bytes)
                        LibreViewWeb.Download.Refused -> null
                    }
                strip =
                    when {
                        text == null -> {
                            Strip.Failed
                        }

                        !LibreViewWeb.glucoseFile(text) -> {
                            Strip.NotGlucose
                        }

                        else -> {
                            val kept =
                                withContext(Dispatchers.IO) {
                                    runCatching { LibreViewDownloadActivity.inbox(context).writeText(text) }.isSuccess
                                }
                            if (kept) {
                                haptics.confirm()
                                caught()
                                Strip.Taking
                            } else {
                                Strip.Failed
                            }
                        }
                    }
            }
        }
    }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(stringResource(R.string.in_lv_title)) },
                    navigationIcon = {
                        IconButton(onClick = close) {
                            Icon(painterResource(DsR.drawable.ds_ic_close), contentDescription = stringResource(R.string.in_lv_web_close))
                        }
                    },
                    actions = {
                        IconButton(onClick = browser) {
                            Icon(
                                painterResource(DsR.drawable.ds_ic_open_in_new),
                                contentDescription = stringResource(R.string.in_lv_web_browser),
                            )
                        }
                    },
                )
                // the line steps aside while the keyboard is up (the page's fields need the room, in landscape most)
                Reveal(!WindowInsets.isImeVisible) {
                    Swap(strip, Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) { s ->
                        StripCard(s, email, browser) {
                            strip = Strip.Guide
                            holder[0]?.reload()
                        }
                    }
                }
                Reveal(progress in 1..99) {
                    LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                }
            }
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
            factory = { context ->
                libreViewWebView(
                    context,
                    start,
                    fake,
                    onProgress = { progress = it },
                    onNoPage = { strip = Strip.NoPage },
                    onDownload = take,
                ).also {
                    holder[0] = it
                    made(it)
                }
            },
        )
    }
    DisposableEffect(Unit) { onDispose { holder[0] = null } }
}

@Composable
private fun StripCard(
    strip: Strip,
    email: String,
    browser: () -> Unit,
    retry: () -> Unit,
) {
    when (strip) {
        Strip.Guide -> {
            NoticeCard(
                if (email.isEmpty()) {
                    stringResource(R.string.in_lv_web_guide)
                } else {
                    stringResource(R.string.in_lv_web_guide_as, email)
                },
            )
        }

        Strip.Taking -> {
            NoticeCard(stringResource(R.string.in_lv_web_taking)) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }

        Strip.Failed -> {
            // the way that always works: their own browser, then *Choose the file*
            NoticeCard(
                stringResource(R.string.in_lv_web_failed),
                tone = NoticeTone.Warning,
                action = NoticeAction(stringResource(R.string.in_lv_web_browser), browser),
            )
        }

        Strip.NotGlucose -> {
            NoticeCard(stringResource(R.string.in_lv_web_not_glucose), tone = NoticeTone.Warning)
        }

        Strip.NoPage -> {
            NoticeCard(
                stringResource(R.string.in_lv_web_no_page),
                tone = NoticeTone.Warning,
                action = NoticeAction(stringResource(DsR.string.ds_online_try_again), retry),
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun libreViewWebView(
    context: Context,
    start: String,
    fake: String?,
    onProgress: (Int) -> Unit,
    onNoPage: () -> Unit,
    onDownload: (LibreViewWeb.Download, String) -> Unit,
): WebView =
    WebView(context).apply {
        // the page's own size: AndroidView's default (wrap content) leaves LibreView's `100vh` layout at 0 px tall
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        // a fresh visit: nothing left from an earlier one
        LibreViewDownloadActivity.clear(this)
        // LibreView's site (its sign-in, its captcha) needs JavaScript and storage; nothing of Sukrara's is exposed to it
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setSupportMultipleWindows(false)
        // as Chrome lays it out: LibreView's site is made for computers (its viewport, pinch to zoom)
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        // the captcha's frame (google.com) keeps its cookies as in a browser; all cleared when the page closes
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        val agent = settings.userAgentString
        webChromeClient =
            object : WebChromeClient() {
                override fun onProgressChanged(
                    view: WebView,
                    newProgress: Int,
                ) = onProgress(newProgress)
            }
        webViewClient =
            object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean {
                    // frames (the captcha's) load as the page asks; only where the page itself goes is checked
                    if (!request.isForMainFrame) return false
                    val url = request.url.toString()
                    // https stays here (a help page: Back returns; the export's file link: the download below);
                    // a mail or phone link goes to its app; any other scheme never opens
                    if (LibreViewWeb.pageOk(url, fake)) return false
                    if (request.url.scheme?.lowercase() in setOf("mailto", "tel")) open(context, url)
                    return true
                }

                override fun onPageStarted(
                    view: WebView,
                    url: String?,
                    favicon: Bitmap?,
                ) = onProgress(1)

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError,
                ) {
                    if (request.isForMainFrame) onNoPage()
                }
            }
        setDownloadListener { url, userAgent, _, _, _ -> onDownload(LibreViewWeb.download(url, fake), userAgent ?: agent) }
        loadUrl(start)
    }

private val client by lazy {
    OkHttpClient
        .Builder()
        .followRedirects(false)
        .callTimeout(2, TimeUnit.MINUTES)
        .build()
}

/**
 * The file at [url] (LibreView's host, checked by [LibreViewWeb.download]) as the browser downloads it: one GET with the
 * page's own cookies and user agent, redirects only within LibreView's hosts, at most [LibreViewWeb.MAX_BYTES].
 */
private fun fetch(
    url: String,
    userAgent: String,
): String? =
    runCatching {
        var at = url
        repeat(MAX_REDIRECTS + 1) {
            val request =
                Request
                    .Builder()
                    .url(at)
                    .header("User-Agent", userAgent)
                    .apply { CookieManager.getInstance().getCookie(at)?.let { header("Cookie", it) } }
                    .build()
            client.newCall(request).execute().use { r ->
                if (r.isRedirect) {
                    val next =
                        r.header("Location")?.let {
                            r.request.url
                                .resolve(it)
                                ?.toString()
                        }
                    if (next == null || LibreViewWeb.download(next) !is LibreViewWeb.Download.Link) return null
                    at = next
                    return@repeat
                }
                if (!r.isSuccessful) return null
                val body = r.body ?: return null
                if (body.contentLength() > LibreViewWeb.MAX_BYTES) return null
                val bytes = body.byteStream().use { it.readNBytes(LibreViewWeb.MAX_BYTES + 1) }
                return if (bytes.size > LibreViewWeb.MAX_BYTES) null else HistoryCsv.decode(bytes)
            }
        }
        null
    }.getOrNull()

private const val MAX_REDIRECTS = 3

/**
 * A `blob:` file the page made (LibreView's own origin, checked by [LibreViewWeb.download]) read back from the page: its
 * text, or null when it's gone or too big. The only script Sukrara runs on the page, after the person's download.
 */
private suspend fun readBlob(
    view: WebView,
    url: String,
): String? {
    val script =
        """
        (function(){try{var x=new XMLHttpRequest();x.open('GET',${JsonPrimitive(url)},false);x.send();
        if(x.status!==200&&x.status!==0)return null;var t=x.responseText;return t.length>${LibreViewWeb.MAX_BYTES}?null:t;}
        catch(e){return null;}})()
        """.trimIndent()
    val raw =
        suspendCancellableCoroutine { c -> view.evaluateJavascript(script) { if (c.isActive) c.resumeWith(kotlin.Result.success(it)) } }
    return runCatching {
        Json
            .parseToJsonElement(raw ?: "null")
            .jsonPrimitive
            .takeIf { it.isString }
            ?.content
    }.getOrNull()
}

private fun open(
    context: Context,
    url: String,
) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
