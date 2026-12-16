// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.pump

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.CareLevel
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.RefillFirst
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.model.pump.SetNew
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.core.model.pump.SetReminderPlan
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.form.DayWords
import app.mauri.sukrara.designsystem.form.ResultText
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.CheckboxRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SectionButton
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsScaffoldPage
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.showUndo
import app.mauri.sukrara.designsystem.rows.undoMillis
import app.mauri.sukrara.feature.home.R
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.PumpPartBadge
import app.mauri.sukrara.graph.PumpPartLine
import app.mauri.sukrara.graph.SetText
import app.mauri.sukrara.graph.TreatmentKindMark
import app.mauri.sukrara.graph.TreatmentMarks
import app.mauri.sukrara.graph.pumpLevelColor
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import kotlin.math.abs
import app.mauri.sukrara.core.designsystem.R as DsR

/** What the Pump page can ask for. */
data class PumpCallbacks(
    val onBack: () -> Unit = {},
    /** The set change's sheet: a new one (null) or the entry it corrects, its time (null = now) and its set. */
    val onSave: (Treatment?, Instant?, String?) -> Unit = { _, _, _ -> },
    val onDelete: (Treatment) -> Unit = {},
    val onUndo: () -> Unit = {},
    /** What was just done ran out (*Undo* and *Change* gone, as the app's other *Undo*s go). */
    val onDoneGone: () -> Unit = {},
    val onConfig: (SetConfig) -> Unit = {},
    val onReminders: (SetReminderConfig) -> Unit = {},
    /** The reservoir prompt's answer: *Yes, now* (true) or *No, only insulin*. */
    val onRefill: (Boolean) -> Unit = {},
    /** Settings › Pump (the source, active insulin, the badges); null = not on this build yet. */
    val onSettings: (() -> Unit)? = null,
    /** The set-and-sensor hint's close, for that day (epoch day). */
    val onCloseSameDay: (Long) -> Unit = {},
)

/**
 * The Pump page (docs/50 "Badges and parts"; S3): opened by a tap on the card's shape or its parts' badges (and the
 * card's TalkBack action). Where the data comes from and what active insulin counts; the set with its days, *Log change*
 * (the sheet [SetChangeSheet]) and *Last change* (the same sheet, to correct or delete it; every one has its *Undo*, [done]);
 * the other parts as the card's badges say them; *Sets I use*, *A new set is*; a link to Settings › Pump.
 */
@Composable
fun PumpPage(
    state: PumpPageState,
    done: SetDone?,
    callbacks: PumpCallbacks,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val res = LocalContext.current.resources
    val words = remember(res) { CardWords.of(res) }
    val nowS = state.now.epochSecond
    val sites = remember(state.treatments) { PumpCard.siteEntries(state.treatments) }
    val site = remember(state.pump, nowS, state.params, sites) { PumpCard.site(state.pump, nowS, state.params, sites) }
    val parts =
        remember(state.pump, nowS, state.params, state.treatments) {
            PumpCard.forCard(state.pump, nowS, state.treatments, state.params)?.parts.orEmpty()
        }
    val lines = remember(parts, words) { PumpPartLine.of(parts, words).filter { it.kind != PartKind.Site } }
    val snackbar = remember { SnackbarHostState() }
    val deleted = stringResource(R.string.pump_set_deleted)
    val failed = stringResource(R.string.pump_set_not_saved)
    val undo = stringResource(R.string.pump_undo)
    LaunchedEffect(done) {
        when (done) {
            is SetDone.Deleted -> {
                if (snackbar.showUndo(deleted, undo)) callbacks.onUndo() else callbacks.onDoneGone()
            }

            SetDone.Failed -> {
                snackbar.showSnackbar(failed, withDismissAction = true, duration = SnackbarDuration.Long)
                callbacks.onDoneGone()
            }

            else -> {
                Unit
            }
        }
    }
    SettingsScaffoldPage(stringResource(R.string.home_pump_open), callbacks.onBack, modifier, snackbar = snackbar) {
        FooterText(sourceLine(state, words), Modifier.testTag("pump-source"))
        Reveal(state.clockOff != null) { state.clockOff?.let { ClockLine(it, words) } }
        SetGroup(state, site, done, callbacks, zone)
        state.reminders?.let { RemindersGroup(it, state, site, callbacks.onReminders, zone, snackbar) }
        if (lines.isNotEmpty()) {
            SettingsGroup(title = stringResource(R.string.pump_parts)) {
                for (l in lines) {
                    CardRow {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = l.spoken },
                        ) {
                            PumpPartBadge(l, height = 22.dp)
                            Text(
                                l.spoken,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 16.dp).weight(1f),
                            )
                        }
                    }
                }
            }
        }
        SetsGroup(state, callbacks)
        callbacks.onSettings?.let { open ->
            SettingsGroup {
                NavigationRow(stringResource(R.string.pump_settings), open, icon = DsR.drawable.ds_ic_settings)
            }
        }
    }
}

/** "From the test pump · counts boluses only · 2m ago"; no pump attached: what still works. */
@Composable
private fun sourceLine(
    state: PumpPageState,
    words: CardWords,
): String {
    val src = state.pump.source ?: return stringResource(R.string.pump_no_source)
    // one name per source, the same as the Mac's Pump page (PumpPageText.source); an unknown source its id
    val name =
        when (src.id) {
            "synthetic" -> {
                stringResource(R.string.pump_source_test)
            }

            "minimed" -> {
                stringResource(R.string.pump_source_carelink)
            }

            AapsSystem.ID -> {
                stringResource(R.string.pump_source_aaps)
            }

            "medtrum" -> {
                stringResource(R.string.pump_source_easyview)
            }

            "sukrara" -> {
                stringResource(R.string.pump_source_sukrara)
            }

            "tidepool" -> {
                stringResource(R.string.pump_source_tidepool)
            }

            "tandem-source" -> {
                stringResource(R.string.pump_source_tandem)
            }

            else -> {
                if (src.id == "nightscout" ||
                    src.id.startsWith("nightscout:")
                ) {
                    stringResource(R.string.pump_source_nightscout)
                } else {
                    src.id
                }
            }
        }
    val counts =
        when (
            state.pump.status
                ?.iob
                ?.counts
        ) {
            IobCounts.Bolus -> stringResource(R.string.pump_counts_bolus)
            IobCounts.Net -> stringResource(R.string.pump_counts_net)
            IobCounts.Delivered -> stringResource(R.string.pump_counts_delivered)
            null -> null
        }
    val age =
        state.pump.status
            ?.t
            ?.let { state.now.epochSecond - it }
            ?.let {
                if (it < 60) {
                    stringResource(R.string.pump_just_now)
                } else {
                    stringResource(R.string.pump_ago, TreatmentMarks.duration(it, words))
                }
            }
    return listOfNotNull(stringResource(R.string.pump_from, name), counts, age).joinToString(" · ")
}

@Composable
private fun SetGroup(
    state: PumpPageState,
    site: PumpPart?,
    done: SetDone?,
    callbacks: PumpCallbacks,
    zone: ZoneId,
) {
    val res = LocalContext.current.resources
    val pod = site?.look == SiteLook.Pod
    // the sheet: null = closed, NEW = a new change, else the id of the one it corrects
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    val choice = state.choice
    // the log's newest change is the set she wears, the pump's own report of it at most some hours apart
    val last = state.editable?.takeIf { e -> site != null && abs(e.at.epochSecond - site.start) <= PumpSets.SAME_CHANGE_S }
    SettingsGroup(title = stringResource(if (pod) R.string.pump_pod else R.string.pump_set)) {
        CardRow {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TreatmentKindMark("site", size = 20.dp)
                val days = site?.lifeDays?.let { PumpDays.left(site.start, it, state.now.epochSecond, state.params.dayStartMin, zone) }
                Text(
                    site?.let { listOfNotNull(SetText.name(res, it.type), days?.let { d -> daysText(d) }).joinToString(" · ") }
                        ?: stringResource(R.string.pump_set_none),
                    style = MaterialTheme.typography.titleMedium,
                    // as the card's badge colours it: due today the warning, late the error
                    color =
                        pumpLevelColor(
                            when {
                                days == null || days > 0 -> CareLevel.Ok
                                days == 0 -> CareLevel.Warning
                                else -> CareLevel.Error
                            },
                        ) ?: MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 12.dp).weight(1f).testTag("pump-set-days"),
                )
            }
            // docs/54 L3: the set and the sensor due the same day, a silent hint she can close (her own phone's)
            val both =
                PumpDays
                    .sameDay(
                        site?.start,
                        site?.lifeDays,
                        state.sensorEnd?.epochSecond,
                        state.now.epochSecond,
                        state.params.dayStartMin,
                        zone,
                    )?.takeIf { it != state.sameDayClosed && state.reminders != null }
            Reveal(both != null) {
                both?.let { SameDayHint(it, state, zone, callbacks.onCloseSameDay) }
            }
            val refill = state.pendingRefill?.takeIf { state.now.epochSecond - it < PumpSets.ASK_WITHIN_S }
            if (refill != null && choice != null) {
                RefillQuestion(refill, state, site, zone, callbacks.onRefill)
            }
            if (choice != null) {
                Button(
                    onClick = { sheet = NEW },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .heightIn(min = 56.dp)
                            .testTag("pump-log-change"),
                ) { Text(stringResource(R.string.pump_log_change)) }
            }
            // what was logged or corrected, with *Change* and *Undo*: it goes after the app's Undo time, as a snackbar's
            // Undo does; not while the sheet is open
            val entry = (done as? SetDone.Logged)?.entry ?: (done as? SetDone.Edited)?.entry
            val undoMs = undoMillis()
            LaunchedEffect(entry, sheet) {
                if (entry != null && sheet == null) {
                    delay(undoMs)
                    callbacks.onDoneGone()
                }
            }
            Reveal(entry != null) {
                entry?.let { Confirmation(it, choice, state.now, zone, onChange = { sheet = it.id }, onUndo = callbacks.onUndo) }
            }
        }
        if (site != null) LastChangeRow(site, state.now, zone, edit = last?.let { { sheet = it.id } })
    }
    val open = sheet ?: return
    // the entry as it was when the sheet opened: it is still there while the sheet of a deleted one slides away
    val held = remember(open) { arrayOfNulls<Treatment>(1) }
    val entry =
        held[0] ?: listOfNotNull((done as? SetDone.Logged)?.entry, (done as? SetDone.Edited)?.entry, last)
            .firstOrNull { it.id == open }
            ?.also { held[0] = it }
    if (open != NEW && entry == null) return
    SetChangeSheet(
        entry = entry,
        choice = choice ?: SetChoice(emptyList(), PumpSets.OWN, state.params.sets.ownDays),
        refill =
            state.pendingRefill
                ?.let(
                    Instant::ofEpochSecond,
                )?.takeIf { state.now.epochSecond - it.epochSecond < PumpSets.ASK_WITHIN_S },
        now = state.now,
        zone = zone,
        dayStartMin = state.params.dayStartMin,
        onSave = { at, type -> callbacks.onSave(entry, at, type) },
        onDelete = { entry?.let(callbacks.onDelete) },
        onClose = { sheet = null },
    )
}

/** *Last change*: when the set went in, and who says so; a tap corrects it where this phone may ([edit]). */
@Composable
private fun LastChangeRow(
    site: PumpPart,
    now: Instant,
    zone: ZoneId,
    edit: (() -> Unit)?,
) {
    val res = LocalContext.current.resources
    val time = DayWords.time(res, Instant.ofEpochSecond(site.start), ClockText.time(site.start, zone = zone), now, zone, alone = true)
    val by = if (site.by == PartBy.Pump) stringResource(R.string.pump_set_by_pump) else null
    val summary = listOfNotNull(time, by).joinToString(" · ")
    val title = stringResource(R.string.pump_last_change)
    if (edit != null) {
        NavigationRow(title, edit, Modifier.testTag("pump-last-change"), summary = summary, icon = DsR.drawable.ds_ic_edit_calendar)
    } else {
        InfoRow(title, Modifier.testTag("pump-last-change"), summary = summary, icon = DsR.drawable.ds_ic_calendar_month)
    }
}

/** "Set changed 20:14 · Extended, 7 days" (another day: "Set changed Mon 14 Dec, 20:14 · …"), *Change*, *Undo*. */
@Composable
private fun Confirmation(
    entry: Treatment,
    choice: SetChoice?,
    now: Instant,
    zone: ZoneId,
    onChange: () -> Unit,
    onUndo: () -> Unit,
) {
    val res = LocalContext.current.resources
    val haptics = rememberHaptics()
    val clock = ClockText.time(entry.at.epochSecond, zone = zone)
    val today = entry.at.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate()
    val time = if (today) clock else DayWords.time(res, entry.at, clock, now, zone)
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("pump-logged")) {
        Text(
            stringResource(R.string.pump_logged, time, SetText.named(res, entry.site?.type, entry.site?.days, choice?.ownDays ?: 3)),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row {
            TextButton(onClick = onChange, modifier = Modifier.testTag("pump-change")) { Text(stringResource(R.string.pump_change)) }
            TextButton(
                onClick = {
                    haptics.tick()
                    onUndo()
                },
                modifier = Modifier.testTag("pump-undo"),
            ) { Text(stringResource(R.string.pump_undo)) }
        }
    }
}

/** The set change's sheet for a new change ([SetGroup]'s `sheet`; else an entry's id). */
private const val NEW = "new"

/** The new-time-zone prompt's state: "Your pump's clock is 6h behind this phone's: set its time to the phone's". */
@Composable
private fun ClockLine(
    apartS: Long,
    words: CardWords,
) {
    val apart = TreatmentMarks.duration(abs(apartS), words)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("pump-clock"),
    ) {
        Icon(
            painterResource(DsR.drawable.ds_ic_schedule),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Text(
            stringResource(if (apartS > 0) R.string.pump_page_clock_behind else R.string.pump_page_clock_ahead, apart),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp).weight(1f),
        )
    }
}

/** "Both due Thursday: change them together?" (today, tomorrow, the weekday), with a close. */
@Composable
private fun SameDayHint(
    day: Long,
    state: PumpPageState,
    zone: ZoneId,
    onClose: (Long) -> Unit,
) {
    val haptics = rememberHaptics()
    val today = PumpDays.dayOf(state.now.epochSecond, state.params.dayStartMin, zone)
    val locale = LocalConfiguration.current.locales[0]
    val text =
        when (day - today) {
            0L -> stringResource(R.string.pump_same_day_today)
            1L -> stringResource(R.string.pump_same_day_tomorrow)
            else -> stringResource(R.string.pump_same_day, LocalDate.ofEpochDay(day).dayOfWeek.getDisplayName(TextStyle.FULL, locale))
        }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("pump-same-day"),
    ) {
        Icon(
            painterResource(DsR.drawable.ds_ic_calendar_month),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp).weight(1f),
        )
        IconButton(
            onClick = {
                haptics.tick()
                onClose(day)
            },
        ) {
            Icon(painterResource(DsR.drawable.ds_ic_close), contentDescription = stringResource(R.string.pump_close))
        }
    }
}

@Composable
private fun daysText(d: Int): String =
    when {
        d > 0 -> pluralStringResource(R.plurals.pump_days_left, d, d)
        d == 0 -> stringResource(R.string.pump_due_today)
        else -> pluralStringResource(R.plurals.pump_days_late, -d, -d)
    }

/**
 * *Sets I use* (the maker's types, then her own with its length) and, with two or more, *A new set is*: the same as
 * last time or always the default (each type a choice of default).
 */
@Composable
private fun SetsGroup(
    state: PumpPageState,
    callbacks: PumpCallbacks,
) {
    val res = LocalContext.current.resources
    val config = state.params.sets
    val model = state.pump.status?.model ?: state.pump.source?.model
    val mine = PumpSets.mine(config.chosen, model)
    var ownDialog by rememberSaveable { mutableStateOf(false) }
    SettingsGroup(title = stringResource(R.string.pump_sets_title)) {
        for (t in PumpSets.offered(model)) {
            val days = PumpSets.days(t, config.ownDays) ?: config.ownDays
            CheckboxRow(
                SetText.name(res, t),
                checked = t in mine,
                onCheckedChange = { on ->
                    val next = if (on) mine + t else mine - t
                    // at least one type: the last one stays ticked
                    if (next.isNotEmpty()) callbacks.onConfig(config.copy(chosen = next))
                },
                summary = pluralStringResource(R.plurals.pump_days, days, days),
            )
        }
        if (PumpSets.OWN in mine) {
            NavigationRow(
                stringResource(R.string.pump_own_days),
                { ownDialog = true },
                summary = pluralStringResource(R.plurals.pump_days, config.ownDays, config.ownDays),
            )
        }
    }
    if (mine.size > 1) {
        SettingsGroup(title = stringResource(R.string.pump_new_is)) {
            RadioRow(
                stringResource(R.string.pump_new_last),
                selected = config.rule == SetNew.Last,
                onSelect = { callbacks.onConfig(config.copy(rule = SetNew.Last)) },
            )
            RadioRow(
                stringResource(R.string.pump_new_default),
                selected = config.rule == SetNew.Default,
                onSelect = { callbacks.onConfig(config.copy(rule = SetNew.Default)) },
            )
        }
        val default = config.default.takeIf { it in mine } ?: mine.first()
        SettingsGroup(title = stringResource(R.string.pump_default)) {
            for (t in mine) {
                RadioRow(SetText.name(res, t), selected = t == default, onSelect = { callbacks.onConfig(config.copy(default = t)) })
            }
        }
    }
    if (ownDialog) {
        NumberDialog(
            title = stringResource(R.string.pump_own_days),
            input = NumberInput(SettingsSpec.SET_DAYS),
            selected = config.ownDays.toDouble(),
            label = { res.getQuantityString(R.plurals.pump_days, it.toInt(), it.toInt()) },
            onClose = { ownDialog = false },
        ) { callbacks.onConfig(config.copy(ownDays = it.toInt())) }
    }
}

/**
 * The reservoir prompt on the page (the way without the notification): *New reservoir at 20:14: did you change the set
 * too?* with *Yes, now* and *No, only insulin*, the likelier first ([PumpSets.first]).
 */
@Composable
private fun RefillQuestion(
    refill: Long,
    state: PumpPageState,
    site: PumpPart?,
    zone: ZoneId,
    onAnswer: (Boolean) -> Unit,
) {
    val haptics = rememberHaptics()
    val left = site?.lifeDays?.let { PumpDays.left(site.start, it, state.now.epochSecond, state.params.dayStartMin, zone) }
    val siteFirst = PumpSets.first(site?.lifeDays, left) == RefillFirst.Site
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("pump-refill")) {
        Text(
            stringResource(R.string.pump_refill, ClockText.time(refill)),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val yes: @Composable () -> Unit = {
                TextButton(onClick = {
                    haptics.confirm()
                    onAnswer(true)
                }, modifier = Modifier.testTag("pump-refill-yes")) { Text(stringResource(R.string.pump_refill_yes)) }
            }
            val no: @Composable () -> Unit = {
                TextButton(onClick = {
                    haptics.tick()
                    onAnswer(false)
                }, modifier = Modifier.testTag("pump-refill-no")) { Text(stringResource(R.string.pump_refill_no)) }
            }
            if (siteFirst) {
                yes()
                no()
            } else {
                no()
                yes()
            }
        }
    }
}

/** "On the due day" / "1 day before". */
@Composable
internal fun reminderDay(d: Int): String =
    if (d == 0) stringResource(R.string.pump_reminder_due_day) else pluralStringResource(R.plurals.pump_reminder_days_before, d, d)

/**
 * The set's reminders (the sensor's reminder list reused): the switch with the next one, the rows (a row opens its
 * sheet), *+ Reminder* under the list up to six, and *Every day until it's changed*.
 */
@Composable
private fun RemindersGroup(
    config: SetReminderConfig,
    state: PumpPageState,
    site: PumpPart?,
    onChange: (SetReminderConfig) -> Unit,
    zone: ZoneId,
    snackbar: SnackbarHostState,
) {
    // null = closed; -1 = a new reminder
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    val res = LocalContext.current.resources
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(config)
    val next =
        site?.lifeDays?.let { life ->
            SetReminderPlan
                .slots(site.start, life, config, state.params.dayStartMin, zone, state.now.epochSecond, state.reminded)
                .firstOrNull { it > state.now.epochSecond }
        }
    SettingsGroup(title = stringResource(R.string.pump_reminders)) {
        SwitchRow(
            stringResource(R.string.pump_reminders_on),
            config.on,
            { onChange(config.copy(on = it)) },
            summary =
                next?.let {
                    ResultText.next(res, Instant.ofEpochSecond(it), ClockText.time(it, zone = zone), state.now, zone).text
                },
            icon = DsR.drawable.ds_ic_notifications,
            modifier = Modifier.testTag("pump-reminders-on"),
        )
        if (config.on) {
            config.reminders.forEachIndexed { i, r ->
                ValueRow(reminderDay(r.daysBefore), ClockText.minuteOfDay(r.minuteOfDay), { editing = i })
            }
            SwitchRow(
                stringResource(R.string.pump_reminder_daily),
                config.daily,
                { onChange(config.copy(daily = it)) },
                summary =
                    stringResource(
                        R.string.pump_reminder_daily_summary,
                        ClockText.minuteOfDay(config.dailyMinute(state.params.dayStartMin)),
                    ),
                modifier = Modifier.testTag("pump-reminders-daily"),
            )
        }
    }
    if (config.on && config.reminders.size < SetReminderConfig.MAX) {
        SectionButton(
            DsR.drawable.ds_ic_add,
            stringResource(DsR.string.ds_reminder),
            { editing = -1 },
            spoken = stringResource(DsR.string.ds_reminder_add),
        )
    }
    val deleted = stringResource(DsR.string.ds_reminder_deleted)
    val undo = stringResource(R.string.pump_undo)
    editing?.let { i ->
        val r = config.reminders.getOrNull(i)
        SetReminderSheet(
            r,
            others = config.reminders.filterIndexed { j, _ -> j != i },
            now = state.now,
            zone = zone,
            at = { one -> site?.lifeDays?.let { SetReminderPlan.at(one, site.start, it, state.params.dayStartMin, zone) } },
            onSave = { new ->
                val list = if (r == null) config.reminders + new else config.reminders.mapIndexed { j, o -> if (j == i) new else o }
                onChange(config.copy(reminders = list).normalized())
            },
            onDelete = {
                onChange(config.copy(reminders = config.reminders.filterIndexed { j, _ -> j != i }))
                scope.launch {
                    if (r != null && snackbar.showUndo(deleted, undo)) onChange(now.copy(reminders = now.reminders + r).normalized())
                }
            },
            onClose = { editing = null },
        )
    }
}
