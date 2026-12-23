// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.flow.FlowPicture
import app.mauri.sukrara.core.model.flow.FlowPlace
import app.mauri.sukrara.core.model.flow.FlowStop
import app.mauri.sukrara.core.model.flow.FlowVia
import app.mauri.sukrara.core.model.flow.FlowWay
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.rows.groupCard
import app.mauri.sukrara.designsystem.source.flow.FlowClock
import app.mauri.sukrara.designsystem.source.flow.FlowLane
import app.mauri.sukrara.designsystem.source.flow.FlowTexts
import app.mauri.sukrara.designsystem.source.flow.loop
import app.mauri.sukrara.designsystem.source.flow.onSeen
import kotlin.math.PI
import kotlin.math.sin

/**
 * Why Sukrara recommends reading the sensor directly over LibreLinkUp (docs/44 "The move", the owner's reasons,
 * 2026-12-03), drawn so the eye takes it in at once (NN/g: say the difference explicitly, highlight the recommended
 * option; one comparison, not a paragraph): two lanes with the path the glucose travels, each node the real app's icon
 * (sensor → Sukrara → LibreView, Bluetooth then Sukrara's upload; sensor → the Libre app → LibreView → LibreLinkUp →
 * Sukrara; the internet hops dashed), a drop running each path on the same clock (the direct one lands at once, then
 * goes on up to LibreView; LibreLinkUp's waits in every app; Sukrara's icon pops as it lands; again after a rest), each lane's delay and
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
    /** Screenshots only: the drops held at this point of their run (0–1; tests never run infinite animations). */
    dropAt: Float? = null,
) {
    var seen by remember { mutableStateOf(false) }
    val phase = rememberPhase(RUN_MS, dropAt, seen)
    Column(modifier.fillMaxWidth().onSeen { seen = it }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val scheme = MaterialTheme.colorScheme
        Lane(
            title = stringResource(R.string.ds_direct_lane),
            tag = stringResource(R.string.ds_direct_recommended),
            container = scheme.primaryContainer,
            content = scheme.onPrimaryContainer,
            line = scheme.primary,
            // Sukrara uploads to LibreView too (owner, 2026-12-03): the reading lands in Sukrara, then goes on up
            path = DIRECT,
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
            path = LIBRE_LINK_UP,
            packages = libreAppPackage?.let { mapOf(FlowPlace.LibreApp to it) }.orEmpty(),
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
 * MiniMed's two channels as lanes (docs/51 *Read MiniMed Mobile and CareLink*, the [DirectReadExplainer] pattern): *From the notification*
 * (the pump → MiniMed Mobile → Sukrara, on the phone: about 1 min late, no internet needed) and *From CareLink* (the
 * pump → MiniMed Mobile → CareLink → Sukrara, the internet hops dashed: about 1.5 min late, 24 h back, boluses and
 * meals). One drop runs each lane on one clock, again after a rest: the notification's lands first, CareLink's waits in the
 * cloud. Reduced motion: the paths still. TalkBack reads each lane (title, path, facts) as one item.
 */
@Composable
fun MiniMedLanes(
    modifier: Modifier = Modifier,
    /** Screenshots only: the drops held at this point of their run (0–1). */
    dropAt: Float? = null,
) {
    var seen by remember { mutableStateOf(false) }
    val phase = rememberPhase(LANES_RUN_MS, dropAt, seen)
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().onSeen { seen = it }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Lane(
            title = stringResource(R.string.ds_minimed_lane),
            tag = null,
            container = scheme.groupCard,
            content = scheme.onSurface,
            line = scheme.primary,
            path = NOTIFICATION,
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
            path = CARELINK,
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

/**
 * How far both lanes' drops are in their run of [run] ms (0–1), which starts again after the map's own rest while it is
 * [seen]; null = still (reduced motion).
 */
@Composable
private fun rememberPhase(
    run: Int,
    dropAt: Float?,
    seen: Boolean,
): State<Float>? {
    val moves = dropAt == null && !LocalReducedMotion.current
    val clock = remember { FlowClock(0f, Float.VectorConverter) }
    LaunchedEffect(moves, seen, run) { if (moves && seen) clock.loop(run.toFloat()) }
    return remember(moves, dropAt, run) {
        when {
            dropAt != null -> mutableFloatStateOf(dropAt)
            moves -> derivedStateOf { if (clock.isRunning) clock.value / run else 1f }
            else -> null
        }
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

/** A lane's path: each stop and how the next way goes, the last one without. */
private fun path(vararg hops: Pair<FlowPlace, FlowVia?>): FlowPicture =
    FlowPicture(
        hops.map { (place, _) -> FlowStop(place, FlowStop.usual(place)) },
        hops.toList().zipWithNext { (from, via), (to, _) -> FlowWay(from, to, via!!) },
        emptyList(),
    )

private val DIRECT =
    path(FlowPlace.Sensor to FlowVia.Bluetooth, FlowPlace.Sukrara to FlowVia.Internet, FlowPlace.LibreView to null)
private val LIBRE_LINK_UP =
    path(
        FlowPlace.Sensor to FlowVia.Bluetooth,
        FlowPlace.LibreApp to FlowVia.Internet,
        FlowPlace.LibreView to FlowVia.Internet,
        FlowPlace.LibreLinkUp to FlowVia.Internet,
        FlowPlace.Sukrara to null,
    )
private val NOTIFICATION =
    path(FlowPlace.Pump to FlowVia.Bluetooth, FlowPlace.MiniMed to FlowVia.Phone, FlowPlace.Sukrara to null)
private val CARELINK =
    path(
        FlowPlace.Pump to FlowVia.Bluetooth,
        FlowPlace.MiniMed to FlowVia.Internet,
        FlowPlace.CareLink to FlowVia.Internet,
        FlowPlace.Sukrara to null,
    )

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Lane(
    title: String,
    tag: String?,
    container: Color,
    content: Color,
    line: Color,
    path: FlowPicture,
    drop: (() -> Float?)?,
    landed: (() -> Float)?,
    facts: List<Pair<Int, Int>>,
    /** The installed app of a stop that has several. */
    packages: Map<FlowPlace, String> = emptyMap(),
) {
    val res = LocalResources.current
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
        FlowLane(
            path,
            says = path.stops.joinToString(", ") { FlowTexts.name(res, it.name) },
            line = line,
            words = content,
            ground = container,
            packages = packages,
            drop = drop,
            landed = landed,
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

/** One run of both drops (ms), before the rest: long enough for LibreLinkUp's waits to read as waits. */
private const val RUN_MS = 6_000

/** The direct drop crosses to Sukrara in the first 12 % of the run, then is uploaded to LibreView. */
private const val DIRECT_LANDS = 0.12f

/** When the direct drop leaves Sukrara for LibreView (after Sukrara's pop), one [HOP] long. */
private const val UPLOAD_STARTS = 0.22f

/** LibreLinkUp's drop: four hops, each [HOP] long, held in every app between them; it lands at 87 %. */
private const val HOP = 0.12f
private val LLU_HOPS = floatArrayOf(0f, 0.25f, 0.5f, 0.75f)
private val LLU_LANDS = LLU_HOPS.last() + HOP

/** MiniMed's lane: the first hop at once, the second after a wait in MiniMed Mobile. */
private const val MINIMED_SECOND = 0.3f
private const val MINIMED_LANDS = MINIMED_SECOND + HOP

/** One run of the two MiniMed lanes (ms), before the rest: CareLink's drop waits in the cloud, so it lands well after the notification's. */
private const val LANES_RUN_MS = 6_000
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

/** Sukrara's pop while a drop lands at [at] (0 → 1 → 0 over a tenth of the run). */
internal fun landing(
    phase: Float,
    at: Float,
): Float {
    val t = (phase - at) / 0.1f
    return if (t in 0f..1f) sin(PI * t).toFloat() else 0f
}
