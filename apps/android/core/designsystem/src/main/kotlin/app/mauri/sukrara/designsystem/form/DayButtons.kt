// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R

/**
 * One of a few [ChoiceButtons]: its [words], the longest first (a shorter one is used where that doesn't fit; none = the
 * [icon] alone), what TalkBack [says] when that isn't the word, and whether it can be picked.
 */
internal class ButtonChoice(
    val words: List<String>,
    val icon: Int? = null,
    val says: String? = null,
    val enabled: Boolean = true,
)

/**
 * M3's connected buttons, one always chosen, as wide as the form: each takes what its word needs and they share the rest.
 * What doesn't fit on one line first uses its shorter word; then the buttons take two lines. Words are never cut while
 * two lines can hold them (280 dp, the largest font).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ChoiceButtons(
    choices: List<ButtonChoice>,
    chosen: Int,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    style: PartStyle = PartStyles.days,
) {
    val text = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth().selectableGroup()) {
        val lines = ButtonLines.of(choices.map { c -> c.words.map { width(it, text, measurer, density) } }, maxWidth)
        Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
            for (line in lines) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                    line.forEachIndexed { at, b ->
                        val c = choices[b.index]
                        ToggleButton(
                            checked = b.index == chosen,
                            onCheckedChange = { onPick(b.index) },
                            modifier =
                                (if (b.word < 0 && lines.size == 1) Modifier.width(b.width) else Modifier.weight(b.width.value))
                                    .heightIn(min = HEIGHT)
                                    .semantics {
                                        role = Role.RadioButton
                                        selected = b.index == chosen
                                        c.says?.let { contentDescription = it }
                                    },
                            enabled = c.enabled,
                            shapes = shapes(at, line.lastIndex, style),
                            colors =
                                ToggleButtonDefaults.colors(
                                    containerColor = style.container,
                                    contentColor = style.content,
                                    checkedContainerColor = style.selected,
                                    checkedContentColor = style.onSelected,
                                ),
                            border = if (b.index == chosen) style.selectedOutline else style.outline,
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            val word = c.words.getOrNull(b.word)
                            if (word != null) {
                                Text(word, style = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

private fun width(
    word: String,
    style: TextStyle,
    measurer: TextMeasurer,
    density: Density,
): Dp =
    with(density) {
        measurer
            .measure(word, style, maxLines = 1, softWrap = false)
            .size.width
            .toDp()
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

/** How the buttons of [ChoiceButtons] fit a width (pure): the lines, and each button's word and width. */
internal object ButtonLines {
    data class Placed(
        val index: Int,
        /** Which of its words (-1 = the icon). */
        val word: Int,
        val width: Dp,
    )

    /** [words] = the width of each button's words, the longest first; empty = an icon. */
    fun of(
        words: List<List<Dp>>,
        room: Dp,
    ): List<List<Placed>> {
        val all = words.indices.toList()
        val shorter = words.maxOf { it.size }.coerceAtLeast(1)
        for (short in 0 until shorter) line(all, words, short).takeIf { fits(it, room) }?.let { return listOf(it) }
        val halves = all.chunked((all.size + 1) / 2)
        for (short in 0 until shorter) {
            halves.map { line(it, words, short) }.takeIf { two -> two.all { fits(it, room) } }?.let { return it }
        }
        return halves.map { line(it, words, shorter - 1) }
    }

    private fun line(
        buttons: List<Int>,
        words: List<List<Dp>>,
        short: Int,
    ) = buttons.map { i ->
        val w = words[i]
        val use = short.coerceAtMost(w.lastIndex)
        Placed(i, use, if (w.isEmpty()) ICON else maxOf(w[use] + SIDES, ICON))
    }

    private fun fits(
        line: List<Placed>,
        room: Dp,
    ): Boolean = line.fold(GAP * (line.size - 1)) { sum, b -> sum + b.width } <= room

    /** A word and its room either side, so a pill's round ends never touch it. */
    private val SIDES = 16.dp
    private val ICON = 48.dp
}

private val HEIGHT = 48.dp
private val GAP = 2.dp

/** The day buttons of a [MomentPicker]. */
@Composable
internal fun dayChoices(
    date: DayWords?,
    yesterday: Boolean,
): List<ButtonChoice> =
    listOf(
        ButtonChoice(listOf(stringResource(R.string.ds_moment_now))),
        ButtonChoice(listOf(stringResource(R.string.ds_moment_today))),
        ButtonChoice(listOf(stringResource(R.string.ds_moment_yesterday)), enabled = yesterday),
        ButtonChoice(
            listOfNotNull(date?.full, date?.short),
            icon = R.drawable.ds_ic_calendar_month,
            says = listOfNotNull(stringResource(R.string.ds_moment_other_day), date?.spoken).joinToString(", "),
        ),
    )
