// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.icons.PackageIcon
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.rows.groupCard
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/**
 * Why Sukrara recommends reading the sensor directly over LibreLinkUp (docs/44 "The move", the owner's reasons,
 * 2026-12-03), drawn so the eye takes it in at once (NN/g: say the difference explicitly, highlight the recommended
 * option; one comparison, not a paragraph): two lanes with the path the glucose travels, each node the real app's icon
 * (sensor → Sukrara → LibreView, Bluetooth then Sukrara's upload; sensor → the Libre app → LibreView → LibreLinkUp →
 * Sukrara; the internet hops dashed), a drop running each path on the same clock (the direct one lands at once, then
 * goes on up to LibreView; LibreLinkUp's waits in every app; Sukrara's icon pops as it lands), each lane's delay and
 * internet need as icon facts; then what reading directly keeps (the
 * LibreView upload) and the two ways that make it safe to try (back to the Libre app any time, in mid-sensor). Reduced
 * motion: the paths still, with their arrows. TalkBack reads each lane (title, path, facts) and each point.
 * [libreAppPackage]: the Libre app installed here (its real icon), null = a phone.
 *
 * THE one explainer: setup's and Settings › Source's *Read your sensor directly?* (LibreLinkUp picked) and the sensor's
 * connect step show this same component.
 */
@Composable
fun DirectReadExplainer(
    modifier: Modifier = Modifier,
    libreAppPackage: String? = null,
    /** Screenshots only: the drops held at this point of their cycle (0–1; tests never run infinite animations). */
    dropAt: Float? = null,
) {
    val reduced = LocalReducedMotion.current
    val frozen = dropAt
    val phase: State<Float>? =
        if (frozen != null) {
            remember(frozen) { mutableFloatStateOf(frozen) }
        } else if (reduced) {
            null
        } else {
            rememberInfiniteTransition(label = "paths").animateFloat(
                0f,
                1f,
                infiniteRepeatable(tween(CYCLE_MS, easing = LinearEasing)),
                label = "drop",
            )
        }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val scheme = MaterialTheme.colorScheme
        Lane(
            title = stringResource(R.string.ds_direct_lane),
            tag = stringResource(R.string.ds_direct_recommended),
            container = scheme.primaryContainer,
            content = scheme.onPrimaryContainer,
            line = scheme.primary,
            // Sukrara uploads to LibreView too (owner, 2026-12-03): the reading lands in Sukrara, then goes on up
            nodes = listOf(sensorNode(), sukraraNode(), Node("LibreView") { ServiceIcon(Service.LibreView) }),
            internet = listOf(false, true),
            pops = 1,
            drop = phase?.let { p -> { directDrop(p.value) } },
            landed = phase?.let { p -> { landing(p.value, DIRECT_LANDS) } },
            facts =
                listOf(
                    R.drawable.ds_ic_timer to R.string.ds_direct_every_minute,
                    R.drawable.ds_ic_public_off to R.string.ds_direct_offline,
                ),
        )
        Lane(
            title = stringResource(R.string.ds_llu_lane),
            tag = null,
            container = scheme.groupCard,
            content = scheme.onSurface,
            line = scheme.outline,
            nodes =
                listOf(
                    sensorNode(),
                    Node(stringResource(R.string.ds_path_libre_app)) {
                        if (libreAppPackage != null) PackageIcon(libreAppPackage) else GlyphNode(R.drawable.ds_ic_smartphone)
                    },
                    Node("LibreView") { ServiceIcon(Service.LibreView) },
                    Node("LibreLinkUp") { ServiceIcon(Service.LibreLinkUp) },
                    sukraraNode(),
                ),
            internet = listOf(false, true, true, true),
            pops = 4,
            drop = phase?.let { p -> { lluDrop(p.value) } },
            landed = phase?.let { p -> { landing(p.value, LLU_LANDS) } },
            facts = listOf(R.drawable.ds_ic_hourglass_top to R.string.ds_llu_late, R.drawable.ds_ic_public to R.string.ds_llu_internet),
        )
        Point(R.drawable.ds_ic_cloud_upload, R.string.ds_direct_point_upload, R.string.ds_direct_point_upload_text)
        Point(R.drawable.ds_ic_restart_alt, R.string.ds_direct_point_back, R.string.ds_direct_point_back_text)
        Point(R.drawable.ds_ic_sync_alt, R.string.ds_direct_point_mid, R.string.ds_direct_point_mid_text)
    }
}

/**
 * How MiniMed's glucose reaches Sukrara on this phone (docs/51 *Read MiniMed Mobile*): one lane, the pump → MiniMed
 * Mobile (Bluetooth) → Sukrara (its notification, on the phone), a drop running it (Sukrara's icon pops as it lands),
 * then its facts: about 1 min late, no internet needed. The same lane as [DirectReadExplainer]'s; reduced motion: the
 * path still. TalkBack reads the title, the path and the facts as one item.
 */
@Composable
fun MiniMedPath(
    modifier: Modifier = Modifier,
    /** Screenshots only: the drop held at this point of its cycle (0–1). */
    dropAt: Float? = null,
) {
    val reduced = LocalReducedMotion.current
    val phase: State<Float>? =
        if (dropAt != null) {
            remember(dropAt) { mutableFloatStateOf(dropAt) }
        } else if (reduced) {
            null
        } else {
            rememberInfiniteTransition(label = "minimed").animateFloat(
                0f,
                1f,
                infiniteRepeatable(tween(MINIMED_CYCLE_MS, easing = LinearEasing)),
                label = "drop",
            )
        }
    val scheme = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth()) {
        Lane(
            title = stringResource(R.string.ds_minimed_lane),
            tag = null,
            container = scheme.groupCard,
            content = scheme.onSurface,
            line = scheme.primary,
            nodes =
                listOf(
                    Node(stringResource(R.string.ds_path_pump)) { GlyphNode(R.drawable.ds_ic_dia_pump) },
                    Node("MiniMed Mobile") { ServiceIcon(Service.MiniMed) },
                    sukraraNode(),
                ),
            internet = listOf(false, false),
            pops = 2,
            drop = phase?.let { p -> { miniMedDrop(p.value) } },
            landed = phase?.let { p -> { landing(p.value, MINIMED_LANDS) } },
            facts =
                listOf(
                    R.drawable.ds_ic_timer to R.string.ds_minimed_late,
                    R.drawable.ds_ic_public_off to R.string.ds_minimed_offline,
                ),
        )
    }
}

/**
 * MiniMed's two channels as lanes (docs/51 *Add CareLink*, the [DirectReadExplainer] pattern): *From the notification*
 * (the pump → MiniMed Mobile → Sukrara, on the phone: about 1 min late, no internet needed) and *From CareLink* (the
 * pump → MiniMed Mobile → CareLink → Sukrara, the internet hops dashed: about 1.5 min late, 24 h back, boluses and
 * meals). One drop runs each lane on one clock: the notification's lands first, CareLink's waits in the cloud. Reduced
 * motion: the paths still. TalkBack reads each lane (title, path, facts) as one item.
 */
@Composable
fun MiniMedLanes(
    modifier: Modifier = Modifier,
    /** Screenshots only: the drops held at this point of their cycle (0–1). */
    dropAt: Float? = null,
) {
    val reduced = LocalReducedMotion.current
    val phase: State<Float>? =
        if (dropAt != null) {
            remember(dropAt) { mutableFloatStateOf(dropAt) }
        } else if (reduced) {
            null
        } else {
            rememberInfiniteTransition(label = "minimed-lanes").animateFloat(
                0f,
                1f,
                infiniteRepeatable(tween(LANES_CYCLE_MS, easing = LinearEasing)),
                label = "drop",
            )
        }
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Lane(
            title = stringResource(R.string.ds_minimed_lane),
            tag = null,
            container = scheme.groupCard,
            content = scheme.onSurface,
            line = scheme.primary,
            nodes =
                listOf(
                    Node(stringResource(R.string.ds_path_pump)) { GlyphNode(R.drawable.ds_ic_dia_pump) },
                    Node("MiniMed Mobile") { ServiceIcon(Service.MiniMed) },
                    sukraraNode(),
                ),
            internet = listOf(false, false),
            pops = 2,
            drop = phase?.let { p -> { miniMedDrop(p.value) } },
            landed = phase?.let { p -> { landing(p.value, MINIMED_LANDS) } },
            facts =
                listOf(
                    R.drawable.ds_ic_timer to R.string.ds_minimed_late,
                    R.drawable.ds_ic_public_off to R.string.ds_minimed_offline,
                ),
        )
        Lane(
            title = stringResource(R.string.ds_carelink_lane),
            tag = null,
            container = scheme.groupCard,
            content = scheme.onSurface,
            line = scheme.outline,
            nodes =
                listOf(
                    Node(stringResource(R.string.ds_path_pump)) { GlyphNode(R.drawable.ds_ic_dia_pump) },
                    Node("MiniMed Mobile") { ServiceIcon(Service.MiniMed) },
                    Node("CareLink") { GlyphNode(R.drawable.ds_ic_cloud) },
                    sukraraNode(),
                ),
            internet = listOf(false, true, true),
            pops = 3,
            drop = phase?.let { p -> { careLinkDrop(p.value) } },
            landed = phase?.let { p -> { landing(p.value, CARELINK_LANDS) } },
            facts =
                listOf(
                    R.drawable.ds_ic_hourglass_top to R.string.ds_carelink_late,
                    R.drawable.ds_ic_history to R.string.ds_carelink_more,
                ),
        )
    }
}

/** CareLink's drop: the pump to MiniMed Mobile, up to CareLink, a wait there, then to Sukrara. */
internal fun careLinkDrop(phase: Float): Float? {
    CARELINK_HOPS.forEachIndexed { i, start ->
        if (phase >= start && phase < start + HOP) return i + (phase - start) / HOP
    }
    return null
}

/** MiniMed's drop: the pump to MiniMed Mobile, a wait there, then to Sukrara (lands at [MINIMED_LANDS]). */
internal fun miniMedDrop(phase: Float): Float? =
    when {
        phase < HOP -> phase / HOP
        phase >= MINIMED_SECOND && phase < MINIMED_SECOND + HOP -> 1 + (phase - MINIMED_SECOND) / HOP
        else -> null
    }

/** One stop on a lane: its name (under it when every name fits, always for TalkBack) and its icon. */
private class Node(
    val label: String,
    val icon: @Composable () -> Unit,
)

@Composable
private fun sensorNode() = Node(stringResource(R.string.ds_path_sensor)) { GlyphNode(R.drawable.ds_ic_dia_sensor) }

@Composable
private fun sukraraNode() = Node("Sukrara") { ServiceIcon(Service.Sukrara) }

/** A plain symbol in a round tile, the size of an app icon (the sensor, a phone). */
@Composable
private fun GlyphNode(
    @DrawableRes icon: Int,
) {
    Box(
        Modifier.size(APP_ICON).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Lane(
    title: String,
    tag: String?,
    container: Color,
    content: Color,
    line: Color,
    nodes: List<Node>,
    internet: List<Boolean>,
    /** The node that pops as the drop lands: Sukrara's. */
    pops: Int,
    drop: (() -> Float?)?,
    landed: (() -> Float)?,
    facts: List<Pair<Int, Int>>,
) {
    val path = nodes.joinToString(", ") { it.label }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(container)
            .padding(16.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = content)
            tag?.let {
                Text(
                    it,
                    Modifier
                        .align(Alignment.CenterVertically)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        PathLine(
            nodes,
            internet,
            pops,
            line,
            MaterialTheme.colorScheme.primary,
            container,
            content,
            drop,
            landed,
            Modifier.semantics {
                contentDescription =
                    path
            },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((icon, words) in facts) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(painterResource(icon), contentDescription = null, Modifier.size(18.dp), tint = content)
                    Text(stringResource(words), style = MaterialTheme.typography.labelLarge, color = content)
                }
            }
        }
    }
}

/**
 * The nodes spread over the width, joined by a line per hop (dashed = through the internet, an arrowhead at its end),
 * the drop at [drop] (hop index + the part of it travelled; null = none: it waits inside an app), drawn under the nodes
 * so an app "holds" it while it waits. The names go under the nodes only when every one fits its place.
 */
@Composable
private fun PathLine(
    nodes: List<Node>,
    internet: List<Boolean>,
    pops: Int,
    line: Color,
    dropColor: Color,
    background: Color,
    labelColor: Color,
    drop: (() -> Float?)?,
    landed: (() -> Float)?,
    modifier: Modifier = Modifier,
) {
    val n = nodes.size
    Layout(
        content = {
            nodes.forEachIndexed { i, node ->
                Box(
                    Modifier
                        .size(NODE)
                        .graphicsLayer {
                            // Sukrara's icon pops as the drop lands (a sine bump, 15 %)
                            val bump = if (i == pops && landed != null) landed() else 0f
                            scaleX = 1f + 0.15f * bump
                            scaleY = 1f + 0.15f * bump
                        }.clip(CircleShape)
                        .background(background),
                    contentAlignment = Alignment.Center,
                ) { node.icon() }
            }
            nodes.forEach { node ->
                Text(
                    node.label,
                    Modifier.clearAndSetSemantics {},
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                    maxLines = 1,
                )
            }
        },
        modifier =
            modifier.fillMaxWidth().drawBehind {
                val s = NODE.toPx()
                val y = s / 2
                val step = if (n > 1) (size.width - s) / (n - 1) else 0f

                fun cx(i: Int) = s / 2 + i * step
                val gap = 4.dp.toPx()
                for (i in 0 until n - 1) {
                    hop(Offset(cx(i) + s / 2 + gap, y), Offset(cx(i + 1) - s / 2 - gap, y), line, internet.getOrElse(i) { false })
                }
                val at = drop?.invoke() ?: return@drawBehind
                val hop = floor(at).toInt().coerceIn(0, n - 2)
                val f = FastOutSlowInEasing.transform((at - hop).coerceIn(0f, 1f))
                drawCircle(dropColor, 5.dp.toPx(), Offset(cx(hop) + f * step, y))
            },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val s = NODE.roundToPx()
        val icons = measurables.take(n).map { it.measure(Constraints.fixed(s, s)) }
        val labels = measurables.drop(n).map { it.measure(Constraints(maxWidth = w)) }
        val step = if (n > 1) (w - s).toFloat() / (n - 1) else 0f
        val gap = 4.dp.roundToPx()
        val xs =
            labels.mapIndexed { i, l ->
                (s / 2 + i * step - l.width / 2f).toInt().coerceIn(0, (w - l.width).coerceAtLeast(0))
            }
        val fit = labels.indices.all { i -> i == 0 || xs[i] >= xs[i - 1] + labels[i - 1].width + gap }
        val labelTop = s + gap
        val h = if (fit) labelTop + labels.maxOf { it.height } else s
        layout(w, h) {
            icons.forEachIndexed { i, p -> p.place((i * step).toInt(), 0) }
            if (fit) labels.forEachIndexed { i, p -> p.place(xs[i], labelTop) }
        }
    }
}

/** One hop of a path: a line (dashed through the internet) and its arrowhead. */
private fun DrawScope.hop(
    from: Offset,
    to: Offset,
    color: Color,
    dashed: Boolean,
) {
    val stroke = 2.dp.toPx()
    val dash = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())) else null
    drawLine(color, from, to, stroke, StrokeCap.Round, dash)
    val head = 5.dp.toPx()
    drawLine(color, to, Offset(to.x - head, to.y - head), stroke, StrokeCap.Round)
    drawLine(color, to, Offset(to.x - head, to.y + head), stroke, StrokeCap.Round)
}

/** What reading directly keeps or allows: its icon, a title and one line. */
@Composable
private fun Point(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    @StringRes text: Int,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            Modifier.padding(top = 2.dp).size(24.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One cycle of both drops (ms): long enough for LibreLinkUp's waits to read as waits. */
private const val CYCLE_MS = 6_000

/** The direct drop crosses to Sukrara in the first 12 % of the cycle, then is uploaded to LibreView. */
private const val DIRECT_LANDS = 0.12f

/** When the direct drop leaves Sukrara for LibreView (after Sukrara's pop), one [HOP] long. */
private const val UPLOAD_STARTS = 0.22f

/** LibreLinkUp's drop: four hops, each [HOP] long, held in every app between them; it lands at 87 %. */
private const val HOP = 0.12f
private val LLU_HOPS = floatArrayOf(0f, 0.25f, 0.5f, 0.75f)
private val LLU_LANDS = LLU_HOPS.last() + HOP

/** MiniMed's lane: the first hop at once, the second after a wait in MiniMed Mobile. */
private const val MINIMED_CYCLE_MS = 5_000
private const val MINIMED_SECOND = 0.3f
private const val MINIMED_LANDS = MINIMED_SECOND + HOP

/** The two MiniMed lanes' cycle: CareLink's drop waits in the cloud, so it lands well after the notification's. */
private const val LANES_CYCLE_MS = 6_000
private val CARELINK_HOPS = floatArrayOf(0f, 0.2f, 0.6f)
private val CARELINK_LANDS = CARELINK_HOPS.last() + HOP

internal fun directDrop(phase: Float): Float? =
    when {
        phase < DIRECT_LANDS -> phase / DIRECT_LANDS
        phase >= UPLOAD_STARTS && phase < UPLOAD_STARTS + HOP -> 1 + (phase - UPLOAD_STARTS) / HOP
        else -> null
    }

internal fun lluDrop(phase: Float): Float? {
    LLU_HOPS.forEachIndexed { i, start ->
        if (phase >= start && phase < start + HOP) return i + (phase - start) / HOP
    }
    return null
}

/** Sukrara's pop while a drop lands at [at] (0 → 1 → 0 over a tenth of the cycle). */
internal fun landing(
    phase: Float,
    at: Float,
): Float {
    val t = (phase - at) / 0.1f
    return if (t in 0f..1f) sin(PI * t).toFloat() else 0f
}

/** App icons' size in Settings lists (SPA's `appIconItemSize`). */
private val APP_ICON = 32.dp

/** A node's round tile: the app icon and a ring of the lane's colour around it (the drop hides under it). */
private val NODE = 36.dp
