// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.view.View
import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.motion.Swap
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.sheet.SheetActions
import app.mauri.sukrara.designsystem.sheet.SheetButton
import app.mauri.sukrara.designsystem.sheet.SukraraSheet
import app.mauri.sukrara.designsystem.time.LengthChips
import app.mauri.sukrara.designsystem.time.LengthWheel
import app.mauri.sukrara.designsystem.time.nearestIndex
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.SetText
import app.mauri.sukrara.graph.TreatmentKindLabel
import app.mauri.sukrara.graph.TreatmentKindMark
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import app.mauri.sukrara.core.designsystem.R as DsR
import app.mauri.sukrara.core.graph.R as GraphR

/**
 * What the form holds while the person types: the three amounts and the note as typed (after the input filters)
 * and when the entries happen ([at] null = now, resolved when saving). The fields edit [rapidText] & co. directly
 * (Material's state-based text field: the only one whose label can stay on the outline, so nothing floats); [rapid]
 * & co. read and replace that text.
 */
@Stable
class TreatmentFormState(
    rapid: String = "",
    long: String = "",
    carbs: String = "",
    note: String = "",
    at: Instant? = null,
    ago: Int? = null,
    /** Editing one stored entry of this kind (home's list): one amount field and its note, one entry; null = adding. */
    val editing: TreatmentKind? = null,
    site: Boolean = false,
    siteType: String? = null,
    /** An edited *Set changed* entry's length as recorded (kept while its type stays). */
    private val siteDays: Int? = null,
    own: Instant? = null,
) {
    internal val rapidText = TextFieldState(rapid)
    internal val longText = TextFieldState(long)
    internal val carbsText = TextFieldState(carbs)
    internal val noteText = TextFieldState(note)

    var rapid: String
        get() = rapidText.text.toString()
        set(value) = rapidText.put(value)
    var long: String
        get() = longText.text.toString()
        set(value) = longText.put(value)
    var carbs: String
        get() = carbsText.text.toString()
        set(value) = carbsText.put(value)
    var note: String
        get() = noteText.text.toString()
        set(value) = noteText.put(value)
    var at by mutableStateOf(at)

    /**
     * The time the entry came with (the stored one's, a pen's injection): a picked clock time stays on its day. Null =
     * a new entry, or moved to *Now* / *Minutes ago* since: a picked time is today's or yesterday's.
     */
    var own by mutableStateOf(own)

    /** *Set changed* is on (adding), and its type (null = what [sets] picks). */
    var site by mutableStateOf(site)
    var siteType by mutableStateOf(siteType)

    /** What a set change records now (the dialog's host sets it); null = no pump known: no *Set changed*. */
    var sets by mutableStateOf<SetChoice?>(null)

    /**
     * A pump is linked (the dialog's host sets it): adding, the rapid field is *Pen (pump off)* with its note (owner
     * decision E4): her pump's boluses come in by themselves, so only insulin she injects is logged here.
     */
    var pump by mutableStateOf(false)

    /** The *Set changed* entry the form makes, its length as she has it now (an edit keeps the recorded one). */
    private fun siteSet(): SiteSet {
        val c = sets
        val type = siteType ?: c?.next
        val keep = editing == TreatmentKind.SiteChange && siteDays != null && type == initialType
        return SiteSet(type, if (keep) siteDays else type?.let { c?.days(it) } ?: siteDays)
    }

    private val initialType = siteType

    /** Minutes before the moment of saving (the *Minutes ago* mode) instead of [at]; null = not relative. */
    var ago by mutableStateOf(ago)

    /** When the entries happen if saved at [now]: minutes ago, the picked time, or null = now. */
    fun whenAt(now: Instant): Instant? = ago?.let { TreatmentForm.agoTime(now, it) } ?: at

    /** *When?*'s clock time ([TreatmentForm.pickTime]). */
    fun pickTime(
        now: Instant,
        zone: ZoneId,
        time: LocalTime,
    ) {
        at = TreatmentForm.pickTime(now, zone, time, own)
        ago = null
        if (at == null) own = null
    }

    /** *When?*'s *Minutes ago*; null = *Now*. */
    fun pickAgo(minutes: Int?) {
        ago = minutes
        at = null
        own = null
    }

    /** null = an amount is invalid. */
    val entries: List<NewEntry>?
        get() =
            when (editing) {
                null -> TreatmentForm.entries(rapid, long, carbs, note)?.let(::withSite)
                TreatmentKind.RapidInsulin -> TreatmentForm.edited(editing, rapid, note)
                TreatmentKind.LongInsulin -> TreatmentForm.edited(editing, long, note)
                TreatmentKind.Carbs -> TreatmentForm.edited(editing, carbs, note)
                TreatmentKind.Note -> TreatmentForm.edited(editing, "", note)
                TreatmentKind.SiteChange -> listOf(NewEntry(TreatmentKind.SiteChange, 0.0, note.trim(), siteSet()))
            }

    /** Adding with *Set changed* on: its entry too; a note typed alone is the set's (where it went in). */
    private fun withSite(list: List<NewEntry>): List<NewEntry> {
        if (!site || sets == null) return list
        val entry = NewEntry(TreatmentKind.SiteChange, 0.0, site = siteSet())
        val only = list.singleOrNull()
        return if (only?.kind == TreatmentKind.Note) listOf(entry.copy(note = only.note)) else list + entry
    }

    val canSave: Boolean get() = entries?.isNotEmpty() == true

    /** Why *Save* can't be pressed: nothing typed, or an amount over its limit (the line under the fields says which). */
    @get:StringRes
    val saveNeeds: Int get() = if (entries == null) R.string.treatment_needs_limits else R.string.treatment_needs_amount
    val hasInput: Boolean get() = listOf(rapid, long, carbs, note).any { it.isNotBlank() } || site

    /** Takes every field of [other] (a kept draft, or an empty form for *Discard*). */
    fun fill(other: TreatmentFormState) {
        rapid = other.rapid
        long = other.long
        carbs = other.carbs
        note = other.note
        at = other.at
        ago = other.ago
        own = other.own
        site = other.site
        siteType = other.siteType
    }

    companion object {
        val Saver: Saver<TreatmentFormState, Any> =
            listSaver(
                save = {
                    listOf(
                        it.rapid,
                        it.long,
                        it.carbs,
                        it.note,
                        it.at?.toEpochMilli(),
                        it.ago,
                        it.editing?.name,
                        it.site,
                        it.siteType,
                        it.siteDays,
                        it.own?.toEpochMilli(),
                    )
                },
                restore = {
                    TreatmentFormState(
                        it[0] as String,
                        it[1] as String,
                        it[2] as String,
                        it[3] as String,
                        (it[4] as Long?)?.let(Instant::ofEpochMilli),
                        it[5] as Int?,
                        (it[6] as String?)?.let(TreatmentKind::valueOf),
                        it[7] as Boolean,
                        it[8] as String?,
                        it[9] as Int?,
                        (it[10] as Long?)?.let(Instant::ofEpochMilli),
                    )
                },
            )

        /** The form for editing [t]: its amount in its kind's field (in [locale]'s decimals), its note and its time. */
        fun editing(
            t: Treatment,
            locale: java.util.Locale,
        ): TreatmentFormState {
            val amount = TreatmentForm.amountText(t.amount, locale)
            return TreatmentFormState(
                rapid = if (t.kind == TreatmentKind.RapidInsulin) amount else "",
                long = if (t.kind == TreatmentKind.LongInsulin) amount else "",
                carbs = if (t.kind == TreatmentKind.Carbs) amount else "",
                note = t.note,
                at = t.at,
                editing = t.kind,
                site = t.kind == TreatmentKind.SiteChange,
                siteType = t.site?.type,
                siteDays = t.site?.days,
                own = t.at,
            )
        }
    }
}

/** Replaces the text (cursor at the end) only when it differs, so a field being typed in keeps its cursor. */
private fun TextFieldState.put(value: String) {
    if (text.toString() != value) setTextAndPlaceCursorAtEnd(value)
}

/** The form, kept through a rotation; [at] = *When* to start with (a pen read's injection), else now. */
@Composable
fun rememberTreatmentFormState(at: Instant? = null): TreatmentFormState =
    rememberSaveable(saver = TreatmentFormState.Saver) { TreatmentFormState(at = at, own = at) }

/** The edit form for [t], kept across a configuration change. */
@Composable
fun rememberEditFormState(t: Treatment): TreatmentFormState {
    val locale = LocalConfiguration.current.locales[0]
    return rememberSaveable(t.id, saver = TreatmentFormState.Saver) { TreatmentFormState.editing(t, locale) }
}

/**
 * The quick dialog's countdown over the lock screen: [seconds] left (the ring's digits), [spokenSeconds] (TalkBack's
 * calmer 5 s steps), the ring's [fraction] (1 = full), [warnings] (bumps once at the last 5 s: the ring pulses) and
 * the way to keep it open; [announce] = the one spoken *Closes in 10 seconds* is due.
 */
data class LockInfo(
    val seconds: Int,
    val onUnlock: () -> Unit,
    val spokenSeconds: Int = seconds,
    val fraction: () -> Float = { 1f },
    val warnings: Int = 0,
    /** 10 s or less left: TalkBack hears *Closes in 10 seconds* once (a polite live region). */
    val announce: Boolean = false,
)

/** A kept draft shown in the form (#100): when the countdown kept it, and *Discard* (the form empties, it's dropped). */
data class DraftLine(
    val keptAt: Instant,
    val onDiscard: () -> Unit,
)

/**
 * Add insulin, carbs and a note in one go: rapid, long-acting and carbs side by side, a note below, all optional;
 * each filled field becomes its own entry at the chosen time (default now). The PoC's dialog (#181: the owner's
 * reference): an M3 basic dialog (28 dp corners, surface-container-high, 24 dp padding, confirming action last) with
 * the title and the *When* chip on one line, each field's label marked with its kind's chart marker, and the start
 * action (*Open Sukrara* / *Unlock*) apart from *Cancel* and *Save*. [focus] (THE kinds' order's first,
 * [app.mauri.sukrara.core.model.KindOrder]) has the focus so the number pad is up at once, as soon as it is known (null:
 * not yet). Next walks the fields, Done saves.
 *
 * [onOpenApp] adds *Open Sukrara* (the quick dialog, where a tap no longer opens the app); [lock] shows the
 * lock-screen countdown (the ring on *Cancel*) with *Unlock* in *Open Sukrara*'s place; [draft] says the form holds
 * what a countdown kept, with *Discard*; [penLine] is the pen's line under the fields (reading a pen into the dialog).
 * Editing one entry ([TreatmentFormState.editing]): that kind's field only, its note and its time, under *Edit carbs*
 * / … .
 *
 * [sheet] = opened from the app (home's *Add treatment*, a row of a treatment list): the same form as the content of the
 * app's bottom sheet ([SukraraSheet] gives the surface and padding), its buttons with icons, and [onDelete] (an edit)
 * as *Delete* at the row's start (#207 round 2: everything opened from a list is a sheet). Outside the app it stays
 * the floating dialog.
 */
@Composable
fun TreatmentDialogContent(
    form: TreatmentFormState,
    focus: TreatmentKind?,
    zone: ZoneId,
    now: () -> Instant,
    onSave: (List<NewEntry>, Instant?) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenApp: (() -> Unit)? = null,
    lock: LockInfo? = null,
    quiet: QuietRules = QuietRules.NONE,
    draft: DraftLine? = null,
    penLine: (@Composable () -> Unit)? = null,
    sheet: Boolean = false,
    onDelete: (() -> Unit)? = null,
    /** In a sheet: [app.mauri.sukrara.designsystem.sheet.SheetScope.awaitEntrance] (the keyboard waits for it). */
    awaitEntrance: suspend () -> Unit = {},
) {
    val haptics = rememberHaptics()
    val first = remember { FocusRequester() }
    val longFocus = remember { FocusRequester() }
    val carbsFocus = remember { FocusRequester() }
    val noteFocus = remember { FocusRequester() }
    var picking by remember { mutableStateOf(false) }
    val entries = form.entries
    val save = {
        val list = form.entries
        if (list.isNullOrEmpty()) {
            haptics.reject()
        } else {
            haptics.confirm()
            onSave(list, form.whenAt(now()))
        }
    }
    val entrance by rememberUpdatedState(awaitEntrance)
    LaunchedEffect(focus) {
        // editing: that kind's field (or the note); adding: [focus], once known
        val kind = form.editing ?: focus ?: return@LaunchedEffect
        // in the sheet: once it starts rising, so the keyboard comes up with it
        entrance()
        runCatching {
            when (kind) {
                TreatmentKind.Note, TreatmentKind.SiteChange -> noteFocus
                TreatmentKind.Carbs -> carbsFocus
                TreatmentKind.LongInsulin -> longFocus
                TreatmentKind.RapidInsulin -> first
            }.requestFocus()
        }
    }

    DialogSurface(sheet, modifier) {
        // optional lines (draft, quiet, limits) carry their own top gap inside their reveal, so they slide in and out
        // without a gap that jumps
        Column(Modifier.verticalScroll(rememberScrollState()).padding(if (sheet) 0.dp else 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(editTitle(form.editing)),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Spacer(Modifier.width(8.dp))
                WhenChip(form, zone, now, onPick = { picking = true })
            }
            DraftRow(draft, zone)
            // side by side; stacked at large font sizes so labels and units never truncate. Editing: its kind's field
            // only (a note has none)
            val stacked = LocalDensity.current.fontScale > STACK_FONT_SCALE
            val shown = form.editing?.let { setOf(it) } ?: setOf(TreatmentKind.RapidInsulin, TreatmentKind.LongInsulin, TreatmentKind.Carbs)
            val pen = form.pump && form.editing == null
            val rapidField: @Composable (Modifier) -> Unit = { m ->
                TreatmentAmountField(
                    form.rapidText,
                    "rapid",
                    m.focusRequester(first).testTag("treatment-rapid"),
                    label = if (pen) stringResource(R.string.treatment_pen_pump_off) else null,
                )
            }
            val others: @Composable (Modifier) -> Unit = { fieldModifier ->
                if (TreatmentKind.LongInsulin in shown) {
                    TreatmentAmountField(
                        form.longText,
                        "long",
                        fieldModifier.focusRequester(longFocus).testTag("treatment-long"),
                    )
                }
                if (TreatmentKind.Carbs in shown) {
                    TreatmentAmountField(
                        form.carbsText,
                        "carbs",
                        fieldModifier.focusRequester(carbsFocus).testTag("treatment-carbs"),
                    )
                }
            }
            if (form.editing != TreatmentKind.Note && form.editing != TreatmentKind.SiteChange) {
                Spacer(Modifier.height(GAP))
                when {
                    stacked || form.editing != null -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (TreatmentKind.RapidInsulin in shown) rapidField(Modifier.fillMaxWidth())
                            others(Modifier.fillMaxWidth())
                        }
                    }

                    pen -> {
                        // *Pen (pump off)* on a line of its own with its note (its name never cut on a small phone),
                        // then Long and Carbs side by side
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            rapidField(Modifier.fillMaxWidth())
                            Text(
                                stringResource(R.string.treatment_pen_pump_off_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("treatment-pen-note"),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { others(Modifier.weight(1f)) }
                        }
                    }

                    else -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rapidField(Modifier.weight(1f))
                            others(Modifier.weight(1f))
                        }
                    }
                }
            }
            // stacked: the pen's note under the fields
            if (pen && stacked) {
                Text(
                    stringResource(R.string.treatment_pen_pump_off_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp).testTag("treatment-pen-note"),
                )
            }
            SiteRow(form)
            Spacer(Modifier.height(GAP))
            NoteField(form, onDone = { save() }, modifier = Modifier.fillMaxWidth().focusRequester(noteFocus).testTag("treatment-note"))
            penLine?.let { line -> Box(Modifier.padding(top = GAP)) { line() } }
            QuietLine(form, quiet, now)
            Reveal(entries == null) {
                Text(
                    stringResource(R.string.treatment_limits, TreatmentForm.MAX_UNITS.toInt(), TreatmentForm.MAX_GRAMS.toInt()),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = GAP).semantics { liveRegion = LiveRegionMode.Polite }.testTag("treatment-limits"),
                )
            }
            Spacer(Modifier.height(GAP))
            if (sheet) {
                SheetActions(
                    start =
                        onDelete?.let { delete ->
                            {
                                SheetButton(
                                    stringResource(R.string.treatment_delete),
                                    DsR.drawable.ds_ic_delete,
                                    delete,
                                    Modifier.testTag("treatment-delete"),
                                    destructive = true,
                                )
                            }
                        },
                    end = {
                        SheetButton(stringResource(R.string.treatment_cancel), DsR.drawable.ds_ic_close, onCancel)
                        SheetButton(
                            stringResource(R.string.treatment_save),
                            DsR.drawable.ds_ic_check,
                            save,
                            Modifier.testTag("treatment-save"),
                            primary = true,
                            greyed = greyedUnless(form.canSave, stringResource(form.saveNeeds)),
                        )
                    },
                )
            } else {
                DialogActions(form, lock, onOpenApp, onCancel, save)
            }
        }
    }
    if (picking) {
        WhenDialog(
            form = form,
            zone = zone,
            now = now,
            lock = lock,
            onDone = { picking = false },
        )
    }
}

/** The floating dialog's card, or nothing of its own in a [sheet] (the sheet is the surface). */
@Composable
private fun DialogSurface(
    sheet: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (sheet) {
        Box(modifier.fillMaxWidth().testTag("treatment-dialog")) { content() }
    } else {
        Surface(
            modifier = modifier.widthIn(min = 280.dp, max = 560.dp).fillMaxWidth().testTag("treatment-dialog"),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            content = content,
        )
    }
}

/** The floating dialog's action row: *Open Sukrara* / *Unlock* at the start, *Cancel* (the countdown) and *Save*. */
@Composable
private fun DialogActions(
    form: TreatmentFormState,
    lock: LockInfo?,
    onOpenApp: (() -> Unit)?,
    onCancel: () -> Unit,
    save: () -> Unit,
) {
    Box {
        DialogActionRow(
            start =
                if (onOpenApp == null && lock == null) {
                    null
                } else {
                    { StartAction(lock, onOpenApp) }
                },
        ) {
            CountdownCancel(lock, onCancel)
            Spacer(Modifier.width(8.dp))
            Greyable(greyedUnless(form.canSave, stringResource(form.saveNeeds))) { usable ->
                Button(onClick = save, enabled = usable, modifier = Modifier.testTag("treatment-save")) {
                    Text(stringResource(R.string.treatment_save))
                }
            }
        }
        if (lock != null) LockAnnouncement(lock.announce)
    }
}

/** *Kept at 14:05, not saved yet* · *Discard*: slides away once discarded or saved. */
@Composable
private fun DraftRow(
    draft: DraftLine?,
    zone: ZoneId,
) {
    val haptics = rememberHaptics()
    // keeps the last line while it slides out
    var last by remember { mutableStateOf(draft) }
    if (draft != null) last = draft
    Reveal(draft != null) {
        val shown = last ?: return@Reveal
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = GAP).testTag("treatment-draft")) {
            Text(
                stringResource(R.string.treatment_draft_line, ClockText.time(shown.keptAt.epochSecond, zone = zone)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            )
            TextButton(onClick = {
                haptics.confirm()
                shown.onDiscard()
            }) { Text(stringResource(R.string.treatment_draft_discard)) }
        }
    }
}

/**
 * One amount (the PoC's field, #181): the label always sits small on the outline (never inside the empty field) with
 * the kind's marker, the unit shows throughout and the digits are large. A label floating up and down resized the
 * field and the dialog while it moved (`TreatmentDialogHeightTest`); this way nothing moves when the focus does.
 * Add treatment's three and the pen read's *Also took* ([kind] `rapid` / `long` / `carbs`) are this one field: the
 * same label, unit, keypad, filter ([TreatmentForm.filterAmount]) and red when [TreatmentForm.parse] refuses it.
 */
@Composable
fun TreatmentAmountField(
    state: TextFieldState,
    kind: String,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Next,
    onKeyboardAction: KeyboardActionHandler? = null,
    /** The field's name instead of its kind's (*Pen (pump off)* while a pump is linked). */
    label: String? = null,
) {
    val name =
        label ?: stringResource(
            when (kind) {
                "rapid" -> R.string.treatment_rapid
                "long" -> R.string.treatment_long
                else -> R.string.treatment_carbs
            },
        )
    val grams = kind == "carbs"
    val invalid = TreatmentForm.parse(state.text.toString(), grams) == TreatmentForm.Amount.Invalid
    OutlinedTextField(
        state = state,
        modifier = modifier,
        inputTransformation = AmountInput,
        textStyle = MaterialTheme.typography.titleLarge,
        labelPosition = TextFieldLabelPosition.Attached(alwaysMinimize = true),
        label = { TreatmentKindLabel(kind, name) },
        suffix = { Text(stringResource(if (grams) R.string.treatment_unit_g else R.string.treatment_unit_u)) },
        isError = invalid,
        lineLimits = TextFieldLineLimits.SingleLine,
        // whole grams: the plain number pad; insulin has a decimal mark
        keyboardOptions =
            KeyboardOptions(
                keyboardType = if (grams) KeyboardType.Number else KeyboardType.Decimal,
                imeAction = imeAction,
            ),
        onKeyboardAction = onKeyboardAction,
    )
}

/** Keeps what [TreatmentForm.filterAmount] keeps of an edit. */
private val AmountInput =
    InputTransformation {
        val typed = toString()
        val kept = TreatmentForm.filterAmount(typed)
        if (kept != typed) replace(0, length, kept)
    }

/**
 * The note: one line of text that wraps up to three lines (a hardware Enter types a space), the note marker in its
 * label (always on the outline, like the amounts'), empty while empty (#181: no example), the byte count from 20 bytes
 * before the limit. Done saves.
 */
@Composable
private fun NoteField(
    form: TreatmentFormState,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bytes = form.note.toByteArray().size
    OutlinedTextField(
        state = form.noteText,
        modifier = modifier,
        inputTransformation = NoteInput,
        // on the outline like the amounts' labels: a label sinking back into the empty note resized the dialog too
        labelPosition = TextFieldLabelPosition.Attached(alwaysMinimize = true),
        label = { TreatmentKindLabel("note", stringResource(R.string.treatment_note)) },
        supportingText =
            if (bytes > TreatmentForm.NOTE_BYTES - NOTE_COUNT_FROM) {
                { Text(stringResource(R.string.treatment_note_count, bytes, TreatmentForm.NOTE_BYTES)) }
            } else {
                null
            },
        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        onKeyboardAction = { onDone() },
    )
}

/**
 * *Set changed* (docs/50 "The infusion set"), while a pump is known ([TreatmentFormState.sets]): adding, a filter chip
 * with the set's mark (on = a *Set changed* entry at the form's time); with two or more sets she uses, their chips under
 * it, the one she used last already on. Editing a set change: its sets only (one: nothing).
 */
@Composable
private fun SiteRow(form: TreatmentFormState) {
    val c = form.sets ?: return
    val editing = form.editing == TreatmentKind.SiteChange
    if (form.editing != null && !editing) return
    val haptics = rememberHaptics()
    val res = LocalContext.current.resources
    Column(Modifier.padding(top = GAP)) {
        if (!editing) {
            FilterChip(
                selected = form.site,
                onClick = {
                    haptics.tick()
                    form.site = !form.site
                },
                label = { Text(stringResource(GraphR.string.pump_set_changed)) },
                leadingIcon = { TreatmentKindMark("site", size = 16.dp) },
                modifier = Modifier.testTag("treatment-site"),
            )
        }
        Reveal(c.asks && (form.site || editing)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.semantics { isTraversalGroup = true }) {
                val picked = form.siteType ?: c.next
                for (type in c.types) {
                    FilterChip(
                        selected = type == picked,
                        onClick = {
                            haptics.tick()
                            form.siteType = type
                        },
                        label = { Text(SetText.named(res, type, c.days(type), c.sets)) },
                    )
                }
            }
        }
    }
}

/** No line breaks and at most [TreatmentForm.NOTE_BYTES] bytes. */
private val NoteInput =
    InputTransformation {
        val typed = toString()
        val kept = TreatmentForm.clip(typed.replace('\n', ' '), TreatmentForm.NOTE_BYTES)
        if (kept != typed) replace(0, length, kept)
    }

/**
 * When the entries happen, at the end of the title line (the PoC's place and look: an M3 assist chip): *Now*,
 * *16 min ago*, *Today 14:05*, *Yesterday 23:40* or *12 Oct 14:05*; its words cross-fade when they change. A tap opens
 * *When?*.
 */
@Composable
private fun WhenChip(
    form: TreatmentFormState,
    zone: ZoneId,
    now: () -> Instant,
    onPick: () -> Unit,
) {
    val label = whenLabel(form, zone, now(), CardWords.of(LocalContext.current.resources))
    val spoken = stringResource(R.string.treatment_when_a11y, label)
    AssistChip(
        onClick = onPick,
        label = { Swap(label) { Text(it, maxLines = 1) } },
        modifier = Modifier.testTag("treatment-when").semantics { contentDescription = spoken },
    )
}

/** The *When* chip's words: "Now", "16 min ago", "Today 14:05", "Yesterday 23:40" or "12 Oct 14:05". */
@Composable
private fun whenLabel(
    form: TreatmentFormState,
    zone: ZoneId,
    now: Instant,
    words: CardWords,
): String {
    val ago = form.ago
    val at = form.at
    return when {
        ago != null -> {
            stringResource(R.string.treatment_ago, Durations.text(ago.toLong(), words.durations))
        }

        at == null -> {
            stringResource(R.string.treatment_now)
        }

        at.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate() -> {
            stringResource(R.string.treatment_today, ClockText.time(at.epochSecond, zone = zone))
        }

        at.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate().minusDays(1) -> {
            stringResource(R.string.treatment_yesterday, ClockText.time(at.epochSecond, zone = zone))
        }

        else -> {
            ClockText.dayTime(at.epochSecond, zone = zone)
        }
    }
}

/**
 * What saving these entries quiets on this phone ("Highs quiet for 45 min · lows quiet for 15 min"), from the filled
 * fields and the chosen time; slides in and out as the fields change.
 */
@Composable
private fun QuietLine(
    form: TreatmentFormState,
    rules: QuietRules,
    now: () -> Instant,
) {
    val words = CardWords.of(LocalContext.current.resources)
    val instant = now()
    val note =
        QuietNote.of(
            rules,
            rapid = TreatmentForm.parse(form.rapid, grams = false) is TreatmentForm.Amount.Valid,
            carbs = TreatmentForm.parse(form.carbs, grams = true) is TreatmentForm.Amount.Valid,
            at = form.whenAt(instant) ?: instant,
            now = instant,
        )
    // keeps the last text while the line slides out
    var shown by remember { mutableStateOf("") }
    if (note != null) shown = quietText(note, words)
    Reveal(note != null) {
        Text(
            shown,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = GAP).semantics { liveRegion = LiveRegionMode.Polite }.testTag("treatment-quiet"),
        )
    }
}

@Composable
private fun quietText(
    note: QuietNote,
    words: CardWords,
): String {
    val highs = note.highsMin?.let { Durations.text(it, words.durations) }
    val lows = note.lowsMin?.let { Durations.text(it, words.durations) }
    return when {
        highs != null && lows != null -> stringResource(R.string.treatment_quiet_both, highs, lows)
        highs != null -> stringResource(R.string.treatment_quiet_highs, highs)
        else -> stringResource(R.string.treatment_quiet_lows, lows.orEmpty())
    }
}

/**
 * TalkBack's one *Closes in 10 seconds* ([on] once the activity says it is due): a polite live region that is empty
 * until then, so it is spoken once and never per second (the Cancel button's state carries the 5 s steps). It takes
 * no room in the layout.
 */
@Composable
private fun LockAnnouncement(on: Boolean) {
    val text = if (on) pluralStringResource(R.plurals.treatment_lock_closes_in, 10, 10) else ""
    Box(
        Modifier.size(1.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = text
        },
    )
}

/**
 * The action row's start (the PoC's): *Open Sukrara*, or over the lock screen *Unlock* in its place (TalkBack: *Unlock
 * to keep editing*); they cross-fade when the phone is unlocked with the dialog up.
 */
@Composable
private fun StartAction(
    lock: LockInfo?,
    onOpenApp: (() -> Unit)?,
) {
    val reduced = LocalReducedMotion.current
    Crossfade(lock != null, animationSpec = Motion.defaultEffects(reduced), label = "unlock") { locked ->
        if (locked) {
            val spoken = stringResource(R.string.treatment_unlock_a11y)
            TextButton(onClick = {
                lock?.onUnlock?.invoke()
            }, modifier = Modifier.semantics { contentDescription = spoken }.testTag("treatment-unlock")) {
                Text(stringResource(R.string.treatment_unlock))
            }
        } else if (onOpenApp != null) {
            TextButton(onClick = onOpenApp) { Text(stringResource(R.string.treatment_open_app)) }
        }
    }
}

/**
 * The dialog's action row: [start] (*Open Sukrara* / *Unlock*) at the start, [end] (*Cancel*, *Save*) at the end. When
 * they don't fit on one line, [start] wraps to its own start-aligned line above (M3: dialog buttons that don't fit
 * stack; a button is never ellipsized).
 */
@Composable
private fun DialogActionRow(
    start: (@Composable () -> Unit)?,
    end: @Composable () -> Unit,
) {
    Layout(
        contents = listOf(start ?: {}, { Row(verticalAlignment = Alignment.CenterVertically) { end() } }),
        modifier = Modifier.testTag("treatment-actions"),
    ) { (startMeasurables, endMeasurables), c ->
        val loose = c.copy(minWidth = 0, minHeight = 0)
        val e = endMeasurables.first().measure(loose)
        val st = startMeasurables.map { it.measure(loose) }
        val sw = st.maxOfOrNull { it.width } ?: 0
        val sh = st.maxOfOrNull { it.height } ?: 0
        val gap = 8.dp.roundToPx()
        val w = if (c.hasBoundedWidth) c.maxWidth else sw + gap + e.width
        if (st.isEmpty() || sw + gap + e.width <= w) {
            val h = maxOf(sh, e.height)
            layout(w, h) {
                st.forEach { it.place(0, (h - it.height) / 2) }
                e.place(w - e.width, (h - e.height) / 2)
            }
        } else {
            layout(w, sh + e.height) {
                st.forEach { it.place(0, 0) }
                e.place(w - e.width, sh)
            }
        }
    }
}

/**
 * *Cancel*. Over the lock screen the countdown ring is its leading icon (it does what the timeout does: closes without
 * saving) and TalkBack hears *Closes in N seconds* as its state; after an unlock the ring shrinks and fades away.
 */
@Composable
private fun CountdownCancel(
    lock: LockInfo?,
    onCancel: () -> Unit,
) {
    val state = lock?.let { pluralStringResource(R.plurals.treatment_lock_closes_in, it.spokenSeconds, it.spokenSeconds) }
    // keeps drawing the last countdown while the ring leaves after an unlock
    var last by remember { mutableStateOf(lock) }
    if (lock != null) last = lock
    TextButton(
        onClick = onCancel,
        modifier =
            Modifier.animateContentSize().semantics {
                if (state != null) stateDescription = state
            },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(
                lock != null,
                enter = fadeIn(tween(0)),
                exit = fadeOut(tween(200)) + scaleOut(tween(200)) + shrinkHorizontally(tween(200)),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    last?.let { CountdownRing(it, stopped = lock == null) }
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                }
            }
            Text(stringResource(R.string.treatment_cancel))
        }
    }
}

/**
 * The 24 dp ring with the seconds left inside: full at the start, emptying smoothly, primary on its track (red is for
 * errors only). It fills in with the dialog (300 ms) and pulses once (1 → 1.2 → 1) at 5 s left. Reduced motion: it
 * steps once a second (the activity's [LockInfo.fraction]), no fill-in, no pulse. The digits are hidden from TalkBack,
 * which hears the 5 s steps on Cancel instead.
 */
@Composable
private fun CountdownRing(
    lock: LockInfo,
    stopped: Boolean,
) {
    val reduced = LocalReducedMotion.current
    val fill = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { if (!reduced) fill.animateTo(1f, tween(300)) }
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(lock.warnings) {
        if (lock.warnings > 0 && !reduced) {
            pulse.animateTo(1.2f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium))
            pulse.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium))
        }
    }
    // a fixed size (dp, not sp): the number has to fit inside the ring; TalkBack and the ring carry the meaning
    val digits = with(LocalDensity.current) { 10.dp.toSp() }
    Box(
        Modifier
            .size(24.dp)
            .graphicsLayer {
                scaleX = pulse.value
                scaleY = pulse.value
            }.clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            progress = { (if (stopped) 1f else lock.fraction()) * fill.value },
            modifier = Modifier.size(24.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
            strokeWidth = 2.dp,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
        )
        // tabular figures so 10 → 9 doesn't jump sideways
        Text(
            "${lock.seconds}",
            style =
                MaterialTheme.typography.labelSmall.copy(
                    fontSize = digits,
                    lineHeight = digits,
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.Medium,
                ),
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
    }
}

/**
 * The M3 scrim behind a dialog opened over the treatment dialog (*When?*, *Already logged by your pen?*). The quick
 * dialog's window draws its own scrim and turns the window dim off (`Theme.Sukrara.Window.Overlay`), and a Compose
 * dialog's window takes that theme, so without this it opened undimmed, flat on the card behind it (an M3 dialog has
 * tonal elevation, no shadow). Called from inside the dialog's content: it dims what is behind that dialog's window.
 */
@Composable
internal fun DialogScrim() {
    val view = LocalView.current
    SideEffect {
        val window =
            generateSequence<Any>(view) { (it as? View)?.parent }
                .firstNotNullOfOrNull { (it as? DialogWindowProvider)?.window }
        window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window?.setDimAmount(DIALOG_DIM)
    }
}

/** M3's scrim opacity (the quick dialog's own scrim is the same). */
internal const val DIALOG_DIM = 0.32f

/**
 * When it happened: a segmented button switches between the time picker (a time later than now means yesterday, an
 * entry's own day stays: [TreatmentForm.pickTime]) and *Minutes ago*: THE length wheel (minutes and hours in one
 * scroll, [TreatmentForm.AGO_WHEEL], under a day; resolved when saving) with the one-tap lengths as compact chips
 * under it (a tap scrolls the wheel there). *Now* resets it; Cancel, back and OK with nothing changed keep what was
 * set. Over the lock screen Cancel carries the countdown ring (the countdown keeps running behind the picker).
 */
@Composable
private fun WhenDialog(
    form: TreatmentFormState,
    zone: ZoneId,
    now: () -> Instant,
    lock: LockInfo?,
    onDone: () -> Unit,
) {
    val initial = remember { (form.at ?: now()).atZone(zone).toLocalTime() }
    val state = rememberTimePickerState(initial.hour, initial.minute, ClockText.hour24)
    var relative by rememberSaveable { mutableStateOf(form.ago != null) }
    val initialMinutes = remember { TreatmentForm.AGO_WHEEL[nearestIndex(TreatmentForm.AGO_WHEEL, form.ago ?: TreatmentForm.AGO_START)] }
    var minutes by rememberSaveable { mutableIntStateOf(initialMinutes) }
    val words = CardWords.of(LocalContext.current.resources).durations
    val haptics = rememberHaptics()
    AlertDialog(
        onDismissRequest = onDone,
        title = {
            DialogScrim()
            Text(stringResource(R.string.treatment_pick_title))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !relative,
                        onClick = { relative = false },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        modifier = Modifier.testTag("when-time"),
                    ) { Text(stringResource(R.string.treatment_mode_time)) }
                    SegmentedButton(
                        selected = relative,
                        onClick = { relative = true },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        modifier = Modifier.testTag("when-ago"),
                    ) { Text(stringResource(R.string.treatment_mode_ago)) }
                }
                if (!relative) {
                    TimePicker(state)
                } else {
                    LengthWheel(
                        values = TreatmentForm.AGO_WHEEL,
                        value = minutes,
                        onValue = { minutes = it },
                        label = stringResource(R.string.treatment_mode_ago),
                        words = words,
                    )
                    LengthChips(
                        minutes = TreatmentForm.AGO_CHIPS,
                        words = words,
                        onPick = {
                            haptics.tick()
                            minutes = it
                        },
                        selected = minutes,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val changed =
                        relative != (form.ago != null) ||
                            if (relative) minutes != initialMinutes else state.hour != initial.hour || state.minute != initial.minute
                    if (changed) {
                        if (relative) form.pickAgo(minutes) else form.pickTime(now(), zone, LocalTime.of(state.hour, state.minute))
                    }
                    onDone()
                },
            ) { Text(stringResource(R.string.treatment_ok)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    form.pickAgo(null)
                    onDone()
                }) { Text(stringResource(R.string.treatment_now)) }
                // over the lock screen the countdown keeps running behind the picker: its ring stays in sight here
                CountdownCancel(lock, onDone)
            }
        },
        modifier = Modifier.testTag("treatment-time"),
    )
}

/** *Add treatment*, or *Edit rapid insulin* / *Edit carbs* / … while editing one entry. */
private fun editTitle(kind: TreatmentKind?): Int =
    when (kind) {
        null -> R.string.treatment_title
        TreatmentKind.RapidInsulin -> R.string.treatment_edit_rapid
        TreatmentKind.LongInsulin -> R.string.treatment_edit_long
        TreatmentKind.Carbs -> R.string.treatment_edit_carbs
        TreatmentKind.Note -> R.string.treatment_edit_note
        TreatmentKind.SiteChange -> R.string.treatment_edit_site
    }

private const val STACK_FONT_SCALE = 1.3f

/** The gap between the dialog's parts (the PoC's). */
private val GAP = 16.dp

/** The note's byte count shows from this many bytes before the limit. */
private const val NOTE_COUNT_FROM = 20
