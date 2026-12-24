// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.field.SukraraTextField
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.saysWhy
import app.mauri.sukrara.settings.NumberSpec
import com.android.settingslib.spa.framework.theme.SettingsDimension
import com.android.settingslib.spa.framework.theme.SettingsOpacity.alphaForEnabled
import com.android.settingslib.spa.framework.theme.SettingsSpace
import com.android.settingslib.spa.widget.dialog.SettingsDialog
import com.android.settingslib.spa.widget.ui.SettingsBody
import com.android.settingslib.spa.widget.ui.SettingsDialogItem

/*
 * The settings dialogs are SPA's (the stock Settings app's): a choice is SPA ListPreference's dialog (SettingsDialog with
 * its radio rows; choosing saves and closes), a number adds a *Custom* radio that reveals a number field, like AOSP
 * Settings' one custom option (the keyboard key-delay dialog), with the expressive buttons of SPA's
 * SettingsAlertDialog (outlined dismiss, filled confirm). Every dialog has a visible Cancel (complete flows).
 */

/** One option of a [ChoiceDialog]; [trailing] sits at the row's end (a ▶ preview), outside the row's selection. */
data class Choice<T>(
    val label: String,
    val value: T,
    val sub: String? = null,
    /** Why it can't be picked now, under [sub]. */
    val greyed: Greyed? = null,
    val trailing: (@Composable () -> Unit)? = null,
    /** What it looks like, under its texts. */
    val below: (@Composable () -> Unit)? = null,
)

/** A single choice: SPA ListPreference's dialog; choosing saves and closes. Cancel (or back) leaves the value as it was. */
@Composable
fun <T> ChoiceDialog(
    title: String,
    options: List<Choice<T>>,
    selected: T,
    onClose: () -> Unit,
    onChoose: (T) -> Unit,
) = ChoiceDialog(title, options, selected, onClose, null, onChoose)

/** [ChoiceDialog] with a [message] above the rows, about all of them (null = none). A dialog window: no modifier. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun <T> ChoiceDialog(
    title: String,
    options: List<Choice<T>>,
    selected: T,
    onClose: () -> Unit,
    message: String?,
    onChoose: (T) -> Unit,
) {
    val haptics = rememberHaptics()
    SettingsDialog(title = title, onDismissRequest = onClose) {
        Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
            if (message != null) {
                Box(Modifier.padding(SettingsDimension.dialogItemPadding)) { SettingsBody(message) }
            }
            for (o in options) {
                DialogRadio(o.label, o.sub, o.value == selected, greyed = o.greyed, trailing = o.trailing, below = o.below) {
                    haptics.confirm()
                    onChoose(o.value)
                    onClose()
                }
            }
            DialogButtons(dismiss = stringResource(R.string.ds_cancel), onDismiss = onClose)
        }
    }
}

/**
 * SPA ListPreference's radio row (its padding, 16 dp gap, SettingsDialogItem and SettingsBody): the whole row selects
 * (TalkBack: "radio button, selected"); [trailing] sits at the row's end, outside the selection (a ▶ preview), [below] is
 * the option's picture under its texts. For a
 * choice inside a dialog of its own (SPA's SettingsDialog): put a choice's rows in a `Modifier.selectableGroup()`.
 * [large]: a 64 dp row with its words in the size of an alarm page's buttons.
 */
@Suppress("ktlint:compose:lambda-param-event-trailing")
@Composable
fun DialogRadio(
    text: String,
    sub: String?,
    selected: Boolean,
    modifier: Modifier = Modifier,
    greyed: Greyed? = null,
    trailing: (@Composable () -> Unit)? = null,
    below: (@Composable () -> Unit)? = null,
    large: Boolean = false,
    onClick: () -> Unit,
) {
    val enabled = greyed == null
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .saysWhy(greyed)
                .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = if (large) LARGE_ROW else 0.dp)
                // a trailing control (48 dp) takes the place of the row's vertical padding, so rows with and without
                // one are as tall
                .padding(
                    start = SettingsDimension.dialogItemPaddingHorizontal,
                    end = if (trailing != null) 0.dp else SettingsDimension.dialogItemPaddingHorizontal,
                    top = if (trailing != null) 0.dp else SettingsDimension.buttonPaddingVertical,
                    bottom = if (trailing != null) 0.dp else SettingsDimension.buttonPaddingVertical,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = null, enabled = enabled)
            Spacer(Modifier.width(SettingsDimension.itemPaddingEnd))
            Column(Modifier.weight(1f)) {
                // SPA greys the item's own text
                if (large) {
                    Text(text, Modifier.alphaForEnabled(enabled), style = MaterialTheme.typography.titleLarge)
                } else {
                    SettingsDialogItem(text = text, enabled = enabled)
                }
                if (!sub.isNullOrEmpty()) Box(Modifier.alphaForEnabled(enabled)) { SettingsBody(body = sub) }
                greyed?.let { SettingsBody(it.reason) }
                below?.let { Box(Modifier.alphaForEnabled(enabled)) { it() } }
            }
        }
        trailing?.let { Box(Modifier.padding(end = SettingsDimension.paddingSmall)) { it() } }
    }
}

/**
 * SPA SettingsAlertDialog's expressive buttons at the dialog's end: the outlined dismiss, then the filled confirm.
 * [other]: a third action before them as a text button (*Test*, *Remove*), in the error colour when [otherDanger]; the
 * buttons wrap at a large font. [onConfirm] is last, so a trailing lambda is the confirm (a typed number's OK once
 * went to [onOther] and saved nothing, 2026-11-12). [confirmGreyed], [otherGreyed]: why one can't be pressed yet.
 * [large]: 56 dp buttons, beside [DialogRadio]'s large rows.
 */
@Composable
fun DialogButtons(
    dismiss: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    confirm: String? = null,
    confirmGreyed: Greyed? = null,
    other: String? = null,
    otherGreyed: Greyed? = null,
    otherDanger: Boolean = false,
    large: Boolean = false,
    onOther: () -> Unit = {},
    onConfirm: () -> Unit = {},
) {
    FlowRow(
        modifier.fillMaxWidth().padding(SettingsDimension.dialogItemPadding),
        horizontalArrangement = Arrangement.spacedBy(SettingsSpace.extraSmall4, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(SettingsSpace.extraSmall4),
    ) {
        if (other != null) {
            Greyable(otherGreyed) { usable ->
                TextButton(onClick = onOther, enabled = usable) {
                    Text(other, color = if (otherDanger && usable) MaterialTheme.colorScheme.error else Color.Unspecified)
                }
            }
        }
        val size = Modifier.heightIn(min = if (large) LARGE_BUTTON else 0.dp)
        OutlinedButton(onClick = onDismiss, modifier = size) { ButtonText(dismiss, large) }
        if (confirm != null) {
            Greyable(confirmGreyed) { usable ->
                Button(onClick = onConfirm, modifier = size, enabled = usable) { ButtonText(confirm, large) }
            }
        }
    }
}

@Composable
private fun ButtonText(
    text: String,
    large: Boolean,
) = Text(text, style = if (large) MaterialTheme.typography.titleMedium else LocalTextStyle.current)

private val LARGE_ROW = 64.dp
private val LARGE_BUTTON = 56.dp

/** A number spec's unit as the field's suffix and the range text say it ("h", "días", "mg/dL"). */
@Composable
fun unitText(spec: NumberSpec): String =
    when (spec.unit) {
        "h" -> stringResource(R.string.ds_unit_h)
        "d" -> stringResource(R.string.ds_unit_d)
        "min" -> stringResource(R.string.ds_unit_min)
        "s" -> stringResource(R.string.ds_unit_s)
        else -> spec.unit
    }

/**
 * THE number input (the Mac's NumberSettingRow is the same pattern), driven by the setting's generated spec: special
 * values ("Off") and presets as radio rows (choosing one saves and closes), then — when the spec takes custom values —
 * "Custom", already selected when the current value isn't an option, revealing a number field with the unit as suffix,
 * the allowed range as supporting text and an error in its place while the text isn't valid; OK saves. Exact values
 * are typed, never dragged: glucose limits and minutes are precise. [label] names an option ("1 h", "Off"), [sub]
 * says more under it; [live] says what a valid typed value means, under the field as it changes ("Low: 56–69 mg/dL").
 * [focusField] false keeps the keyboard closed (screenshot tests). [message]: one line on what the number is, over the
 * options. [refuse]: why a value the format takes can't be chosen here (another metric has it), null = it can: its option
 * is greyed with the reason, a typed one can't be saved. [large]: rows and *Cancel* for a hand half asleep (an alert's
 * lengths over the lock screen).
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun NumberDialog(
    title: String,
    input: NumberInput,
    selected: Double,
    label: (Double) -> String,
    onClose: () -> Unit,
    focusField: Boolean = true,
    sub: (Double) -> String? = { null },
    live: (Double) -> String? = { null },
    message: String? = null,
    refuse: (Double) -> String? = { null },
    large: Boolean = false,
    onChoose: (Double) -> Unit,
) {
    // a glucose format follows the screen's unit (mmol/L: its schema variant), values stay stored ones
    val shown = input.inUnit(LocalGlucoseUnit.current)
    if (!shown.hasCustom) {
        ChoiceDialog(title, shown.options.map { Choice(label(it), it, sub(it)) }, selected, onClose, onChoose)
        return
    }
    val haptics = rememberHaptics()
    val isOption = shown.isOption(selected)
    var custom by rememberSaveable { mutableStateOf(!isOption || shown.options.isEmpty()) }
    var text by rememberSaveable { mutableStateOf(shown.initialText(selected)) }
    val unit = unitText(shown.spec)
    val rangeText = stringResource(R.string.ds_custom_range, shown.shownMin, shown.shownMax, unit)
    val check =
        shown.check(text).let { c ->
            (c as? NumberInput.Check.Ok)?.let { ok -> refuse(ok.value)?.let { NumberInput.Check.Rejected(it) } } ?: c
        }

    // OK and the keyboard's Done: a valid typed value saves and closes
    fun save() {
        (check as? NumberInput.Check.Ok)?.let {
            haptics.confirm()
            onChoose(it.value)
            onClose()
        }
    }
    SettingsDialog(title = title, onDismissRequest = onClose) {
        Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
            message?.let {
                Box(Modifier.padding(horizontal = SettingsDimension.dialogItemPaddingHorizontal, vertical = 8.dp)) { SettingsBody(it) }
            }
            for (p in shown.options) {
                val why = refuse(p)?.let { Greyed(it) }
                DialogRadio(label(p), sub(p), !custom && shown.same(p, selected), greyed = why, large = large) {
                    haptics.confirm()
                    onChoose(p)
                    onClose()
                }
            }
            if (shown.options.isNotEmpty()) {
                DialogRadio(stringResource(R.string.ds_custom), null, custom, large = large) { custom = true }
            }
            if (custom) {
                val focus = remember { FocusRequester() }
                if (focusField) LaunchedEffect(Unit) { focus.requestFocus() }
                val error =
                    when (check) {
                        is NumberInput.Check.Rejected -> check.message
                        NumberInput.Check.OutOfRange -> rangeText
                        else -> null
                    }
                // the label, the range or the error under it, a number keyboard and the unit
                SukraraTextField(
                    value = text,
                    onValueChange = { text = shown.filter(it) },
                    label = { Text(stringResource(R.string.ds_custom_label)) },
                    suffix = { Text(unit) },
                    isError = error != null,
                    supportingText = {
                        Text(error ?: listOfNotNull((check as? NumberInput.Check.Ok)?.let { live(it.value) }, rangeText).joinToString("\n"))
                    },
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = if (shown.spec.decimals > 0) KeyboardType.Decimal else KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    modifier = Modifier.fillMaxWidth().padding(SettingsDimension.textFieldPadding).focusRequester(focus),
                )
            }
            DialogButtons(
                dismiss = stringResource(R.string.ds_cancel),
                onDismiss = onClose,
                confirm = if (custom) stringResource(R.string.ds_ok) else null,
                confirmGreyed =
                    greyedUnless(
                        check is NumberInput.Check.Ok,
                        (check as? NumberInput.Check.Rejected)?.message ?: rangeText,
                    ),
                large = large,
                onConfirm = ::save,
            )
        }
    }
}

/**
 * The M3 time picker in a dialog: bedtime, wake-up, the night alerts'
 * hours. [minute] of the day in, the picked one out; [is24Hour] = the phone's setting (`ClockText.hour24`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(
    title: String,
    minute: Int,
    is24Hour: Boolean,
    onClose: () -> Unit,
    onPick: (Int) -> Unit,
) {
    val state = rememberTimePickerState(minute / 60, minute % 60, is24Hour = is24Hour)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { TimePicker(state) },
        confirmButton = {
            TextButton(onClick = {
                onPick(state.hour * 60 + state.minute)
                onClose()
            }) { Text(stringResource(R.string.ds_ok)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.ds_cancel)) } },
    )
}

/**
 * THE confirmation of the app: what happens ([text]) before it does, [confirm] (a verb) and *Cancel*, which changes nothing, as
 * Back and a tap outside. It closes first, then does it, with the haptic of a done thing. [danger]: it can't be taken back
 * (forget, sign out), so its action is in the error colour. A question with more than words in it (a field, a list) is a
 * dialog of its own.
 */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onClose: () -> Unit,
    danger: Boolean = false,
    onConfirm: () -> Unit,
) {
    val haptics = rememberHaptics()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                haptics.confirm()
                onClose()
                onConfirm()
            }) { Text(confirm, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.ds_cancel)) } },
    )
}
