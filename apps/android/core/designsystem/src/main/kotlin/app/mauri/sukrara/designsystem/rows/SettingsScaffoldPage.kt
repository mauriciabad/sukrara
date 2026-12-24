// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.rows

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.banner.LocalNoticeContainer
import app.mauri.sukrara.designsystem.message.MessageHost
import app.mauri.sukrara.designsystem.motion.LocalPageBack
import app.mauri.sukrara.designsystem.motion.ScreenHost
import com.android.settingslib.spa.framework.compose.LocalNavController
import com.android.settingslib.spa.framework.compose.NavControllerWrapper
import com.android.settingslib.spa.framework.theme.SettingsTheme
import com.android.settingslib.spa.widget.scaffold.SettingsScaffold
import kotlin.math.abs

/**
 * The look of every settings page and its dialogs: SPA's SettingsTheme (the device's dynamic colours, the Settings
 * typography in the device's fonts, onSurface content). The glucose card inside a page keeps the app's own theme
 * (`SukraraTheme` around it): the one renderer draws it as everywhere else.
 */
@Composable
fun SettingsChrome(content: @Composable () -> Unit) =
    SettingsTheme {
        // a notice on a settings page (surfaceContainer) is SPA's banner colour, as home's is one step off its page
        CompositionLocalProvider(LocalNoticeContainer provides MaterialTheme.colorScheme.surface, content = content)
    }

/**
 * One settings page, SPA's SettingsScaffold in [SettingsChrome]: the large [title] (it matches the row that opened
 * it) expanded on open and collapsing into the top bar as the page scrolls, the expressive round back button
 * (what the back gesture does in a [ScreenHost], [onBack] outside one), the page in surfaceContainer. [content] scrolls in a column laid out like SPA's RegularScaffold: SPA's
 * widgets bring their own 16 dp side margin, other content adds it. [scroll] false: the content scrolls itself (a page
 * from another feature) and fills the space below the bar. [snackbar]: the page's own messages, above the navigation bar;
 * why something is greyed ([Greyed]) shows in it too. [actions]: icon buttons at the top bar's end (delete a
 * draft).
 */
@Composable
fun SettingsScaffoldPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    scroll: Boolean = true,
    snackbar: SnackbarHostState? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    SettingsChrome {
        // the arrow does what the back gesture does ([ScreenHost]); a page outside one, or an activity's first: [onBack]
        val back by rememberUpdatedState(LocalPageBack.current ?: onBack)
        // SPA's back button asks its navigation for "back". Its rows' HighlightBox asks it once
        // per row whether that row is the one a search result opened ([SettingsHighlight]).
        val nav =
            remember {
                object : NavControllerWrapper {
                    override fun navigate(
                        route: String,
                        popUpCurrent: Boolean,
                    ) = Unit

                    override fun navigateBack() = back()

                    override fun isHighLightItem(highlightItemKey: String): Boolean = SettingsHighlight.take(highlightItemKey)
                }
            }
        val host = snackbar ?: remember { SnackbarHostState() }
        val view = LocalView.current
        val scope = rememberCoroutineScope()
        val reasons = remember(host, view, scope) { GreyedSnackbar(host, view, scope) }
        CompositionLocalProvider(LocalNavController provides nav, LocalGreyedSnackbar provides reasons) {
            Box(modifier.fillMaxSize()) {
                SettingsScaffold(title, actions = actions) { padding ->
                    if (scroll) {
                        // it ends above the keyboard: what is written in is scrolled into what can be seen
                        val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
                        BelowBar(padding.calculateTopPadding()) { inside ->
                            Column(Modifier.fillMaxSize().padding(bottom = keyboard).verticalScroll(rememberScrollState())) {
                                Spacer(Modifier.height(padding.calculateTopPadding()))
                                inside { content() }
                                Spacer(Modifier.height((padding.calculateBottomPadding() - keyboard).coerceAtLeast(0.dp)))
                            }
                        }
                    } else {
                        // the bar and the system bars are already padded: the page's own inset padding adds nothing twice
                        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize(), content = content)
                    }
                }
                MessageHost(host, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing))
            }
        }
    }
}

/**
 * What a page scrolls into view (the line being written, a row the search found) comes below the top bar, not behind it:
 * the page scrolls under a bar [bar] tall. What is in the page ([content]'s block) scrolls on its own terms.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BelowBar(
    bar: Dp,
    content: @Composable (inside: @Composable (@Composable () -> Unit) -> Unit) -> Unit,
) {
    val height by rememberUpdatedState(with(LocalDensity.current) { bar.toPx() })
    val own = LocalBringIntoViewSpec.current
    val spec =
        remember {
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(
                    offset: Float,
                    size: Float,
                    containerSize: Float,
                ): Float = scrollInto(offset - height, size, containerSize - height)
            }
        }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {
        content { inside -> CompositionLocalProvider(LocalBringIntoViewSpec provides own) { inside() } }
    }
}

/** How far to scroll so that [size] at [offset] shows whole in [room], by the shorter way; 0 = it shows, or never fits. */
internal fun scrollInto(
    offset: Float,
    size: Float,
    room: Float,
): Float {
    val over = offset + size - room
    return when {
        offset >= 0 && over <= 0 -> 0f
        offset < 0 && over > 0 -> 0f
        abs(offset) < abs(over) -> offset
        else -> over
    }
}

/**
 * The row a settings search result opens, the way stock Settings' search does (SPA's highlight): the result asks for
 * its row by title ([request]) just before its page opens (with the pages above it, the menu's path); the first row with
 * that title on a page composed within [WINDOW_NS] takes the request, and SPA's HighlightBox scrolls it into view and
 * flashes it. A page on the way that hasn't the row leaves the request to the next one; a request nobody took is
 * forgotten after the window. A result that is a page itself asks for none. Main thread only.
 */
object SettingsHighlight {
    private var pending: String? = null
    private var at = 0L

    /** The row the last request found and flashed (null until one did): what tests check every result reaches. */
    var shown: String? = null
        private set

    /** The row titled [rowTitle] on the page about to open (null: none). */
    fun request(rowTitle: String?) {
        pending = rowTitle
        at = System.nanoTime()
        shown = null
    }

    /** Whether [row] (a row's title, asked once as it's composed) is the one asked for: true once. */
    internal fun take(row: String): Boolean {
        val asked = pending ?: return false
        if (System.nanoTime() - at > WINDOW_NS) {
            pending = null
            return false
        }
        if (asked != row) return false
        pending = null
        shown = row
        return true
    }

    /** How long a request waits for its page (the page opens in the next frames; 10 s covers a slow first load). */
    private const val WINDOW_NS = 10_000_000_000L
}
