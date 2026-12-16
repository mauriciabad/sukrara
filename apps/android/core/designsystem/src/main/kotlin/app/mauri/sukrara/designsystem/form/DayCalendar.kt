// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerFormatter
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * M3's calendar in place: no headline, no typing, only days up to [today] (and from [earliest]); a tap picks and is the
 * end of it, the day already chosen included. M3 draws it 360 dp wide, its days 48 dp apart: with less it goes into the
 * form's margin ([edge]; 44 dp apart in a dialog on a 360 dp phone), then the days move closer (never under 40 dp), and
 * the month above them says its short name where the long one would push its arrows out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayCalendar(
    day: LocalDate?,
    today: LocalDate,
    earliest: LocalDate?,
    onDay: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    edge: Dp = 0.dp,
) {
    val first = earliest ?: today.minusYears(YEARS)
    val days =
        remember(first, today) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis.toDay().let { !it.isBefore(first) && !it.isAfter(today) }

                override fun isSelectableYear(year: Int) = year in first.year..today.year
            }
        }
    val state =
        rememberDatePickerState(
            initialSelectedDateMillis = day?.toMillis(),
            initialDisplayedMonthMillis = (day ?: today).toMillis(),
            yearRange = minOf(first, day ?: first).year..maxOf(today, day ?: today).year,
            selectableDates = days,
        )
    val pick by rememberUpdatedState(onDay)
    // M3 tells nobody when the chosen day is tapped again: every tap is heard here instead
    val heard =
        remember(state) {
            object : DatePickerState by state {
                override var selectedDateMillis: Long?
                    get() = state.selectedDateMillis
                    set(value) {
                        state.selectedDateMillis = value
                        value?.let { pick(it.toDay()) }
                    }
            }
        }
    val title = stringResource(R.string.ds_moment_calendar)
    BoxWithConstraints(modifier.fillMaxWidth().semantics { paneTitle = title }.testTag("moment-calendar")) {
        // wider than the form only while the days would be too close, and never up to the surface's own edge
        val room = maxOf(maxWidth, minOf(maxWidth + (edge - KEPT).coerceAtLeast(0.dp) * 2, CELL_MAX * 7))
        val cell = (room / 7).coerceIn(CELL_MIN, CELL_MAX)
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides cell) {
            DatePicker(
                heard,
                // M3's own margin goes out of it, so its days have the whole room
                Modifier.layout { m, c ->
                    val width = (room + MARGIN * 2).roundToPx()
                    val p = m.measure(c.copy(minWidth = width, maxWidth = width))
                    layout(c.maxWidth, p.height) { p.place((c.maxWidth - width) / 2, 0) }
                },
                dateFormatter = rememberMonthNames(room - cell * 2),
                colors = DatePickerDefaults.colors(containerColor = Color.Transparent),
                title = null,
                headline = null,
                showModeToggle = false,
                focusRequester = null,
            )
        }
    }
}

/** M3's dates, the month's name above the days its short one ("Dec 2026") when the long one doesn't fit in [room]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun rememberMonthNames(room: Dp): DatePickerFormatter {
    val locale = LocalConfiguration.current.locales[0]
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelLarge
    return remember(room, locale, density, style, measurer) {
        val m3 = DatePickerDefaults.dateFormatter()

        fun fits(text: String) =
            with(density) {
                measurer
                    .measure(text, style, maxLines = 1)
                    .size.width
                    .toDp()
            } <= room - MONTH_BUTTON
        object : DatePickerFormatter by m3 {
            override fun formatMonthYear(
                monthMillis: Long?,
                locale: Locale,
            ): String? {
                val full = m3.formatMonthYear(monthMillis, locale)
                if (monthMillis == null || full == null || fits(full)) return full
                return DateTimeFormatter.ofPattern("LLL y", locale).format(monthMillis.toDay()).replaceFirstChar { it.titlecase(locale) }
            }
        }
    }
}

private fun LocalDate.toMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.toDay(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

/** How far back the calendar goes when the form has no first day. */
private const val YEARS = 10L
private val CELL_MIN = 40.dp
private val CELL_MAX = 48.dp

/** What stays free of the form's margin. */
private val KEPT = 8.dp

/** M3's margin either side of the days. */
private val MARGIN = 12.dp

/** What the month's button needs beside its name: its padding, its gap and its arrow. */
private val MONTH_BUTTON = 60.dp
