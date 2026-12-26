// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.PenLook
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.designsystem.looks.drawable
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.RollingNumber
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.LookImage
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.treatments.TreatmentAmountField
import app.mauri.sukrara.feature.treatments.TreatmentForm
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.TreatmentKindBadge
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.mauri.sukrara.core.designsystem.R as DsR
import app.mauri.sukrara.feature.treatments.R as TreatmentsR

/**
 * A pen read's result, full screen over what was on screen (#235: a window over another app takes every touch, so
 * it blocks openly, the whole screen, and leaves fast): translucent over the window's blur of the app behind ([glass];
 * the near-solid surface when Android turns blur off), the pen's name and the current glucose ([glucose], surface
 * `pen-glucose`) at the top.
 *
 * A logged dose: the newest injection's units large ([PenMoment.big]: one injection, never a sum of injections) with
 * its kind's mark, the facts as pills (time · how long ago, primed, replaced), a top-up's doses as one injection's
 * block, the read's earlier injections as rows; *Also took* ([fields]: the other two amounts of Add treatment) and
 * *Undo* / *Done* (or *Save 45g carbs* once something is typed). A question: its doses as rows and big answers, *Decide
 * later*. Anything else: the glyph, its title and lines.
 *
 * It closes by itself after [closeAfter] (the *Done* button fills back as it counts down; any touch restarts it;
 * nothing typed or a focused field stops it). Feel: the number settles into place (its final text from the first
 * frame, tabular figures, one spring; the read's haptic is the click), the check pops, a failure shakes once, the
 * *Save* label's numbers roll ([RollingNumber]). Reduced motion: everything at once. TalkBack: a pane, the headline a
 * polite live region with amounts as words, each pill and row one node, never a countdown.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PenMomentScreen(
    m: PenMoment,
    text: PenCardText,
    nowS: Long,
    onAction: (PenAction) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    /** The close's layer on the content ([PenMomentClose]: it sinks and fades). */
    contentModifier: Modifier = Modifier,
    penName: String? = null,
    look: PenLook = PenLook.Other,
    glucose: PenGlucoseChip.Chip? = null,
    glass: Boolean = true,
    progress: Float? = null,
    also: PenAlsoTook = remember { PenAlsoTook() },
    fields: List<TreatmentKind> = emptyList(),
    closeAfter: (typing: Boolean) -> Long? = { null },
    /** The countdown ended by itself. */
    onTimeUp: () -> Unit = onDone,
    /** The keyboard's Done, while a dose is logged. */
    onKeyboardAction: () -> Unit = onDone,
    /** How much of the tint the close has left (1 = all; [PenMomentClose.tint]), read while drawing. */
    tintLeft: () -> Float = { 1f },
) {
    val cs = MaterialTheme.colorScheme
    val error = m.card.error
    val tint = if (error) cs.errorContainer else cs.surface
    val pane = stringResource(R.string.pen_card_label)
    var touched by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    val typing = also.typed(fields) || focused
    val compact = WindowInsets.isImeVisible
    Box(
        modifier
            .fillMaxSize()
            .drawBehind { drawRect(tint.copy(alpha = (if (glass) GLASS else SOLID) * tintLeft())) }
            .semantics { paneTitle = pane }
            .pointerInput(Unit) {
                // any touch restarts the countdown (watched, never consumed)
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        touched++
                    }
                }
            }.testTag("pen-moment"),
    ) {
        CompositionLocalProvider(LocalContentColor provides if (error) cs.onErrorContainer else cs.onSurface) {
            // the result and its answers scroll once they don't fit (a small screen, the largest font, the keyboard
            // up); the way out (*Undo*, *Done* / *Save*, *Decide later*) stays pinned at the bottom, always in reach
            Column(
                contentModifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .imePadding()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .heightIn(min = maxHeight),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        // the pen's picture is there once: large in the middle where it is what the screen is about
                        Header(penName, look.takeUnless { m.showsPen }, glucose.takeIf { m.stage != PenMoment.Stage.Reading })
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            when (m.stage) {
                                PenMoment.Stage.Reading -> Reading(m, look, progress)
                                PenMoment.Stage.Dose -> Dose(m, text, nowS, compact)
                                PenMoment.Stage.Question, PenMoment.Stage.Message -> Message(m, look, text, nowS)
                            }
                        }
                        if (m.stage != PenMoment.Stage.Reading) {
                            Answers(m, text, nowS, also, fields, onAction, onKeyboardAction) { focused = it }
                        }
                    }
                }
                if (m.stage == PenMoment.Stage.Reading) {
                    Spacer(Modifier.height(64.dp))
                } else {
                    Spacer(Modifier.height(12.dp))
                    Exits(m, text, also, fields, closeAfter(typing), touched, onAction, onDone, onTimeUp)
                }
            }
        }
    }
}

/** Translucent over the window's blur of the app behind, or the near-solid surface when blur is off. */
private const val GLASS = 0.55f
private const val SOLID = 0.94f

@Composable
private fun Header(
    penName: String?,
    look: PenLook?,
    glucose: PenGlucoseChip.Chip?,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            if (penName != null) {
                if (look != null) {
                    LookImage(look.drawable, 40.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(penName, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (glucose != null) PenGlucoseChipView(glucose)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Reading(
    m: PenMoment,
    look: PenLook,
    progress: Float?,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val reduced = LocalReducedMotion.current
        Box(Modifier.size(168.dp).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
            when {
                reduced -> CircularProgressIndicator({ progress ?: 0f }, Modifier.size(168.dp), strokeWidth = 6.dp)
                progress == null -> CircularWavyProgressIndicator(Modifier.size(168.dp))
                else -> CircularWavyProgressIndicator({ progress }, Modifier.size(168.dp))
            }
            // the plain pen until its serial number says which one it is
            Crossfade(look, animationSpec = if (reduced) snap() else tween()) { LookImage(it.drawable, 96.dp) }
        }
        Spacer(Modifier.height(24.dp))
        Title(m.card.title)
        m.lines.forEach { Line(it) }
    }
}

@Composable
private fun Title(
    title: String,
    spoken: String = title,
) {
    Text(
        title,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        modifier =
            Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
                contentDescription = spoken
            },
    )
}

@Composable
private fun Line(line: String) {
    val text = PenCardText(LocalContext.current)
    Text(
        line,
        style = MaterialTheme.typography.bodyLarge,
        color = LocalContentColor.current.copy(alpha = 0.8f),
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 6.dp).semantics { contentDescription = text.spoken(line) },
    )
}

/** The glyph in its circle: a check that pops, the error mark that shakes once, or the pen itself. */
@Composable
private fun Glyph(
    m: PenMoment,
    look: PenLook,
) {
    val reduced = LocalReducedMotion.current
    val cs = MaterialTheme.colorScheme
    val glyph = m.card.glyph
    val color = if (glyph == PenCard.Glyph.Error) cs.error else cs.primary
    val pop = remember(glyph) { Animatable(if (reduced || glyph != PenCard.Glyph.Check) 1f else 0.4f) }
    val shake = remember(glyph) { Animatable(0f) }
    LaunchedEffect(glyph) {
        pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 600f))
    }
    LaunchedEffect(glyph) {
        if (glyph == PenCard.Glyph.Error &&
            !reduced
        ) {
            shake.animateTo(0f, spring(dampingRatio = 0.2f, stiffness = 1200f), initialVelocity = -900f)
        }
    }
    Box(
        Modifier
            .size(112.dp)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
                translationX = shake.value * density
            }.clip(CircleShape)
            .background(color.copy(alpha = 0.16f))
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        val icon =
            when (glyph) {
                PenCard.Glyph.Check -> DsR.drawable.ds_ic_check
                PenCard.Glyph.Error -> DsR.drawable.ds_ic_error
                PenCard.Glyph.Pen -> null
            }
        if (icon == null) LookImage(look.drawable, 88.dp) else Icon(painterResource(icon), null, Modifier.size(52.dp), tint = color)
    }
}

/** A question or a message: the glyph, the title, its lines and rows. */
@Composable
private fun Message(
    m: PenMoment,
    look: PenLook,
    text: PenCardText,
    nowS: Long,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Glyph(m, look)
        Spacer(Modifier.height(20.dp))
        Title(m.card.title, text.spoken(m.card.title))
        m.lines.forEach { Line(it) }
        if (m.rows.isNotEmpty() || m.last != null) Spacer(Modifier.height(12.dp))
        m.rows.forEach { DoseRow(it, text, nowS) }
        m.last?.let { DoseRow(PenMoment.Row(it.k, it.a, PenMoment.Label.Last, it.t), text, nowS) }
    }
}

/**
 * The dose arriving: the final text (*8.5u*, tabular figures) from the first frame, never another number on the way; it
 * settles into place (rises 24 dp, grows from 88 % and fades in on one spring, about half a second). The read's haptic
 * is its click. Reduced motion: at once. Its size follows the screen, not the font scale (it is already the largest
 * thing on screen), shrinking to fit a long amount; [compact] with the keyboard up.
 */
@Composable
private fun DoseNumber(
    amount: String,
    spoken: String,
    compact: Boolean,
) {
    val reduced = LocalReducedMotion.current
    val p = remember(amount) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(amount) { p.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 260f)) }
    val density = LocalDensity.current
    val size = with(density) { (if (compact) 64.dp else 112.dp).toSp() }
    val min = with(density) { 40.dp.toSp() }
    BasicText(
        amount,
        style =
            TextStyle(
                color = LocalContentColor.current,
                fontSize = size,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
                textAlign = TextAlign.Center,
            ),
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = min, maxFontSize = size),
        modifier =
            Modifier
                .graphicsLayer {
                    val v = p.value
                    alpha = v.coerceIn(0f, 1f)
                    val s = 0.88f + 0.12f * v
                    scaleX = s
                    scaleY = s
                    translationY = (1f - v) * 24.dp.toPx()
                }.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = spoken
                }.testTag("pen-moment-dose"),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Dose(
    m: PenMoment,
    text: PenCardText,
    nowS: Long,
    compact: Boolean,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val big = m.big ?: return@Column
        val headline =
            if (m.injections > 1) {
                pluralStringResource(R.plurals.pen_moment_latest_of, m.injections, m.injections)
            } else {
                stringResource(if (big.k == "long") R.string.pen_moment_logged_long else R.string.pen_moment_logged_rapid)
            }
        Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            TreatmentKindBadge(big.k, size = 28.dp)
            Spacer(Modifier.width(8.dp))
            Text(headline, style = MaterialTheme.typography.titleMedium, color = LocalContentColor.current.copy(alpha = 0.8f))
        }
        val amount = text.u(big.a)
        DoseNumber(amount, text.spoken("$amount, $headline"), compact)
        if (compact) return@Column
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Fact(DsR.drawable.ds_ic_schedule, text.whenText(big.t, nowS) + " · " + ago(big.t, nowS))
            m.primed?.let { Fact(DsR.drawable.ds_ic_water_drop, stringResource(R.string.pen_moment_primed_before, text.u(it))) }
            m.replaced?.let { was ->
                Fact(
                    DsR.drawable.ds_ic_edit_note,
                    stringResource(
                        if (was.o == "follower") R.string.pen_read_replaced_other else R.string.pen_read_replaced,
                        text.u(was.a),
                        text.time(was.t),
                    ),
                )
            }
        }
        if (m.doses.size > 1) {
            Spacer(Modifier.height(10.dp))
            Session(m.doses, text, nowS)
        }
        if (m.earlier.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text(
                pluralStringResource(R.plurals.pen_moment_earlier, m.earlier.size, m.earlier.size),
                style = MaterialTheme.typography.labelLarge,
                color = LocalContentColor.current.copy(alpha = 0.8f),
                modifier = Modifier.fillMaxWidth(),
            )
            m.earlier.take(EARLIER_ROWS).forEach { DoseRow(PenMoment.Row(it.k, it.a, PenMoment.Label.Earlier, it.t), text, nowS) }
            val more = m.earlier.size - EARLIER_ROWS
            if (more > 0) {
                Text(
                    pluralStringResource(R.plurals.pen_moment_more, more, more),
                    style = MaterialTheme.typography.labelLarge,
                    color = LocalContentColor.current.copy(alpha = 0.8f),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** A big read lists this many earlier injections; *Review* shows them all. */
private const val EARLIER_ROWS = 3

/** A fact under the number: an icon and its words on a tonal pill (one node for TalkBack). */
@Composable
private fun Fact(
    icon: Int,
    words: String,
) {
    val text = PenCardText(LocalContext.current)
    Surface(
        Modifier.clearAndSetSemantics { contentDescription = text.spoken(words.replace(" · ", ", ")) },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f),
    ) {
        Row(Modifier.padding(start = 10.dp, end = 14.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text(words, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** One injection of several doses (a top-up): how many and how far apart, each dose with its time. */
@Composable
private fun Session(
    doses: List<PenMoment.Dose>,
    text: PenCardText,
    nowS: Long,
) {
    val res = LocalContext.current.resources
    val words = remember(res) { CardWords.of(res) }
    val apartMin = (doses.last().t - doses.first().t) / 60
    val apart = Durations.text(apartMin, words.durations)
    val since = stringResource(R.string.pen_moment_since_last)
    // under a minute apart: no "0 min"
    val head =
        if (apartMin < 1) {
            pluralStringResource(R.plurals.pen_moment_session_together, doses.size, doses.size)
        } else {
            pluralStringResource(R.plurals.pen_moment_session, doses.size, doses.size, apart)
        }
    Surface(
        Modifier.semantics(mergeDescendants = true) { },
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(head, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            doses.forEachIndexed { i, d ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val amount = (if (i == 0) "" else "+ ") + text.u(d.a)
                    Text(
                        amount,
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.width(80.dp).semantics { contentDescription = text.spoken(amount) },
                    )
                    Text(
                        text.whenText(d.t, nowS) + if (d.new) " · $since" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** A dose as a row: its kind's mark, what it is, the amount, and when (time and how long ago); one TalkBack node. */
@Composable
private fun DoseRow(
    row: PenMoment.Row,
    text: PenCardText,
    nowS: Long,
) {
    val label =
        stringResource(
            when (row.label) {
                PenMoment.Label.Earlier -> R.string.pen_moment_row_earlier
                PenMoment.Label.Last -> R.string.pen_moment_row_last
                PenMoment.Label.SmallPriming -> R.string.pen_moment_row_small
                PenMoment.Label.Injected -> R.string.pen_moment_row_injected
                PenMoment.Label.FromPen -> R.string.pen_moment_row_pen
                PenMoment.Label.Typed -> R.string.pen_moment_row_typed
            },
        )
    val amount = text.u(row.a)
    val time = text.whenText(row.t, nowS)
    val ago = ago(row.t, nowS)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clearAndSetSemantics { contentDescription = text.spoken("$label, $amount, $time, $ago") },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TreatmentKindBadge(row.kind, size = 36.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = 0.8f))
            RollingNumber(
                amount,
                MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = LocalContentColor.current,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(time, style = MaterialTheme.typography.titleMedium)
            Text(ago, style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = 0.8f))
        }
    }
}

/** "2 min ago", "3 h 10 min ago", "2 days ago"; "just now" in the first minute. */
@Composable
private fun ago(
    t: Long,
    nowS: Long,
): String {
    val res = LocalContext.current.resources
    val words = remember(res) { CardWords.of(res) }
    val min = ((nowS - t) / 60).coerceAtLeast(0)
    return when {
        min < 1 -> stringResource(R.string.pen_moment_just_now)
        min >= 48 * 60 -> pluralStringResource(R.plurals.pen_moment_days_ago, (min / 1440).toInt(), (min / 1440).toInt())
        else -> stringResource(R.string.pen_moment_ago, Durations.text(min, words.durations))
    }
}

/** Above the exits: a question's block or the answers, then *Also took*. */
@Composable
private fun Answers(
    m: PenMoment,
    text: PenCardText,
    nowS: Long,
    also: PenAlsoTook,
    fields: List<TreatmentKind>,
    onAction: (PenAction) -> Unit,
    onKeyboardAction: () -> Unit,
    onFocus: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val dose = m.stage == PenMoment.Stage.Dose
        if (dose && m.isQuestion) {
            // a logged dose that also asks: the question gets its own block, its answers side by side
            Surface(shape = RoundedCornerShape(24.dp), color = cs.secondaryContainer.copy(alpha = 0.92f)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        m.question?.let { text.questionTitle(it) }.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSecondaryContainer,
                        modifier = Modifier.semantics { heading() },
                    )
                    CompositionLocalProvider(LocalContentColor provides cs.onSecondaryContainer) {
                        m.rows.forEach { DoseRow(it, text, nowS) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        m.answers.forEachIndexed { i, a ->
                            if (i == 0) {
                                Button({ onAction(a) }) { Text(label(a)) }
                            } else {
                                OutlinedButton({ onAction(a) }) { Text(label(a)) }
                            }
                        }
                    }
                }
            }
        } else if (m.asks) {
            val primary = m.answers.firstOrNull { it != PenAction.No }
            (listOfNotNull(primary) + (m.answers - setOfNotNull(primary))).forEach { a ->
                if (a == primary) {
                    Button({ onAction(a) }, Modifier.fillMaxWidth().height(60.dp), shape = CircleShape) {
                        Text(label(a), style = MaterialTheme.typography.titleMedium)
                    }
                } else {
                    OutlinedButton({ onAction(a) }, Modifier.fillMaxWidth().height(60.dp), shape = CircleShape) {
                        Text(label(a), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        // once the read is undone only the button saves: the keyboard's Done just puts the keyboard away
        if (fields.isNotEmpty()) AlsoTook(also, fields, onKeyboardAction.takeIf { dose }, onFocus)
    }
}

/** The way out, pinned at the bottom: *Decide later* / *Close* for a read that only asks, else *Undo* and *Done* / *Save …*. */
@Composable
private fun Exits(
    m: PenMoment,
    text: PenCardText,
    also: PenAlsoTook,
    fields: List<TreatmentKind>,
    autoMs: Long?,
    touched: Int,
    onAction: (PenAction) -> Unit,
    onDone: () -> Unit,
    onTimeUp: () -> Unit,
) {
    val dose = m.stage == PenMoment.Stage.Dose
    if (!dose && m.asks) {
        // nothing logged, it only asks: leave it for later (home's card and the notification keep a question)
        val close = m.answers.all { it is PenAction.OpenPen || it is PenAction.Review }
        TextButton(onDone, Modifier.fillMaxWidth().height(52.dp)) {
            Text(
                stringResource(if (close) R.string.pen_card_close else R.string.pen_moment_later),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (m.undo) {
                FilledTonalButton({ onAction(PenAction.Undo) }, Modifier.height(64.dp), shape = CircleShape) {
                    Text(stringResource(R.string.pen_undo), style = MaterialTheme.typography.titleMedium)
                }
            }
            val entries = also.entries(fields)
            val res = LocalContext.current.resources
            val save =
                entries?.takeIf { it.isNotEmpty() }?.let {
                    stringResource(
                        R.string.pen_moment_save,
                        PenAlsoTook.words(res, it, text::list),
                    )
                }
            DoneButton(
                label = save ?: stringResource(if (entries == null) TreatmentsR.string.treatment_save else R.string.pen_moment_done),
                greyed =
                    greyedUnless(
                        entries != null,
                        stringResource(
                            TreatmentsR.string.treatment_limits,
                            TreatmentForm.MAX_UNITS.toInt(),
                            TreatmentForm.MAX_GRAMS.toInt(),
                        ),
                    ),
                autoMs = autoMs,
                touched = touched,
                of = m,
                onDone = onDone,
                onTimeUp = onTimeUp,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** The other two amounts of Add treatment, the same field as its dialog; the keyboard's Done on the last one saves ([onDone]). */
@Composable
private fun AlsoTook(
    also: PenAlsoTook,
    fields: List<TreatmentKind>,
    onDone: (() -> Unit)?,
    onFocus: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val focus = remember { mutableStateOf(setOf<TreatmentKind>()) }
        val invalid = also.entries(fields) == null
        Text(
            stringResource(R.string.pen_moment_also_took),
            style = MaterialTheme.typography.labelLarge,
            color = LocalContentColor.current.copy(alpha = 0.8f),
            modifier = Modifier.semantics { heading() },
        )
        val stacked = LocalDensity.current.fontScale > STACK_FONT_SCALE
        val field: @Composable (Modifier) -> Unit = { mod ->
            fields.forEachIndexed { i, k ->
                val last = i == fields.lastIndex
                TreatmentAmountField(
                    also.state(k),
                    PenAlsoTook.wire(k),
                    mod
                        .onFocusChanged { f ->
                            focus.value = if (f.isFocused) focus.value + k else focus.value - k
                            onFocus(focus.value.isNotEmpty())
                        }.testTag("pen-also-${PenAlsoTook.wire(k)}"),
                    imeAction = if (last) ImeAction.Done else ImeAction.Next,
                    onKeyboardAction = if (last && onDone != null) ({ if (also.entries(fields) != null) onDone() }) else null,
                )
            }
        }
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { field(Modifier.fillMaxWidth()) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { field(Modifier.weight(1f)) }
        }
        if (invalid) {
            Text(
                stringResource(TreatmentsR.string.treatment_limits, TreatmentForm.MAX_UNITS.toInt(), TreatmentForm.MAX_GRAMS.toInt()),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** Above this font scale the two fields stack (labels and units never truncate), as in Add treatment. */
private const val STACK_FONT_SCALE = 1.5f

/**
 * The main exit: fills back as the screen counts down to closing itself ([autoMs]; any touch restarts it, and so does another
 * moment, [of]), then [onTimeUp]. No countdown: a plain button. Its label rolls when the words' numbers change (*Save 45g carbs*).
 */
@Composable
private fun DoneButton(
    label: String,
    greyed: Greyed?,
    autoMs: Long?,
    touched: Int,
    of: PenMoment,
    onDone: () -> Unit,
    onTimeUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val left = remember { Animatable(1f) }
    val done by rememberUpdatedState(onTimeUp)
    val reduced = LocalReducedMotion.current
    LaunchedEffect(autoMs, touched, of) {
        left.snapTo(1f)
        if (autoMs == null) return@LaunchedEffect
        // the time is a timer, never the animation's length: with *Remove animations* an animation ends at once
        if (!reduced) launch { left.animateTo(0f, tween(autoMs.toInt(), easing = LinearEasing)) }
        delay(autoMs)
        done()
    }
    val fill = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.22f)
    Greyable(greyed, modifier) { usable ->
        Button(
            onClick = onDone,
            enabled = usable,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(CircleShape)
                    .drawWithContent {
                        drawContent()
                        // the time left, over the button (its own container would hide it behind)
                        if (autoMs != null && usable && !reduced) drawRect(fill, size = size.copy(width = size.width * left.value))
                    }.testTag("pen-moment-done"),
            shape = CircleShape,
        ) {
            RollingNumber(label, MaterialTheme.typography.titleMedium, color = LocalContentColor.current)
        }
    }
}

@Composable
private fun label(a: PenAction): String =
    when (a) {
        PenAction.Undo -> stringResource(R.string.pen_undo)
        PenAction.TurnOn -> stringResource(R.string.pen_turn_on)
        PenAction.No -> stringResource(R.string.pen_no)
        PenAction.AddTreatment -> stringResource(R.string.pen_add_treatment)
        is PenAction.Suggest -> a.label
        is PenAction.AllPriming -> stringResource(R.string.pen_all_priming)
        is PenAction.Same -> stringResource(if (a.entry != null) R.string.pen_m_same else R.string.pen_m_different)
        is PenAction.OpenPen -> stringResource(R.string.pen_check_it)
        is PenAction.Review -> stringResource(R.string.pen_review)
        is PenAction.Choose -> stringResource(R.string.pen_choose)
    }
