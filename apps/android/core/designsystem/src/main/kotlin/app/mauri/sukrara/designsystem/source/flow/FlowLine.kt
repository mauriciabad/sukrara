// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source.flow

import android.app.UiModeManager
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.flow.FlowInk
import app.mauri.sukrara.core.model.flow.FlowKind
import app.mauri.sukrara.core.model.flow.FlowLayout
import app.mauri.sukrara.core.model.flow.FlowPicture
import app.mauri.sukrara.core.model.flow.FlowPlace
import app.mauri.sukrara.core.model.flow.FlowPlan
import app.mauri.sukrara.core.model.flow.FlowSpot
import app.mauri.sukrara.core.model.flow.FlowStop
import app.mauri.sukrara.core.model.flow.FlowText
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.icons.PackageIcon
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.groupCard
import com.android.settingslib.spa.framework.theme.SettingsShape
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/**
 * What the person can do about the clinic on the map, on the stop that isn't set up: [setUp] opens that service's page,
 * [decline] is *Don't suggest it*: the same no as closing the *Share your data with your clinic* tip, so the page shows
 * the same snackbar with *Undo*.
 */
class FlowClinicActions(
    val setUp: (FlowPlace) -> Unit,
    val decline: () -> Unit,
)

/**
 * How the glucose and the pump reach Sukrara, as a small map (#315, docs/FEATURES.md "The map of how the glucose arrives"): the sensor and the pump at the
 * left, Sukrara where the ways meet, the clinic after it. [picture] is [app.mauri.sukrara.core.model.flow.FlowMap]'s,
 * from what the hub says; where everything stands is [FlowLayout]'s, the same on the Mac.
 *
 * A whole line works without internet, a dashed one needs it, and each way has its sign: Bluetooth, this phone, the
 * globe. What stopped is red up to a broken link, what isn't on the card ends at a crossed-out eye, and a faint line
 * carries nothing. When a name doesn't fit at the person's text size the map turns, top to bottom.
 *
 * TalkBack reads one item, the sentences of [FlowPicture.says]; the clinic that could be set up is a button of its own.
 * On opening, a drop leaves each device and stops where nothing goes on, again after a rest ([app.mauri.sukrara.core.model.flow.FlowBeat])
 * while the map is on the screen; a change slides and redraws only what changed. Reduced motion: neither.
 *
 * [packages]: the installed app of a place that has several (the Libre app). [ground]: the colour it stands on.
 */
@Composable
fun FlowLine(
    picture: FlowPicture,
    modifier: Modifier = Modifier,
    clinic: FlowClinicActions? = null,
    packages: Map<FlowPlace, String> = emptyMap(),
    ground: Color = MaterialTheme.colorScheme.groupCard,
    /** Screenshots only: the map still, this many ms after it opened or changed (tests never run the drop). */
    stillAt: Float? = null,
    /** Screenshots only, with [stillAt]: what the map showed before [picture]. */
    before: FlowPicture? = null,
    /** Screenshots only: drawn for this contrast; null = the phone's own setting. */
    strong: Boolean? = null,
) {
    val res = LocalResources.current
    val ink = rememberInk()
    val says = remember(picture, res) { FlowTexts.says(res, picture) }
    var seen by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxWidth().onSeen { seen = it }) {
        val width = maxWidth.value.toDouble()

        fun plan(p: FlowPicture) = FlowLayout.of(p, width, ink) { FlowTexts.name(res, it) }
        val plan = remember(picture, width, ink, res) { plan(picture) }
        val motion = rememberFlowMotion(plan, stillAt, remember(before, width, ink, res) { before?.let(::plan) }, seen)
        Drawn(plan, motion, rememberLook(ground, strong = strong), says, packages) {
            if (clinic != null) plan.spots.firstOrNull { it.stop.offer.isNotEmpty() }?.let { Offer(it, plan, ink, clinic) }
        }
    }
}

/** The map as a row of a settings group: the rows' surface, and the map's own room over and under it (LINES.md §4). */
@Composable
fun FlowRow(
    picture: FlowPicture,
    modifier: Modifier = Modifier,
    clinic: FlowClinicActions? = null,
) = Box(
    modifier
        .fillMaxWidth()
        .clip(SettingsShape.CornerExtraSmall2)
        .background(MaterialTheme.colorScheme.groupCard)
        .padding(horizontal = 8.dp),
) { FlowLine(picture, clinic = clinic) }

/**
 * The same map for a comparison (`DirectReadExplainer`, `MiniMedLanes`): in the lane's own [line] and [words] colours, on
 * its [ground], with the drop where it is [clock] ms after it left (null = the lane rests), once it has waited [waits] ms
 * in the stops where the data waits. [onRun]: how long all of it takes at this width, ms. TalkBack reads [says].
 */
@Composable
internal fun FlowLane(
    picture: FlowPicture,
    says: String,
    line: Color,
    words: Color,
    ground: Color,
    waits: Map<FlowPlace, Double>,
    clock: () -> Float?,
    onRun: (Float) -> Unit,
    modifier: Modifier = Modifier,
    packages: Map<FlowPlace, String> = emptyMap(),
) {
    val res = LocalResources.current
    val ink = rememberInk()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = maxWidth.value.toDouble()
        val plan = remember(picture, width, ink, res) { FlowLayout.of(picture, width, ink) { FlowTexts.name(res, it) } }
        val motion =
            remember(plan, waits, clock) { FlowMotion(plan, plan, { 1f }, { clock() ?: 0f }, { clock() != null }, waits) }
        val run by rememberUpdatedState(onRun)
        LaunchedEffect(motion) { run(motion.end) }
        Drawn(plan, motion, rememberLook(ground, line, words), says, packages)
    }
}

/** [plan] as [motion] has it now, and over it what can be tapped. */
@Composable
private fun Drawn(
    plan: FlowPlan,
    motion: FlowMotion,
    look: FlowLook,
    says: String,
    packages: Map<FlowPlace, String>,
    over: @Composable () -> Unit = {},
) {
    val base = MaterialTheme.typography.labelMedium
    val style = base.copy(fontSize = base.fontSize * plan.textScale, lineHeight = base.lineHeight * plan.textScale)
    // left to right in every language, as the ways are drawn
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.width(plan.width.dp).height(motion.height.dp)) {
            Box(
                Modifier
                    .matchParentSize()
                    .clearAndSetSemantics { contentDescription = says }
                    .drawBehind { drawFlow(motion, look) },
            ) {
                for (spot in plan.spots) Circle(spot, motion, look, packages[spot.stop.place])
                for (t in plan.texts) {
                    val stop = plan.spots.first { it.stop.place == t.place }.stop
                    val centred = Modifier.width(0.dp).wrapContentWidth(Alignment.CenterHorizontally, unbounded = true)
                    Text(
                        t.text,
                        Modifier
                            .offset { motion.shift(t.place).at(this, t.x, t.y) }
                            .then(if (t.start) Modifier else centred)
                            .graphicsLayer { alpha = motion.shown(t.place) },
                        style = style,
                        color = nameColor(t, stop, look),
                        textAlign = if (t.start) TextAlign.Start else TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            over()
        }
    }
}

@Composable
private fun nameColor(
    t: FlowText,
    stop: FlowStop,
    look: FlowLook,
): Color =
    when {
        // the words that can be tapped
        t.note && stop.offer.isNotEmpty() -> MaterialTheme.colorScheme.primary

        (stop.grey || t.note) && !look.strong -> MaterialTheme.colorScheme.onSurfaceVariant

        else -> look.words
    }

private fun Pair<Float, Float>.at(
    density: Density,
    x: Double,
    y: Double,
) = with(density) { IntOffset((x + first).toFloat().dp.roundToPx(), (y + second).toFloat().dp.roundToPx()) }

/** A stop's circle: a device's sign in a grey disc, an app's icon, an account's icon with a small cloud. */
@Composable
private fun Circle(
    spot: FlowSpot,
    motion: FlowMotion,
    look: FlowLook,
    installed: String?,
) {
    val scheme = MaterialTheme.colorScheme
    val strong = look.strong
    val place = spot.stop.place
    val side = (2 * spot.radius).dp
    Box(
        Modifier
            .offset { motion.shift(place).at(this, spot.at.x - spot.radius, spot.at.y - spot.radius) }
            // the cloud reaches a little out of the circle: one layer holds both, so a grey stop fades as one thing
            .size(side + CLOUD_OUT.dp)
            .graphicsLayer {
                alpha = motion.shown(place) * (
                    if (!spot.stop.grey) {
                        1f
                    } else if (strong) {
                        0.7f
                    } else {
                        0.45f
                    }
                )
                val bump = if (place == FlowPlace.Sukrara) motion.pop else 0f
                scaleX = 1f + 0.12f * bump
                scaleY = 1f + 0.12f * bump
                transformOrigin = (side / (side + CLOUD_OUT.dp) / 2).let { TransformOrigin(it, it) }
            },
    ) {
        val service = service(place)
        if (service != null || installed != null) {
            // round on every phone, whatever shape its launcher gives icons: the ways end at a circle. The loader leaves
            // room for a shadow, which the circle cuts away; the edge tells a white icon from the card
            Box(Modifier.size(side).clip(CircleShape)) {
                val icon = Modifier.size(side).scale(FILL)
                if (installed != null) PackageIcon(installed, icon) else ServiceIcon(service!!, icon)
            }
            val edge = if (strong) scheme.outline else scheme.outlineVariant
            Box(Modifier.size(side).border(if (strong) 1.dp else 0.5.dp, edge, CircleShape))
        } else {
            Box(
                Modifier
                    .size(side)
                    .clip(CircleShape)
                    .background(scheme.onSurface.copy(alpha = 0.1f))
                    .then(if (strong) Modifier.border(1.dp, scheme.onSurfaceVariant, CircleShape) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(glyph(place)), null, Modifier.size((spot.radius * 1.25).dp), tint = scheme.onSurface)
            }
        }
        if (place.kind == FlowKind.Account && service != null) {
            Box(
                Modifier
                    .absoluteOffset((spot.radius * 1.75 - 8).dp, (spot.radius * 1.72 - 8).dp)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(look.ground),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ds_ic_cloud), null, Modifier.size(12.dp), tint = scheme.onSurface) }
        }
    }
}

/** The clinic that isn't set up: its circle and its name are one button, with what can be done about it in a menu. */
@Composable
private fun Offer(
    spot: FlowSpot,
    plan: FlowPlan,
    ink: FlowInk,
    actions: FlowClinicActions,
) {
    val res = LocalResources.current
    val haptics = rememberHaptics()
    var open by remember { mutableStateOf(false) }
    val lines = plan.texts.filter { it.place == spot.stop.place }
    val half = max(24.0, lines.filter { !it.start }.maxOfOrNull { ink.width(it.text) * plan.textScale / 2 + 4 } ?: 0.0)
    val left = max(0.0, spot.at.x - half)
    val right = if (plan.turned) plan.width else minOf(plan.width, spot.at.x + half)
    val top = minOf(spot.at.y - 24, lines.minOf { it.y } - 2)
    val bottom = max(spot.at.y + 24, lines.maxOf { it.y } + plan.lineHeight + 2)
    val says = stringResource(R.string.ds_flow_clinic_set_up, FlowTexts.name(res, spot.stop.name))
    Box(Modifier.offset(left.dp, top.dp).size((right - left).dp, (bottom - top).dp)) {
        Box(
            Modifier
                .matchParentSize()
                .clip(MaterialTheme.shapes.medium)
                .clickable(role = Role.Button) { open = true }
                .clearAndSetSemantics {
                    contentDescription = says
                    role = Role.Button
                },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (place in spot.stop.offer) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.ds_flow_clinic_set_up, FlowTexts.name(res, FlowStop.usual(place)))) },
                    onClick = {
                        open = false
                        actions.setUp(place)
                    },
                    leadingIcon = { service(place)?.let { ServiceIcon(it) } },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.ds_flow_clinic_no)) },
                onClick = {
                    open = false
                    haptics.confirm()
                    actions.decline()
                },
                leadingIcon = { Box(Modifier.size(32.dp), Alignment.Center) { Icon(painterResource(R.drawable.ds_ic_close), null) } },
            )
        }
    }
}

/** An app icon is this much larger than its slot without the room for its shadow (`AppIcons`). */
private const val FILL = 1.05f

/** How far the cloud may reach out of the circle, dp. */
private const val CLOUD_OUT = 8

/** The app or the account's own icon; null = a sign in a disc. */
private fun service(place: FlowPlace): Service? =
    when (place) {
        // Dexcom Share has no app of its own: the Dexcom app's icon, with the account's cloud
        FlowPlace.DexcomApp, FlowPlace.DexcomShare -> Service.Dexcom

        FlowPlace.Juggluco -> Service.Juggluco

        FlowPlace.LibreApp -> Service.LibreApp

        FlowPlace.MiniMed -> Service.MiniMed

        FlowPlace.Omnipod5 -> Service.Omnipod5

        FlowPlace.Aaps -> Service.Aaps

        FlowPlace.EasyPatch -> Service.EasyPatch

        FlowPlace.CareLink -> Service.CareLink

        FlowPlace.LibreLinkUp -> Service.LibreLinkUp

        FlowPlace.Nightscout -> Service.Nightscout

        FlowPlace.EasyView -> Service.EasyView

        FlowPlace.Other, FlowPlace.Sukrara -> Service.Sukrara

        FlowPlace.LibreView -> Service.LibreView

        FlowPlace.Tidepool -> Service.Tidepool

        FlowPlace.Sensor, FlowPlace.Pump, FlowPlace.App, FlowPlace.Account -> null
    }

private fun glyph(place: FlowPlace): Int =
    when (place) {
        FlowPlace.Sensor -> R.drawable.ds_ic_dia_sensor
        FlowPlace.Pump -> R.drawable.ds_ic_dia_pump
        FlowPlace.Account -> R.drawable.ds_ic_cloud
        else -> R.drawable.ds_ic_apps
    }

// MARK: measuring and colours

/** The names' own style at the person's text size, in dp. */
@Composable
private fun rememberInk(): FlowInk {
    val measurer = rememberTextMeasurer(64)
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelMedium
    return remember(measurer, density, style) {
        object : FlowInk {
            override val lineHeight =
                with(density) {
                    style.lineHeight
                        .toDp()
                        .value
                        .toDouble()
                }

            override fun width(text: String): Double {
                val px = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width
                return with(density) { px.toDp().value } + 0.5
            }
        }
    }
}

/** Settings › Accessibility › contrast, medium or high: what is grey gets more ink. */
@Composable
private fun rememberHighContrast(): Boolean {
    // Android 14's setting; a phone's version never changes while the app runs, so the early return is safe here
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(UiModeManager::class.java) }
    var contrast by remember(manager) { mutableStateOf(manager?.contrast ?: 0f) }
    DisposableEffect(manager) {
        val listener = UiModeManager.ContrastChangeListener { contrast = it }
        manager?.addContrastChangeListener(context.mainExecutor, listener)
        onDispose { manager?.removeContrastChangeListener(listener) }
    }
    return contrast >= 0.5f
}

@Composable
private fun rememberLook(
    ground: Color,
    line: Color? = null,
    words: Color? = null,
    strong: Boolean? = null,
): FlowLook {
    val scheme = MaterialTheme.colorScheme
    val high = strong ?: rememberHighContrast()
    return FlowLook(
        strong = high,
        ink = line ?: if (high) scheme.onSurface else scheme.onSurfaceVariant,
        words = words ?: scheme.onSurface,
        faint = if (high) scheme.outline else scheme.outline.copy(alpha = 0.5f),
        broken = scheme.error,
        onBroken = scheme.onError,
        held = scheme.onSurface.copy(alpha = 0.14f),
        onHeld = scheme.onSurface,
        drop = scheme.primary,
        ground = ground,
        bluetooth = painterResource(R.drawable.ds_ic_bluetooth),
        phone = painterResource(R.drawable.ds_ic_smartphone),
        network = painterResource(R.drawable.ds_ic_wifi),
        internet = painterResource(R.drawable.ds_ic_public),
        linkOff = painterResource(R.drawable.ds_ic_link_off),
        hidden = painterResource(R.drawable.ds_ic_visibility_off),
    )
}

// MARK: motion

/** Runs [FlowMotion] for [plan] while it is [seen]: the drops on their beat, and the way from one map to the next. */
@Composable
private fun rememberFlowMotion(
    plan: FlowPlan,
    stillAt: Float?,
    before: FlowPlan?,
    seen: Boolean,
): FlowMotion {
    if (stillAt != null) {
        // the drop leaves once the change is over
        val clock = if (before == null) stillAt else stillAt - CHANGE_MS
        return remember(plan, stillAt, before) { FlowMotion(before ?: plan, plan, stillAt / CHANGE_MS, clock) }
    }
    val moves = seen && !LocalReducedMotion.current
    val change = remember { Animatable(1f) }
    val clock = remember { Animatable(0f) }
    val hold = remember { Hold(plan) }
    // the old map stays on the page until the first frame of the change, so nothing jumps
    if (hold.to !== plan) {
        hold.from = if (!moves || !hold.to.sameSizeAs(plan)) plan else hold.to
        hold.to = plan
        hold.fresh = hold.from !== plan
    }
    // the plan whose change is over: from here on every drop runs, not only what the change brought
    var settled by remember { mutableStateOf<FlowPlan?>(null) }
    LaunchedEffect(plan, moves) {
        if (moves && hold.fresh) {
            change.snapTo(0f)
            clock.snapTo(0f)
            hold.fresh = false
            change.animateTo(1f, Motion.defaultSpatial())
            clock.once(FlowMotion(hold.from, plan, 1f, 0f).end)
        } else {
            change.snapTo(1f)
            hold.fresh = false
        }
        settled = plan
        if (moves) clock.loop(FlowMotion(plan, plan, 1f, 0f).end)
    }
    val from = if (settled === plan) plan else hold.from
    return remember(from, plan) {
        FlowMotion(from, plan, { if (hold.fresh) 0f else change.value }, { clock.value }, running = { clock.isRunning })
    }
}

private class Hold(
    var to: FlowPlan,
) {
    var from: FlowPlan = to
    var fresh = false
}

private fun FlowPlan.sameSizeAs(o: FlowPlan) = width == o.width

/** [FlowMotion]'s change takes about this long (its spring's); only [FlowLine]'s still pictures use it. */
internal const val CHANGE_MS = 300f

/** Sukrara's pop: 0 to 1 and back over [POP_MS]. */
internal fun bump(ms: Float): Float = if (ms in 0f..POP_MS) sin(PI * ms / POP_MS).toFloat() else 0f

internal const val POP_MS = 320f
