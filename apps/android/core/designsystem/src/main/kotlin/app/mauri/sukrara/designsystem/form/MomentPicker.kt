// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.greyedUnless
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * A [MomentPicker]'s state, the form's to hold (in a view model, or [rememberMomentState]): the [moment], whether the
 * calendar is open ([calendar]) and whether the time is being typed ([typing]): the two that need the room of what else
 * is in a small form, so hide that meanwhile. [instant] is what to save; null = it can't be saved.
 *
 * Opened on an entry's time ([Moment.of]) it keeps that time through every change, *Now* too: back on its own day and
 * minute it is the same instant again.
 */
@Stable
class MomentState(
    moment: Moment = Moment.Now,
    calendar: Boolean = false,
    typing: Boolean = false,
) {
    private var held by mutableStateOf(moment)

    /** The time the entry came with; null = a new one. */
    private var own: Moment.Own? = (moment as? Moment.At)?.own

    var moment: Moment
        get() = held
        set(value) {
            own = (value as? Moment.At)?.own ?: own
            held = if (value is Moment.At) value.copy(own = own) else value
        }
    var calendar: Boolean by mutableStateOf(calendar)
    var typing: Boolean by mutableStateOf(typing)

    /** False while what is being typed is no time ("29"). */
    internal var timeOk by mutableStateOf(true)

    /** When it happened, asked at [now] (*now* is the moment of saving); null = later than now, or not a time. */
    fun instant(
        now: Instant,
        zone: ZoneId,
    ): Instant? = moment.instant(now, zone).takeIf { timeOk }

    companion object {
        val Saver: Saver<MomentState, Any> =
            listSaver(
                save = { s ->
                    val at = s.moment as? Moment.At
                    val ago = s.moment as? Moment.Ago
                    val own = s.own
                    listOf(
                        s.calendar,
                        s.typing,
                        at?.day?.toEpochDay(),
                        at?.minute ?: ago?.minutes,
                        own?.at?.toString(),
                        own?.day?.toEpochDay(),
                        own?.minute,
                        own?.offset?.totalSeconds,
                    )
                },
                restore = {
                    val day = it[2] as Long?
                    val minutes = it[3] as Int?
                    val own =
                        (it[4] as String?)?.let { at ->
                            Moment.Own(
                                Instant.parse(at),
                                LocalDate.ofEpochDay(it[5] as Long),
                                it[6] as Int,
                                ZoneOffset.ofTotalSeconds(it[7] as Int),
                            )
                        }
                    val moment =
                        when {
                            minutes == null -> Moment.Now
                            day == null -> Moment.Ago(minutes)
                            else -> Moment.At(LocalDate.ofEpochDay(day), minutes, own)
                        }
                    MomentState(moment, it[0] as Boolean, it[1] as Boolean).also { s -> s.own = own }
                },
            )
    }
}

/** A [MomentState] kept through rotation and process death, starting at [initial] (another [key]: again). */
@Composable
fun rememberMomentState(
    initial: Moment = Moment.Now,
    key: Any? = null,
): MomentState = rememberSaveable(key, saver = MomentState.Saver) { MomentState(initial) }

/**
 * Why a form can't save this moment, for its *Save*; null = it can: the calendar opened from *Now* waits for its day
 * (saving would mean now), what is typed is no time, or it is later than [now] (the line under the time says that too).
 */
@Composable
fun MomentState.greyed(
    now: Instant,
    zone: ZoneId,
): Greyed? =
    greyedUnless(!(calendar && moment == Moment.Now), stringResource(R.string.ds_needs_day))
        ?: greyedUnless(timeOk, stringResource(R.string.ds_needs_time))
        ?: greyedUnless(instant(now, zone) != null, stringResource(R.string.ds_moment_future))

/**
 * When something happened (#315): *Now · Today · Yesterday ·* a calendar. All but *Now* unfold the time in place: M3's
 * scrolling picker, or its two fields to type it. The calendar takes the time's place until a day is tapped, and its
 * button then says the day. Under it, why the time can't be saved: later than now, or the form's own [error].
 *
 * A part of a form: no surface, title or buttons of its own, at least 280 dp wide, in a sheet or a floating dialog (the
 * form scrolls it: the calendar is 390 dp tall). [now] moves with the clock, [is24Hour] = the phone's setting
 * (`ClockText.hour24`), [earliest] = the first day that can be picked (null = any). [edge] = the form's margin, which the
 * calendar may use on a small phone, so its days stay 44 dp apart.
 *
 * For a form that unfolds it under a *Now* button of its own: [ago] offers a row of minutes ago under *Now*, [onDone] is
 * called when a choice is complete (*Now*, minutes ago: nothing more to set, so it can fold), and [daysShown] off leaves
 * the time alone (while it is typed, over the keyboard of a small phone). [days] and [time] are its look.
 */
@Composable
fun MomentPicker(
    state: MomentState,
    now: Instant,
    is24Hour: Boolean,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
    earliest: LocalDate? = null,
    error: String? = null,
    edge: Dp = 0.dp,
    ago: Boolean = false,
    daysShown: Boolean = true,
    onDone: () -> Unit = {},
    days: PartStyle = PartStyles.days,
    time: PartStyle = PartStyles.time,
) {
    val haptics = rememberHaptics()
    val reduced = LocalReducedMotion.current
    val locale = LocalConfiguration.current.locales[0]
    val today = now.atZone(zone).toLocalDate()
    val yesterday = today.minusDays(1)
    val moment = state.moment
    val chosen = moment.dayAt(now, zone)
    val date = (moment as? Moment.At)?.day?.takeIf { chosen == MomentDay.Other && !state.calendar }

    fun pick(day: MomentDay) {
        val before = state.moment to state.calendar
        when (day) {
            MomentDay.Now -> state.moment = Moment.Now
            MomentDay.Today -> state.moment = state.moment.on(today, now, zone)
            MomentDay.Yesterday -> state.moment = state.moment.on(yesterday, now, zone)
            MomentDay.Other -> Unit
        }
        // the next time unfolds as the wheel, without a keyboard nobody asked for
        if (day == MomentDay.Now || day == MomentDay.Other) state.typing = false
        // the calendar's own button closes it again
        state.calendar = day == MomentDay.Other && !state.calendar
        if (before != state.moment to state.calendar) haptics.tick()
        if (day == MomentDay.Now) onDone()
    }

    Column(modifier.fillMaxWidth()) {
        Reveal(daysShown) {
            ChoiceButtons(
                dayChoices(
                    date?.let { DayWords.of(it, locale, alone = true) },
                    yesterday = earliest == null || !yesterday.isBefore(earliest),
                ),
                chosen = if (state.calendar) MomentDay.Other.ordinal else chosen?.ordinal ?: -1,
                onPick = { pick(MomentDay.entries[it]) },
                modifier = Modifier.testTag("moment-days"),
                style = days,
            )
        }
        val shown =
            when {
                state.calendar -> Unfolded.Calendar
                moment is Moment.At -> Unfolded.Time
                ago -> Unfolded.Ago
                else -> Unfolded.Nothing
            }
        AnimatedContent(
            shown,
            Modifier.fillMaxWidth(),
            transitionSpec = {
                fadeIn(Motion.defaultEffects(reduced)) togetherWith fadeOut(Motion.fastEffects(reduced)) using
                    SizeTransform { _, _ -> Motion.defaultSpatial(reduced) }
            },
            label = "moment",
        ) { part ->
            when (part) {
                Unfolded.Nothing -> {
                    Spacer(Modifier.fillMaxWidth())
                }

                Unfolded.Ago -> {
                    AgoButtons(
                        (moment as? Moment.Ago)?.minutes,
                        onPick = {
                            haptics.tick()
                            state.moment = Moment.Ago(it)
                            onDone()
                        },
                        modifier = Modifier.padding(top = GAP),
                        style = days,
                    )
                }

                Unfolded.Time -> {
                    Column {
                        TimeOfDayPicker(
                            minute = (moment as? Moment.At)?.minute ?: now.atZone(zone).let { it.hour * 60 + it.minute },
                            onMinute = { m -> (state.moment as? Moment.At)?.let { state.moment = it.at(m) } },
                            is24Hour = is24Hour,
                            typing = state.typing,
                            onTyping = { state.typing = it },
                            modifier = Modifier.padding(top = if (daysShown) GAP else 0.dp),
                            onValid = { state.timeOk = it },
                            style = time,
                        )
                        // its own only once what is typed is a time: M3's field says what is wrong with it until then
                        val why =
                            if (moment.instant(now, zone) == null) stringResource(R.string.ds_moment_future) else error
                        FormError(why.takeIf { state.timeOk })
                    }
                }

                Unfolded.Calendar -> {
                    DayCalendar(
                        day = (moment as? Moment.At)?.day,
                        today = today,
                        earliest = earliest,
                        onDay = {
                            haptics.tick()
                            state.moment = state.moment.on(it, now, zone)
                            state.calendar = false
                        },
                        modifier = Modifier.padding(top = GAP),
                        edge = edge,
                    )
                }
            }
        }
    }
}

private enum class Unfolded { Nothing, Ago, Time, Calendar }

private val GAP = 8.dp

/** Why the form can't be saved, under the input it is about (null = nothing); TalkBack says it when it comes. */
@Composable
fun FormError(
    text: String?,
    modifier: Modifier = Modifier,
) {
    Reveal(text != null, modifier) {
        Row(
            Modifier
                .padding(top = 8.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                .testTag("form-error"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val color = MaterialTheme.colorScheme.error
            Icon(painterResource(R.drawable.ds_ic_error), contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            Text(text.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = color)
        }
    }
}
