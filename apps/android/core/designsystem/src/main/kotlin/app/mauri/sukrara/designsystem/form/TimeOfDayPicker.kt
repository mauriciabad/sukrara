// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollField
import androidx.compose.material3.ScrollFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.isInputValid
import androidx.compose.material3.rememberScrollFieldState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.lerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * A time of day in place (a [MomentPicker]'s, a reminder's): M3's scrolling time picker, and its keyboard button for the
 * two fields that type it. [minute] of the day in, every new one out ([onMinute]); [is24Hour] = the phone's setting
 * (`ClockText.hour24`), [typing] = the fields are shown, [onValid] false = what is being typed is no time. TalkBack
 * changes each wheel without scrolling: swipe up and down on it, or type it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeOfDayPicker(
    minute: Int,
    onMinute: (Int) -> Unit,
    is24Hour: Boolean,
    typing: Boolean,
    onTyping: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onValid: (Boolean) -> Unit = {},
    style: PartStyle = PartStyles.time,
) {
    val reduced = LocalReducedMotion.current
    val haptics = rememberHaptics()
    val valid by rememberUpdatedState(onValid)
    val title = stringResource(R.string.ds_time)
    DisposableEffect(Unit) { onDispose { valid(true) } }
    AnimatedContent(
        typing,
        modifier.fillMaxWidth().semantics { paneTitle = title },
        transitionSpec = {
            fadeIn(Motion.defaultEffects(reduced)) togetherWith fadeOut(Motion.fastEffects(reduced)) using
                SizeTransform { _, _ -> Motion.defaultSpatial(reduced) }
        },
        label = "time",
    ) { types ->
        val toggle = @Composable {
            TimePickerDialogDefaults.ScrollDisplayModeToggle(
                {
                    haptics.tick()
                    valid(true)
                    onTyping(!types)
                },
                if (types) TimePickerDisplayMode.Input else TimePickerDisplayMode.Scroll,
            )
        }
        // the phone's clock setting changed meanwhile: other wheels
        key(is24Hour) {
            if (types) Typed(minute, onMinute, is24Hour, valid, style, toggle) else Wheels(minute, onMinute, is24Hour, style, toggle)
        }
    }
}

/** M3's two fields to type the hour and the minute. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Typed(
    minute: Int,
    onMinute: (Int) -> Unit,
    is24Hour: Boolean,
    onValid: (Boolean) -> Unit,
    style: PartStyle,
    toggle: @Composable () -> Unit,
) {
    val state = rememberTimePickerState(minute / 60, minute % 60, is24Hour = is24Hour)
    val now by rememberUpdatedState(minute)
    val change by rememberUpdatedState(onMinute)
    val valid by rememberUpdatedState(onValid)
    LaunchedEffect(state) {
        snapshotFlow { state.isInputValid to state.hour * 60 + state.minute }.collect { (ok, m) ->
            valid(ok)
            if (ok && m != now) change(m)
        }
    }
    TimeInput(state, TimePickerDefaults.shapes(timeFieldShape = style.shape), toggle, Modifier.testTag("time-typed"))
}

/**
 * M3's scrolling time picker: its own two [ScrollField]s, as wide as the form (`TimeScroll` keeps them at 100 dp, and M3
 * asks for fields that "resize evenly"), then AM / PM on a 12-hour phone and the keyboard button. A light tick per value.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Wheels(
    minute: Int,
    onMinute: (Int) -> Unit,
    is24Hour: Boolean,
    style: PartStyle,
    toggle: @Composable () -> Unit,
) {
    fun option(m: Int) = if (is24Hour) m / 60 else (m / 60 + 11) % 12
    val start = remember { minute }
    val hours = rememberScrollFieldState(if (is24Hour) 24 else 12, option(start))
    val minutes = rememberScrollFieldState(60, start % 60)
    val now by rememberUpdatedState(minute)
    val change by rememberUpdatedState(onMinute)
    val haptics = rememberHaptics()
    LaunchedEffect(hours, minutes) {
        snapshotFlow { hours.selectedOption to minutes.selectedOption }.collect { (h, m) ->
            val hour = if (is24Hour) h else (h + 1) % 12 + if (now >= NOON) 12 else 0
            val next = hour * 60 + m
            if (next != now) {
                haptics.scrollTick()
                change(next)
            }
        }
    }
    // a time that came from elsewhere (the form's, not this wheel's): the wheel goes there
    LaunchedEffect(minute) {
        if (!hours.isScrollInProgress && option(minute) != hours.selectedOption) hours.scrollToOption(option(minute))
        if (!minutes.isScrollInProgress && minute % 60 != minutes.selectedOption) minutes.scrollToOption(minute % 60)
    }
    val colors = ScrollFieldDefaults.colors(containerColor = Color.Transparent)
    Row(Modifier.fillMaxWidth().testTag("time-wheels"), verticalAlignment = Alignment.CenterVertically) {
        val field = Modifier.weight(1f).height(WHEEL).field(style)
        ScrollField(
            hours,
            stringResource(R.string.ds_hour),
            field,
            colors = colors,
            fieldAccessibilityDescription = { (if (is24Hour) it else it + 1).toString() },
        ) { i, on, _ -> Digits(if (is24Hour) i else i + 1, on, style) }
        Text(
            ":",
            Modifier.width(24.dp).clearAndSetSemantics { },
            style = MaterialTheme.typography.displayMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        ScrollField(
            minutes,
            stringResource(R.string.ds_minute),
            field,
            colors = colors,
            fieldAccessibilityDescription = { it.toString() },
        ) { i, on, _ -> Digits(i, on, style) }
        Column(Modifier.padding(start = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (!is24Hour) {
                HalfOfDay(minute >= NOON, style) { pm ->
                    haptics.tick()
                    change(now % NOON + if (pm) NOON else 0)
                }
            }
            toggle()
        }
    }
}

/**
 * A wheel's value, as `ScrollFieldDefaults.Item` draws it: the chosen one larger and bolder. Its own weight, not the
 * theme's: the app's theme has no emphasized display style, so there M3's would look like the others.
 */
@Composable
internal fun Digits(
    value: Int,
    chosen: Boolean,
    style: PartStyle,
    digits: Int = 2,
) {
    val at by animateFloatAsState(if (chosen) 1f else 0f, Motion.fastEffects(LocalReducedMotion.current), label = "digits")
    val locale = LocalConfiguration.current.locales[0]
    val type = MaterialTheme.typography
    Text(
        "%0${digits}d".format(locale, value),
        style = lerp(type.displayMedium, type.displayLarge.copy(fontWeight = FontWeight.Medium), at),
        color = lerp(MaterialTheme.colorScheme.outline, style.content, at),
        maxLines = 1,
        softWrap = false,
    )
}

/** AM over PM, as the phone's language writes them; the chosen one filled. */
@Composable
private fun HalfOfDay(
    pm: Boolean,
    style: PartStyle,
    onPick: (Boolean) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val names = remember(locale) { listOf(6, 18).map { DateTimeFormatter.ofPattern("a", locale).format(LocalTime.of(it, 0)) } }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((i, name) in names.withIndex()) {
            val on = pm == (i == 1)
            Surface(
                selected = on,
                onClick = { if (!on) onPick(i == 1) },
                modifier = Modifier.semantics { role = Role.RadioButton },
                shape = if (on) RoundedCornerShape(12.dp) else CircleShape,
                color = if (on) style.selected else style.container,
                contentColor = if (on) style.onSelected else style.content,
                border = if (on) style.selectedOutline else style.outline,
            ) {
                Box(Modifier.defaultMinSize(48.dp, 44.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                    Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}

/** A wheel's surface in [style]. */
internal fun Modifier.field(style: PartStyle): Modifier =
    background(style.container, style.shape).outlined(style.outline, style).clip(style.shape)

private fun Modifier.outlined(
    outline: BorderStroke?,
    style: PartStyle,
): Modifier = if (outline == null) this else border(outline, style.shape)

/** The minute of the day PM starts at. */
private const val NOON = 12 * 60

/** Most of the value above and the one below show, cut so they read as "more" (M3: at least half of them). */
internal val WHEEL = 144.dp
