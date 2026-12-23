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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
    /** Screenshots only: the drops held this many ms after they left. */
    stillAt: Float? = null,
) {
    var seen by remember { mutableStateOf(false) }
    val clock = rememberLaneClock(stillAt, seen)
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
            waits = DIRECT_WAITS,
            clock = clock,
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
            waits = LLU_WAITS,
            clock = clock,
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
    /** Screenshots only: the drops held this many ms after they left. */
    stillAt: Float? = null,
) {
    var seen by remember { mutableStateOf(false) }
    val clock = rememberLaneClock(stillAt, seen)
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().onSeen { seen = it }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Lane(
            title = stringResource(R.string.ds_minimed_lane),
            tag = null,
            container = scheme.groupCard,
            content = scheme.onSurface,
            line = scheme.primary,
            path = NOTIFICATION,
            waits = NOTIFICATION_WAITS,
            clock = clock,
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
            waits = CARELINK_WAITS,
            clock = clock,
            facts =
                listOf(
                    R.drawable.ds_ic_hourglass_top to R.string.ds_carelink_late,
                    R.drawable.ds_ic_history to R.string.ds_carelink_more,
                ),
        )
    }
}

/** The clock both lanes of a comparison share: a round lasts as long as the slower one. */
private class LaneClock(
    /** Ms since the drops left, null = they rest. */
    val now: () -> Float?,
) {
    /** How long each lane's drop takes. */
    val runs = mutableStateMapOf<FlowPicture, Float>()
}

/** Runs a comparison's drops on the map's own beat while it is [seen]; still with reduced motion. */
@Composable
private fun rememberLaneClock(
    stillAt: Float?,
    seen: Boolean,
): LaneClock {
    val ms = remember { FlowClock(0f, Float.VectorConverter) }
    // the still picture has each drop at the start of its way
    val still = stillAt ?: if (LocalReducedMotion.current) 0f else null
    val lanes = remember(still) { LaneClock { still ?: if (ms.isRunning) ms.value else null } }
    val moves = seen && still == null
    val run = lanes.runs.values.maxOrNull() ?: 0f
    LaunchedEffect(moves, run) { if (moves) ms.loop(run) }
    return lanes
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
    waits: Map<FlowPlace, Double>,
    clock: LaneClock,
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
            waits = waits,
            clock = clock.now,
            onRun = { clock.runs[path] = it },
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

/** How long a drop stays in a stop (ms), so that each wait reads as one: Sukrara's pop ends before its upload leaves. */
private val DIRECT_WAITS = mapOf(FlowPlace.Sukrara to 600.0)
private val LLU_WAITS = listOf(FlowPlace.LibreApp, FlowPlace.LibreView, FlowPlace.LibreLinkUp).associateWith { WAIT_MS }
private val NOTIFICATION_WAITS = mapOf(FlowPlace.MiniMed to WAIT_MS)

/** CareLink's drop waits longest in the cloud. */
private val CARELINK_WAITS = mapOf(FlowPlace.MiniMed to WAIT_MS, FlowPlace.CareLink to 2 * WAIT_MS)
private const val WAIT_MS = 600.0
