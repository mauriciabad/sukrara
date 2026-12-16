// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollField
import androidx.compose.material3.ScrollFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.rememberScrollFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.field.SukraraTextField
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion

/**
 * A whole number in place (#315: a reminder's hours before the end), the same wheel as [TimeOfDayPicker]'s, and its
 * keyboard button to type it: [value] in, every new one out, within [range]. [after] = what follows the number ("hours
 * before the end"), [name] = what it is for TalkBack and as the typed field's label. [onValid] false = what is being
 * typed is out of the range.
 *
 * A part of a form: no surface, title or buttons of its own.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NumberPicker(
    value: Int,
    onValue: (Int) -> Unit,
    range: IntRange,
    name: String,
    after: String,
    typing: Boolean,
    onTyping: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onValid: (Boolean) -> Unit = {},
    style: PartStyle = PartStyles.time,
) {
    val reduced = LocalReducedMotion.current
    val haptics = rememberHaptics()
    val valid by rememberUpdatedState(onValid)
    LaunchedEffect(typing) { if (!typing) valid(true) }
    DisposableEffect(Unit) { onDispose { valid(true) } }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AnimatedContent(
            typing,
            Modifier.weight(1f),
            transitionSpec = {
                fadeIn(Motion.defaultEffects(reduced)) togetherWith fadeOut(Motion.fastEffects(reduced)) using
                    SizeTransform { _, _ -> Motion.defaultSpatial(reduced) }
            },
            label = "number",
        ) { types ->
            if (types) Typed(value, onValue, range, name, valid) else Wheel(value, onValue, range, name, style)
        }
        Text(
            after,
            Modifier.weight(1f).padding(horizontal = 16.dp).clearAndSetSemantics { },
            style = MaterialTheme.typography.titleMedium,
        )
        TimePickerDialogDefaults.ScrollDisplayModeToggle(
            {
                haptics.tick()
                onTyping(!typing)
            },
            if (typing) TimePickerDisplayMode.Input else TimePickerDisplayMode.Scroll,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Wheel(
    value: Int,
    onValue: (Int) -> Unit,
    range: IntRange,
    name: String,
    style: PartStyle,
) {
    val state = rememberScrollFieldState(range.last - range.first + 1, value.coerceIn(range) - range.first)
    val now by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValue)
    val haptics = rememberHaptics()
    LaunchedEffect(state) {
        snapshotFlow { state.selectedOption + range.first }.collect {
            if (it != now) {
                haptics.scrollTick()
                change(it)
            }
        }
    }
    ScrollField(
        state,
        name,
        Modifier
            .fillMaxWidth()
            .height(WHEEL)
            .field(style)
            .testTag("number-wheel"),
        colors = ScrollFieldDefaults.colors(containerColor = Color.Transparent),
        fieldAccessibilityDescription = { (it + range.first).toString() },
    ) { i, on, _ -> Digits(i + range.first, on, style, digits = 1) }
}

/** The app's text field, opened with the number selected: typing replaces it. */
@Composable
private fun Typed(
    value: Int,
    onValue: (Int) -> Unit,
    range: IntRange,
    name: String,
    onValid: (Boolean) -> Unit,
) {
    val text = remember { TextFieldState(value.toString(), TextRange(0, value.toString().length)) }
    val now by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValue)
    val valid by rememberUpdatedState(onValid)
    val focus = remember { FocusRequester() }
    val typed =
        text.text
            .toString()
            .toIntOrNull()
            ?.takeIf { it in range }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(typed) {
        valid(typed != null)
        if (typed != null && typed != now) change(typed)
    }
    SukraraTextField(
        text,
        label = { Text(name) },
        modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("number-typed"),
        isError = typed == null,
        supportingText = if (typed == null) ({ Text(stringResource(R.string.ds_number_range, range.first, range.last)) }) else null,
        textStyle = MaterialTheme.typography.headlineSmall,
        inputTransformation = OnlyDigits.maxLength(range.last.toString().length),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

private val OnlyDigits = InputTransformation { if (!asCharSequence().all(Char::isDigit)) revertAllChanges() }
