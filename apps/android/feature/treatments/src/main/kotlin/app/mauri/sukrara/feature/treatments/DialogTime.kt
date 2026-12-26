// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.designsystem.field.highContrast
import app.mauri.sukrara.designsystem.form.Moment
import app.mauri.sukrara.designsystem.form.MomentPicker
import app.mauri.sukrara.designsystem.form.MomentState
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.motion.Swap
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ClockText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * When the entries happen, at the end of the title line (the PoC's place): [label] = *Now*, *16 min ago*, *Today 14:05*,
 * *Yesterday 23:40* or *12 Oct 14:05*; its words cross-fade when they change. A button like the days' ones: a tap unfolds
 * the time under the title line ([open]: its corners straighten, as a chosen part's, and its arrow turns while there is
 * room for one, [arrow]), another folds it. [later] = folded on a time later than now: red, with the error's icon.
 */
@Composable
internal fun WhenChip(
    label: String,
    arrow: Boolean,
    open: Boolean,
    later: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalReducedMotion.current
    val spoken = stringResource(R.string.treatment_when_a11y, label)
    val why = stringResource(DsR.string.ds_moment_future)
    val colors = MaterialTheme.colorScheme
    val box by animateColorAsState(if (later) colors.errorContainer else colors.surfaceBright, Motion.defaultEffects(reduced), "box")
    val ink by animateColorAsState(if (later) colors.onErrorContainer else colors.onSurface, Motion.defaultEffects(reduced), "ink")
    val unfolded by animateFloatAsState(if (open) 1f else 0f, Motion.arrowTurn(reduced), label = "unfolded")
    Surface(
        onClick = onTap,
        modifier =
            modifier.testTag("treatment-when").semantics {
                role = Role.Button
                contentDescription = spoken
                // TalkBack: "collapsed" / "expanded"
                val tap = {
                    onTap()
                    true
                }
                if (open) collapse(action = tap) else expand(action = tap)
                if (later) error(why)
            },
        shape = RoundedCornerShape(ChipCorner(unfolded)),
        color = box,
        contentColor = ink,
        border = if (highContrast()) BorderStroke(1.dp, if (later) colors.error else colors.outline) else null,
    ) {
        Row(
            Modifier.heightIn(min = 40.dp).padding(start = if (arrow) 14.dp else 12.dp, end = if (arrow) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (later) {
                Icon(
                    painterResource(DsR.drawable.ds_ic_error),
                    contentDescription = null,
                    modifier = Modifier.padding(end = 6.dp).size(18.dp),
                )
            }
            Swap(label) { Text(it, maxLines = 1, style = MaterialTheme.typography.labelLarge) }
            if (arrow) {
                Icon(
                    painterResource(DsR.drawable.ds_ic_arrow_drop_down),
                    contentDescription = null,
                    modifier = Modifier.padding(start = 2.dp).size(20.dp).rotate(180 * unfolded),
                )
            }
        }
    }
}

/** What the error's icon adds to the chip. */
internal val CHIP_ERROR = 24.dp

/** The chip's corner: a pill, and the boxes' 12 dp once [open] is 1. */
private class ChipCorner(
    private val open: Float,
) : CornerSize {
    override fun toPx(
        shapeSize: Size,
        density: Density,
    ): Float = lerp(shapeSize.minDimension / 2, with(density) { 12.dp.toPx() }, open)
}

/**
 * The *When* chip's words: "Now", "16 min ago" (minutes ago, and any time in the last hour), "Today 14:05", "Yesterday
 * 23:40" or "12 Oct 14:05".
 */
@Composable
internal fun whenLabel(
    form: TreatmentFormState,
    zone: ZoneId,
    now: Instant,
    words: CardWords,
): String = momentLabel(form.moment, form.at(now, zone)?.takeIf { it != now }, zone, now, words, hours = false)

/** A moment in words; [at] = that instant where it is known. [hours]: minutes ago stay so past the hour (*1 h ago*). */
@Composable
internal fun momentLabel(
    m: Moment,
    at: Instant?,
    zone: ZoneId,
    now: Instant,
    words: CardWords,
    hours: Boolean = true,
): String {
    val t =
        when (m) {
            Moment.Now -> {
                return stringResource(R.string.treatment_now)
            }

            is Moment.Ago -> {
                if (hours) return stringResource(R.string.treatment_ago, Durations.text(m.minutes.toLong(), words.durations))
                now.minusSeconds(m.minutes * 60L)
            }

            is Moment.At -> {
                at ?: m.day
                    .atTime(m.minute / 60, m.minute % 60)
                    .atZone(zone)
                    .toInstant()
            }
        }
    val ago = Duration.between(t, now).toMinutes()
    val day = t.atZone(zone).toLocalDate()
    val today = now.atZone(zone).toLocalDate()
    return when {
        ago in 1..59 -> stringResource(R.string.treatment_ago, Durations.text(ago, words.durations))
        day == today -> stringResource(R.string.treatment_today, ClockText.time(t.epochSecond, zone = zone))
        day == today.minusDays(1) -> stringResource(R.string.treatment_yesterday, ClockText.time(t.epochSecond, zone = zone))
        else -> ClockText.dayTime(t.epochSecond, zone = zone)
    }
}

/**
 * The time unfolded under the title line: the app's moment picker, with *min ago* under *Now*. [onDone] = a choice with
 * nothing more to set. On a small phone the days go while the time is typed, so it stays in sight over the number pad
 * (the chip says the day).
 */
@Composable
internal fun WhenPicker(
    time: MomentState,
    now: Instant,
    zone: ZoneId,
    onDone: () -> Unit,
) {
    val small = LocalConfiguration.current.screenHeightDp < SMALL
    MomentPicker(
        time,
        now,
        is24Hour = ClockText.hour24,
        zone = zone,
        edge = 24.dp,
        ago = true,
        daysShown = !(time.typing && small),
        onDone = onDone,
        modifier = Modifier.testTag("treatment-time"),
    )
}

/** Under this height (dp) the days, the typed time and a number pad don't fit together. */
private const val SMALL = 720

/**
 * [now], read again when a minute starts: what counts from it ("16 min ago", a time later than now) follows the clock
 * while the dialog is open.
 */
@Composable
internal fun minuteClock(now: () -> Instant): Instant {
    val clock by rememberUpdatedState(now)
    val minute by produceState(now().epochSecond / 60) {
        while (true) {
            delay(CHECK_MS)
            value = clock().epochSecond / 60
        }
    }
    // the present second, not the minute's first one: a change in the form reads it too
    return minute.let { now() }
}

/** How often the clock is looked at: the phone may have slept since. */
private const val CHECK_MS = 1_000L

/** A field the cursor can be in. */
internal enum class DialogField { Rapid, Long, Carbs, Note }

/** The dialog's fields as the keyboard sees them: how to put the cursor in one, and which one has it. */
@Stable
internal class DialogFields {
    private val requesters = DialogField.entries.associateWith { FocusRequester() }

    /** The field with the cursor; null = none. */
    var at: DialogField? = null
        private set

    /** [field]'s part of its modifier; [onCursor] = the cursor came in. */
    fun modifier(
        field: DialogField,
        onCursor: () -> Unit,
    ): Modifier =
        Modifier.focusRequester(requesters.getValue(field)).onFocusChanged {
            if (it.hasFocus) {
                at = field
                onCursor()
            } else if (at == field) {
                at = null
            }
        }

    /** The cursor goes to [field], and the keyboard with it (nothing while it isn't on screen). */
    fun focus(field: DialogField) {
        runCatching { requesters.getValue(field).requestFocus() }
    }
}

/**
 * [fields] let the cursor go: the keyboard leaves as it is, and only then the cursor (unless it went elsewhere
 * meanwhile). The other way round the number pad turns into letters on its way out.
 */
@Composable
internal fun rememberLeaveFields(fields: DialogFields): suspend () -> Unit {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    return remember(fields, keyboard, focus, density, ime) {
        {
            val from = fields.at
            if (from != null) {
                keyboard?.hide()
                withTimeoutOrNull(KEYBOARD_MS) { snapshotFlow { ime.getBottom(density) }.first { it == 0 } }
                if (fields.at == from) focus.clearFocus()
            }
        }
    }
}

/** The longest the cursor waits for the keyboard to be gone. */
private const val KEYBOARD_MS = 500L
