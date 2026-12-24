// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import android.content.res.Resources
import android.graphics.RectF
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.at
import app.mauri.sukrara.core.model.showsSameNumber
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.graph.A11y
import app.mauri.sukrara.graph.ArrowStyle
import app.mauri.sukrara.graph.CardLayout
import app.mauri.sukrara.graph.CardModel
import app.mauri.sukrara.graph.CardMotion
import app.mauri.sukrara.graph.CardPart
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ChartView
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.GraphPlace
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.PumpMotion
import app.mauri.sukrara.graph.SensorBadge
import app.mauri.sukrara.graph.SensorInfo
import app.mauri.sukrara.graph.SensorLife
import app.mauri.sukrara.graph.SensorRenew
import app.mauri.sukrara.graph.SlotTrack
import app.mauri.sukrara.graph.TrendAngle
import app.mauri.sukrara.graph.TrendMark
import app.mauri.sukrara.graph.cardPause
import app.mauri.sukrara.graph.cardSensor
import app.mauri.sukrara.graph.muteRuleOf
import app.mauri.sukrara.graph.stats.Band
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.MetricsCache
import app.mauri.sukrara.graph.stats.toPoint
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.math.roundToInt

/*
 * The home screen's card: the registered `app-panel` surface (contracts/graph/surfaces/surfaces.json). It only chooses
 * its size and style; the renderer (`GlucoseCard`) lays out and draws the value, arrow, badge, slots and chart.
 */

/** The renderer's decision about the latest value on the home card (what the panel, the reason row and TalkBack use). */
fun homeLook(
    state: GlucoseState,
    now: Instant,
    unit: GlucoseUnit,
): GlucoseLook {
    // the same sensor dates and warm-up rule the drawn card uses (a reading since the sensor's start ends the warm-up)
    val info = state.sensor.cardSensor(now, SensorRenew.of(state.spec))
    val warming = info != null && SensorLife.warming(info, state.latest?.t?.epochSecond, now.epochSecond)
    val sensor =
        when (val s = state.sensorAt(now)) {
            SensorState.Ended -> {
                SensorBadge.Look(label = "", life = 0f, ended = true, renew = SensorRenew.of(state.spec))
            }

            is SensorState.PastEnd -> {
                SensorBadge.Look(label = "", life = 0f, ended = false, pastEnd = true, renew = SensorRenew.of(state.spec))
            }

            is SensorState.WarmingUp -> {
                if (warming) SensorBadge.Look(label = "", life = 1f, ended = false, warmup = "", readyAt = s.readyAt?.epochSecond) else null
            }

            else -> {
                null
            }
        }
    return GlucoseCard.face(state.latest?.toPoint(), now.epochSecond, sensor, CardSurface.APP_PANEL, unit)
}

/**
 * This state's sensor at [now]: past its end it has ended as soon as its readings have stopped, as the card draws it from the
 * same dates. The hub says so a moment later, or much later on a phone that has slept (#362).
 */
internal fun GlucoseState.sensorAt(now: Instant): SensorState =
    sensor.at(latest?.t?.epochSecond, now.epochSecond, (sensor as? SensorState.PastEnd)?.sourceStart?.epochSecond)

/**
 * The app panel's card model: [points] = the stored history; the badge, mute lines and last-treatment ring are the
 * alert runtime's ([muteRuleOf], the same rule as every other surface); [sensor] = [glucose]'s sensor dates at [now].
 */
internal fun panelModel(
    glucose: GlucoseState,
    points: List<GlucosePoint>,
    treatments: List<Treatment>,
    now: Instant,
    words: CardWords,
    sensor: SensorInfo? = glucose.sensor.cardSensor(now, SensorRenew.of(glucose.spec)),
    older: List<GlucosePoint> = emptyList(),
    pump: PumpCard? = null,
): CardModel =
    CardModel(
        readings = points,
        treatments = treatments,
        nowS = now.epochSecond,
        words = words,
        status = glucose.alerts.status,
        muteRule = muteRuleOf(glucose.alerts),
        sensor = sensor,
        // each slot's window counted once per reading, not per scrolled frame (a window past the 31 days with the older)
        metricsOf = MetricsCache(points, now.epochSecond, older),
        pause = glucose.cardPause(),
        pump = pump,
        sameNumber = glucose.showsSameNumber(now),
    )

/**
 * The card for [glucose] and the 31 days of [history] / [treatments] at [now]. The chart scrolls through the history
 * with the platform's drag, fling and stretch overscroll; two fingers zoom the time axis (2 h…31 d) at their centre;
 * the renderer's *Now* pill (or TalkBack's *Back to now*) returns to the usual window. The y range and the plot's
 * bottom ease towards the visible window's own (critically damped: a bouncing scale would read as the data moving).
 *
 * TalkBack reads the card as one node with the renderer's sentence ([A11y.card], the same on every surface); its
 * custom actions are [actions] plus Earlier / Later / Zoom in / Zoom out / Back to now (the history without the drag).
 * The status pill is a button ([pill], read as [pillWords]) that calls [onPill]. Over the drawn number a polite live
 * region says each new reading as it comes in ([A11y.reading]). [height]: the panel's (a safety banner may take some).
 *
 * The scrolled / zoomed window survives a rotation ([rememberChartScroll]); leaving home opens it at now again. Scrolling, zooming and the value's motion are
 * read in the draw block (or through `derivedStateOf` for the actions), so a frame of them redraws the card without
 * recomposing it; Earlier / Zoom in / Zoom out are offered only while a step changes the window.
 */
@Composable
fun PanelCard(
    glucose: GlucoseState,
    history: List<Reading>,
    treatments: List<Treatment>,
    now: Instant,
    config: GraphConfig,
    modifier: Modifier = Modifier,
    actions: List<CustomAccessibilityAction> = emptyList(),
    scroll: ChartScroll = rememberChartScroll(),
    pill: PillAction = PillAction.None,
    pillWords: String? = null,
    onPill: (PillAction) -> Unit = {},
    height: Dp = CARD_HEIGHT,
    /** The stored days before [history] (up to 90): a metric set over more than 31 days counts them. */
    older: List<GlucosePoint> = emptyList(),
    /** A pump card's active insulin and state ([PumpCard.of]): the shape in the main slot; null = no pump. */
    pump: PumpCard? = null,
    /** The Pump page (S3): a tap on the shape or the parts' badges, and the card's TalkBack action. */
    onPump: (() -> Unit)? = null,
) {
    val resources = LocalContext.current.resources
    val words = remember(resources) { CardWords.of(resources) }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val palette = GraphPalette.of(dark)
    val reduced = LocalReducedMotion.current
    val nowS = now.epochSecond
    val points = remember(history) { history.map { it.toPoint() } }
    val status = glucose.alerts.status
    val quiet = glucose.alerts.treatmentQuiet
    val sensor = glucose.sensor.cardSensor(now, SensorRenew.of(glucose.spec))
    val model =
        remember(points, treatments, nowS, words, status, quiet, sensor, older, pump) {
            panelModel(glucose, points, treatments, now, words, sensor, older, pump)
        }
    val style = remember(config) { config.appPanelStyle() }
    val description = remember(model, style) { A11y.card(model, style, CardSurface.APP_PANEL) }
    // a new reading, said once (politely): the same words until the next one; nothing while the card shows no value
    val showsValue = homeLook(glucose, now, style.unit).state == GlucoseLook.State.VALUE
    val live =
        remember(model.latest, showsValue, words, style) { if (showsValue) A11y.reading(model, style, CardSurface.APP_PANEL) else null }
    // a pump card's slots: what the last picture showed, so the next one moves from it (docs/54 G7)
    val track = remember { SlotTrack() }
    var tracking by remember { mutableStateOf(false) }
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(tracking) {
        // one redraw per frame while the slots move, then none (the renderer says when they settled)
        while (tracking) {
            withFrameMillis { frame.longValue = it }
            if (!track.runningAt(SystemClock.uptimeMillis())) tracking = false
        }
    }
    val motion = panelMotion(glucose, now, config, palette, reduced, pump, track) { frame.longValue }
    val base = style.graph
    val default = base?.windowS ?: 0L
    val latestNow by rememberUpdatedState(nowS)
    val first by rememberUpdatedState(points.firstOrNull()?.t ?: nowS)
    val laid = remember { Laid() }
    val state =
        rememberScrollableState { delta ->
            // reversed: a finger moving left (positive) goes forward in time, towards now; px of the plot
            val span = scroll.span(default)
            val spp = span / laid.plotW.coerceAtLeast(1f).toDouble()
            (scroll.by(delta * spp, first + span, latestNow) / spp).toFloat()
        }
    // the system's stretch at the ends of the history (now, the oldest reading)
    val overscroll = rememberOverscrollEffect()
    val scope = rememberCoroutineScope()
    val fling = ScrollableDefaults.flingBehavior()
    val away by remember(scroll) { derivedStateOf { scroll.away } }
    val scrolledBack by remember(scroll) { derivedStateOf { scroll.endS != null } }
    val olderLeft by remember(scroll, default) { derivedStateOf { (scroll.endS ?: latestNow) > first + scroll.span(default) } }
    val canZoomIn by remember(scroll, default) { derivedStateOf { scroll.canZoom(out = false, default, first, latestNow) } }
    val canZoomOut by remember(scroll, default) { derivedStateOf { scroll.canZoom(out = true, default, first, latestNow) } }
    val nowPill = animateFloatAsState(if (away) 1f else 0f, Motion.defaultEffects(reduced), label = "now pill")
    val pointsNow by rememberUpdatedState(points)

    fun zoomed() = base?.copy(windowS = scroll.span(default))

    // the visible window's own y range, eased (critically damped at the spatial spring's stiffness)
    val y =
        remember {
            Animatable(
                zoomed()?.let { GlucoseCard.yRange(points, scroll.endS ?: nowS, it) }.toOffset(),
                Offset.VectorConverter,
            )
        }
    LaunchedEffect(base, scroll, reduced) {
        snapshotFlow { zoomed()?.let { GlucoseCard.yRange(pointsNow, scroll.endS ?: latestNow, it) }.toOffset() }
            .collectLatest { if (reduced) y.snapTo(it) else y.animateTo(it, spring(1f, EASE_STIFFNESS)) }
    }
    // the plot's bottom, eased the same way: the treatment lane coming and going with the window never makes it jump
    val inset = remember { Animatable(Float.NaN) }
    LaunchedEffect(scroll, reduced) {
        snapshotFlow { laid.insetTarget }.collectLatest { t ->
            if (t.isNaN()) return@collectLatest
            if (reduced || inset.value.isNaN() || (!scroll.away && !inset.isRunning)) {
                inset.snapTo(t)
            } else {
                inset.animateTo(t, spring(1f, EASE_STIFFNESS))
            }
        }
    }

    // back to now and the place's own window, end and length together (inside the scroll's mutex: a fling stops)
    fun back() {
        if (!scroll.away) return
        val end0 = (scroll.endS ?: latestNow).toDouble()
        val span0 = scroll.span(default).toDouble()
        scope.launch {
            state.scroll {
                if (!reduced) {
                    Animatable(0f).animateTo(1f, spring(1f, EASE_STIFFNESS)) {
                        val n = latestNow
                        scroll.set(end0 + (n - end0) * value, span0 + (default - span0) * value, default, n)
                    }
                }
                scroll.set(latestNow.toDouble(), default.toDouble(), default, latestNow)
            }
        }
    }

    // the double tap (#95): the place's window ↔ 3 h around the tapped moment ([anchor], 0..1 of the plot), eased like
    // the way back to now and confirmed with a tick
    val hostView = LocalView.current

    fun closeLook(anchor: Double) {
        val (end1, span1) = scroll.closeLook(anchor, default, first, latestNow) ?: return
        val end0 = (scroll.endS ?: latestNow).toDouble()
        val span0 = scroll.span(default).toDouble()
        hostView.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        scope.launch {
            state.scroll {
                if (!reduced) {
                    Animatable(0f).animateTo(1f, spring(1f, EASE_STIFFNESS)) {
                        scroll.set(end0 + (end1 - end0) * value, span0 + (span1 - span0) * value, default, latestNow)
                    }
                }
                scroll.set(end1, span1, default, latestNow)
            }
        }
    }
    val closeLookIn by remember(scroll, default) { derivedStateOf { scroll.closeLookIn(default) } }

    fun page(forward: Boolean) {
        val span = scroll.span(default)
        scroll.by((if (forward) 1 else -1) * span / 2.0, first + span, latestNow)
    }
    val earlier = stringResource(R.string.home_chart_earlier)
    val later = stringResource(R.string.home_chart_later)
    val zoomIn = stringResource(R.string.home_chart_zoom_in)
    val zoomOut = stringResource(R.string.home_chart_zoom_out)
    val backToNow = stringResource(R.string.home_chart_back)
    val pumpLabel = stringResource(R.string.home_pump_open)
    val threeHours = stringResource(R.string.home_chart_three_hours)
    val chartActions =
        if (base == null) {
            emptyList()
        } else {
            buildList {
                if (onPump != null && pump != null) add(CustomAccessibilityAction(pumpLabel) { true.also { onPump() } })
                if (olderLeft) add(CustomAccessibilityAction(earlier) { true.also { page(forward = false) } })
                if (scrolledBack) add(CustomAccessibilityAction(later) { true.also { page(forward = true) } })
                if (canZoomOut) add(CustomAccessibilityAction(zoomOut) { true.also { scroll.step(out = true, default, first, latestNow) } })
                if (canZoomIn) add(CustomAccessibilityAction(zoomIn) { true.also { scroll.step(out = false, default, first, latestNow) } })
                if (closeLookIn) add(CustomAccessibilityAction(threeHours) { true.also { closeLook(1.0) } })
                if (away) add(CustomAccessibilityAction(backToNow) { true.also { back() } })
            }
        }
    Box(modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(height)
                .testTag("home-card")
                .clearAndSetSemantics {
                    contentDescription = description
                    val all = actions + chartActions
                    if (all.isNotEmpty()) customActions = all
                }.overscroll(overscroll)
                .scrollable(state, Orientation.Horizontal, enabled = base != null, overscrollEffect = overscroll, reverseDirection = true)
                .pointerInput(scroll, default) {
                    // no chart (3 h+ without readings): nothing to zoom
                    if (base == null) return@pointerInput
                    pinch(scroll, laid, default, { first }, { latestNow }) { vx ->
                        scope.launch { state.scroll { with(fling) { performFling(-vx) } } }
                    }
                }.pointerInput(scroll, default, reduced) {
                    // a tap on the Now pill goes back at once; two taps in a row anywhere else are the close look (counted
                    // here rather than with onDoubleTap, which would hold every single tap for the double-tap timeout)
                    var lastTap = 0L
                    var lastAt = Offset.Zero
                    detectTapGestures { p ->
                        if (scroll.away && laid.now?.contains(p.x, p.y) == true) {
                            back()
                            lastTap = 0L
                            return@detectTapGestures
                        }
                        val t = SystemClock.uptimeMillis()
                        val twice =
                            lastTap != 0L && t - lastTap <= viewConfiguration.doubleTapTimeoutMillis &&
                                (p - lastAt).getDistance() <= 48.dp.toPx()
                        if (twice && base != null) {
                            closeLook(((p.x - laid.plotLeft) / laid.plotW.coerceAtLeast(1f)).toDouble())
                            lastTap = 0L
                        } else {
                            lastTap = t
                            lastAt = p
                        }
                    }
                },
        ) {
            val view =
                if (!scroll.away && nowPill.value == 0f && !y.isRunning && !inset.isRunning) {
                    null
                } else {
                    ChartView(
                        endS = scroll.endS ?: nowS,
                        y = y.value.x to y.value.y,
                        now = nowPill.value,
                        plotInset = inset.value.takeIf { !it.isNaN() },
                        spanS = scroll.spanS,
                    )
                }
            drawIntoCanvas { canvas ->
                val rec =
                    GlucoseCard.draw(
                        canvas.nativeCanvas,
                        size.width,
                        size.height,
                        model,
                        style,
                        palette,
                        density,
                        CardSurface.APP_PANEL,
                        CardPart.ALL,
                        motion = motion(),
                        view = view,
                        fontScale = fontScale,
                    )
                laid.read(rec)
                if (!tracking && track.runningAt(SystemClock.uptimeMillis())) tracking = true
            }
        }
        laid.number?.let { LiveValue(it, live.orEmpty()) }
        val box = laid.pill
        if (box != null && pill != PillAction.None) {
            PillButton(box, pillWords.orEmpty(), pillLabel(pill)) { onPill(pill) }
        }
        // the Pump page from the shape and the parts' badges (the renderer's boxes: `slot.pump`, `chart.pump.badges`)
        if (onPump != null && pump != null) {
            val open = stringResource(R.string.home_pump_open)
            laid.shape?.let { PumpTap(it, open, "pump-shape", onPump) }
            laid.badges?.let { PumpTap(it, open, "pump-badges", onPump) }
        }
    }
}

/** The panel's header alone, every metric of the person's at once, in the proportions of the example beside it. */
@Composable
internal fun AllMetrics(
    glucose: GlucoseState,
    history: List<Reading>,
    treatments: List<Treatment>,
    now: Instant,
    config: GraphConfig,
    pump: PumpCard?,
    modifier: Modifier = Modifier,
) {
    val words = CardWords.of(LocalContext.current.resources)
    val model =
        remember(glucose, history, treatments, now, words, pump) {
            panelModel(glucose, history.map { it.toPoint() }, treatments, now, words, pump = pump)
        }
    val style = remember(config) { ExampleCard.roomForAll(config.copy(appMetrics = 3, ringMarks = false).appPanelStyle()) }
    val spoken = remember(model, style) { A11y.card(model, style, CardSurface.APP_PANEL) }
    val palette = GraphPalette.of(MaterialTheme.colorScheme.background.luminance() < 0.5f)
    val (w, h) = ExampleCard.size(ExampleCard.Header(pump = pump != null))
    Canvas(
        modifier.fillMaxWidth().aspectRatio(w / h).clearAndSetSemantics { contentDescription = spoken },
    ) {
        drawIntoCanvas {
            GlucoseCard.draw(
                it.nativeCanvas,
                size.width,
                size.height,
                model,
                style,
                palette,
                size.width / w,
                CardSurface.APP_PANEL,
                CardPart.HEADER,
            )
        }
    }
}

/**
 * The value's polite live region over the drawn number ([box], px in the card): TalkBack says each new reading as it
 * comes in ([text], `A11y.reading`) without moving the focus; touched, it says the value alone. Empty (silent, no stop)
 * while the card shows no value; kept in place so a value coming back is said too.
 */
@Composable
private fun LiveValue(
    box: RectF,
    text: String,
) {
    val d = LocalDensity.current
    Box(
        Modifier
            .offset { IntOffset(box.left.roundToInt(), box.top.roundToInt()) }
            .size(with(d) { box.width().toDp() }, with(d) { box.height().toDp() })
            .semantics {
                liveRegion = LiveRegionMode.Polite
                if (text.isNotEmpty()) contentDescription = text
            }.testTag("live-value"),
    )
}

/**
 * The panel's value motion (paint only, never layout): a new number rolls in from the previous one (up for a rising
 * value), the arrow turns to the new rate (in steps: to the new band's angle; stacked arrows grow in or shrink away) and
 * the value's range colour fades. Reduced motion: drawn still (null).
 * Returned as a function the draw block calls, so the animations' frames redraw the card without recomposing it.
 */
@Composable
internal fun panelMotion(
    glucose: GlucoseState,
    now: Instant,
    config: GraphConfig,
    palette: GraphPalette,
    reduced: Boolean,
    pump: PumpCard?,
    track: SlotTrack,
    frame: () -> Long,
): () -> CardMotion? {
    val look = homeLook(glucose, now, config.unit)
    val number = look.text.takeIf { look.state == GlucoseLook.State.VALUE && !look.strike }
    val roll = remember { Animatable(1f) }
    var from by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableStateOf(number) }
    var up by remember { mutableStateOf(true) }
    // the mg/dL behind the shown text (LO / HI are 39 / 401): LO → 45 rolls up
    var shownMgdl by remember { mutableStateOf(glucose.latest?.mgdl) }
    LaunchedEffect(number, reduced) {
        val last = shown
        val lastMgdl = shownMgdl
        val newMgdl = glucose.latest?.mgdl
        shown = number
        shownMgdl = newMgdl
        if (!reduced && number != null && last != null && number != last) {
            up = lastMgdl == null || newMgdl == null || lastMgdl < newMgdl
            from = last
            roll.snapTo(0f)
            roll.animateTo(1f, Motion.defaultSpatial())
        } else {
            roll.snapTo(1f)
        }
    }
    val rate = glucose.latest?.rate
    val band = glucose.latest?.trend?.band
    // the drawn arrow turns with the trend's rate, continuously (contracts/trend), with a short spring between readings;
    // in steps it turns only when the band changes, to the band's angle
    val deg = rate?.let { r -> if (config.arrows == ArrowStyle.STEPPED) band?.let(TrendAngle::bandDeg) else TrendAngle.deg(r) }
    val angle = animateFloatAsState(deg ?: 0f, Motion.arrowTurn(reduced), label = "trend")
    // the stacked arrows grow in and shrink away one by one as the band changes (through none when it turns over)
    val stack = animateFloatAsState(band?.let(TrendAngle::stack)?.toFloat() ?: 0f, Motion.arrowTurn(reduced), label = "stack")
    val latest = glucose.latest
    val target = if (latest == null || look.strike) palette.inkSoft else palette.at(config.bands, latest.mgdl)
    val color = animateColorAsState(Color(target), Motion.defaultEffects(reduced), label = "range")
    // a pump card: its active insulin counts to the new value (the number, the fill and the point with it)
    val iob = countTo(pump?.iob, reduced)
    val pumpRate = countTo(pump?.rate, reduced)
    if (reduced) return { null }
    val turns = rate != null
    val stacks = turns && band != null && config.arrows == ArrowStyle.STACKED
    return {
        // read every frame while the slots move (the frame clock), so the picture follows them
        frame()
        val p =
            pump?.let {
                PumpMotion(
                    iob = iob.takeIf { it.isRunning }?.value?.toDouble(),
                    rate = pumpRate.takeIf { it.isRunning }?.value?.toDouble(),
                    track = track,
                    clockMs = SystemClock.uptimeMillis(),
                )
            }
        CardMotion(from, roll.value, up, if (turns) angle.value else null, color.value.toArgb(), if (stacks) stack.value else null, p)
    }
}

/**
 * A number counting to [target] with the spatial spring (the value's roll); snaps under [reduced] motion. Without a
 * value it stays where it was, so the next value counts from the last one shown, never from 0.
 */
@Composable
private fun countTo(
    target: Double?,
    reduced: Boolean,
): Animatable<Float, AnimationVector1D> {
    val a = remember { Animatable(target?.toFloat() ?: 0f) }
    LaunchedEffect(target, reduced) {
        val t = target?.toFloat() ?: return@LaunchedEffect
        if (reduced) a.snapTo(t) else a.animateTo(t, Motion.defaultSpatial())
    }
    return a
}

/** TalkBack's "double-tap to …" for [action]. */
@Composable
private fun pillLabel(action: PillAction): String =
    stringResource(
        when (action) {
            PillAction.Treat -> R.string.home_add_treatment
            PillAction.ReplaceSensor -> R.string.home_pill_replace_sensor
            else -> R.string.home_pill_alert_options
        },
    )

/**
 * The pill's button over the renderer's drawing (the card draws the pill; this only makes it act): at [box] (px in the
 * card), the Button role, [description] as its words and [actionLabel] as the click label, a capsule ripple the
 * pill's size and a touch target of at least 48 dp.
 */
@Composable
private fun PillButton(
    box: RectF,
    description: String,
    actionLabel: String,
    onClick: () -> Unit,
) {
    val d = LocalDensity.current
    val min = with(d) { 48.dp.toPx() }
    val padX = with(d) { 8.dp.toPx() }
    val w = box.width() + 2 * padX
    val h = maxOf(box.height(), min)
    val left = box.left - padX
    val top = box.centerY() - h / 2
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
            .size(with(d) { w.toDp() }, with(d) { h.toDp() })
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = actionLabel,
                onClick = onClick,
            ).semantics { contentDescription = description }
            .testTag("status-pill"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(with(d) { box.width().toDp() }, with(d) { box.height().toDp() })
                .clip(RoundedCornerShape(percent = 50))
                .indication(interaction, ripple()),
        )
    }
}

/**
 * A tap target over a pump element the renderer drew ([box], px in the card: the shape, the badge stack) that opens the
 * Pump page: at least 48 dp, a ripple in the box's shape, a button for TalkBack ([label]).
 */
@Composable
private fun PumpTap(
    box: RectF,
    label: String,
    tag: String,
    onClick: () -> Unit,
) {
    val d = LocalDensity.current
    val min = with(d) { 48.dp.toPx() }
    val w = maxOf(box.width(), min)
    val h = maxOf(box.height(), min)
    val haptics = rememberHaptics()
    Box(
        Modifier
            .offset { IntOffset((box.centerX() - w / 2).roundToInt(), (box.centerY() - h / 2).roundToInt()) }
            .size(with(d) { w.toDp() }, with(d) { h.toDp() })
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = label) {
                haptics.tick()
                onClick()
            }.semantics { contentDescription = label }
            .testTag(tag),
    )
}

/**
 * Two fingers zoom the time axis at their centroid and move it with them (one finger is the scroll's). Only the fingers
 * down in both the previous and this event count, so a finger landing or lifting never makes the centroid or the spread
 * jump. After a pinch the remaining finger pans 1:1 and, lifted, flings ([onFling], px/s) — it never zooms.
 */
private suspend fun PointerInputScope.pinch(
    scroll: ChartScroll,
    laid: Laid,
    default: Long,
    first: () -> Long,
    now: () -> Long,
    onFling: (Float) -> Unit,
) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var pinched = false
        val velocity = VelocityTracker()
        var lifted = false
        do {
            val ev = awaitPointerEvent()
            val held = ev.changes.filter { it.pressed && it.previousPressed }
            val span = scroll.span(default)
            val spp = span / laid.plotW.coerceAtLeast(1f).toDouble()
            if (held.size >= 2) {
                pinched = true
                val c = held.fold(Offset.Zero) { acc, h -> acc + h.position } / held.size.toFloat()
                val p = held.fold(Offset.Zero) { acc, h -> acc + h.previousPosition } / held.size.toFloat()
                val sizeNow = held.sumOf { (it.position - c).getDistance().toDouble() }
                val sizeBefore = held.sumOf { (it.previousPosition - p).getDistance().toDouble() }
                val panX = c.x - p.x
                if (panX != 0f) scroll.by(-panX * spp, first() + span, now())
                if (sizeBefore > 0 && sizeNow > 0 && sizeNow != sizeBefore) {
                    val anchor = ((c.x - laid.plotLeft) / laid.plotW.coerceAtLeast(1f)).toDouble()
                    scroll.zoom(sizeNow / sizeBefore, anchor, default, first(), now())
                }
                velocity.resetTracking()
            } else if (pinched && held.size == 1) {
                val f = held[0]
                val dx = f.position.x - f.previousPosition.x
                if (dx != 0f) scroll.by(-dx * spp, first() + span, now())
                velocity.addPosition(f.uptimeMillis, f.position)
            }
            if (pinched) {
                ev.changes.forEach { it.consume() }
                if (ev.changes.any { !it.pressed && it.previousPressed }) lifted = true
            }
        } while (ev.changes.any { it.pressed })
        if (pinched && lifted) {
            val vx = velocity.calculateVelocity().x
            if (vx != 0f) onFling(vx)
        }
    }
}

/** What the last drawing laid out (written while drawing, read by the gestures and the pill's button). */
private class Laid {
    var plotW = 0f
    var plotLeft = 0f
    var now: RectF? = null

    /** The plot's bottom as px above the chart's bottom: a state, so the easing follows it. */
    var insetTarget by mutableFloatStateOf(Float.NaN)

    /** Where the pill is drawn: a state, so its button follows it. */
    var pill by mutableStateOf<RectF?>(null)

    /** Where the value's number was last drawn (kept while none is): the live region's place. */
    var number by mutableStateOf<RectF?>(null)

    /** A pump card's shape and badge stack: the Pump page's tap targets. */
    var shape by mutableStateOf<RectF?>(null)
    var badges by mutableStateOf<RectF?>(null)

    fun read(rec: CardLayout) {
        rec.first("chart.plot")?.box?.let { b ->
            plotW = b.width()
            plotLeft = b.left
        }
        now = rec.first("chart.now")?.box
        val area = rec.first("chart")?.box
        rec.first("chart.plot.natural")?.box?.let { b -> if (area != null) insetTarget = area.bottom - b.bottom }
        val box = (rec.all("value.status") + rec.all("value.pill")).firstNotNullOfOrNull { it.box }
        if (box != pill) pill = box?.let(::RectF)
        rec.first("value.number")?.box?.let { if (it != number) number = RectF(it) }
        val s = rec.first("slot.pump")?.box
        if (s != shape) shape = s?.let(::RectF)
        val b = rec.first("chart.pump.badges")?.box
        if (b != badges) badges = b?.let(::RectF)
    }
}

private fun Pair<Float, Float>?.toOffset(): Offset = this?.let { Offset(it.first, it.second) } ?: Offset.Zero

/** Stiffness of the eased y range, plot bottom and the way back to now (the spatial spring's, critically damped). */
private const val EASE_STIFFNESS = 380f

/** The panel's height; a safety banner under it may take it down to [MIN_CARD_HEIGHT] so its action stays on screen. */
internal val CARD_HEIGHT = 300.dp
internal val MIN_CARD_HEIGHT = 200.dp
