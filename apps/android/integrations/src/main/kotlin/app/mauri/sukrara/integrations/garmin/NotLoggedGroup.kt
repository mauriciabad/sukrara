// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.model.AmountText
import app.mauri.sukrara.designsystem.rows.ActionRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.SectionButton
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.integrations.ui.since
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/** *4.5u rapid insulin*, as the phone's own confirmation of a treatment writes it. */
fun NotLogged.words(context: Context): String {
    val amount = a.toDoubleOrNull() ?: 0.0
    val locale = context.resources.configuration.locales[0]
    return when (k) {
        "carbs" -> context.getString(R.string.in_garmin_late_carbs, AmountText.grams(amount) + "g")
        "long" -> context.getString(R.string.in_garmin_late_long, AmountText.units(amount, locale))
        else -> context.getString(R.string.in_garmin_late_rapid, AmountText.units(amount, locale))
    }
}

/** The notification's line of [all]: the newest few with their times, *4.5u rapid insulin, 20:41 · 30g carbs, 19:10 · …*. */
fun notLoggedText(
    context: Context,
    all: List<NotLogged>,
    now: Instant,
): String {
    val shown =
        all.take(NOTICE_ENTRIES).map { e ->
            val today = now.epochSecond - e.t < NOTICE_CLOCK_S
            "${e.words(context)}, ${if (today) ClockText.time(e.t) else ClockText.dayTime(e.t)}"
        }
    return (shown + listOfNotNull("…".takeIf { all.size > shown.size })).joinToString(" · ")
}

private const val NOTICE_ENTRIES = 4

/** Further back than this a clock time alone could be yesterday's or today's. */
private const val NOTICE_CLOCK_S = 12 * 3600L

/**
 * *Not logged from your watch*, on the page of each make of watch while there is any ([NotLoggedList]): what a watch sent too late
 * (from before this phone could take it, or after a day), newest first. The watch has let it go, so this is where it is seen: a tap
 * logs it, after a question that shows it whole, as it may have been logged on the phone meanwhile, and one more where a pen logged
 * the same insulin near it ([NotLoggedUi.byPen]); one of over a day ago can only be read. *Remove all* lets them go, after a question
 * too, as nothing brings them back. The notification of the same name opens the page of the watch it came from.
 */
@Composable
internal fun NotLoggedGroup(
    ui: NotLoggedUi,
    now: Instant,
    actions: NotLoggedActions,
) {
    val all = ui.all
    if (all.isEmpty()) return
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf(false) }
    SettingsGroup(title = stringResource(R.string.in_garmin_late_group)) {
        for (e in all) {
            val at = since(Instant.ofEpochSecond(e.t), now)
            if (e.loggable(now)) {
                ActionRow(e.words(context), { asked = e.id }, summary = at, onClickLabel = stringResource(R.string.in_garmin_late_log))
            } else {
                InfoRow(e.words(context), summary = stringResource(R.string.in_garmin_late_old, at))
            }
        }
    }
    FooterText(stringResource(R.string.in_garmin_late_footer))
    SectionButton(DsR.drawable.ds_ic_close, stringResource(R.string.in_garmin_late_remove), { removing = true })
    if (removing) {
        // nothing brings them back: the watch let them go too
        Question(
            stringResource(R.string.in_garmin_late_remove_ask),
            stringResource(R.string.in_garmin_late_remove_text),
            stringResource(R.string.in_garmin_late_remove),
            {
                removing = false
                actions.removeAll()
            },
            { removing = false },
        )
    }
    all.firstOrNull { it.id == asked }?.let { e ->
        Question(
            stringResource(R.string.in_garmin_late_ask, e.words(context)),
            stringResource(R.string.in_garmin_late_ask_text, since(Instant.ofEpochSecond(e.t), now)),
            stringResource(R.string.in_garmin_late_log),
            {
                asked = null
                actions.log(e)
            },
            { asked = null },
        )
    }
    ui.byPen?.let { PenQuestion(it, actions.logAnyway, actions.leaveToPen) }
}

/** *Already logged by your pen?*, as Add treatment asks it: the same insulin of a pen is in the log near the one to log. */
@Composable
private fun PenQuestion(
    p: LoggedByPen,
    logAnyway: (NotLogged) -> Unit,
    cancel: () -> Unit,
) {
    val units = AmountText.units(p.pen.units, LocalConfiguration.current.locales[0])
    Question(
        stringResource(R.string.in_garmin_late_pen),
        stringResource(R.string.in_garmin_late_pen_text, units, ClockText.time(p.pen.at)),
        stringResource(R.string.in_garmin_late_pen_log),
        { logAnyway(p.entry) },
        cancel,
    )
}

@Composable
private fun Question(
    title: String,
    text: String,
    action: String,
    act: () -> Unit,
    cancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(act) { Text(action) } },
        dismissButton = { TextButton(cancel) { Text(stringResource(DsR.string.ds_cancel)) } },
    )
}
