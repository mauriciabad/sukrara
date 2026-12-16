// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.field

import android.app.UiModeManager
import android.os.Build
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.rowGrey
import app.mauri.sukrara.designsystem.rows.saysWhy

/**
 * THE text field of the app (#315; the owner approved the look on the treatment dialog): a filled, rounded box with its
 * [label] inside, always small at the top, so nothing moves or changes height when the focus does, and the unit
 * ([suffix]) always in sight. It is Material 3's new text field (`OutlinedTextFieldDefaults.roundedShape`, the label
 * inside), in the same box as the moment picker's and the set cards'. No outline at rest; focused, the primary one;
 * wrong ([isError]), the error one, and [supportingText] says what; [placeholder] shows while it is focused and empty. With Android's contrast set high the box is outlined
 * at rest too: white on light grey is a faint edge.
 *
 * Material takes a label inside only for a field with a `TextFieldState`, so both kinds are drawn here by one
 * [Decoration] and look the same. Use this one for text held as a `String`, the other for a [TextFieldState] (an input
 * filter that must never show the wrong character: amounts, notes).
 *
 * [greyed]: why nothing can be typed now (a sign-in that runs); a tap says it, TalkBack reads it.
 */
@Composable
fun SukraraTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    greyed: Greyed? = null,
    isError: Boolean = false,
    singleLine: Boolean = true,
    suffix: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    textStyle: TextStyle = LocalTextStyle.current,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val grey = rowGrey(greyed)
    val usable = grey.usable
    val colors = boxColors()
    val interactions = remember { MutableInteractionSource() }
    CompositionLocalProvider(LocalTextSelectionColors provides colors.textSelectionColors) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier.saysWhy(grey.why).box(isError, grey.why),
            enabled = usable,
            textStyle = textStyle.merge(color = textColor(textStyle, usable)),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            visualTransformation = visualTransformation,
            interactionSource = interactions,
            cursorBrush = SolidColor(if (isError) colors.errorCursorColor else colors.cursorColor),
            decorationBox = { inner ->
                Decoration(
                    value,
                    inner,
                    label,
                    interactions,
                    colors,
                    usable,
                    isError,
                    singleLine,
                    suffix,
                    placeholder,
                    supportingText,
                )
            },
        )
    }
}

/** [SukraraTextField] for a [TextFieldState]: [inputTransformation] filters what is typed before it shows. */
@Composable
fun SukraraTextField(
    state: TextFieldState,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    greyed: Greyed? = null,
    isError: Boolean = false,
    suffix: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    textStyle: TextStyle = LocalTextStyle.current,
    inputTransformation: InputTransformation? = null,
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.SingleLine,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
) {
    val grey = rowGrey(greyed)
    val usable = grey.usable
    val colors = boxColors()
    val interactions = remember { MutableInteractionSource() }
    CompositionLocalProvider(LocalTextSelectionColors provides colors.textSelectionColors) {
        BasicTextField(
            state = state,
            modifier = modifier.saysWhy(grey.why).box(isError, grey.why),
            enabled = usable,
            inputTransformation = inputTransformation,
            textStyle = textStyle.merge(color = textColor(textStyle, usable)),
            keyboardOptions = keyboardOptions,
            onKeyboardAction = onKeyboardAction,
            lineLimits = lineLimits,
            interactionSource = interactions,
            cursorBrush = SolidColor(if (isError) colors.errorCursorColor else colors.cursorColor),
            decorator = { inner ->
                Decoration(
                    state.text.toString(),
                    inner,
                    label,
                    interactions,
                    colors,
                    usable,
                    isError,
                    lineLimits == TextFieldLineLimits.SingleLine,
                    suffix,
                    placeholder,
                    supportingText,
                )
            },
        )
    }
}

/** The box around the typed text ([inner]): the label's line, then the text with its unit at the end of it. */
@Composable
private fun Decoration(
    value: String,
    inner: @Composable () -> Unit,
    label: @Composable () -> Unit,
    interactions: MutableInteractionSource,
    colors: TextFieldColors,
    enabled: Boolean,
    isError: Boolean,
    singleLine: Boolean,
    suffix: (@Composable () -> Unit)?,
    placeholder: (@Composable () -> Unit)?,
    supportingText: (@Composable () -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    val focused by interactions.collectIsFocusedAsState()
    val quiet = if (enabled) scheme.onSurfaceVariant else scheme.onSurface.copy(alpha = DISABLED)
    OutlinedTextFieldDefaults.DecorationBox(
        value = value,
        innerTextField = {
            Column {
                Slot(
                    when {
                        !enabled -> quiet
                        isError -> scheme.error
                        focused -> scheme.primary
                        else -> quiet
                    },
                    MaterialTheme.typography.bodySmall,
                    label,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        // only with the focus: beside a label that never moves, a hint at rest reads as the field's text
                        if (value.isEmpty() && focused && placeholder != null) Slot(quiet, LocalTextStyle.current, placeholder)
                        inner()
                    }
                    if (suffix != null) {
                        Spacer(Modifier.width(2.dp))
                        Slot(quiet, MaterialTheme.typography.bodyLarge, suffix)
                    }
                }
            }
        },
        enabled = enabled,
        singleLine = singleLine,
        visualTransformation = VisualTransformation.None,
        interactionSource = interactions,
        isError = isError,
        // in line with the text in the box (Material's starts 16 dp in)
        supportingText = supportingText?.let { { Box(Modifier.offset(x = (-4).dp)) { it() } } },
        colors = colors,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        container = {
            OutlinedTextFieldDefaults.Container(
                enabled = usable,
                isError = isError,
                interactionSource = interactions,
                colors = colors,
                shape = OutlinedTextFieldDefaults.roundedShape,
            )
        },
    )
}

@Composable
private fun Slot(
    color: Color,
    style: TextStyle,
    content: @Composable () -> Unit,
) = CompositionLocalProvider(LocalContentColor provides color) { ProvideTextStyle(style, content) }

/** One node for a screen reader (the label is the field's name), and at least Material's field height. */
@Composable
private fun Modifier.box(
    isError: Boolean,
    why: Greyed?,
): Modifier {
    val wrong = stringResource(R.string.ds_field_error)
    return semantics(mergeDescendants = true) {
        if (isError) error(wrong)
        why?.let { stateDescription = it.reason }
    }.defaultMinSize(minHeight = 56.dp)
}

@Composable
private fun textColor(
    style: TextStyle,
    enabled: Boolean,
): Color {
    val color = if (style.color == Color.Unspecified) MaterialTheme.colorScheme.onSurface else style.color
    return if (enabled) color else color.copy(alpha = DISABLED)
}

/** The box's colours: the moment picker's and the set cards' box, no outline at rest (but with a high contrast set). */
@Composable
private fun boxColors(): TextFieldColors {
    val scheme = MaterialTheme.colorScheme
    val rest = if (highContrast()) scheme.outline else Color.Transparent
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = scheme.surfaceContainerLowest,
        unfocusedContainerColor = scheme.surfaceContainerLowest,
        disabledContainerColor = scheme.surfaceContainerLowest,
        errorContainerColor = scheme.surfaceContainerLowest,
        unfocusedBorderColor = rest,
        disabledBorderColor = rest.copy(alpha = rest.alpha * DISABLED_LINE),
    )
}

/**
 * Android 14's contrast setting at *Medium* or more (0.5 of 1): every filled box on a near background (a field, the
 * moment picker, the set cards) is outlined at rest then.
 */
@Composable
fun highContrast(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
    return (LocalContext.current.getSystemService(UiModeManager::class.java)?.contrast ?: 0f) >= 0.5f
}

private const val DISABLED = 0.38f
private const val DISABLED_LINE = 0.12f
