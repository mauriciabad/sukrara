// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.data.medtrum.EasyViewPumpMap
import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.RefillFirst
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.core.model.pump.SetReminderPlan
import app.mauri.sukrara.designsystem.form.DayWords
import app.mauri.sukrara.designsystem.form.ResultText
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SectionButton
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsHeader
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.WORN_LOOK
import app.mauri.sukrara.designsystem.rows.WORN_STATE
import app.mauri.sukrara.designsystem.rows.WornHeader
import app.mauri.sukrara.designsystem.rows.WornState
import app.mauri.sukrara.designsystem.rows.greyedBySwitch
import app.mauri.sukrara.designsystem.rows.greyedReadOnly
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.showUndo
import app.mauri.sukrara.designsystem.rows.undoMillis
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SeeAlso
import app.mauri.sukrara.feature.settings.SeeAlsoLink
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.graph.PartRow
import app.mauri.sukrara.feature.settings.pump.ChoosePumpRow
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.GraphPart
import app.mauri.sukrara.graph.PartShow
import app.mauri.sukrara.graph.SetText
import app.mauri.sukrara.graph.pumpLevelColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import kotlin.math.abs
import app.mauri.sukrara.core.designsystem.R as DsR

/** What the Infusion set page can ask for. */
data class InfusionSetActions(
    /** The set change's sheet: a new one (null) or the entry it corrects, its time (null = now) and its set. */
    val save: (Treatment?, Instant?, String?) -> Unit = { _, _, _ -> },
    val delete: (Treatment) -> Unit = {},
    val undo: () -> Unit = {},
    /** What was just done ran out (*Undo* and *Change* gone, as the app's other *Undo*s go). */
    val doneGone: () -> Unit = {},
    val autoSet: (Boolean) -> Unit = {},
    val reminders: (SetReminderConfig) -> Unit = {},
    /** The reservoir prompt's answer: *Yes, now* (true) or *No, only insulin*. */
    val refill: (Boolean, Long) -> Unit = { _, _ -> },
    /** The set-and-sensor hint's close, for that day (epoch day). */
    val closeSameDay: (Long) -> Unit = {},
    /** The set's time left beside the graph, in the app ([InfusionSetContent]'s `time`), and its page. */
    val setTime: (Boolean) -> Unit = {},
    val openTime: () -> Unit = {},
    val openMySets: () -> Unit = {},
    val openAddSet: () -> Unit = {},
    val openPump: () -> Unit = {},
    val openChoosePump: () -> Unit = {},
    val openSensorEnd: () -> Unit = {},
)

/**
 * Why a part of the page is greyed (docs/SETTINGS.md §2), each in one value: the pump the whole page needs, what only the
 * wearer's phone has, and what the reminders need besides.
 */
private class Why(
    /** No pump: everything but *See also*; the first row is the way out, so nothing else writes it. */
    val pump: Greyed?,
    /** This phone follows someone: their sets and reminders are on their phone. */
    val theirs: Greyed?,
    /** *Log change*. */
    val log: Greyed?,
    /** The reminders. */
    val reminders: Greyed?,
)

@Composable
private fun whyGreyed(ui: InfusionSetUi): Why {
    val pump = greyedUnless(ui.hasPump, stringResource(R.string.st_set_needs_pump))
    val theirs = greyedReadOnly(!ui.wearer)
    val log = greyedUnless(ui.canLog, stringResource(R.string.st_set_only_they_add))
    val hasSet = !ui.choice?.sets.isNullOrEmpty() || ui.worn?.lifeDays != null
    return Why(pump, theirs, log, theirs ?: greyedUnless(hasSet, stringResource(R.string.st_set_needs_set)))
}

/**
 * Settings › Infusion set (#315): the set she wears with its days, *Log change* (the sheet [SetChangeSheet]) and *Last
 * change* (the same sheet, to correct or delete it; every one has its *Undo*, [done]); *My infusion sets*; the reminders;
 * its time left beside the graph ([time], the same row as Graph's).
 * Without a pump it is greyed below the way to one; following someone, what is on their phone is.
 */
@Composable
fun InfusionSetContent(
    ui: InfusionSetUi,
    done: SetDone?,
    actions: InfusionSetActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
    time: PartShow = PartShow(),
) {
    val grey = whyGreyed(ui)
    val snackbar = remember { SnackbarHostState() }
    val deleted = stringResource(R.string.st_set_deleted)
    val failed = stringResource(R.string.st_set_not_saved)
    val undo = stringResource(R.string.st_set_undo)
    LaunchedEffect(done) {
        when (done) {
            is SetDone.Deleted -> {
                if (snackbar.showUndo(deleted, undo)) actions.undo() else actions.doneGone()
            }

            SetDone.Failed -> {
                snackbar.showSnackbar(failed, withDismissAction = true, duration = SnackbarDuration.Long)
                actions.doneGone()
            }

            else -> {
                Unit
            }
        }
    }
    SettingsPage(stringResource(R.string.st_set_title), onBack, modifier, snackbar = snackbar) {
        if (grey.pump != null) {
            ChoosePumpRow(used = false, null, Instant.EPOCH, actions.openChoosePump, openSource = {})
        }
        GreyedBelow(grey.pump) {
            WornGroup(ui, grey, done, actions, zone)
            RemindersGroup(ui, grey, actions.reminders, zone, snackbar)
            SettingsGroup(title = stringResource(R.string.st_on_graph)) {
                PartRow(GraphPart.SET, time, actions.setTime, actions.openTime, onItsPage = true)
            }
        }
        SeeAlso(
            listOf(
                SeeAlsoLink(
                    stringResource(R.string.st_pump_title),
                    stringResource(R.string.st_set_see_pump),
                    Section.Pump,
                    actions.openPump,
                ),
                SeeAlsoLink(
                    stringResource(R.string.st_sensorend_title),
                    stringResource(R.string.st_set_see_sensor_end),
                    Section.SensorEnd,
                    actions.openSensorEnd,
                ),
            ),
        )
    }
}

@Composable
private fun WornGroup(
    ui: InfusionSetUi,
    grey: Why,
    done: SetDone?,
    actions: InfusionSetActions,
    zone: ZoneId,
) {
    val worn = ui.worn
    // the sheet: null = closed, NEW = a new change, else the id of the one it corrects
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    // the log's newest change is the set she wears, the pump's own report of it at most some hours apart
    val last = ui.editable?.takeIf { e -> worn != null && abs(e.at.epochSecond - worn.start) <= PumpSets.SAME_CHANGE_S }
    val noSets = ui.hasPump && ui.wearer && ui.choice?.sets.isNullOrEmpty() && worn?.lifeDays == null
    SettingsGroup {
        CardRow(Modifier.testTag("set-worn")) {
            if (noSets) {
                NoSetsYet(actions.openAddSet)
                Questions(ui, worn, grey, actions, zone) { sheet = NEW }
            } else {
                Worn(ui, worn.takeIf { grey.pump == null }, usable = grey.pump == null, zone)
                Questions(ui, worn, grey, actions, zone) { sheet = NEW }
                Greyable(grey.log, Modifier.padding(top = 12.dp)) { usable ->
                    Button(
                        onClick = { sheet = NEW },
                        enabled = usable,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("set-log-change"),
                    ) { Text(stringResource(R.string.st_set_log_change)) }
                }
                // without a pump the first row says it
                if (grey.pump == null && grey.log != null) Reason(grey.log.reason)
            }
            // what was logged or corrected, with *Change* and *Undo*: it goes after the app's Undo time, as a snackbar's
            // Undo does; not while the sheet is open
            val entry = (done as? SetDone.Logged)?.entry ?: (done as? SetDone.Edited)?.entry
            val undoMs = undoMillis()
            LaunchedEffect(entry, sheet) {
                if (entry != null && sheet == null) {
                    delay(undoMs)
                    actions.doneGone()
                }
            }
            Reveal(entry != null) {
                entry?.let { Confirmation(it, ui, zone, onChange = { sheet = it.id }, onUndo = actions.undo) }
            }
        }
        if (worn != null && grey.pump == null) LastChangeRow(worn, ui.now, zone, edit = last?.let { { sheet = it.id } })
        if (!noSets) MySetsRow(ui, grey.theirs, actions.openMySets)
        val only = ui.mine.singleOrNull()
        val reason =
            when {
                ui.mine.isEmpty() -> R.string.st_set_needs_set
                only == null -> R.string.st_set_auto_needs_one
                only.id == EasyViewPumpMap.PATCH_TYPE || MySetsSetting.miniMed(only) -> null
                else -> R.string.st_set_auto_unsupported
            }
        SwitchRow(
            stringResource(R.string.st_set_auto),
            ui.autoSet,
            actions.autoSet,
            Modifier.testTag("set-auto"),
            summary = stringResource(R.string.st_set_auto_summary),
            greyed = grey.theirs ?: reason?.let { greyedUnless(false, stringResource(it)) },
        )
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
        choice = ui.choice ?: SetChoice(emptyList(), null),
        refill = ui.pendingRefill?.takeIf { ui.now.epochSecond - it < PumpSets.ASK_WITHIN_S }?.let(Instant::ofEpochSecond),
        now = ui.now,
        zone = zone,
        dayStartMin = ui.params.dayStartMin,
        onSave = { at, type -> actions.save(entry, at, type) },
        onDelete = { entry?.let(actions.delete) },
        onClose = { sheet = null },
        // the sheet is still open when she comes back with the new set
        onAdd = actions.openAddSet.takeIf { ui.wearer },
    )
}

/** The set change's sheet for a new change ([WornGroup]'s `sheet`; else an entry's id). */
private const val NEW = "new"

/**
 * The set she wears, as Sensor's and Insulin pump's tops: its picture and its name, *5 days left* with the icon and the
 * colour the card's time left has, *Change it on Mon 21 Dec*; not [usable] (no pump): what would be here, greyed.
 */
@Composable
internal fun Worn(
    ui: InfusionSetUi,
    worn: PumpPart?,
    usable: Boolean,
    zone: ZoneId,
) {
    val res = LocalContext.current.resources
    val locale = LocalConfiguration.current.locales[0]
    val start = ui.params.dayStartMin
    val life = worn?.lifeDays
    val left = life?.let { PumpDays.left(worn.start, it, ui.now.epochSecond, start, zone) }
    val shown = worn?.type ?: ui.choice?.next
    val due = life?.let { DayWords.of(LocalDate.ofEpochDay(PumpDays.due(worn.start, it, start, zone)), locale).full }

    fun timeLeft(
        text: String,
        color: Color? = null,
    ) = WornState(text, color) { Icon(painterResource(DsR.drawable.ds_ic_dia_set), contentDescription = null, Modifier.size(WORN_STATE)) }
    WornHeader(
        if (usable) SetText.name(res, shown, ui.mine) else stringResource(R.string.st_set_yours),
        Modifier.testTag("set-days"),
        state =
            when {
                !usable -> timeLeft(stringResource(R.string.st_set_days_it_has))
                worn == null -> WornState(stringResource(R.string.st_set_none), quiet = true)
                left == null -> null
                else -> timeLeft(SetText.left(res, left).replaceFirstChar { it.titlecase(locale) }, pumpLevelColor(PumpDays.level(left)))
            },
        detail =
            due?.takeIf { usable && left != null && left != 0 }?.let {
                stringResource(if (left!! < 0) R.string.st_set_was_due else R.string.st_set_change_on, it)
            },
        usable = usable,
    ) { SetPicture(shown ?: PICTURED, WORN_LOOK, ui.mine) }
}

/** What the page asks or suggests about the set: a new reservoir, the sensor due the same day. */
@Composable
private fun Questions(
    ui: InfusionSetUi,
    worn: PumpPart?,
    grey: Why,
    actions: InfusionSetActions,
    zone: ZoneId,
    choose: () -> Unit,
) {
    if (grey.pump != null) return
    // docs/54 L3: the set and the sensor due the same day, a silent hint she can close (her own phone's)
    val both =
        PumpDays
            .sameDay(worn?.start, worn?.lifeDays, ui.sensorEnd?.epochSecond, ui.now.epochSecond, ui.params.dayStartMin, zone)
            ?.takeIf { it != ui.sameDayClosed && ui.wearer }
    Reveal(both != null) { both?.let { SameDayHint(it, ui, zone, actions.closeSameDay) } }
    val refill = ui.pendingRefill?.takeIf { ui.now.epochSecond - it < PumpSets.ASK_WITHIN_S }
    if (refill != null && grey.log == null) {
        RefillQuestion(refill, ui, worn, zone) { yes ->
            if (yes && ui.mine.size != 1) choose() else actions.refill(yes, refill)
        }
    }
}

/** *Last change*: when the set went in, and who says so; a tap corrects it where this phone may ([edit]). */
@Composable
private fun LastChangeRow(
    worn: PumpPart,
    now: Instant,
    zone: ZoneId,
    edit: (() -> Unit)?,
) {
    val res = LocalContext.current.resources
    val time = DayWords.time(res, Instant.ofEpochSecond(worn.start), ClockText.time(worn.start, zone = zone), now, zone, alone = true)
    val by = if (worn.by == PartBy.Pump) stringResource(R.string.st_set_by_pump) else null
    val summary = listOfNotNull(time, by).joinToString(" · ")
    val title = stringResource(R.string.st_set_last_change)
    if (edit != null) {
        NavigationRow(title, edit, Modifier.testTag("set-last-change"), summary = summary, icon = DsR.drawable.ds_ic_edit_calendar)
    } else {
        InfoRow(title, Modifier.testTag("set-last-change"), summary = summary, icon = DsR.drawable.ds_ic_calendar_month)
    }
}

/**
 * *My infusion sets*: her sets' names and pictures. On a follower's phone it is greyed ([theirs]) and doesn't open: the
 * list is on the wearer's phone, and one made here would change nothing.
 */
@Composable
private fun MySetsRow(
    ui: InfusionSetUi,
    theirs: Greyed?,
    open: () -> Unit,
) {
    val res = LocalContext.current.resources
    val what = stringResource(R.string.st_set_mine_summary)
    val mine = if (theirs == null) ui.mine else emptyList()
    NavigationRow(
        stringResource(R.string.st_set_mine),
        open,
        summary = if (mine.isEmpty()) what else mine.joinToString(" · ") { SetText.name(res, it.id, ui.mine) },
        greyed = theirs,
        opensGreyed = theirs == null,
        icon = DsR.drawable.ds_ic_dia_set.takeIf { mine.isEmpty() },
        leading = if (mine.isEmpty()) null else ({ SetPictures(mine.take(2).map { it.id }, 28.dp, 12.dp, ui.mine) }),
    )
}

/** "Set changed 20:14 · Extended, 7 days" (another day: "Set changed Mon 14 Dec, 20:14 · …"), *Change*, *Undo*. */
@Composable
private fun Confirmation(
    entry: Treatment,
    ui: InfusionSetUi,
    zone: ZoneId,
    onChange: () -> Unit,
    onUndo: () -> Unit,
) {
    val res = LocalContext.current.resources
    val haptics = rememberHaptics()
    val clock = ClockText.time(entry.at.epochSecond, zone = zone)
    val today = entry.at.atZone(zone).toLocalDate() == ui.now.atZone(zone).toLocalDate()
    val time = if (today) clock else DayWords.time(res, entry.at, clock, ui.now, zone)
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("set-logged")) {
        Text(
            stringResource(R.string.st_set_logged, time, SetText.named(res, entry.site?.type, entry.site?.days, ui.mine)),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row {
            TextButton(onClick = onChange, modifier = Modifier.testTag("set-change")) { Text(stringResource(R.string.st_set_change)) }
            TextButton(
                onClick = {
                    haptics.tick()
                    onUndo()
                },
                modifier = Modifier.testTag("set-undo"),
            ) { Text(stringResource(R.string.st_set_undo)) }
        }
    }
}

/** "Both due Thursday: change them together?" (today, tomorrow, the weekday), with a close. */
@Composable
private fun SameDayHint(
    day: Long,
    ui: InfusionSetUi,
    zone: ZoneId,
    onClose: (Long) -> Unit,
) {
    val haptics = rememberHaptics()
    val today = PumpDays.dayOf(ui.now.epochSecond, ui.params.dayStartMin, zone)
    val locale = LocalConfiguration.current.locales[0]
    val text =
        when (day - today) {
            0L -> stringResource(R.string.st_set_same_day_today)
            1L -> stringResource(R.string.st_set_same_day_tomorrow)
            else -> stringResource(R.string.st_set_same_day, LocalDate.ofEpochDay(day).dayOfWeek.getDisplayName(TextStyle.FULL, locale))
        }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("set-same-day"),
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
            Icon(painterResource(DsR.drawable.ds_ic_close), contentDescription = stringResource(R.string.st_set_close))
        }
    }
}

/**
 * The reservoir prompt on the page (the way without the notification): *New reservoir at 20:14: did you change the set
 * too?* with *Yes, now* and *No, only insulin*, the likelier first ([PumpSets.first]).
 */
@Composable
private fun RefillQuestion(
    refill: Long,
    ui: InfusionSetUi,
    worn: PumpPart?,
    zone: ZoneId,
    onAnswer: (Boolean) -> Unit,
) {
    val haptics = rememberHaptics()
    val left = worn?.lifeDays?.let { PumpDays.left(worn.start, it, ui.now.epochSecond, ui.params.dayStartMin, zone) }
    val siteFirst = PumpSets.first(worn?.lifeDays, left) == RefillFirst.Site
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("set-refill")) {
        Text(
            stringResource(R.string.st_set_refill, ClockText.time(refill, zone = zone)),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val yes: @Composable () -> Unit = {
                TextButton(onClick = {
                    haptics.confirm()
                    onAnswer(true)
                }, modifier = Modifier.testTag("set-refill-yes")) {
                    Text(
                        stringResource(
                            if (ui.mine.size ==
                                1
                            ) {
                                R.string.st_set_refill_yes
                            } else {
                                R.string.st_set_choose_refill
                            },
                        ),
                    )
                }
            }
            val no: @Composable () -> Unit = {
                TextButton(onClick = {
                    haptics.tick()
                    onAnswer(false)
                }, modifier = Modifier.testTag("set-refill-no")) { Text(stringResource(R.string.st_set_refill_no)) }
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
    if (d == 0) stringResource(R.string.st_set_reminder_due_day) else pluralStringResource(R.plurals.st_set_reminder_days_before, d, d)

/**
 * The set's reminders (the sensor's reminder list reused): the switch with the next one, the rows (a row opens its
 * sheet), *Every day until it's changed*, and *+ Reminder* under the list up to six. Greyed, the line under the switch
 * says why, and everything stays as it is set.
 */
@Composable
private fun RemindersGroup(
    ui: InfusionSetUi,
    grey: Why,
    onChange: (SetReminderConfig) -> Unit,
    zone: ZoneId,
    snackbar: SnackbarHostState,
) {
    val config = ui.reminders
    val worn = ui.worn
    // null = closed; -1 = a new reminder
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    val res = LocalContext.current.resources
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(config)
    val next =
        worn?.lifeDays?.let { life ->
            SetReminderPlan
                .slots(worn.start, life, config, ui.params.dayStartMin, zone, ui.now.epochSecond, ui.reminded)
                .firstOrNull { it > ui.now.epochSecond }
        }
    val comes = next?.let { ResultText.next(res, Instant.ofEpochSecond(it), ClockText.time(it, zone = zone), ui.now, zone).text }
    Column {
        SettingsHeader(stringResource(R.string.st_set_reminders), Modifier.padding(horizontal = 16.dp))
        MainSwitchRow(
            stringResource(R.string.st_set_reminders_on),
            config.on,
            { onChange(config.copy(on = it)) },
            Modifier.testTag("set-reminders-on"),
            greyed = grey.reminders,
            // without a pump the page's first row says why
            note = comes.takeIf { grey.pump == null },
        )
        // the switch is the reason, or what greys it
        val above = grey.reminders ?: greyedBySwitch(config.on)
        SettingsGroup(greyedAbove = above) {
            config.reminders.forEachIndexed { i, r ->
                ValueRow(reminderDay(r.daysBefore), ClockText.minuteOfDay(r.minuteOfDay), { editing = i })
            }
            SwitchRow(
                stringResource(R.string.st_set_reminder_daily),
                config.daily,
                { onChange(config.copy(daily = it)) },
                Modifier.testTag("set-reminders-daily"),
                summary =
                    stringResource(
                        R.string.st_set_reminder_daily_summary,
                        ClockText.minuteOfDay(config.dailyMinute(ui.params.dayStartMin)),
                    ),
            )
        }
        if (config.reminders.size < SetReminderConfig.MAX) {
            GreyedBelow(above) {
                SectionButton(
                    DsR.drawable.ds_ic_add,
                    stringResource(DsR.string.ds_reminder),
                    { editing = -1 },
                    spoken = stringResource(DsR.string.ds_reminder_add),
                )
            }
        }
    }
    val deleted = stringResource(DsR.string.ds_reminder_deleted)
    val undo = stringResource(R.string.st_set_undo)
    editing?.let { i ->
        val r = config.reminders.getOrNull(i)
        SetReminderSheet(
            r,
            others = config.reminders.filterIndexed { j, _ -> j != i },
            now = ui.now,
            zone = zone,
            at = { one -> worn?.lifeDays?.let { SetReminderPlan.at(one, worn.start, it, ui.params.dayStartMin, zone) } },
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
