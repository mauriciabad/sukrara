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
import android.text.format.Formatter
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.mauri.sukrara.designsystem.banner.NoticeAction
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.motion.Swap
import app.mauri.sukrara.designsystem.openWeb
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.integrations.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.Instant
import java.util.UUID
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * LibreView's website inside Sukrara (docs/52 "LibreView in Sukrara", "LibreView's real download", #299): the person signs
 * in, types LibreView's code, ticks its captcha and taps *Download glucose data*, all themselves; the file that download
 * hands the browser (a `blob:` the page made, [LibreViewWeb.pageBlob]) is read back from the page instead of landing in
 * Downloads, checked ([LibreViewWeb.glucoseFile]), left in this app's cache ([inbox]) and the page closes: Import history
 * imports it at once. Nothing on the page is filled or clicked by Sukrara; the read back is the only script it runs there,
 * after the person's download. Each download leaves one log line ([LibreViewWeb.logLine]), release builds too.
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
        if (savedInstanceState == null) drop(this)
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

        /**
         * Where the caught file waits for Import history (this app's cache, the whole file as LibreView gave it, #302;
         * moved to the import's own when Import history takes it, deleted when the page opens).
         */
        fun inbox(context: Context): File = File(context.cacheDir, "libreview-download.csv")

        /** Where the page's file is written as it comes ([HistorySpool]), until it is whole and LibreView's glucose data. */
        fun part(context: Context): File = File(context.cacheDir, "libreview-download.part")

        /** Leaves the caught file for Import history; false when the cache refused it. */
        fun keep(
            context: Context,
            file: ImportText.Spooled,
        ): Boolean = file.file.renameTo(inbox(context))

        /** Whether a caught file waits, left less than [WAITING] ago (its page closed without Import history taking it). */
        fun waiting(
            context: Context,
            now: Long = System.currentTimeMillis(),
        ): Boolean = inbox(context).let { it.exists() && now - it.lastModified() in 0..WAITING_MS }

        /** Takes [inbox] for the import (moved out of the page's way; the import deletes it): null when there is none. */
        fun take(context: Context): ImportText.Spooled? {
            val f = inbox(context)
            if (!f.exists()) return null
            val to = File(HistorySpool.dir(context), "libreview.csv").also { it.parentFile?.mkdirs() }
            return if (f.renameTo(to)) ImportText.Spooled(to) else null.also { drop(context) }
        }

        private fun drop(context: Context) {
            inbox(context).delete()
            part(context).delete()
        }

        /** A caught file older than this is never imported by itself (the person may have moved on). */
        private const val WAITING_MS = 30 * 60 * 1000L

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

/** How much of the page's file is taken: characters of [total] (0: not known yet). */
private data class Taken(
    val read: Long = 0,
    val total: Long = 0,
)

/** What the strip above LibreView's page says. */
private sealed interface Strip {
    /** Sign in, then *Download glucose data*. */
    data object Guide : Strip

    /** LibreView builds the export the page asked for (its server, then the page's own fetch): until the download. */
    data object Preparing : Strip

    /** The file is being taken (how far: [Taken]). */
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
    var taken by remember { mutableStateOf(Taken()) }
    var progress by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val context = LocalContext.current
    // Back inside LibreView goes back a page of it; on its first page the activity closes with the system's own motion
    var inside by remember { mutableStateOf(false) }
    BackHandler(enabled = inside) { holder[0]?.goBack() }
    LaunchedEffect(strip) {
        if (strip == Strip.Failed || strip == Strip.NotGlucose) haptics.reject()
        // no download after the export: back to the guide line (the person may tap Download glucose data again)
        if (strip == Strip.Preparing) {
            delay(PREPARING_MS)
            strip = Strip.Guide
        }
    }
    val take: (String, String?) -> Unit = { url, mime ->
        val view = holder[0]

        fun log(
            outcome: LibreViewWeb.Outcome,
            detail: String? = null,
        ) = Log.i(LibreViewWeb.TAG, LibreViewWeb.logLine(url, mime, outcome, detail))
        when {
            strip == Strip.Taking -> {
                log(LibreViewWeb.Outcome.Busy)
            }

            view == null || !LibreViewWeb.pageBlob(url, view.url, fake) -> {
                // not the page's own file: LibreView's download is always one (docs/52)
                log(LibreViewWeb.Outcome.Refused)
                strip = Strip.Failed
            }

            else -> {
                strip = Strip.Taking
                taken = Taken()
                scope.launch {
                    // the whole file streams to this app's cache as it comes (#302: never held whole)
                    val spool = withContext(Dispatchers.IO) { HistorySpool(LibreViewDownloadActivity.part(context)) }
                    val read = readBlob(view, url, spool) { r, t -> taken = Taken(r, t) }
                    val file = withContext(Dispatchers.IO) { if (read.isFailure) null.also { spool.abandon() } else spool.finish() }
                    val sizes = "chars=${spool.chars}"
                    strip =
                        when {
                            file == null -> {
                                log(LibreViewWeb.Outcome.Unread, read.exceptionOrNull()?.message ?: "too big")
                                Strip.Failed
                            }

                            !withContext(Dispatchers.Default) { LibreViewWeb.glucoseFile(spool.start) } -> {
                                withContext(Dispatchers.IO) { file.delete() }
                                log(LibreViewWeb.Outcome.NotGlucose, sizes)
                                Strip.NotGlucose
                            }

                            else -> {
                                val kept = withContext(Dispatchers.IO) { LibreViewDownloadActivity.keep(context, file) }
                                if (kept) {
                                    log(LibreViewWeb.Outcome.Caught, sizes)
                                    haptics.confirm()
                                    caught()
                                    Strip.Taking
                                } else {
                                    log(LibreViewWeb.Outcome.NotKept, sizes)
                                    Strip.Failed
                                }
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
                // in a low window (landscape) the line steps aside while the keyboard is up: the page's fields need the
                // room. In a tall one it stays: a page that moves under a focused field leaves the password manager's
                // list where the field was, or closes it (#315)
                val tall = LocalConfiguration.current.screenHeightDp >= TALL_DP
                Reveal(tall || !WindowInsets.isImeVisible) {
                    Swap(strip, Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) { s ->
                        StripCard(s, taken, email, browser) {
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
                    onHistory = { inside = it },
                    onNoPage = { strip = Strip.NoPage },
                    onExport = { if (strip != Strip.Taking) strip = Strip.Preparing },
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
    taken: Taken,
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

        Strip.Preparing -> {
            NoticeCard(stringResource(R.string.in_lv_web_preparing)) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }

        Strip.Taking -> {
            // the file's size as it streams in (LibreView's holds the whole history: tens of MB)
            NoticeCard(stringResource(R.string.in_lv_web_taking)) {
                val context = LocalContext.current
                if (taken.total > 0) {
                    val target = (taken.read.toFloat() / taken.total).coerceIn(0f, 1f)
                    val shown by animateFloatAsState(target, Motion.defaultSpatial(LocalReducedMotion.current), label = "taken")
                    LinearProgressIndicator(progress = { shown }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    Text(
                        stringResource(
                            R.string.in_lv_web_taking_size,
                            Formatter.formatShortFileSize(context, taken.read),
                            Formatter.formatShortFileSize(context, taken.total),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }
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
    onHistory: (canGoBack: Boolean) -> Unit,
    onNoPage: () -> Unit,
    onExport: () -> Unit,
    onDownload: (String, String?) -> Unit,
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
        webChromeClient =
            object : WebChromeClient() {
                override fun onProgressChanged(
                    view: WebView,
                    newProgress: Int,
                ) = onProgress(newProgress)
            }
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
                    // frames (the captcha's) load as the page asks; only where the page itself goes is checked
                    if (!request.isForMainFrame) return false
                    val url = request.url.toString()
                    // https stays here (a help page: Back returns); a mail or phone link goes to its app; any other
                    // scheme never opens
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

                // only looked at, never answered (null: the request goes on unchanged): the page asked LibreView for
                // its export, so the person waits on LibreView until the download
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse? {
                    if (LibreViewWeb.exportRequest(request.url.toString(), request.method, fake)) view.post { onExport() }
                    return null
                }
            }
        setDownloadListener { url, _, _, mime, _ -> onDownload(url, mime) }
        loadUrl(start)
    }

/**
 * The `blob:` file the page made ([LibreViewWeb.pageBlob]) read back from the page into [spool], part by part ([progress]:
 * characters read of all), or a failure whose message is the reason for the log (the browser's error name, `gone`,
 * `timeout`, `too big`). The page reads its own blob asynchronously ([LibreViewWeb.readScript]: LibreView's pages forbid
 * synchronous requests); on the main thread only the page's answers arrive, each part is decoded and written off it. Only
 * after the person's download; nothing is sent anywhere.
 */
private suspend fun readBlob(
    view: WebView,
    url: String,
    spool: HistorySpool,
    progress: (Long, Long) -> Unit,
): kotlin.Result<Unit> {
    val key = "sukraraFile" + UUID.randomUUID().toString().replace("-", "")
    return try {
        view.evaluate(LibreViewWeb.readScript(url, key))
        withTimeoutOrNull(READ_TIMEOUT_MS) { readParts(view, key, spool, progress) } ?: failed("timeout")
    } finally {
        runCatching { view.evaluateJavascript(LibreViewWeb.dropScript(key), null) }
    }
}

/**
 * The read's parts as [LibreViewWeb.pollScript] hands them over: asked for on the main thread (the page's answers
 * arrive there), each one decoded and written to [spool] on another while the next is asked for (at most [AHEAD] waiting).
 */
private suspend fun readParts(
    view: WebView,
    key: String,
    spool: HistorySpool,
    progress: (Long, Long) -> Unit,
): kotlin.Result<Unit> =
    coroutineScope {
        val parts = Channel<String>(AHEAD)
        val asking =
            launch {
                var at = 0L
                while (true) {
                    val raw = view.evaluate(LibreViewWeb.pollScript(key, at)) ?: "null"
                    if (LibreViewWeb.waiting(raw)) {
                        delay(POLL_MS)
                        continue
                    }
                    parts.send(raw)
                    // an error, the page's file gone, or its last part: nothing more to ask
                    if (!LibreViewWeb.full(raw)) break
                    at += LibreViewWeb.PART_CHARS
                }
                parts.close()
            }
        val result =
            withContext(Dispatchers.IO) {
                var read = 0L
                for (raw in parts) {
                    when (val p = LibreViewWeb.poll(raw)) {
                        LibreViewWeb.Poll.Waiting -> {
                            continue
                        }

                        is LibreViewWeb.Poll.Failed -> {
                            return@withContext failed(p.reason)
                        }

                        is LibreViewWeb.Poll.Part -> {
                            spool.add(p.text)
                            read += p.text.length
                            progress(read, p.total)
                            if (spool.tooBig) return@withContext failed("too big")
                            if (read >= p.total) return@withContext kotlin.Result.success(Unit)
                            if (p.text.isEmpty()) return@withContext failed("short")
                        }
                    }
                }
                failed("short")
            }
        asking.cancel()
        result
    }

/** Parts asked for ahead of the one being written (each about [LibreViewWeb.PART_CHARS] characters). */
private const val AHEAD = 2

private fun failed(reason: String): kotlin.Result<Unit> = kotlin.Result.failure(IllegalStateException(reason))

/** A window at least this tall keeps the line above the page while the keyboard is up. */
private const val TALL_DP = 600

private const val POLL_MS = 100L

/** How long *LibreView is preparing your file…* waits for the download before the guide line is back. */
private const val PREPARING_MS = 2 * 60_000L
private const val READ_TIMEOUT_MS = 5 * 60_000L

/** [script]'s result on the page (JSON, as `evaluateJavascript` gives it). */
private suspend fun WebView.evaluate(script: String): String? =
    suspendCancellableCoroutine { c -> evaluateJavascript(script) { if (c.isActive) c.resumeWith(kotlin.Result.success(it)) } }

private fun open(
    context: Context,
    url: String,
) {
    context.openWeb(url)
}
