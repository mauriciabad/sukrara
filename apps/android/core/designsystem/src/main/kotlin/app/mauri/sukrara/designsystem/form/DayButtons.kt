// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.time.spokenLength
import kotlin.math.abs

/**
 * One of a few [ChoiceButtons]: its [words], the longest first (a shorter one is used where that doesn't fit; none = the
 * [icon] alone), what TalkBack [says] when that isn't the word, and why it can't be picked ([greyed]; null = it can).
 */
class ButtonChoice(
    val words: List<String>,
    val icon: Int? = null,
    val says: String? = null,
    val greyed: Greyed? = null,
)

/**
 * M3's connected buttons, as wide as the form: each takes what its word needs and they share the rest. What doesn't fit
 * on one line uses its shorter word; then large text shrinks, all of it together and never under its usual size; only
 * then do the buttons take two lines. [chosen] = -1 while the choice is made elsewhere.
 */
@Composable
fun ChoiceButtons(
    choices: List<ButtonChoice>,
    chosen: Int,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    style: PartStyle = PartStyles.days,
) {
    val text = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    val width = rememberWidth(text)
    BoxWithConstraints(modifier.fillMaxWidth().selectableGroup()) {
        val size = with(density) { text.fontSize.toDp() }
        val fit = ButtonLines.of(choices.map { c -> c.words.map(width) }, maxWidth, smallest = text.fontSize.value.dp / size)
        val shown = if (fit.scale < 1f) text.copy(fontSize = with(density) { (size * fit.scale).toSp() }) else text
        Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
            for (line in fit.lines) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                    line.forEachIndexed { at, b ->
                        val c = choices[b.index]
                        ConnectedButton(
                            checked = b.index == chosen,
                            onClick = { onPick(b.index) },
                            at = at,
                            last = line.lastIndex,
                            style = style,
                            modifier = if (b.word < 0 && fit.lines.size == 1) Modifier.width(b.width) else Modifier.weight(b.width.value),
                            says = c.says,
                            greyed = c.greyed,
                        ) {
                            val word = c.words.getOrNull(b.word)
                            if (word != null) {
                                Text(word, style = shown, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else {
                                c.icon?.let { Icon(painterResource(it), contentDescription = null, modifier = Modifier.size(20.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One button of a connected group of `last + 1`: a radio button to TalkBack. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ConnectedButton(
    checked: Boolean,
    onClick: () -> Unit,
    at: Int,
    last: Int,
    style: PartStyle,
    modifier: Modifier = Modifier,
    says: String? = null,
    greyed: Greyed? = null,
    content: @Composable RowScope.() -> Unit,
) = Greyable(greyed, modifier) { usable ->
    ToggleButton(
        checked = checked,
        onCheckedChange = { onClick() },
        modifier =
            Modifier.heightIn(min = HEIGHT).semantics {
                role = Role.RadioButton
                selected = checked
                says?.let { contentDescription = it }
            },
        enabled = usable,
        shapes = shapes(at, last, style),
        colors =
            ToggleButtonDefaults.colors(
                containerColor = style.container,
                contentColor = style.content,
                checkedContainerColor = style.selected,
                checkedContentColor = style.onSelected,
            ),
        border = if (checked) style.selectedOutline else style.outline,
        contentPadding = PaddingValues(0.dp),
        content = content,
    )
}

/** How wide a word is in [style]. */
@Composable
private fun rememberWidth(style: TextStyle): (String) -> Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return { word ->
        with(density) {
            measurer
                .measure(word, style, maxLines = 1, softWrap = false)
                .size.width
                .toDp()
        }
    }
}

/** The connected buttons' corners: the line's ends have the style's, what touches another button M3's small ones. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun shapes(
    at: Int,
    last: Int,
    style: PartStyle,
) = run {
    val inner = CornerSize(8.dp)
    val start = style.shape.topStart
    when (at) {
        0 -> {
            ButtonGroupDefaults.connectedLeadingButtonShapes(
                shape = RoundedCornerShape(start, inner, inner, start),
                checkedShape = style.selectedShape,
            )
        }

        last -> {
            ButtonGroupDefaults.connectedTrailingButtonShapes(
                shape = RoundedCornerShape(inner, start, start, inner),
                checkedShape = style.selectedShape,
            )
        }

        else -> {
            ButtonGroupDefaults.connectedMiddleButtonShapes(
                shape = RoundedCornerShape(inner),
                checkedShape = style.selectedShape,
            )
        }
    }
}

/** How the buttons of [ChoiceButtons] fit a width (pure). */
internal object ButtonLines {
    data class Placed(
        val index: Int,
        /** Which of its words (-1 = the icon). */
        val word: Int,
        val width: Dp,
    )

    /** The buttons of each line, and how large their words are beside the size asked for. */
    data class Fit(
        val lines: List<List<Placed>>,
        val scale: Float = 1f,
    )

    /**
     * [words] = the width of each button's words, the longest first (none = an icon), in [room]; [smallest] = how much
     * smaller than asked the words may get.
     */
    fun of(
        words: List<List<Dp>>,
        room: Dp,
        smallest: Float = 1f,
    ): Fit {
        val all = listOf(words.indices.toList())
        val two = all.single().chunked((words.size + 1) / 2)
        val shortest = words.maxOf { it.size }.coerceAtLeast(1) - 1

        fun at(
            split: List<List<Int>>,
            short: Int,
            scale: Float,
        ) = split.map { line(it, words, short, scale) }

        fun whole(split: List<List<Int>>): Fit? =
            (0..shortest).firstNotNullOfOrNull { short -> at(split, short, 1f).takeIf { fits(it, room) }?.let { Fit(it) } }

        fun smaller(split: List<List<Int>>): Fit? =
            (99 downTo 1)
                .asSequence()
                .map { it / 100f }
                .takeWhile { it >= smallest }
                .firstNotNullOfOrNull { s -> at(split, shortest, s).takeIf { fits(it, room) }?.let { Fit(it, s) } }
        return whole(all) ?: smaller(all) ?: whole(two) ?: smaller(two) ?: Fit(at(two, shortest, smallest), smallest)
    }

    private fun line(
        buttons: List<Int>,
        words: List<List<Dp>>,
        short: Int,
        scale: Float,
    ) = buttons.map { i ->
        val w = words[i]
        val use = short.coerceAtMost(w.lastIndex)
        Placed(i, use, if (w.isEmpty()) ICON else maxOf(w[use] * scale + SIDES, ICON))
    }

    private fun fits(
        lines: List<List<Placed>>,
        room: Dp,
    ): Boolean = lines.all { line -> line.fold(GAP * (line.size - 1)) { sum, b -> sum + b.width } <= room }

    /** A word and its room either side, so a pill's round ends never touch it. */
    private val SIDES = 16.dp
    private val ICON = 48.dp
}

/** The day buttons of a [MomentPicker]. */
@Composable
internal fun dayChoices(
    date: DayWords?,
    yesterday: Boolean,
): List<ButtonChoice> =
    listOf(
        ButtonChoice(listOf(stringResource(R.string.ds_moment_now))),
        ButtonChoice(listOf(stringResource(R.string.ds_moment_today))),
        ButtonChoice(
            listOf(stringResource(R.string.ds_moment_yesterday)),
            greyed = greyedUnless(yesterday, stringResource(R.string.ds_moment_too_old)),
        ),
        ButtonChoice(
            listOfNotNull(date?.full, date?.short),
            icon = R.drawable.ds_ic_calendar_month,
            says = listOfNotNull(stringResource(R.string.ds_moment_other_day), date?.spoken).joinToString(", "),
        ),
    )

/**
 * The row under *Now* for a moment ago: "5 · 10 · 15 · 20 · 30 min ago" (es "Hace 5 · … min"), as many as fit at 48 dp
 * each; [minutes] = the chosen one (null = none).
 */
@Composable
internal fun AgoButtons(
    minutes: Int?,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    style: PartStyle = PartStyles.days,
) {
    val text = MaterialTheme.typography.labelLarge
    val around = MaterialTheme.typography.bodyMedium
    val width = rememberWidth(around)
    // the language's own order: what comes before the number and what comes after it
    val (before, after) = stringResource(R.string.ds_moment_min_ago, MARK).split(MARK).map { it.trim() }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val words = listOf(before, after).filter { it.isNotEmpty() }
        val room = maxWidth - words.fold(0.dp) { sum, w -> sum + width(w) + WORD_GAP }
        val offered = agoOffered(minutes) { HEIGHT * it + GAP * (it - 1) <= room }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WORD_GAP)) {
            // each button says its own whole ("20 minutes ago")
            val word = @Composable { w: String ->
                if (w.isNotEmpty()) {
                    Text(
                        w,
                        Modifier.clearAndSetSemantics { },
                        style = around,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            word(before)
            Row(
                Modifier.weight(1f).selectableGroup().testTag("moment-ago"),
                horizontalArrangement = Arrangement.spacedBy(GAP),
            ) {
                offered.forEachIndexed { at, m ->
                    ConnectedButton(
                        checked = m == minutes,
                        onClick = { onPick(m) },
                        at = at,
                        last = offered.lastIndex,
                        style = style,
                        modifier = Modifier.weight(1f),
                        says = stringResource(R.string.ds_moment_ago_spoken, spokenLength(m)),
                    ) { Text(m.toString(), style = text, maxLines = 1) }
                }
            }
            word(after)
        }
    }
}

/** The most minutes that fit, the [chosen] ones always among them (they take the nearest's place). */
internal fun agoOffered(
    chosen: Int?,
    fits: (Int) -> Boolean,
): List<Int> {
    val most = AGO.firstOrNull { fits(it.size) } ?: AGO.last()
    if (chosen == null || chosen in most) return most
    return (most - most.minBy { abs(it - chosen) } + chosen).sorted()
}

private val AGO = listOf(listOf(5, 10, 15, 20, 30), listOf(5, 10, 20, 30), listOf(5, 15, 30))
private const val MARK = "\u0000"
private val WORD_GAP = 8.dp
private val HEIGHT = 48.dp
private val GAP = 2.dp
