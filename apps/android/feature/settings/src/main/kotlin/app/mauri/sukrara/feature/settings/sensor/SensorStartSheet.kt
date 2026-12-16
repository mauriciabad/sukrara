// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sensor

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.form.Moment
import app.mauri.sukrara.designsystem.form.MomentPicker
import app.mauri.sukrara.designsystem.form.ResultLine
import app.mauri.sukrara.designsystem.form.ResultText
import app.mauri.sukrara.designsystem.form.greyed
import app.mauri.sukrara.designsystem.form.rememberMomentState
import app.mauri.sukrara.designsystem.looks.drawable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.LookImage
import app.mauri.sukrara.designsystem.sheet.FormSheet
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.graph.ClockText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * When a sensor started, as its sheet picks it (docs/44 decision 10). Only days on which a sensor started then could still
 * be running are offered ([earliest]); [check] says whether the picked moment gives a sensor that has already ended, or is
 * a start (with its end).
 */
object StartPick {
    sealed interface Check {
        data class Ended(val end: Instant) : Check

        data class Ok(val start: Instant, val end: Instant) : Check
    }

    /** The first day on which a sensor of [wearMin] minutes can have started that still runs at [now]. */
    fun earliest(
        now: Instant,
        zone: ZoneId,
        wearMin: Int,
    ): LocalDate = now.minusSeconds(wearMin * 60L).atZone(zone).toLocalDate()

    fun check(
        start: Instant,
        now: Instant,
        wearMin: Int,
    ): Check {
        val end = start.plusSeconds(wearMin * 60L)
        return if (end.isAfter(now)) Check.Ok(start, end) else Check.Ended(end)
    }
}

/**
 * *Log sensor start*, or *Edit sensor start* for the one the person set ([current]; #315): *Now* or a day and a time, and
 * when the sensor ends then. A start that gives a sensor that has ended already can't be saved (it would keep *No data*
 * quiet). *Save* on *Now* is [clock]'s time at the tap. [worn]: the sensor it is about, its drawing and name.
 */
@Composable
internal fun SensorStartSheet(
    worn: WornSensor,
    current: Instant?,
    wearMin: Int,
    now: Instant,
    zone: ZoneId,
    onClose: () -> Unit,
    onDelete: (() -> Unit)?,
    clock: () -> Instant = Instant::now,
    onSave: (Instant) -> Unit,
) {
    val res = LocalContext.current.resources
    val moment = rememberMomentState(current?.let { Moment.of(it, zone) } ?: Moment.Now)
    val check = moment.instant(now, zone)?.let { StartPick.check(it, now, wearMin) }
    val ended =
        (check as? StartPick.Check.Ended)?.let {
            stringResource(R.string.st_sensor_start_ended, dateText(it.end, zone, LocalConfiguration.current.locales[0]))
        }
    FormSheet(
        title = stringResource(if (current == null) R.string.st_sensor_start_log else R.string.st_sensor_start_edit),
        onSave = { (check as? StartPick.Check.Ok)?.let { onSave(if (moment.moment == Moment.Now) clock() else it.start) } },
        onClose = onClose,
        confirmGreyed = moment.greyed(now, zone) ?: ended?.let(::Greyed),
        onDelete = onDelete,
        deleteLabel = stringResource(R.string.st_sensor_start_delete),
    ) {
        MomentPicker(
            moment,
            now,
            ClockText.hour24,
            zone = zone,
            earliest = StartPick.earliest(now, zone, wearMin),
            error = ended,
            edge = 24.dp,
        )
        // the calendar takes the room of what follows until a day is picked
        if (!moment.calendar) {
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("start-sensor"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LookImage(worn.look.drawable, 64.dp)
                Text(worn.name ?: stringResource(R.string.st_sensor_yours), style = MaterialTheme.typography.titleMedium)
            }
            ResultLine(
                (check as? StartPick.Check.Ok)?.let {
                    ResultText.ends(res, it.end, ClockText.time(it.end.epochSecond, zone = zone), now, zone)
                },
            )
        }
    }
}

/** A date in the phone's order (*3 Nov*). */
private fun dateText(
    t: Instant,
    zone: ZoneId,
    locale: Locale,
): String = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMM"), locale).format(t.atZone(zone))
