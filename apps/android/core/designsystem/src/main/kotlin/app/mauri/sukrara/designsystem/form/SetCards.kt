// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion

/** An infusion set as [SetCards] shows it: its [picture], the [name] on its box and the [days] it lasts. [key] = the form's. */
@Immutable
data class SetCard(
    val key: String,
    val picture: Painter?,
    val name: String,
    val days: Int?,
)

/**
 * The infusion set of a form (#315): the person's [sets] as picture cards, one [chosen], and last a + for another
 * ([onAdd]; null = no +). A single set lies flat; two or more share the width while their names fit in it, else they keep
 * their own width and scroll, up to [edge] beyond the form on both sides (a sheet's margin, so nothing is cut at it). No
 * set yet: one wide card with the +, and what it is good for. A tap on the chosen one is told too ([onChoose]).
 *
 * A part of a form: no surface, title or buttons of its own; [label] names the choice (null = the form already does).
 */
@Composable
fun SetCards(
    sets: List<SetCard>,
    chosen: String?,
    onChoose: (String) -> Unit,
    modifier: Modifier = Modifier,
    onAdd: (() -> Unit)? = null,
    label: String? = stringResource(R.string.ds_infusion_set),
    edge: Dp = 0.dp,
    style: PartStyle = PartStyles.cards,
) {
    if (sets.isEmpty()) {
        onAdd?.let { NoSet(it, style, modifier) }
        return
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (label != null) {
            Text(
                label,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // a card is never narrower than the longest word on it: past that the cards scroll
            val needs = cardWidth(sets)
            // a single set lies flat, unless its name would break beside the picture (a large font)
            val flat = sets.size == 1 && maxWidth - (if (onAdd != null) ADD + GAP else 0.dp) >= PICTURE + needs * FLAT_TEXT + 48.dp
            val add = if (onAdd != null) ADD + GAP else 0.dp
            val share = (maxWidth - add - GAP * (sets.size - 1)) / sets.size
            val scrolls = sets.size > 1 && share < needs
            val width = maxOf(needs, SCROLLED)
            val at = sets.indexOfFirst { it.key == chosen }
            val scroll = rememberInSight(at.takeIf { scrolls }, width, maxWidth)
            Row(
                Modifier
                    .then(
                        if (scrolls) {
                            Modifier.beyond(edge).horizontalScroll(scroll).padding(horizontal = edge)
                        } else {
                            Modifier.fillMaxWidth()
                        },
                    ).height(IntrinsicSize.Max)
                    .testTag("set-cards"),
                horizontalArrangement = Arrangement.spacedBy(GAP),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    (if (scrolls) Modifier else Modifier.weight(1f)).fillMaxHeight().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(GAP),
                ) {
                    for (s in sets) {
                        Card(
                            s,
                            chosen = s.key == chosen,
                            flat = flat,
                            style = style,
                            onClick = { onChoose(s.key) },
                            modifier = (if (scrolls) Modifier.width(width) else Modifier.weight(1f)).fillMaxHeight(),
                        )
                    }
                }
                if (onAdd != null) AddButton(onAdd, style)
            }
        }
    }
}

/**
 * The cards' scroll, the chosen one ([at]; null = they don't scroll) whole between the form's margins: there when the
 * form opens, and after a tap on a card that was cut. Only this row moves, never the form around it.
 */
@Composable
private fun rememberInSight(
    at: Int?,
    width: Dp,
    room: Dp,
): ScrollState {
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val start = with(density) { ((width + GAP) * maxOf(at ?: 0, 0)).roundToPx() }
    val end = with(density) { start + width.roundToPx() - room.roundToPx() }
    val scroll = rememberScrollState(maxOf(end, 0))
    LaunchedEffect(at) {
        if (at == null || at < 0) return@LaunchedEffect
        val to = scroll.value.coerceAtLeast(end).coerceAtMost(start)
        if (to != scroll.value) scroll.animateScrollTo(to, Motion.defaultSpatial(reduced))
    }
    return scroll
}

/** The narrowest a card may be: its longest word, its days, and its padding. */
@Composable
private fun cardWidth(sets: List<SetCard>): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val name = MaterialTheme.typography.labelLarge
    val days = MaterialTheme.typography.bodySmall
    val lives = sets.map { s -> s.days?.let { pluralStringResource(R.plurals.ds_days, it, it) }.orEmpty() }
    return remember(sets, lives, measurer, density, name, days) {
        val words = sets.flatMap { it.name.split(' ') }.map { it to name } + lives.map { it to days }
        with(density) {
            words.maxOf { (text, style) -> measurer.measure(text, style, maxLines = 1, softWrap = false).size.width }.toDp()
        } + SIDE * 2
    }
}

@Composable
private fun Card(
    set: SetCard,
    chosen: Boolean,
    flat: Boolean,
    style: PartStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val soft = if (chosen) style.onSelected else MaterialTheme.colorScheme.onSurfaceVariant
    val days = set.days?.let { pluralStringResource(R.plurals.ds_days, it, it) }
    Surface(
        selected = chosen,
        onClick = {
            if (!chosen) haptics.tick()
            onClick()
        },
        modifier = modifier.semantics { role = Role.RadioButton },
        shape = if (chosen) style.selectedShape else style.shape,
        color = if (chosen) style.selected else style.container,
        contentColor = if (chosen) style.onSelected else style.content,
        border = if (chosen) style.selectedOutline else style.outline,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (flat) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Picture(set)
                    Column(Modifier.weight(1f).padding(end = 16.dp)) {
                        Text(set.name, style = MaterialTheme.typography.titleMedium)
                        days?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = soft) }
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Picture(set)
                    Text(
                        set.name,
                        Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    days?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = soft, maxLines = 1) }
                }
            }
            if (chosen) {
                val corner = if (flat) 12.dp else 6.dp
                Icon(
                    painterResource(R.drawable.ds_ic_check_circle),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = corner, end = corner).size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun Picture(set: SetCard) {
    set.picture?.let { Image(it, contentDescription = null, modifier = Modifier.size(PICTURE)) }
}

@Composable
private fun AddButton(
    onAdd: () -> Unit,
    style: PartStyle,
) {
    val says = stringResource(R.string.ds_infusion_set_add)
    Surface(
        onClick = onAdd,
        modifier = Modifier.semantics { contentDescription = says }.testTag("set-add"),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        border = style.outline,
    ) {
        Box(Modifier.size(ADD), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ds_ic_add), contentDescription = null)
        }
    }
}

/** No set yet: what a tap adds, and why to. */
@Composable
private fun NoSet(
    onAdd: () -> Unit,
    style: PartStyle,
    modifier: Modifier = Modifier,
) {
    val says = stringResource(R.string.ds_infusion_set_add)
    val why = stringResource(R.string.ds_infusion_set_why)
    Surface(
        onClick = onAdd,
        modifier = modifier.fillMaxWidth().testTag("set-add").semantics { contentDescription = "$says. $why" },
        shape = style.shape,
        color = style.container,
        contentColor = style.content,
        border = style.outline,
    ) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = CircleShape, color = style.selected, contentColor = style.onSelected) {
                Icon(painterResource(R.drawable.ds_ic_add), contentDescription = null, modifier = Modifier.padding(12.dp))
            }
            Column {
                Text(stringResource(R.string.ds_infusion_set), style = MaterialTheme.typography.titleMedium)
                Text(why, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** [side] further out on both sides than the form leaves: what scrolls isn't cut at the form's margin. */
private fun Modifier.beyond(side: Dp): Modifier =
    layout { m, c ->
        val x = side.roundToPx()
        val width = c.maxWidth + 2 * x
        val p = m.measure(c.copy(minWidth = width, maxWidth = width))
        layout(c.maxWidth, p.height) { p.place(-x, 0) }
    }

private val PICTURE = 64.dp
private val ADD = 48.dp
private val GAP = 8.dp
private val SIDE = 8.dp

/** A flat card's name is this much larger than a small card's (titleMedium beside labelLarge). */
private const val FLAT_TEXT = 1.15f

/** A scrolling card: wide enough that the next one shows as cut. */
private val SCROLLED = 96.dp
