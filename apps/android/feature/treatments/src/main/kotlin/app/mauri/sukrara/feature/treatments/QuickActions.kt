// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.content.res.Resources
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.QuickSide
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetWord
import app.mauri.sukrara.designsystem.field.highContrast
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.PumpPartBadge
import app.mauri.sukrara.graph.PumpPartLine
import app.mauri.sukrara.graph.SetText
import app.mauri.sukrara.graph.TreatmentKindBadge
import app.mauri.sukrara.graph.TreatmentKindMark
import app.mauri.sukrara.graph.pumpPartBadgeWidth
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * A pump user's quick actions (docs/FEATURES.md "Treatments", #315): *Treatment* | *Set* where a pen user's dialog has
 * its title. Each side has the dialog to itself: its own form ([set] is the set change's), its own time.
 */
@Stable
class QuickActions(
    val side: QuickSide,
    val onSide: (QuickSide) -> Unit,
    /** The set change: a new one, or the one just logged ([TreatmentFormState.storedSet]). */
    val set: TreatmentFormState,
    /** What the switch calls it. */
    val word: SetWord = SetWord.Set,
    /** The card's badge for the set now; null = nothing to count from, so no number. */
    val part: PumpCard.Part? = null,
)

/** What a set change's row needs around its form (the dialog's *Set* side, and an entry opened from a list). */
data class SetRowContext(
    /** When a pump day starts, minutes after midnight: the next change's day counts from it. */
    val dayStartMin: Int = 7 * 60,
    /** The new reservoir whose time the change started with: the line says so while it stays there. */
    val reservoir: Instant? = null,
    val pod: Boolean = false,
    /** What the last *Save* or *Delete* couldn't store ("Set change not saved. Try again."); what she chose is still here. */
    val problem: String? = null,
    /** *Add a set*. */
    val onAddSet: () -> Unit = {},
)

/**
 * One of her sets as the row and its list show it; [key] is only handed back to the form. THE seam to *Sets I use*: the
 * dialog reads the sets she added, the one used last and their days from here and nowhere else.
 */
internal data class SetOption(
    val key: String,
    val name: String,
    val days: Int?,
)

internal fun SetChoice.options(res: Resources): List<SetOption> = sets.map { SetOption(it.id, SetText.name(res, it.id, sets), it.days) }

/** [set]'s name and days, a custom one's from [mine]; null when it says no set. */
private fun SiteSet.option(
    res: Resources,
    mine: List<MySet>,
): SetOption? = type?.let { SetOption(it, SetText.name(res, it, mine), days) }

/**
 * The switch and the side's time chip ([chip], its words in [chipText] and [chipMore] beside them, with or without its arrow) where the title is
 * for a pen user. They share a line while they fit; first the badge gives up its icon (its number stays), then the chip
 * its arrow, then the chip takes a line of its own, and with large text the switch fills the line. Correcting a change
 * ([onDelete]), its bin ends the line and the switch says no number: the day on the chip is the change's, not today's.
 */
@Composable
internal fun QuickHeader(
    quick: QuickActions,
    chipText: String,
    chipMore: Dp,
    onDelete: (() -> Unit)?,
    chip: @Composable (arrow: Boolean) -> Unit,
) {
    val words = CardWords.of(LocalContext.current.resources)
    val badge = quick.part.takeIf { onDelete == null }?.let { PumpPartLine.of(listOf(it), words).firstOrNull() }
    val treatment = stringResource(R.string.quick_treatment)
    val set = stringResource(setWord(quick.word))
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val height = with(density) { 14.sp.toDp() }
    val full = badge?.let { pumpPartBadgeWidth(it, height) + BADGE_GAP } ?: 0.dp
    val bare = badge?.let { pumpPartBadgeWidth(it, height, mark = false) + BADGE_GAP } ?: 0.dp

    fun text(s: String): Dp =
        with(density) {
            measurer
                .measure(s, style, maxLines = 1)
                .size.width
                .toDp()
        }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val bin = if (onDelete != null) BIN else 0.dp
        val words1 = text(treatment)
        val words2 = text(set)
        val fit =
            QuickFit.of(
                width = maxWidth - bin,
                // the chip without its arrow, and the gap before it
                chip = text(chipText) + chipMore + 24.dp + CHIP_GAP,
                arrow = CHIP_ARROW,
                words = words1 + words2 + SEGMENT_PADDING * 4 + CONNECTED_GAP,
                full = full,
                bare = bare,
                large = density.fontScale > STACK_FONT_SCALE,
            )
        // filling the line: each half as wide as its words, which shrink together where even they don't fit
        val number = if (fit.badge) bare else 0.dp
        val free = maxWidth - bin - SEGMENT_PADDING * 4 - CONNECTED_GAP - number
        val shrink = if (fit.wide) (free / (words1 + words2)).coerceAtMost(1f) else 1f
        Layout(
            contents =
                listOf(
                    {
                        QuickSwitch(
                            quick,
                            treatment,
                            set,
                            badge.takeIf { fit.badge },
                            fit.mark,
                            height,
                            if (fit.wide) listOf(words1, words2 + number).map { (it + SEGMENT_PADDING * 2).value } else null,
                            shrink,
                            if (fit.wide) Modifier.fillMaxWidth() else Modifier,
                        )
                    },
                    { chip(fit.arrow) },
                    { onDelete?.let { DeleteIcon(it) } },
                ),
        ) { (switches, chips, bins), all ->
            // the bin's icon stands on the edge: its touch area goes past it
            val b = bins.firstOrNull()?.measure(all.copy(minWidth = 0))
            val c = all.copy(maxWidth = all.maxWidth - bin.roundToPx())
            val loose = c.copy(minWidth = 0)
            val s = switches.first().measure(loose)
            val t = chips.first().measure(loose)
            val h = if (fit.line) maxOf(s.height, t.height) else s.height + t.height
            layout(all.maxWidth, h) {
                s.placeRelative(0, if (fit.line) (h - s.height) / 2 else 0)
                t.placeRelative(c.maxWidth - t.width, if (fit.line) (h - t.height) / 2 else s.height)
                b?.placeRelative(c.maxWidth, (s.height - b.height) / 2)
            }
        }
    }
}

/** How the switch and the chip share the width ([QuickHeader]). */
internal data class QuickFit(
    /** The chip stands beside the switch. */
    val line: Boolean,
    /** The badge keeps its icon. */
    val mark: Boolean,
    /** The badge shows at all (the largest text on a small phone has no room for it). */
    val badge: Boolean = true,
    /** The switch fills the line. */
    val wide: Boolean = false,
    /** The chip has its arrow. */
    val arrow: Boolean = true,
) {
    companion object {
        /**
         * [width] = the line's, [chip] = the chip's with the gap before it, without its [arrow]; [words] = the switch
         * without a badge, [full] / [bare] = its badge with and without the icon, [large] = large text.
         */
        fun of(
            width: Dp,
            chip: Dp,
            arrow: Dp,
            words: Dp,
            full: Dp,
            bare: Dp,
            large: Boolean = false,
        ): QuickFit =
            when {
                words + full + chip + arrow <= width -> QuickFit(line = true, mark = true)
                words + bare + chip + arrow <= width -> QuickFit(line = true, mark = false)
                words + bare + chip <= width -> QuickFit(line = true, mark = false, arrow = false)
                words + bare <= width -> QuickFit(line = false, mark = false, wide = large)
                else -> QuickFit(line = false, mark = false, badge = false, wide = true)
            }
    }
}

/**
 * Two connected buttons (Material's, which replace the segmented one): the chosen side solid, as the moment picker's
 * day. The other side's *Set* carries the card's badge; chosen, only its number, in the button's own ink. [weights] =
 * they fill the line, each by its words.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QuickSwitch(
    quick: QuickActions,
    treatment: String,
    set: String,
    badge: PumpPartLine?,
    mark: Boolean,
    badgeHeight: Dp,
    weights: List<Float>?,
    shrink: Float,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val on = quick.side
    val spoken = setSpoken(quick.word, quick.part?.days)
    val scheme = MaterialTheme.colorScheme
    val colors =
        ToggleButtonDefaults.colors(
            containerColor = scheme.surfaceBright,
            contentColor = scheme.onSurfaceVariant,
            checkedContainerColor = scheme.primary,
            checkedContentColor = scheme.onPrimary,
        )
    val line = if (highContrast()) BorderStroke(1.dp, scheme.outline) else null
    val words = MaterialTheme.typography.labelLarge.let { it.copy(fontSize = it.fontSize * shrink) }

    @Composable
    fun RowScope.Side(
        side: QuickSide,
        modifier: Modifier = Modifier,
        content: @Composable RowScope.() -> Unit,
    ) {
        val i = side.ordinal
        ToggleButton(
            checked = side == on,
            onCheckedChange = {
                if (side != on) {
                    haptics.tick()
                    quick.onSide(side)
                }
            },
            modifier =
                (if (weights != null) modifier.weight(weights[i]) else modifier)
                    .heightIn(min = 40.dp)
                    .semantics { role = Role.RadioButton },
            shapes =
                if (i ==
                    0
                ) {
                    ButtonGroupDefaults.connectedLeadingButtonShapes()
                } else {
                    ButtonGroupDefaults.connectedTrailingButtonShapes()
                },
            colors = colors,
            border = line.takeIf { side != on },
            contentPadding = PaddingValues(horizontal = SEGMENT_PADDING),
            content = content,
        )
    }
    Row(
        modifier.selectableGroup().testTag("quick-switch"),
        horizontalArrangement = Arrangement.spacedBy(CONNECTED_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Side(QuickSide.Treatment, Modifier.testTag("quick-treatment")) { Text(treatment, maxLines = 1, softWrap = false, style = words) }
        Side(QuickSide.Set, Modifier.testTag("quick-set").semantics { contentDescription = spoken }) {
            Text(set, maxLines = 1, softWrap = false, style = words)
            when {
                badge == null -> {}

                on == QuickSide.Set -> {
                    Text(badge.text, Modifier.padding(start = BADGE_GAP), maxLines = 1, softWrap = false, style = words)
                }

                else -> {
                    PumpPartBadge(
                        badge,
                        Modifier.padding(start = BADGE_GAP),
                        height = badgeHeight,
                        mark = mark,
                        ground = scheme.surfaceBright,
                    )
                }
            }
        }
    }
}

/** The switch's word: *Set*, *Pod*, *Patch*. */
private fun setWord(word: SetWord): Int =
    when (word) {
        SetWord.Set -> R.string.quick_set
        SetWord.Pod -> R.string.quick_pod
        SetWord.Patch -> R.string.quick_patch
    }

/** The side's whole name (TalkBack, the dialog's title for it): *Set change*. */
internal fun setChangeTitle(word: SetWord): Int =
    when (word) {
        SetWord.Set -> R.string.quick_set_change
        SetWord.Pod -> R.string.quick_pod_change
        SetWord.Patch -> R.string.quick_patch_change
    }

/** "Set change, due today" / ", 2 days left" / ", 1 day late"; without a number its name alone. */
@Composable
private fun setSpoken(
    word: SetWord,
    left: Int?,
): String {
    val name = stringResource(setChangeTitle(word))
    val days =
        when {
            left == null -> return name
            left > 0 -> pluralStringResource(R.plurals.quick_days_left, left, left)
            left == 0 -> stringResource(R.string.quick_due_today)
            else -> pluralStringResource(R.plurals.quick_days_late, -left, -left)
        }
    return "$name, $days"
}

/**
 * The set that went in: its name (two or more sets: a tap lists them, then *Add a set*), and under it when the next
 * change is, from the time on the chip. With no set added the change still saves, and the way to add one is here. As
 * tall as the amount fields, so the dialog keeps its height between the sides.
 */
@Composable
internal fun SetRow(
    form: TreatmentFormState,
    context: SetRowContext,
    zone: ZoneId,
    now: Instant,
    modifier: Modifier = Modifier,
) {
    val res = LocalContext.current.resources
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val hers = form.sets?.options(res).orEmpty()
    val shown = form.set.option(res, form.sets?.sets.orEmpty())
    // a stored change's set stays in the list while she no longer uses it
    val options = if (shown != null && hers.none { it.key == shown.key }) listOf(shown) + hers else hers
    val several = options.size > 1
    val none = hers.isEmpty() && shown == null
    var open by remember { mutableStateOf(false) }
    val minHeight = with(density) { AMOUNT_TEXT.toDp() + LABEL_TEXT.toDp() + 16.dp }
    val tap =
        when {
            several -> {
                Modifier.clickable(onClickLabel = stringResource(R.string.quick_set_choose), role = Role.DropdownList) {
                    haptics.tick()
                    open = true
                }
            }

            none -> {
                Modifier.clickable(role = Role.Button, onClick = context.onAddSet)
            }

            else -> {
                Modifier.semantics(mergeDescendants = true) {}
            }
        }
    val colors = MaterialTheme.colorScheme
    val shape = OutlinedTextFieldDefaults.roundedShape
    // the same box as the fields'
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(shape)
            .background(colors.surfaceContainerLowest)
            .then(if (highContrast()) Modifier.border(1.dp, colors.outline, shape) else Modifier)
            .then(tap)
            .testTag("treatment-set")
            .padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TreatmentKindBadge(if (context.pod) "pod" else "site", size = 40.dp)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Box {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        shown?.name ?: stringResource(if (none) R.string.quick_set_none else R.string.quick_set),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                SetMenu(open, { open = false }, options, shown?.key, context) {
                    haptics.tick()
                    form.siteType = it
                }
            }
            if (none) {
                Text(
                    stringResource(R.string.quick_set_add),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                val line = setLine(form, shown?.days, context, zone, now)
                if (line != null) {
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("treatment-set-line"),
                    )
                }
            }
        }
        if (several) {
            Icon(
                painterResource(DsR.drawable.ds_ic_arrow_drop_down),
                contentDescription = null,
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

/** Her sets with their days, the one shown marked, and *Add a set*. */
@Composable
private fun SetMenu(
    open: Boolean,
    onClose: () -> Unit,
    options: List<SetOption>,
    picked: String?,
    context: SetRowContext,
    onPick: (String) -> Unit,
) {
    DropdownMenu(open, onDismissRequest = onClose) {
        for (o in options) {
            val on = o.key == picked
            DropdownMenuItem(
                text = { Text(o.name) },
                leadingIcon = { TreatmentKindMark(if (context.pod) "pod" else "site", size = 18.dp) },
                trailingIcon = {
                    o.days?.let {
                        Text(pluralStringResource(R.plurals.quick_days, it, it), style = MaterialTheme.typography.bodySmall)
                    }
                },
                onClick = {
                    onPick(o.key)
                    onClose()
                },
                modifier =
                    Modifier
                        .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .semantics { selected = on },
            )
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        val add = stringResource(R.string.quick_set_add)
        DropdownMenuItem(
            // the + says "add"; TalkBack hears the whole action
            text = { Text(stringResource(R.string.quick_set_add_row)) },
            modifier = Modifier.semantics { contentDescription = add },
            leadingIcon = { Icon(painterResource(DsR.drawable.ds_ic_add), contentDescription = null) },
            onClick = {
                onClose()
                context.onAddSet()
            },
        )
    }
}

/**
 * Under the set's name: "Next change Wed 23 Dec"; "With the new reservoir · next Wed 23 Dec" while it stands at that
 * time; a logged change "Logged · next Wed 23 Dec". A set with no days has no next change.
 */
@Composable
private fun setLine(
    form: TreatmentFormState,
    days: Int?,
    context: SetRowContext,
    zone: ZoneId,
    now: Instant,
): String? {
    val at = form.at(now, zone) ?: now
    val locale = LocalConfiguration.current.locales[0]
    val next = days?.let { SetText.dueDay(PumpDays.due(at.epochSecond, it, context.dayStartMin, zone), locale) }
    val head =
        when {
            // the chip says when
            form.storedSet != null -> stringResource(R.string.quick_set_logged)

            context.reservoir != null && at == context.reservoir -> stringResource(R.string.quick_set_reservoir)

            else -> return next?.let { stringResource(R.string.quick_set_next, it) }
        }
    return if (next == null) head else stringResource(R.string.quick_set_then, head, next)
}

/** The snackbar's words for a set change logged at [at]: "Set changed 11:54 · Extended, 7 days". */
internal fun setChanged(
    res: Resources,
    set: SiteSet?,
    at: Instant,
    now: Instant,
    zone: ZoneId,
    mine: List<MySet>,
): String {
    val sameDay = at.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate()
    val time = if (sameDay) ClockText.time(at.epochSecond, zone = zone) else ClockText.dayTime(at.epochSecond, zone = zone)
    val head = res.getString(R.string.quick_set_saved, time)
    val type = set?.type ?: return head
    return "$head · ${SetText.named(res, type, set.days, mine)}"
}

/**
 * The dialog's frame: [header] and [actions] stay in place, [body] (the time and the fields) scrolls between them (to its
 * start as [top] turns on) when there's no room (a small phone with the number pad up). Where not even one field would fit (landscape with a keyboard, the
 * largest text on the smallest phone) everything scrolls together, so nothing is out of reach.
 */
@Composable
internal fun DialogFrame(
    padding: Dp,
    top: Boolean,
    header: @Composable () -> Unit,
    actions: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    val all = rememberScrollState()
    val some = rememberScrollState()
    LaunchedEffect(top) {
        if (!top) return@LaunchedEffect
        launch { all.animateScrollTo(0) }
        some.animateScrollTo(0)
    }
    BoxWithConstraints {
        val bounded = constraints.hasBoundedHeight
        val room = constraints.maxHeight
        Layout(
            contents = listOf(header, { Column(Modifier.verticalScroll(some)) { body() } }, actions),
            modifier = Modifier.verticalScroll(all).padding(padding),
        ) { (h, b, a), c ->
            val head = h.first().measure(c)
            val end = a.first().measure(c)
            val left = if (bounded) room - 2 * padding.roundToPx() - head.height - end.height else UNBOUNDED
            val middle = b.first().measure(c.copy(maxHeight = if (left >= MIN_BODY.roundToPx()) left else UNBOUNDED))
            layout(maxOf(head.width, middle.width, end.width), head.height + middle.height + end.height) {
                head.place(0, 0)
                middle.place(0, head.height)
                end.place(0, head.height + middle.height)
            }
        }
    }
}

/** Taller than any body: a scrolling column can't be measured without a limit. */
private const val UNBOUNDED = 50_000

/** One amount field with the gap over it: the least worth scrolling between the title and the buttons. */
private val MIN_BODY = 76.dp
private val SEGMENT_PADDING = 12.dp
private val BADGE_GAP = 6.dp

/** The least room between the switch and the chip. */
private val CHIP_GAP = 6.dp

/** The bin's room on the line: its icon with the gap before it. */
private val BIN = 36.dp

/** What the chip's arrow adds to it. */
private val CHIP_ARROW = 20.dp

/** Between two connected buttons (`ButtonGroupDefaults.ConnectedSpaceBetween`). */
private val CONNECTED_GAP = 2.dp

/** The amount fields' line height (`titleLarge`): with the label's and the box's padding, what makes them 60 dp tall. */
private val AMOUNT_TEXT = 28.sp

/** Their label's (`bodySmall`). */
private val LABEL_TEXT = 16.sp
