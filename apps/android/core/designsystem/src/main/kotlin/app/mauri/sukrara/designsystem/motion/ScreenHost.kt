// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.motion

import android.view.RoundedCorner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The app's screens: [stack] bottom to top (the last one shows), each drawn by [content], moving between them the
 * way their [ScreenMotion] says ([ScreenMoves]). One page at rest, two while moving. Back is this host's alone: the
 * system back, the predictive back gesture and the pages' back arrow ([LocalPageBack]) all do the same, the top page's
 * own Back if it has one ([PageBackHandler]), else [onBack] with that page while there is one under it. So a page moves with the
 * gesture and goes where it was opened from without doing anything itself. A page's lifecycle is RESUMED only while
 * it's at rest on top, STARTED while it moves.
 *
 * Every page keeps its composition for as long as it's drawn (a fixed slot, z-order by zIndex): composing it again
 * when it starts or stops moving drew its first frame from scratch (an empty chart, rows before their final layout;
 * the PoC's 0.11.14 transition flash). [key] identifies a page across stacks; an entry that left [stack] is still
 * drawn until its move ends.
 */
@Composable
fun <E : Any> ScreenHost(
    stack: List<E>,
    key: (E) -> Any,
    motion: (E) -> ScreenMotion,
    onBack: (E) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (E) -> Unit,
) {
    require(stack.isNotEmpty()) { "ScreenHost needs a screen" }
    val reduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    // the device's own window corner radius, what the system rounds a page to during the back gesture
    val cornerPx =
        remember(context) {
            runCatching {
                context.display
                    .getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)
                    ?.radius
                    ?.toFloat()
            }.getOrNull()
        } ?: with(density) { 28.dp.toPx() }

    val keys = stack.map(key)
    val top = keys.last()
    val parent = keys.getOrNull(keys.size - 2)
    // the latest entry of every page still drawn (a popped one until its move ends)
    val entries = remember { HashMap<Any, E>() }
    stack.forEach { entries[key(it)] = it }
    val lastKeys = remember { arrayOf(keys) }
    val back = remember(keys) { goesBack(lastKeys[0], keys) }
    lastKeys[0] = keys

    var shown by remember { mutableStateOf(top) } // the page at rest / the one being left
    var other by remember { mutableStateOf<Any?>(null) } // the page coming in, or the parent during a gesture
    var move by remember { mutableStateOf(ScreenMove.Open) }
    var style by remember { mutableStateOf(ScreenMotion.Page) }
    val slots = remember { arrayOfNulls<Any>(2) } // which page each of the two page slots holds
    val t = remember { Animatable(0f) } // linear time 0..1 of an open / back / commit
    val g = remember { Animatable(0f) } // gesture progress (eased)
    var dy by remember { mutableFloatStateOf(0f) } // finger travel up / down since the gesture started
    var startY by remember { mutableStateOf<Float?>(null) }
    entries.keys.retainAll { it in keys || it == shown || it == other }

    val currentOnBack by rememberUpdatedState(onBack)
    val currentMotion by rememberUpdatedState(motion)
    val onTop = LocalOnTop.current
    val currentTop by rememberUpdatedState(top)
    val currentParent by rememberUpdatedState(parent)
    // the pages' own Back ([PageBackHandler]), by page
    val owns = remember { HashMap<Any, PageBacks>() }
    owns.keys.retainAll { it in entries.keys }
    val own = owns.getOrPut(top) { PageBacks() }.current
    // the page follows the finger when Back closes it; its own Back that stays on the page moves nothing
    val closes = parent != null && own?.closes != false
    // the held page springs back to rest: the gesture was let go, or its Back kept the page after all
    val settle: suspend () -> Unit = {
        g.animateTo(0f, spring(1f, 1500f))
        if (move == ScreenMove.Gesture) {
            other = null
            startY = null
            dy = 0f
            move = ScreenMove.Open
        }
    }
    val goBack = {
        val from = currentTop
        val page = owns[from]?.current
        if (page != null) {
            page.onBack()
        } else if (currentParent != null) {
            entries[from]?.let(currentOnBack)
        }
        if (move == ScreenMove.Gesture) {
            scope.launch {
                // a page that writes its answer first leaves a moment later ([PageBackHandler]'s closes)
                delay(STAYED_MS)
                if (currentTop == from && move == ScreenMove.Gesture) settle()
            }
        }
    }
    val navState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        navState,
        // pages inside a page (a setup step's lists) go back only while that page is on top itself
        isBackEnabled = onTop && (parent != null || own != null),
        onBackCancelled = { scope.launch { settle() } },
        onBackCompleted = goBack,
    )
    val ts = navState.transitionState
    LaunchedEffect(ts) {
        // with reduced motion the gesture shows nothing: Back just changes the page when it's done
        if (ts !is NavigationEventTransitionState.InProgress || !closes || reduced) return@LaunchedEffect
        if (move != ScreenMove.Gesture || other == null) {
            // a move still running ends where it was going: the gesture takes the page on top now
            shown = top
            move = ScreenMove.Gesture
            other = parent
            t.snapTo(0f)
        }
        val e = ts.latestEvent
        val y0 = startY ?: e.touchY.also { startY = it }
        dy = e.touchY - y0
        g.snapTo(ScreenMoves.gestureProgress(e.progress))
    }
    LaunchedEffect(top) {
        val target = top
        if (target == shown && other == null) return@LaunchedEffect
        // back to the page being left before the move finished: go back from the page that was coming in (drawing
        // the same page twice isn't possible)
        if (target == shown && move != ScreenMove.Gesture) other?.let { shown = it }
        move =
            when {
                move == ScreenMove.Gesture && back -> ScreenMove.Commit
                back -> ScreenMove.Back
                else -> ScreenMove.Open
            }
        // the screen on top of the move says how it moves: the one opening, or the one closing
        val mover = if (move == ScreenMove.Open) target else shown
        style = entries[mover]?.let(currentMotion) ?: ScreenMotion.Page
        if (!reduced) {
            other = target
            t.snapTo(0f)
            // the move's clock starts on the frame after the one that composes the coming page: a page that takes long
            // to compose the first time (a cold start, a debug build) would otherwise skip the start of its move
            withFrameNanos { }
            t.animateTo(1f, tween(ScreenMoves.durationMs(move, style), easing = LinearEasing))
        }
        shown = target
        other = null
        g.snapTo(0f)
        startY = null
        dy = 0f
    }

    // the back arrow of a page here: what the system back does, once per page (a second tap while it leaves does nothing);
    // the host's only page asks the host around it, if any
    val outer = LocalPageBack.current
    val arrows = remember { HashMap<Any, () -> Unit>() }
    arrows.keys.retainAll { it in entries.keys }
    val arrow = { page: Any ->
        arrows.getOrPut(page) { { if (page == currentTop) goBack() } }
    }

    val background = MaterialTheme.colorScheme.background
    // the theme's background behind the pages: a fade through goes through it, not through the window's colour
    BoxWithConstraints(modifier.fillMaxSize().background(background)) {
        val space =
            MoveSpace(
                width = constraints.maxWidth.toFloat(),
                height = constraints.maxHeight.toFloat(),
                slide = with(density) { ScreenMoves.SLIDE_DP.dp.toPx() },
                edge = with(density) { ScreenMoves.EDGE_DP.dp.toPx() },
                dark = dark,
            )
        val o = other
        val m = move
        val st = style
        val frame = { ScreenMoves.frame(m, st, t.value, space, g.value, dy) }
        // The pages to draw, bottom first, with their look (read while drawing, so a move redraws without composing).
        // A page must keep its composition when it starts or stops moving: drawing it from a different call site per
        // case disposed it and composed it again from scratch.
        val layers: List<Pair<Any, () -> PageLook>> =
            when {
                o == null -> listOf(shown to { PageLook.Rest })
                m == ScreenMove.Open -> listOf(shown to { frame().bottom }, o to { frame().top })
                else -> listOf(o to { frame().bottom }, shown to { frame().top })
            }
        // Two fixed slots: a page takes a free slot when it appears and keeps it until it's gone; the drawing order
        // comes from zIndex. No composition is ever moved (moving a page's group between positions recreated it or,
        // with SubcomposeLayouts inside, hung the app).
        val visible = layers.map { it.first }
        for (i in slots.indices) if (slots[i] !in visible) slots[i] = null
        for (v in visible) if (v !in slots) slots[slots.indexOfFirst { it == null }] = v
        for (i in slots.indices) {
            key(i) {
                val s = slots[i]
                val z = visible.indexOf(s)
                val entry = s?.let(entries::get)
                if (s != null && z >= 0 && entry != null) {
                    key(s) {
                        val look = layers[z].second
                        Box(
                            Modifier
                                .zIndex(z.toFloat())
                                .fillMaxSize()
                                // the scrim covers the whole screen over this page, outside its (scaled, moved) layer
                                .drawWithContent {
                                    drawContent()
                                    val scrim = look().scrim
                                    if (scrim > 0f) drawRect(Color.Black, alpha = scrim)
                                }.graphicsLayer {
                                    val l = look()
                                    translationX = l.translationX
                                    translationY = l.translationY
                                    scaleX = l.scale
                                    scaleY = l.scale
                                    alpha = l.alpha
                                    clip = l.rounded > 0f
                                    shape = RoundedCornerShape(cornerPx * l.rounded)
                                }
                                // opaque: the page moving over another covers it cleanly
                                .background(background),
                        ) {
                            val atRest = o == null && s == top
                            val lifecycle = rememberLifecycleOwner(if (atRest) Lifecycle.State.RESUMED else Lifecycle.State.STARTED)
                            val alone = keys.size == 1 && owns[s]?.current == null
                            CompositionLocalProvider(
                                LocalLifecycleOwner provides lifecycle,
                                LocalPageBack provides if (alone) outer else arrow(s),
                                LocalOnTop provides (onTop && s == top),
                                LocalPageBacks provides owns.getOrPut(s) { PageBacks() },
                            ) { content(entry) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Whether going from the pages [from] to [to] is a back: fewer of them, and the one on top now was already under the old
 * one. Anything else opens, also a page that is lower in the stack too (opened again from another one's *See also*).
 */
internal fun goesBack(
    from: List<Any>,
    to: List<Any>,
): Boolean = to.size < from.size && to.last() != from.last() && to.last() in from

/**
 * What Back does on the page around, as the system back and the gesture do it: the back arrow of every page's scaffold
 * calls it, so the two can't differ. Null outside a [ScreenHost], and on the first page of an activity's (the
 * scaffold's own `onBack` then).
 */
val LocalPageBack = compositionLocalOf<(() -> Unit)?> { null }

/** The [PageBackHandler]s that are on in a [ScreenHost]'s page, the last composed one first. */
private class PageBacks {
    private val on = mutableStateListOf<PageBack>()
    val current: PageBack? get() = on.lastOrNull()

    fun add(b: PageBack) = on.add(b)

    fun remove(b: PageBack) = on.remove(b)
}

private class PageBack(
    val closes: Boolean,
    val onBack: () -> Unit,
)

/** Whether the page around is the one on top, in every [ScreenHost] around it. */
private val LocalOnTop = compositionLocalOf { true }

private val LocalPageBacks = staticCompositionLocalOf<PageBacks?> { null }

/** How long a page whose own Back closes it may take to leave (it writes an answer first) before it springs back. */
private const val STAYED_MS = 1_000L

/**
 * A page's own Back while [enabled] (a flow's step going back a step, a search clearing itself): inside a [ScreenHost]
 * page the system back, the predictive back gesture and the page's back arrow call [onBack] instead of closing the page,
 * and the gesture shows no preview, because the page stays. [closes]: this Back does leave the page (after writing or
 * stopping something), so the gesture previews the page under it like on any page. While it's off, Back closes the page
 * with the host's motion.
 */
@Composable
fun PageBackHandler(
    enabled: Boolean = true,
    closes: Boolean = false,
    onBack: () -> Unit,
) {
    val currentOnBack by rememberUpdatedState(onBack)
    val page = LocalPageBacks.current
    if (page == null) {
        val state = rememberNavigationEventState(NavigationEventInfo.None)
        NavigationBackHandler(state, isBackEnabled = enabled, onBackCompleted = { currentOnBack() })
        return
    }
    DisposableEffect(page, enabled, closes) {
        val own = PageBack(closes) { currentOnBack() }
        if (enabled) page.add(own)
        onDispose { page.remove(own) }
    }
}
