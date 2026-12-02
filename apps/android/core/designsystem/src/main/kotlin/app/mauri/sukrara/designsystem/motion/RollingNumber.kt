// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle

/**
 * THE animation for a number that changes for the eye (a dose total, a dose just logged), like the Mac's
 * `.contentTransition(.numericText())`: only the old and the new value are ever shown, never values in between. Each
 * digit that changed rolls to its new digit (up when the number rises, down when it falls) and the rest stays still.
 * Digits are lined up on the decimal separator and drawn with tabular figures, so 8.5 → 9.5 keeps its width and its
 * separator; a digit or decimal only one of the values has rolls in or out while its width grows or shrinks. When the words
 * around the number in [text] change too (*From pen* → *From pen · 1.5u primed*), the whole text crossfades instead.
 * [rollIn]: the digits roll in when it first
 * shows (a dose just logged). TalkBack hears only [spoken] (the final text); reduced motion: the final text at once.
 */
@Composable
fun RollingNumber(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    spoken: String = text,
    rollIn: Boolean = false,
) {
    val tabular = style.merge(TextStyle(fontFeatureSettings = TABULAR))
    val said = modifier.clearAndSetSemantics { contentDescription = spoken }
    if (LocalReducedMotion.current) {
        Text(text, said, color = color, style = tabular)
        return
    }
    // the same words around it: the digits roll; other words (a number appearing in a line, *Nothing injected* → *4u
    // rapid*): the whole text crossfades, so words never show without their number or a number without its words
    val parts = NumberText.of(text)
    val words = parts.prefix to parts.suffix
    // the text each set of words last had, for a text that crossfades out
    val last = remember { mutableMapOf<Pair<String, String>, NumberText>() }
    last[words] = parts
    AnimatedContent(
        words,
        said,
        transitionSpec = {
            fadeIn(Motion.defaultEffects()) togetherWith fadeOut(Motion.fastEffects()) using
                SizeTransform(clip = false) { _, _ -> Motion.defaultSpatial() }
        },
        label = "number words",
    ) { w ->
        RollingDigits(if (w == words) parts else last.getValue(w), tabular, color, rollIn)
    }
}

/** [parts] with its digits rolling from the last value shown (see [RollingNumber]). */
@Composable
private fun RollingDigits(
    parts: NumberText,
    style: TextStyle,
    color: Color,
    rollIn: Boolean,
) {
    var entered by remember { mutableStateOf(!rollIn) }
    LaunchedEffect(Unit) { entered = true }
    val shown = if (entered) parts else parts.copy(whole = "", fraction = "")
    val dir = remember { RollDirection(shown.value) }
    val up = dir.directionTo(shown.value)
    SideEffect { dir.last = shown.value }
    // the slots ever needed (plus one more whole digit, so 9 → 10 rolls its 1 in instead of popping it)
    val room = remember { intArrayOf(0, 0) }
    room[0] = maxOf(room[0], parts.whole.length + 1)
    room[1] = maxOf(room[1], parts.fraction.length, FRACTION_ROOM)
    Row(Modifier.clipToBounds(), verticalAlignment = Alignment.CenterVertically) {
        if (parts.prefix.isNotEmpty()) Text(parts.prefix, color = color, style = style)
        shown.slots(room[0], room[1]).forEach { (slot, ch) ->
            key(slot) {
                AnimatedContent(ch, transitionSpec = { roll(up) }, label = "digit") { c ->
                    if (c != null) Text(c.toString(), color = color, style = style)
                }
            }
        }
        if (parts.suffix.isNotEmpty()) Text(parts.suffix, color = color, style = style)
    }
}

/**
 * A text with a number in it, split for [RollingNumber]: the words before it, its whole digits, its decimal separator
 * with the decimals (empty for a whole number), the words after it. Only the first number counts.
 */
data class NumberText(
    val prefix: String,
    val whole: String,
    val fraction: String,
    val suffix: String,
) {
    /** The number, for the roll's direction (null when there's none). */
    val value: Double? get() = whole.takeIf { it.isNotEmpty() }?.let { (it + fraction.replace(',', '.')).toDoubleOrNull() }

    /**
     * Each digit slot and what it shows ([wholeRoom] whole digits keyed from the separator leftwards, then [fractionRoom]
     * slots for the separator and the decimals; null = empty, no width): the same slot holds the same place of every
     * value, so a digit only ever rolls into the digit of the same place.
     */
    fun slots(
        wholeRoom: Int,
        fractionRoom: Int,
    ): List<Pair<String, Char?>> =
        (wholeRoom - 1 downTo 0).map { i -> "w$i" to whole.getOrNull(whole.length - 1 - i) } +
            (0 until fractionRoom).map { j -> "f$j" to fraction.getOrNull(j) }

    companion object {
        private val NUMBER = Regex("(\\d+)([.,]\\d+)?")

        fun of(text: String): NumberText {
            val m = NUMBER.find(text) ?: return NumberText(text, "", "", "")
            return NumberText(
                prefix = text.substring(0, m.range.first),
                whole = m.groupValues[1],
                fraction = m.groupValues[2],
                suffix = text.substring(m.range.last + 1),
            )
        }
    }
}

/** The last value shown and the roll's direction, so recompositions without a new value keep rolling the same way. */
private class RollDirection(
    var last: Double?,
) {
    private var up = true

    /** The direction towards [value] (unchanged when there's nothing to compare). */
    fun directionTo(value: Double?): Boolean {
        val previous = last
        if (value != null && previous != null && value != previous) up = value > previous
        return up
    }
}

private fun AnimatedContentTransitionScope<Char?>.roll(up: Boolean): ContentTransform {
    val dir = if (up) 1 else -1
    return (slideInVertically(Motion.defaultSpatial()) { it * dir } + fadeIn(Motion.defaultEffects())) togetherWith
        (slideOutVertically(Motion.defaultSpatial()) { -it * dir } + fadeOut(Motion.fastEffects())) using
        SizeTransform(clip = false) { _, _ -> Motion.defaultSpatial() }
}

/** Tabular figures: every digit as wide as the others, so a rolling number doesn't change width. */
private const val TABULAR = "tnum"

/** A separator and one decimal: a dose's 0.5 rolls in instead of popping. */
private const val FRACTION_ROOM = 2
