// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.designsystem.form.Moment
import app.mauri.sukrara.designsystem.form.MomentPicker
import app.mauri.sukrara.designsystem.form.ResultLine
import app.mauri.sukrara.designsystem.form.ResultText
import app.mauri.sukrara.designsystem.form.SetCard
import app.mauri.sukrara.designsystem.form.SetCards
import app.mauri.sukrara.designsystem.form.rememberMomentState
import app.mauri.sukrara.designsystem.sheet.FormSheet
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.SetText
import app.mauri.sukrara.graph.setPainter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * *Log set change*, or *Edit set change* for an [entry] (#315): when it went in (*Now* until another day or time is
 * picked), which of her sets, and the day the next change is due. [refill] = a new reservoir she hasn't said anything
 * about: a new change opens on its time, as both usually go in together. *Save* gives the time picked, null = now, so
 * *now* is the moment of the tap. The same set keeps the days it was logged with. [onAdd]: the + after the sets (*Add
 * infusion set*), null where her list isn't (a follower's phone).
 */
@Composable
internal fun SetChangeSheet(
    entry: Treatment?,
    choice: SetChoice,
    refill: Instant?,
    now: Instant,
    zone: ZoneId,
    dayStartMin: Int,
    onSave: (Instant?, String?) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    onAdd: (() -> Unit)? = null,
) {
    val res = LocalContext.current.resources
    val moment = rememberMomentState((entry?.at ?: refill)?.let { Moment.of(it, zone) } ?: Moment.Now, key = entry?.id)
    // the one she tapped; until then the next one, also when the first set is added while this is open
    var picked by rememberSaveable(entry?.id) { mutableStateOf<String?>(null) }
    val type = picked ?: if (entry == null) choice.next else entry.site?.type

    fun days(t: String?): Int? = if (entry != null && t == entry.site?.type) entry.site?.days else choice.days(t)
    val at = moment.instant(now, zone)
    FormSheet(
        title = stringResource(if (entry == null) R.string.st_set_log_set else R.string.st_set_edit_set),
        onSave = { onSave(at.takeIf { moment.moment != Moment.Now }, type) },
        onClose = onClose,
        // a calendar opened from *Now* waits for its day: saving would mean now
        canSave = at != null && !(moment.calendar && moment.moment == Moment.Now),
        onDelete = onDelete.takeIf { entry != null },
        deleteLabel = stringResource(R.string.st_set_delete_set),
    ) {
        MomentPicker(moment, now, ClockText.hour24, zone = zone, edge = EDGE)
        // the calendar takes the room of what follows until a day is picked
        if (!moment.calendar) {
            // the set it was logged with stays a choice after she stopped using it
            val types = listOfNotNull(entry?.site?.type).filter { it !in choice.types } + choice.types
            SetCards(
                types.map { SetCard(it, setPainter(it, choice.sets), SetText.name(res, it, choice.sets), days(it)) },
                chosen = type,
                onChoose = { picked = it },
                onAdd = onAdd,
                edge = EDGE,
            )
            val life = days(type)
            ResultLine(
                if (at == null || life == null) {
                    null
                } else {
                    ResultText.nextChange(res, LocalDate.ofEpochDay(PumpDays.due(at.epochSecond, life, dayStartMin, zone)))
                },
            )
        }
    }
}

/** THE sheet's side margin, which the calendar and the cards may use. */
private val EDGE = 24.dp
