// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.view.View
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.pump.QuickSide
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.designsystem.field.SukraraTextField
import app.mauri.sukrara.designsystem.form.Moment
import app.mauri.sukrara.designsystem.form.MomentState
import app.mauri.sukrara.designsystem.form.greyed
import app.mauri.sukrara.designsystem.form.instant
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.sheet.SukraraSheet
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.TreatmentKindLabel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * What the form holds while the person types: the three amounts and the note as typed (after the input filters)
 * and when the entries happen ([time], the moment picker's state). The fields edit [rapidText] & co. directly
 * (Material's state-based text field: the only one whose label can stay on the outline, so nothing floats); [rapid]
 * & co. read and replace that text.
 */
@Stable
class TreatmentFormState(
    rapid: String = "",
    long: String = "",
    carbs: String = "",
    note: String = "",
    moment: Moment = Moment.Now,
    /**
     * One entry of this kind only: a stored one being edited (home's list), or the quick actions dialog's set change
     * ([set]); null = adding.
     */
    val editing: TreatmentKind? = null,
    /** The edited set change's set as recorded (its length stays while its type does); null = a new set change. */
    val storedSet: SiteSet? = null,
    siteType: String? = storedSet?.type,
    /**
     * When the entries happen, as the dialog's picker holds it ([WhenPicker]); resolved when saving ([at]). It keeps the
     * time the entry came with (the stored one's, a pen's injection): exact while that minute is the one picked.
     */
    val time: MomentState = MomentState(moment),
    start: List<String?>? = null,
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
    var moment: Moment by time::moment

    /**
     * The kinds with a time of their own beside the form's (one sentence: *5 de rápida ahora y 18 de lenta hace una hora*): their
     * field says it, and an amount changed by hand keeps it. The time button sets one time for all, which ends them ([oneTime]).
     */
    internal val own = mutableStateMapOf<TreatmentKind, Moment>()

    /** The time on the button that came with what is in the form (a sentence, a kept draft), not from the person's hand. */
    internal var saidMoment: Moment? = null

    /** So it isn't for what comes next: *18 de lenta hace una hora*, then *5 de rápida*, which is now. */
    internal val isTimeOfOthers: Boolean get() = moment != Moment.Now && moment.shown() == saidMoment?.shown()

    /** The form's time when [own] was filled in. */
    private var ownBeside: Moment? = null

    internal fun ownTimes(times: Map<TreatmentKind, Moment>) {
        own.clear()
        own.putAll(times)
        ownBeside = moment
    }

    /** One time for all once another one stands on the time button, or the same was [picked] again; true = some had their own. */
    internal fun oneTime(picked: Boolean): Boolean {
        if (picked) saidMoment = null
        if (own.isEmpty() || (!picked && moment == ownBeside)) return false
        own.clear()
        return true
    }

    /** When an entry of [kind] happens: at its own time, or the form's. */
    fun at(
        kind: TreatmentKind,
        now: Instant,
        zone: ZoneId,
    ): Instant? = own[kind]?.let { it.instant(now, zone) ?: now } ?: at(now, zone)

    /** A set change's set as picked (null = the one [sets] gives a new change). */
    var siteType by mutableStateOf(siteType)

    /** Her sets and what a set change records now (the dialog's host sets it); null = no pump known. */
    var sets by mutableStateOf<SetChoice?>(null)

    /** The set a set change records: its length as she has it now, a stored one's as recorded until another is picked. */
    val set: SiteSet
        get() {
            if (storedSet != null && siteType == storedSet.type) return storedSet
            val type = siteType ?: sets?.next
            return SiteSet(type, sets?.days(type))
        }

    /** What the form opened with: [touched] = she changed something since. */
    private val start: List<String?> = start ?: typed()

    private fun typed(): List<String?> = listOf(rapid, long, carbs, note, siteType, moment.words())

    val touched: Boolean get() = typed() != start

    /**
     * When the entries happen if saved at [now] ([now] itself = now); null = they can't be: later than now, or what is
     * being typed is no time. The entry's own time, not touched, always can (another device's clock may be ahead).
     */
    fun at(
        now: Instant,
        zone: ZoneId,
    ): Instant? = time.instant(now, zone)

    /** The picked time is later than now: it can't be saved until it is another, or the clock gets there. */
    fun later(
        now: Instant,
        zone: ZoneId,
    ): Boolean = at(now, zone) == null && !time.noTime(now, zone)

    /** The form starts at [t] (a pen's injection), or at *Now*; the fields are in sight again. */
    fun startAt(
        t: Instant?,
        zone: ZoneId,
    ) {
        moment = t?.let { Moment.of(it, zone) } ?: Moment.Now
        time.calendar = false
        time.typing = false
    }

    /** null = an amount is invalid. */
    val entries: List<NewEntry>?
        get() =
            when (editing) {
                null -> TreatmentForm.entries(rapid, long, carbs, note)
                TreatmentKind.RapidInsulin -> TreatmentForm.edited(editing, rapid, note)
                TreatmentKind.LongInsulin -> TreatmentForm.edited(editing, long, note)
                TreatmentKind.Carbs -> TreatmentForm.edited(editing, carbs, note)
                TreatmentKind.Note -> TreatmentForm.edited(editing, "", note)
                TreatmentKind.SiteChange -> listOf(NewEntry(TreatmentKind.SiteChange, 0.0, note.trim(), set))
            }

    /** Something to save, at a time that can be: a new set change always has, a stored one once it was changed. */
    fun canSave(
        now: Instant,
        zone: ZoneId,
    ): Boolean = entries?.isNotEmpty() == true && (storedSet == null || touched) && at(now, zone) != null

    val hasInput: Boolean get() = listOf(rapid, long, carbs, note).any { it.isNotBlank() }

    /** Takes every field of [other] (a kept draft, or an empty form for *Discard*). */
    fun fill(other: TreatmentFormState) {
        rapid = other.rapid
        long = other.long
        carbs = other.carbs
        note = other.note
        moment = other.moment
        saidMoment = other.saidMoment
        ownTimes(other.own.toMap())
    }

    /** The form as a list the saved state keeps ([restored] reads it). */
    internal fun saved(): ArrayList<Any?> =
        arrayListOf(
            rapid,
            long,
            carbs,
            note,
            with(MomentState.Saver) { SAVED.save(time) },
            editing?.name,
            storedSet?.let { arrayListOf(it.type, it.days?.toString()) },
            siteType,
            ArrayList(start),
            ArrayList(own.map { (kind, m) -> arrayListOf(kind.name, with(MomentState.Saver) { SAVED.save(MomentState(m)) }) }),
            isTimeOfOthers,
        )

    companion object {
        val Saver: Saver<TreatmentFormState, Any> =
            listSaver(
                save = { it.saved() },
                restore = ::restored,
            )

        @Suppress("UNCHECKED_CAST")
        internal fun restored(it: List<Any?>) =
            TreatmentFormState(
                rapid = it[0] as String,
                long = it[1] as String,
                carbs = it[2] as String,
                note = it[3] as String,
                time = MomentState.Saver.restore(it[4] as Any)!!,
                editing = (it[5] as String?)?.let(TreatmentKind::valueOf),
                storedSet = (it[6] as List<String?>?)?.let { s -> SiteSet(s[0], s[1]?.toInt()) },
                siteType = it[7] as String?,
                start = it[8] as List<String?>,
            ).also { form ->
                val own = it[9] as List<List<Any?>>
                form.ownTimes(
                    own.associate { (kind, m) ->
                        TreatmentKind.valueOf(kind as String) to MomentState.Saver.restore(m!!)!!.moment
                    },
                )
                if (it[10] as Boolean) form.saidMoment = form.moment
            }

        /**
         * A new set change (the quick actions dialog's *Set*): [moment] = a new reservoir's, else now.
         */
        fun set(moment: Moment = Moment.Now) = TreatmentFormState(editing = TreatmentKind.SiteChange, moment = moment)

        /** The form for editing [t]: its amount in its kind's field (in [locale]'s decimals), its note and its time. */
        fun editing(
            t: Treatment,
            locale: java.util.Locale,
            zone: ZoneId,
        ): TreatmentFormState {
            val amount = TreatmentForm.amountText(t.amount, locale)
            return TreatmentFormState(
                rapid = if (t.kind == TreatmentKind.RapidInsulin) amount else "",
                long = if (t.kind == TreatmentKind.LongInsulin) amount else "",
                carbs = if (t.kind == TreatmentKind.Carbs) amount else "",
                note = t.note,
                moment = Moment.of(t.at, zone),
                editing = t.kind,
                storedSet = if (t.kind == TreatmentKind.SiteChange) t.site ?: SiteSet(null, null) else null,
            )
        }
    }
}

/** Why *Save* can't be pressed, said by a tap on it: an amount over its limit, nothing typed, nothing changed, the time. */
@Composable
private fun TreatmentFormState.greyed(
    now: Instant,
    zone: ZoneId,
): Greyed? =
    greyedUnless(entries != null, limitsText())
        ?: greyedUnless(entries?.isNotEmpty() == true, stringResource(R.string.treatment_needs_amount))
        ?: greyedUnless(storedSet == null || touched, stringResource(R.string.treatment_needs_change))
        ?: time.greyed(now, zone)

@Composable
private fun limitsText(): String =
    stringResource(R.string.treatment_limits, TreatmentForm.MAX_UNITS.toInt(), TreatmentForm.MAX_GRAMS.toInt())

/** What is picked, for [TreatmentFormState.touched]: an entry's own minute is the same one however it was picked. */
private fun Moment.words(): String =
    when (this) {
        Moment.Now -> "now"
        is Moment.Ago -> "$minutes ago"
        is Moment.At -> "$day $minute"
    }

/** What is being typed is no time ("29"): neither now nor later. */
private fun MomentState.noTime(
    now: Instant,
    zone: ZoneId,
): Boolean = moment.instant(now, zone) != null && instant(now, zone) == null

/** The saved form's list takes whatever its parts save. */
private val SAVED =
    object : SaverScope {
        override fun canBeSaved(value: Any) = true
    }

/** Replaces the text (cursor at the end) only when it differs, so a field being typed in keeps its cursor. */
private fun TextFieldState.put(value: String) {
    if (text.toString() != value) setTextAndPlaceCursorAtEnd(value)
}

/** The form, kept through a rotation; [moment] = the time to start with (a pen read's injection), else now. */
@Composable
fun rememberTreatmentFormState(moment: Moment = Moment.Now): TreatmentFormState =
    rememberSaveable(saver = TreatmentFormState.Saver) { TreatmentFormState(moment = moment) }

/** The edit form for [t], kept across a configuration change. */
@Composable
fun rememberEditFormState(
    t: Treatment,
    zone: ZoneId,
): TreatmentFormState {
    val locale = LocalConfiguration.current.locales[0]
    return rememberSaveable(t.id, saver = TreatmentFormState.Saver) { TreatmentFormState.editing(t, locale, zone) }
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
 * [quick] (a pump user, adding): *Treatment* | *Set* where the title is ([QuickHeader]); the form is the pen user's, and
 * *Set* shows the set change's fields in its place ([SetRow]). The fields scroll, the title and the buttons stay
 * ([DialogFrame]).
 *
 * [voice]: the microphone (#200) fills in the fields from what the person says ([VoiceRow]); its options take the fields'
 * place, and *Save*'s, while they are open ([VoiceOptions]).
 *
 * One thing is open at a time (#315): a tap on the chip unfolds the time under the title line ([WhenPicker]) and the
 * keyboard leaves. *Now* and *min ago* fold it and bring the cursor back; a tap on a field, the arrow or back fold it
 * with its time kept. The calendar and the typed time take the fields' place meanwhile. [onUnfold] = it is about to.
 *
 * [sheet] = opened from the app (home's *Add treatment*, a row of a treatment list): the same form as the content of the
 * app's bottom sheet ([SukraraSheet] gives the surface and padding), and [onDelete] (an edit)
 * as a bin beside the title (#207 round 2: everything opened from a list is a sheet). Outside the app it stays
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
    /** A pump user's two sides (adding); null = the title as it is for a pen user. */
    quick: QuickActions? = null,
    /** Around a set change's row (the *Set* side, or an edited set change). */
    setRow: SetRowContext = SetRowContext(),
    onUnfold: () -> Unit = {},
    /** The microphone beside the note (adding a treatment); null = none. */
    voice: VoiceInput? = null,
) {
    val haptics = rememberHaptics()
    val resources = LocalResources.current
    val keyboard = LocalSoftwareKeyboardController.current
    val clock = minuteClock(now)
    val fields = remember { DialogFields() }
    val leaveFields = rememberLeaveFields(fields)
    // the side whose time is unfolded: the other one, however it came up, starts folded
    var unfolded by rememberSaveable { mutableStateOf<QuickSide?>(null) }
    // where the cursor was when the time unfolded, and where it goes back to
    var left by rememberSaveable { mutableStateOf<DialogField?>(null) }
    var returning by remember { mutableStateOf<DialogField?>(null) }
    val side = quick?.side ?: QuickSide.Treatment
    // the side shown: what the chip, the fields and the buttons are about
    val active = if (quick != null && side == QuickSide.Set) quick.set else form
    val open = unfolded == side
    // the set's cards: open like the time, so one closes the other
    var choosing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(side) {
        if (unfolded != side) unfolded = null
        if (side != QuickSide.Set && form.editing != TreatmentKind.SiteChange) choosing = false
    }
    val fold = { back: Boolean ->
        unfolded = null
        if (back) returning = left
        left = null
    }
    // the set side has nothing to say, an edit is of one kind
    val speaks = voice?.takeIf { side == QuickSide.Treatment && form.editing == null }
    val options = speaks?.options == true
    val unfold = {
        left = fields.at
        voice?.cancel()
        onUnfold()
        choosing = false
        active.time.calendar = false
        active.time.typing = false
        unfolded = side
    }
    val cursor = { field: DialogField ->
        fields.modifier(field) {
            choosing = false
            // a screen reader's double tap, or the keyboard's: the words are taken, as by a finger ([stops])
            if (speaks?.listening == true) speaks.tap()
            if (open) fold(false)
        }
    }
    BackHandler(enabled = open) { fold(false) }
    BackHandler(enabled = choosing) { choosing = false }
    BackHandler(enabled = speaks != null && (options || speaks.listening)) { speaks?.cancel() }
    // the keyboard leaves below: what is said is seen whole, with the buttons
    val quietFields = { then: () -> Unit ->
        {
            if (open) fold(false)
            onUnfold()
            then()
        }
    }
    val choose = { on: Boolean ->
        if (on) {
            if (open) fold(false)
            onUnfold()
        }
        choosing = on
    }
    // what needs the fields' room while the time is open
    val covered = options || (open && (active.time.calendar || active.time.typing))
    // what is being said isn't in the form yet: saved now, it would be lost and look logged
    val bringing = rememberCoroutineScope()
    val bring = remember { TreatmentKind.entries.associateWith { BringIntoViewRequester() } }
    val greyed = greyedUnless(speaks?.listening != true, stringResource(R.string.voice_save_waits)) ?: active.greyed(clock, zone)
    // what a press on *Save* only brought into sight, for a screen reader
    var onlyShown by remember { mutableStateOf("") }
    val show = { voice: VoiceInput, kind: TreatmentKind ->
        val amount = active.amounts().getValue(kind)
        onlyShown = resources.getString(R.string.voice_unsaved_amount, EntryWords.one(resources, NewEntry(kind, amount), emptyList()))
        // the fields may stand behind the calendar or the time that is typed
        if (covered) fold(false)
        bringing.launch {
            withTimeoutOrNull(SHOW_MS) {
                while (!voice.isInSight(kind)) {
                    bring.getValue(kind).bringIntoView()
                    withFrameNanos { }
                }
            }
            voice.brought(kind)
        }
    }
    val save: () -> Unit = {
        val at = now()
        val list = active.entries?.map { e -> if (e.kind in active.own) e.copy(at = active.at(e.kind, at, zone)) else e }
        val hidden = if (greyed == null && speaks?.unseen() == false) speaks.hidden() else null
        if (speaks?.unseen() == true || hidden != null) {
            // never saved unseen: the amount comes into sight, and the next press saves
            haptics.tick()
            hidden?.let { show(speaks!!, it) }
        } else if (greyed != null || list.isNullOrEmpty() || !active.canSave(at, zone)) {
            haptics.reject()
        } else {
            haptics.confirm()
            onSave(list, active.at(at, zone).takeIf { it != at })
        }
    }
    val entrance by rememberUpdatedState(awaitEntrance)
    // the set has no field to start in: the keyboard goes (its note is a tap away)
    LaunchedEffect(side) {
        if (side == QuickSide.Set) {
            voice?.cancel()
            leaveFields()
        }
    }
    val hearing = options || speaks?.listening == true
    // the box over the amounts, and the microphone in it: to stop, or to say it again
    val box = !options && !open && speaks != null && (speaks.listening || speaks.result != null)
    val boxed = box && speaks?.result?.failed != false
    LaunchedEffect(hearing) { if (hearing) leaveFields() }
    LaunchedEffect(form.rapid, form.long, form.carbs) {
        speaks?.typed()
        onlyShown = ""
    }
    // now it can be said, and what came of it: felt, so a screen reader needs no words over the microphone
    LaunchedEffect(voice) {
        voice?.moments?.collect {
            when (it) {
                VoiceMoment.Ready -> haptics.toggle(true)
                VoiceMoment.Filled -> haptics.confirm()
                VoiceMoment.Nothing -> haptics.reject()
            }
        }
    }
    // understood, the first amount is what there is to look at: large text leaves no room for all of it under the words
    LaunchedEffect(speaks?.result) {
        val first = speaks?.result?.filledIn?.minOrNull() ?: return@LaunchedEffect
        // once it is laid out under the words' new lines
        repeat(2) { withFrameNanos { } }
        bring.getValue(first).bringIntoView()
    }
    val optionsTitle = stringResource(R.string.voice_start)
    // nor has the time, until it is typed
    LaunchedEffect(open) { if (open) leaveFields() }
    // nor have the sets' cards
    LaunchedEffect(choosing) { if (choosing) leaveFields() }
    val title = stringResource(if (side == QuickSide.Set && quick != null) setChangeTitle(quick.word) else editTitle(form.editing))

    // the switch has no title to read: the window says which side it is on
    DialogSurface(
        sheet,
        when {
            options -> modifier.semantics { paneTitle = optionsTitle }
            quick == null -> modifier
            else -> modifier.semantics { paneTitle = title }
        },
    ) {
        DialogFrame(
            padding = if (sheet) 0.dp else 24.dp,
            // what is heard is in sight, and why it wasn't understood, whatever was scrolled away
            top =
                when {
                    open || options -> open to options
                    speaks?.listening == true -> speaks.listening
                    else -> speaks?.result?.takeIf { it.failed }
                },
            header = {
                val label = whenLabel(active, zone, clock, CardWords.of(LocalContext.current.resources))
                val later = !open && active.later(clock, zone)
                val chip: @Composable (Boolean) -> Unit = { arrow ->
                    val tap = {
                        haptics.tick()
                        if (open) fold(false) else unfold()
                    }
                    WhenChip(label, arrow, open, later, tap, Modifier.justMoved(speaks))
                }
                if (options) {
                    // a page of its own: its name, and nothing of the form's
                    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                        Text(optionsTitle, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                    }
                } else if (quick != null) {
                    // correcting the change just logged: its bin; not over the lock screen (a touch in a pocket)
                    QuickHeader(quick, label, if (later) CHIP_ERROR else 0.dp, onDelete.takeIf { lock == null }, chip)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                title,
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                            )
                            // an entry opened from a list: *Delete* is the bin beside its title
                            if (sheet && onDelete != null) DeleteIcon(onDelete)
                        }
                        Spacer(Modifier.width(8.dp))
                        chip(true)
                    }
                }
            },
            actions = {
                Box(Modifier.padding(top = GAP)) {
                    // words only, in the sheet too (#315)
                    if (speaks != null && options) {
                        val (words, why) = voiceGo(speaks)
                        DialogActions(
                            why,
                            lock,
                            null,
                            speaks::cancel,
                            speaks::go,
                            cancelWord = stringResource(R.string.voice_back),
                            saveWord = words,
                            ring = false,
                        )
                    } else {
                        // the countdown stands still while it listens: a ring that doesn't move looks broken
                        val runs = speaks?.listening != true
                        DialogActions(greyed, lock, onOpenApp, onCancel, save, ring = runs, voice = voice)
                    }
                }
            },
        ) {
            // keeps drawing its side's time while it folds
            var picked by remember { mutableStateOf(active.time) }
            if (open) picked = active.time
            // one time for all: the fields' own ones are seen to go, and TalkBack is told
            var forAll by remember { mutableStateOf(false) }
            LaunchedEffect(active.moment) { if (active.oneTime(picked = false)) forAll = true }
            LaunchedEffect(active.own.isEmpty()) { if (active.own.isNotEmpty()) forAll = false }
            Reveal(open) {
                Box(Modifier.padding(top = GAP)) {
                    WhenPicker(picked, clock, zone, onDone = {
                        if (active.oneTime(picked = true)) forAll = true
                        fold(true)
                    })
                }
            }
            val time = whenLabel(active, zone, clock, CardWords.of(resources))
            val forAllWords = stringResource(R.string.treatment_time_for_all, time)
            Announcement(onlyShown.ifEmpty { if (forAll) forAllWords else "" })
            Reveal(options) { speaks?.let { VoiceOptions(it) } }
            VoiceBox(speaks, box, boxed, quietFields { speaks?.tap() }, quietFields { speaks?.open() }) { said ->
                // each with its time, once where all have the same: *6u de rápida · 18u de lenta, hace 20 min*
                val times = said.map { ownTime(form, it.kind, zone, clock, form.moment.takeIf { m -> m != Moment.Now || it.time != null }) }
                val same = times.distinct().size == 1
                said.indices.joinToString(" · ") { i ->
                    val one = EntryWords.one(resources, NewEntry(said[i].kind, said[i].amount), emptyList())
                    listOfNotNull(one, times[i].takeIf { !same || i == said.lastIndex }).joinToString(", ")
                }
            }
            val reduced = LocalReducedMotion.current
            val slide = with(LocalDensity.current) { Motion.SHARED_AXIS_SLIDE.roundToPx() }
            AnimatedContent(
                side,
                transitionSpec = {
                    Motion.sharedAxisX(targetState == QuickSide.Set, slide, reduced) using SizeTransform(clip = false)
                },
                label = "side",
            ) { shown ->
                // the field given the cursor already: the fields coming back from under the calendar don't take it again
                var given by remember(side) { mutableStateOf<TreatmentKind?>(null) }
                Reveal(!covered) {
                    // beside the fields it focuses: they exist once this is composed
                    LaunchedEffect(focus, side) {
                        if (side == QuickSide.Set) return@LaunchedEffect
                        // editing: that kind's field (or the note); adding: [focus], once known
                        val kind = form.editing ?: focus ?: return@LaunchedEffect
                        if (given == kind) return@LaunchedEffect
                        given = kind
                        // a dialog turned with its time open stays so
                        if (open) return@LaunchedEffect
                        // in the sheet: once it starts rising, so the keyboard comes up with it
                        entrance()
                        // opened to be spoken to (the icon's shortcut): a cursor would end the listening
                        if (voice?.listening == true || voice?.options == true) return@LaunchedEffect
                        fields.focus(
                            when (kind) {
                                TreatmentKind.Note, TreatmentKind.SiteChange -> DialogField.Note
                                TreatmentKind.Carbs -> DialogField.Carbs
                                TreatmentKind.LongInsulin -> DialogField.Long
                                TreatmentKind.RapidInsulin -> DialogField.Rapid
                            },
                        )
                    }
                    LaunchedEffect(returning) {
                        fields.focus(returning ?: return@LaunchedEffect)
                        // the cursor may not have left yet, only the keyboard
                        keyboard?.show()
                        returning = null
                    }
                    // optional lines (draft, quiet, limits) carry their own top gap inside their reveal, so they slide in
                    // and out without a gap that jumps
                    if (shown == QuickSide.Set && quick != null) {
                        SetFields(quick.set, setRow, zone, clock, choosing, choose, cursor, save)
                    } else if (form.editing == TreatmentKind.SiteChange) {
                        SetFields(form, setRow, zone, clock, choosing, choose, cursor, save)
                    } else {
                        DraftRow(draft, zone)
                        Column(Modifier.stops(speaks)) {
                            AmountFields(form, speaks, zone, clock, bring, cursor)
                            Spacer(Modifier.height(GAP))
                            VoiceRow(speaks, boxed, quietFields { speaks?.tap() }) {
                                NoteField(form, save, Modifier.fillMaxWidth().then(cursor(DialogField.Note)).testTag("treatment-note"))
                            }
                        }
                        penLine?.let { line -> Box(Modifier.padding(top = GAP)) { line() } }
                        QuietLine(form, quiet, zone, clock)
                        Reveal(form.entries == null) {
                            Text(
                                limitsText(),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier =
                                    Modifier
                                        .padding(top = GAP)
                                        .semantics { liveRegion = LiveRegionMode.Polite }
                                        .testTag("treatment-limits"),
                            )
                        }
                        // a new entry the phone refuses is offered again by its notification; an edit stays here
                        if (form.editing != null) ProblemLine(setRow.problem)
                    }
                }
            }
        }
    }
}

/** A set change's fields: the set that went in, and its note (where it went in). */
@Composable
private fun SetFields(
    form: TreatmentFormState,
    context: SetRowContext,
    zone: ZoneId,
    now: Instant,
    choosing: Boolean,
    onChoosing: (Boolean) -> Unit,
    cursor: (DialogField) -> Modifier,
    save: () -> Unit,
) {
    Column(Modifier.padding(top = GAP), verticalArrangement = Arrangement.spacedBy(GAP)) {
        SetRow(form, context, zone, now, choosing, onChoosing)
        Column {
            NoteField(form, save, Modifier.fillMaxWidth().then(cursor(DialogField.Note)).testTag("treatment-note"))
            ProblemLine(context.problem)
        }
    }
}

/** What the last *Save* or *Delete* couldn't store ([SetRowContext.problem]). */
@Composable
private fun ProblemLine(problem: String?) {
    // keeps the last text while the line slides out
    var said by remember { mutableStateOf("") }
    problem?.let { said = it }
    Reveal(problem != null) {
        Text(
            said,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier =
                Modifier
                    .padding(top = GAP)
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .testTag("treatment-problem"),
        )
    }
}

/** The time of a kind that has one of its own, in the middle of a sentence (*hace 1 h*, *ayer 21:00*); else [shared]'s, null = none. */
@Composable
private fun ownTime(
    form: TreatmentFormState,
    kind: TreatmentKind,
    zone: ZoneId,
    now: Instant,
    shared: Moment? = null,
): String? {
    val moment = form.own[kind] ?: shared ?: return null
    val words = CardWords.of(LocalResources.current)
    return momentLabel(moment, form.at(kind, now, zone), zone, now, words).replaceFirstChar { it.lowercase() }
}

/**
 * The amounts side by side, one under the other where the longest label doesn't fit its field (large text, a small
 * phone), so none is ever cut; editing: its kind's only.
 */
@Composable
private fun AmountFields(
    form: TreatmentFormState,
    voice: VoiceInput?,
    zone: ZoneId,
    now: Instant,
    bring: Map<TreatmentKind, BringIntoViewRequester>,
    cursor: (DialogField) -> Modifier,
) {
    val editing = form.editing
    if (editing == TreatmentKind.Note) return
    // *Lenta · hace 1 h*: where TalkBack reads it with the amount. With two times each amount says its own, *Rápida · ahora* too
    val amounts = form.amounts()
    val name: @Composable (TreatmentKind, Int) -> String = { kind, id ->
        val shared = form.moment.takeIf { form.own.isNotEmpty() && kind in amounts }
        listOfNotNull(stringResource(id), ownTime(form, kind, zone, now, shared)).joinToString(" · ")
    }
    val rapid = name(TreatmentKind.RapidInsulin, R.string.treatment_rapid)
    val long = name(TreatmentKind.LongInsulin, R.string.treatment_long)
    val carbs = name(TreatmentKind.Carbs, R.string.treatment_carbs)
    val fields: @Composable (Modifier) -> Unit = { m ->
        if (editing == null || editing == TreatmentKind.RapidInsulin) {
            TreatmentAmountField(
                form.rapidText,
                "rapid",
                m
                    .then(cursor(DialogField.Rapid))
                    .justFilled(form, voice, TreatmentKind.RapidInsulin, bring.getValue(TreatmentKind.RapidInsulin))
                    .testTag("treatment-rapid"),
                name = rapid,
                doubt = voice.doubts(TreatmentKind.RapidInsulin),
            )
        }
        if (editing == null || editing == TreatmentKind.LongInsulin) {
            TreatmentAmountField(
                form.longText,
                "long",
                m
                    .then(cursor(DialogField.Long))
                    .justFilled(form, voice, TreatmentKind.LongInsulin, bring.getValue(TreatmentKind.LongInsulin))
                    .testTag("treatment-long"),
                name = long,
                doubt = voice.doubts(TreatmentKind.LongInsulin),
            )
        }
        if (editing == null || editing == TreatmentKind.Carbs) {
            TreatmentAmountField(
                form.carbsText,
                "carbs",
                m
                    .then(cursor(DialogField.Carbs))
                    .justFilled(form, voice, TreatmentKind.Carbs, bring.getValue(TreatmentKind.Carbs))
                    .testTag("treatment-carbs"),
                name = carbs,
                doubt = voice.doubts(TreatmentKind.Carbs),
            )
        }
    }
    val names = mapOf(TreatmentKind.RapidInsulin to rapid, TreatmentKind.LongInsulin to long, TreatmentKind.Carbs to carbs)
    val style = MaterialTheme.typography.bodySmall
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val longest =
        with(density) {
            names.maxOf { (kind, name) ->
                measurer.measure(name, style, maxLines = 1).size.width + (LABEL_ROOM + if (voice.doubts(kind)) MARK else 0.dp).roundToPx()
            }
        }
    // one layout for both, so the fields exist as soon as the dialog does: the cursor waits in one of them
    Layout({ fields(Modifier) }, Modifier.padding(top = GAP).fillMaxWidth()) { all, c ->
        val gap = 8.dp.roundToPx()
        val third = (c.maxWidth - 2 * gap) / 3
        val stack = editing != null || longest > third
        val w = if (stack) c.maxWidth else third
        val placed = all.map { it.measure(c.copy(minWidth = w, maxWidth = w, minHeight = 0)) }
        val height = if (stack) placed.sumOf { it.height } + gap * (placed.size - 1) else placed.maxOf { it.height }
        layout(c.maxWidth, height) {
            var at = 0
            for (f in placed) {
                if (stack) f.placeRelative(0, at) else f.placeRelative(at, 0)
                at += (if (stack) f.height else w) + gap
            }
        }
    }
}

@Composable
internal fun DeleteIcon(onDelete: () -> Unit) {
    IconButton(onDelete, Modifier.testTag("treatment-delete")) {
        Icon(
            painterResource(DsR.drawable.ds_ic_delete),
            contentDescription = stringResource(R.string.treatment_delete),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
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

/**
 * The action row, words only: *Open Sukrara* / *Unlock* at the start, *Cancel* (the countdown) and *Save*. *Delete* is
 * never here: it is the bin on the title line.
 */
@Composable
private fun DialogActions(
    greyed: Greyed?,
    lock: LockInfo?,
    onOpenApp: (() -> Unit)?,
    onCancel: () -> Unit,
    save: () -> Unit,
    cancelWord: String = stringResource(R.string.treatment_cancel),
    saveWord: String = stringResource(R.string.treatment_save),
    /** The countdown shows on *Cancel*; it stands still behind the microphone's options. */
    ring: Boolean = true,
    /** Told of a finger on *Save*, greyed or not ([VoiceInput.press]). */
    voice: VoiceInput? = null,
) {
    Box {
        DialogActionRow(
            start =
                when {
                    onOpenApp == null && lock == null -> {
                        null
                    }

                    else -> {
                        { StartAction(lock, onOpenApp) }
                    }
                },
        ) {
            CountdownCancel(lock.takeIf { ring }, cancelWord, onCancel)
            Spacer(Modifier.width(8.dp))
            Greyable(greyed, Modifier.pressed(voice)) { usable ->
                Button(onClick = save, enabled = usable, modifier = Modifier.testTag("treatment-save")) {
                    Text(saveWord)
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
 * One amount: the app's text field ([SukraraTextField], #315: one look with the moment picker), its label always small
 * at the top with the kind's marker, the unit shown throughout and the digits large. A label floating up and down resized
 * the field and the dialog while it moved (#181, `TreatmentDialogHeightTest`); this way nothing moves with the focus.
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
    /** Its label where it says more than the kind (its own time). */
    name: String? = null,
    /** Its amount deserves a second look, which the voice box explains. */
    doubt: Boolean = false,
) {
    val label =
        name ?: stringResource(
            when (kind) {
                "rapid" -> R.string.treatment_rapid
                "long" -> R.string.treatment_long
                else -> R.string.treatment_carbs
            },
        )
    val grams = kind == "carbs"
    val invalid = TreatmentForm.parse(state.text.toString(), grams) == TreatmentForm.Amount.Invalid
    SukraraTextField(
        state = state,
        modifier = modifier,
        inputTransformation = AmountInput,
        textStyle = MaterialTheme.typography.titleLarge,
        label = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TreatmentKindLabel(kind, label)
                if (doubt) {
                    Icon(
                        painterResource(DsR.drawable.ds_ic_warning),
                        stringResource(R.string.voice_why_odd),
                        Modifier.padding(start = 4.dp).size(16.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        suffix = { Text(stringResource(if (grams) R.string.treatment_unit_g else R.string.treatment_unit_u)) },
        isError = invalid,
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
 * label (always at the top, like the amounts'), empty while empty (#181: no example), the byte count from 20 bytes
 * before the limit. Done saves.
 */
@Composable
private fun NoteField(
    form: TreatmentFormState,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bytes = form.note.toByteArray().size
    SukraraTextField(
        state = form.noteText,
        modifier = modifier,
        inputTransformation = NoteInput,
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

/** No line breaks and at most [TreatmentForm.NOTE_BYTES] bytes. */
private val NoteInput =
    InputTransformation {
        val typed = toString()
        val kept = TreatmentForm.clip(typed.replace('\n', ' '), TreatmentForm.NOTE_BYTES)
        if (kept != typed) replace(0, length, kept)
    }

/**
 * What saving these entries quiets on this phone ("Highs quiet for 45 min · lows quiet for 15 min"), from the filled
 * fields and the chosen time; slides in and out as the fields change.
 */
@Composable
private fun QuietLine(
    form: TreatmentFormState,
    rules: QuietRules,
    zone: ZoneId,
    now: Instant,
) {
    val words = CardWords.of(LocalContext.current.resources)
    // a time later than now isn't saved: it quiets nothing. Each counts from its own time
    val note =
        form.at(TreatmentKind.RapidInsulin, now, zone)?.let { at ->
            QuietNote.of(
                rules,
                rapid = TreatmentForm.parse(form.rapid, grams = false) is TreatmentForm.Amount.Valid,
                carbs = TreatmentForm.parse(form.carbs, grams = true) is TreatmentForm.Amount.Valid,
                at = at,
                now = now,
                carbsAt = form.at(TreatmentKind.Carbs, now, zone) ?: at,
            )
        }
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
private fun LockAnnouncement(on: Boolean) =
    Announcement(if (on) pluralStringResource(R.plurals.treatment_lock_closes_in, 10, 10) else "")

/** [text] said to TalkBack once, as it comes; nothing to see. */
@Composable
private fun Announcement(text: String) {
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
    word: String,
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
            Text(word)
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
 * The M3 scrim behind a dialog opened over the treatment dialog (*Already logged by your pen?*). The quick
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

internal const val STACK_FONT_SCALE = 1.3f

/** The gap between the dialog's parts (the PoC's). */
private val GAP = 16.dp

/** What a label has beside its words: the kind's marker with its gap, and the box's padding. */
private val LABEL_ROOM = 42.dp

/** The note's byte count shows from this many bytes before the limit. */
private const val NOTE_COUNT_FROM = 20

/** What the warning beside a label takes. */
private val MARK = 20.dp

/** The longest that an amount takes into sight, the time folding away before it (ms). */
private const val SHOW_MS = 1_000L
