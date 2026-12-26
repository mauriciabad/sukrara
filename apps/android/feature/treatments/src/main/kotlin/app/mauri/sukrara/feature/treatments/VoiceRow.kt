// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.content.res.Resources
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.assistants.OddAmount
import app.mauri.sukrara.core.model.assistants.SaidTreatment
import app.mauri.sukrara.core.model.assistants.Unclear
import app.mauri.sukrara.core.model.assistants.Why
import app.mauri.sukrara.designsystem.dialog.DialogRadio
import app.mauri.sukrara.designsystem.field.highContrast
import app.mauri.sukrara.designsystem.form.ButtonChoice
import app.mauri.sukrara.designsystem.form.ChoiceButtons
import app.mauri.sukrara.designsystem.form.Moment
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * The microphone at the end of the note's line, outside every field and in a colour of its own: Material's microphone *inside* a
 * field says that field takes speech, and this one fills in the form. While [boxed] it stands in the box over the amounts ([VoiceBox]):
 * *stop*, and *again* after a sentence that filled in nothing, are in sight wherever the form was scrolled, and the note has the whole line.
 */
@Composable
internal fun VoiceRow(
    voice: VoiceInput?,
    boxed: Boolean,
    onTap: () -> Unit,
    note: @Composable () -> Unit,
) {
    val room by animateDpAsState(if (voice == null || boxed) 0.dp else 64.dp, Motion.fastSpatial(LocalReducedMotion.current), "room")
    Row(Modifier.fillMaxWidth()) {
        Box(Modifier.weight(1f)) { note() }
        Box(Modifier.width(room.coerceAtLeast(0.dp)).height(56.dp)) {
            if (voice != null && !boxed) {
                Box(Modifier.align(Alignment.CenterEnd).wrapContentWidth(Alignment.End, unbounded = true)) { VoiceButton(voice, onTap) }
            }
        }
    }
}

/** Starts and stops it; behind its icon, how loud it hears. */
@Composable
private fun VoiceButton(
    voice: VoiceInput,
    onTap: () -> Unit,
    size: Dp = 56.dp,
) {
    val reduced = LocalReducedMotion.current
    val colors = MaterialTheme.colorScheme
    val on = voice.listening
    val box by animateColorAsState(if (on) colors.primary else colors.secondaryContainer, Motion.defaultEffects(reduced), "box")
    val ink by animateColorAsState(if (on) colors.onPrimary else colors.onSecondaryContainer, Motion.defaultEffects(reduced), "ink")
    val corner by animateFloatAsState(if (on) 16f else size.value / 2, Motion.fastSpatial(reduced), label = "corner")
    val loud by animateFloatAsState(if (on && !reduced) voice.level else 0f, Motion.fastSpatial(reduced), label = "loud")
    // the last words are on their way: nothing to stop any more
    val waiting = on && voice.ended
    val says =
        stringResource(
            when {
                waiting -> R.string.voice_starting
                on -> R.string.voice_stop
                else -> R.string.voice_start
            },
        )
    val greyed =
        greyedUnless(voice.any, stringResource(R.string.voice_none))
            ?: greyedUnless(!voice.waits, stringResource(R.string.voice_alert_ahead))
    Greyable(greyed) { usable ->
        Surface(
            onClick = onTap,
            enabled = usable,
            modifier =
                Modifier
                    .size(size)
                    .semantics {
                        role = Role.Button
                        contentDescription = says
                    }.testTag("treatment-voice"),
            shape = RoundedCornerShape(corner.coerceAtLeast(0f).dp),
            color = if (usable) box else box.copy(alpha = 0.38f),
            contentColor = if (usable) ink else ink.copy(alpha = 0.38f),
            border = if (highContrast()) BorderStroke(1.dp, colors.outline) else null,
        ) {
            // inside the button, where no scrolling cuts it
            val inside =
                Modifier.fillMaxSize().drawBehind {
                    if (loud >
                        0f
                    ) {
                        drawCircle(ink, this.size.minDimension / 2 * loud, alpha = 0.24f)
                    }
                }
            Box(inside, contentAlignment = Alignment.Center) {
                if (waiting) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = ink, strokeWidth = 2.dp)
                } else {
                    Icon(painterResource(if (on) DsR.drawable.ds_ic_stop else DsR.drawable.ds_ic_mic), contentDescription = null)
                }
            }
        }
    }
}

/**
 * Over the amounts it fills in: the language and who hears, always there to change, then what is heard as it comes. When the person
 * has stopped it stays, with the words as they were heard and what of them needs a look. TalkBack is told first what went into the
 * form ([filled], in words), and nothing while the microphone would hear it.
 */
@Composable
internal fun VoiceBox(
    voice: VoiceInput?,
    show: Boolean,
    /** The microphone stands here, not beside the note. */
    boxed: Boolean,
    onTap: () -> Unit,
    onOptions: () -> Unit,
    filled: @Composable (List<SaidTreatment>) -> String,
) {
    val on = voice?.listening == true
    // keeps the last lines while they slide out
    var last by remember { mutableStateOf<VoiceResult?>(null) }
    voice?.result?.let { last = it }
    val colors = MaterialTheme.colorScheme
    val line =
        when {
            on -> BorderStroke(2.dp, colors.primary)
            highContrast() -> BorderStroke(1.dp, colors.outline)
            else -> null
        }
    Reveal(show) {
        if (voice == null) return@Reveal
        Surface(
            modifier = Modifier.padding(top = 16.dp).fillMaxWidth().testTag(if (on) "treatment-listening" else "treatment-heard"),
            shape = OutlinedTextFieldDefaults.roundedShape,
            color = colors.surfaceContainerLowest,
            border = line,
        ) {
            Column(Modifier.padding(start = 16.dp, end = 8.dp, bottom = 12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { WhoHears(voice, onOptions) }
                    if (boxed) Box(Modifier.padding(top = 8.dp)) { VoiceButton(voice, onTap, 48.dp) }
                }
                if (on) Hearing(voice) else last?.let { HeardLines(it, filled) }
            }
        }
    }
}

/** *Español · En este móvil*: a tap changes them. */
@Composable
private fun WhoHears(
    voice: VoiceInput,
    onOptions: () -> Unit,
) {
    val tint = MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .clickable(onClickLabel = stringResource(R.string.voice_change), role = Role.Button, onClick = onOptions)
            .heightIn(min = 48.dp)
            .testTag("treatment-voice-who"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val who = voice.name?.takeIf { voice.hears == VoiceHears.Service } ?: stringResource(R.string.voice_here)
        Text(
            "${voice.language.label} · $who",
            Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.labelLarge,
            color = tint,
        )
        Icon(painterResource(DsR.drawable.ds_ic_arrow_drop_down), contentDescription = null, Modifier.size(20.dp), tint = tint)
    }
}

/** The words as they come, an example until the first; a tap on them is *stop*, never the loss of what was said. */
@Composable
private fun Hearing(voice: VoiceInput) {
    val stop = stringResource(R.string.voice_stop)
    val text = Modifier.padding(end = 8.dp).fillMaxWidth().clickable(onClickLabel = stop) { voice.tap() }
    if (voice.words.isEmpty()) {
        Text(
            if (voice.ready) {
                stringResource(R.string.voice_listening, stringResource(voice.language.sentence))
            } else {
                stringResource(R.string.voice_starting)
            },
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = LINES,
        )
    } else {
        Text(voice.words, text, style = MaterialTheme.typography.bodyLarge, minLines = LINES)
    }
}

/** As many as the example takes: the box doesn't shrink at the first word. */
private const val LINES = 2

@Composable
private fun HeardLines(
    r: VoiceResult,
    filled: @Composable (List<SaidTreatment>) -> String,
) {
    val res = LocalResources.current
    val why = whyNot(res, r)
    val odd = r.odd.mapNotNull { t -> t.odd?.let { oddText(res, t, it) } } + r.cut.map { cutText(res, it) }
    val kept = if (r.kept && !r.unsaved) stringResource(R.string.voice_kept) else null
    // not twice: the reason says the words that nobody understood
    val heard =
        r.words
            .takeIf { it.isNotEmpty() && it != r.said?.unclear?.words }
            ?.let { stringResource(R.string.voice_heard, it) }
    val went =
        r.said
            ?.treatments
            .orEmpty()
            .ifEmpty { null }
            ?.let { stringResource(R.string.voice_filled, filled(it)) }
            // as it was when the sentence ended: *6 min ago*, *7 min ago* would be read out again each minute
            .let { now -> remember(r) { now } }
    val gone =
        r.said
            ?.removes
            .orEmpty()
            .ifEmpty { null }
            ?.let { all -> stringResource(R.string.voice_emptied, all.joinToString(", ") { kindName(res, it) }) }
    val unsaved = if (r.unsaved) stringResource(R.string.voice_unsaved) else null
    val more = if (r.more) stringResource(R.string.voice_more) else null
    // the warning right behind the amounts it is about
    val all = listOfNotNull(went, gone) + odd + listOfNotNull(heard, why, kept, unsaved, more)
    val spoken = all.joinToString(". ") { it.removeSuffix(".") }
    Column(
        Modifier.padding(end = 8.dp).semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
            contentDescription = spoken
        },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        heard?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        val line = MaterialTheme.typography.bodyMedium
        gone?.let { Text(it, style = line) }
        why?.let { Text(it, style = line) }
        odd.forEach {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(painterResource(DsR.drawable.ds_ic_warning), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                Text(it, style = line, color = MaterialTheme.colorScheme.error)
            }
        }
        kept?.let { Text(it, style = line, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        unsaved?.let { Text(it, style = line) }
        more?.let { Text(it, style = line, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** A short tint over a field the last sentence changed, or that lost its own time: which ones is seen at a glance. */
@Composable
internal fun Modifier.justFilled(
    form: TreatmentFormState,
    voice: VoiceInput?,
    kind: TreatmentKind,
    /** Brings the field into sight ([VoiceInput.hidden]). */
    bring: BringIntoViewRequester,
): Modifier {
    val result = voice?.result
    // gone from the dialog (the calendar, a pump user's *Set*) it isn't in sight
    DisposableEffect(voice, kind) { onDispose { voice?.sees(kind, false) } }
    return bringIntoViewRequester(bring)
        .onGloballyPositioned {
            // what the scrolling, the buttons and the keyboard leave of it. The amount is at the bottom, so nearly all counts
            voice?.sees(kind, it.boundsInRoot().height >= it.size.height * SEEN)
        }.marked(voice.doubts(kind))
        .tinted(tint(result, result?.put?.contains(kind) == true, form.own[kind]), OutlinedTextFieldDefaults.roundedShape)
}

/** The last sentence left a warning about this kind's amount. */
internal fun VoiceInput?.doubts(kind: TreatmentKind): Boolean = this?.result?.let { r -> (r.odd + r.cut).any { it.kind == kind } } == true

/** An amount to look at has it at its field too, not only in the box, which may be scrolled away. */
@Composable
private fun Modifier.marked(on: Boolean): Modifier {
    if (!on) return this
    val color = MaterialTheme.colorScheme.error
    val shape = OutlinedTextFieldDefaults.roundedShape
    return drawWithContent {
        drawContent()
        drawOutline(shape.createOutline(size, layoutDirection, this), color, style = Stroke(2.dp.toPx()))
    }
}

/** While it listens a tap on the form's fields is *stop*: a finger that tapped the microphone there loses no sentence to a cursor. */
internal fun Modifier.stops(voice: VoiceInput?): Modifier =
    if (voice?.listening != true) {
        this
    } else {
        pointerInput(voice) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).consume()
                waitForUpOrCancellation(PointerEventPass.Initial)?.let {
                    it.consume()
                    voice.tap()
                }
            }
        }
    }

/** The same over the time button when the sentence moved it: a lost *ahora* must not pass for now. */
@Composable
internal fun Modifier.justMoved(voice: VoiceInput?): Modifier =
    tinted(tint(voice?.result, voice?.result?.moved == true, null), CircleShape)

/** Tells [VoiceInput.press] of the finger on *Save*: also while that is greyed, for it would press it as it lifts. */
internal fun Modifier.pressed(voice: VoiceInput?): Modifier =
    if (voice == null) {
        this
    } else {
        pointerInput(voice) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                try {
                    voice.press(true)
                    // the last pass: the button has had the finger's end by then
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                    } while (event.changes.any { it.pressed })
                } finally {
                    voice.press(false)
                }
            }
        }
    }

/** Runs for each sentence that [changed] the place, and as its [own] time goes: the time button has set one for all. */
@Composable
private fun tint(
    result: VoiceResult?,
    changed: Boolean,
    own: Moment?,
): Animatable<Float, AnimationVector1D> {
    val tint = remember { Animatable(0f) }
    var had by remember { mutableStateOf(own) }
    LaunchedEffect(result, own) {
        val went = had != null && own == null
        had = own
        // a colour that fades moves nothing: also with reduced motion
        if (!went && !changed) return@LaunchedEffect
        tint.snapTo(TINT)
        tint.animateTo(0f, tween(TINT_MS))
    }
    return tint
}

@Composable
private fun Modifier.tinted(
    tint: Animatable<Float, AnimationVector1D>,
    shape: Shape,
): Modifier {
    val color = MaterialTheme.colorScheme.primary
    return drawWithContent {
        drawContent()
        if (tint.value > 0f) drawOutline(shape.createOutline(size, layoutDirection, this), color, alpha = tint.value)
    }
}

/** How much of a field has to be in sight for its amount to be seen. */
private const val SEEN = 0.9f
private const val TINT = 0.32f
private const val TINT_MS = 900

/** Why nothing was filled in, in the texts every app has (contracts/assistants/sentences/texts.json); null = it was. */
private fun whyNot(
    res: Resources,
    r: VoiceResult,
): String? {
    val unclear = r.said?.unclear
    return when {
        r.fail != null -> failText(r)?.let { res.getString(it, r.service) }

        // *guárdalo* alone has an answer of its own
        unclear == null || unclear.why == Why.Odd || r.unsaved -> null

        else -> whyText(res, unclear, r.language)
    }
}

private fun failText(r: VoiceResult): Int? =
    when (r.fail) {
        null -> null
        VoiceFail.Silence -> R.string.voice_silence
        VoiceFail.NoConnection -> if (r.service != null) R.string.voice_no_connection else R.string.voice_again
        VoiceFail.NoMicrophone -> R.string.voice_no_microphone
        VoiceFail.Alert -> R.string.voice_alert
        VoiceFail.NotAllowed, VoiceFail.NoLanguage, VoiceFail.Again -> R.string.voice_again
    }

private fun kindName(
    res: Resources,
    kind: TreatmentKind,
): String =
    res.getString(
        when (kind) {
            TreatmentKind.LongInsulin -> R.string.voice_kind_long
            TreatmentKind.Carbs -> R.string.voice_kind_carbs
            else -> R.string.voice_kind_rapid
        },
    )

/** Why an amount wants a look: *¿18u de rápida? Es lo que sueles ponerte de lenta*. */
internal fun oddText(
    res: Resources,
    t: SaidTreatment,
    odd: OddAmount,
): String {
    val text =
        when (odd) {
            OddAmount.Far -> R.string.voice_odd_far
            OddAmount.OtherInsulin -> R.string.voice_odd_other_insulin
            OddAmount.Kind -> R.string.voice_odd_kind
            OddAmount.Amount -> R.string.voice_odd_amount
            OddAmount.Half -> R.string.voice_odd_half
            OddAmount.Few -> R.string.voice_odd_few
        }
    val other = if (t.kind == TreatmentKind.LongInsulin) TreatmentKind.RapidInsulin else TreatmentKind.LongInsulin
    return res.getString(text, EntryWords.amount(res, t.kind, t.amount), kindName(res, t.kind), kindName(res, other))
}

/** It may be half of another amount: the microphone stopped while a voice was still heard. */
private fun cutText(
    res: Resources,
    t: SaidTreatment,
): String = res.getString(R.string.voice_cut, EntryWords.amount(res, t.kind, t.amount), kindName(res, t.kind))

/** Why the sentence isn't clear, and what to say instead, in the [language] that is listened to. */
internal fun whyText(
    res: Resources,
    u: Unclear,
    language: VoiceLanguage,
): String {
    val text =
        when (u.why) {
            Why.Nothing -> R.string.voice_why_nothing
            Why.Unknown -> R.string.voice_why_unknown
            Why.Kind -> R.string.voice_why_kind
            Why.NoAmount -> R.string.voice_why_no_amount
            Why.Twice -> R.string.voice_why_twice
            Why.SameAmount -> R.string.voice_why_same_amount
            Why.Correction -> R.string.voice_why_correction
            Why.Limit -> R.string.voice_why_limit
            Why.Time -> R.string.voice_why_time
            Why.Odd -> R.string.voice_why_odd
        }
    return res.getString(text, u.words, res.getString(language.sentence))
}

/** Before the first time, and from the listening box: what it does, the language, and who hears it. */
@Composable
internal fun VoiceOptions(voice: VoiceInput) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 16.dp).testTag("treatment-voice-options")) {
        Text(
            stringResource(R.string.voice_about, stringResource(voice.language.sentence)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ChoiceButtons(
            VoiceLanguage.entries.map { ButtonChoice(listOf(it.label)) },
            voice.language.ordinal,
            { voice.pick(VoiceLanguage.entries[it]) },
        )
        val offer = voice.offer
        // who hears is never below the fold when *Speak* can be pressed (large text)
        val chosen = remember { BringIntoViewRequester() }
        LaunchedEffect(voice.hears, offer) { chosen.bringIntoView() }
        val inSight = { who: VoiceHears -> if (voice.hears == who) Modifier.bringIntoViewRequester(chosen) else Modifier }
        Column(Modifier.selectableGroup()) {
            DialogRadio(
                text = stringResource(R.string.voice_here),
                sub =
                    when (offer?.phone) {
                        OnPhone.Download -> stringResource(R.string.voice_here_download)
                        OnPhone.Coming -> stringResource(R.string.voice_here_coming)
                        OnPhone.Ready -> stringResource(R.string.voice_here_about)
                        else -> null
                    },
                selected = voice.hears == VoiceHears.Phone,
                modifier = inSight(VoiceHears.Phone),
                greyed =
                    greyedUnless(offer?.phone != OnPhone.No, stringResource(R.string.voice_here_not))
                        ?: cannot(voice, VoiceHears.Phone, stringResource(R.string.voice_this_phone)),
            ) { voice.pick(VoiceHears.Phone) }
            offer?.service?.let { service ->
                DialogRadio(
                    text = service.name,
                    sub = stringResource(if (service.keeps) R.string.voice_service_keeps else R.string.voice_service_about, service.name),
                    selected = voice.hears == VoiceHears.Service,
                    modifier = inSight(VoiceHears.Service),
                    greyed = cannot(voice, VoiceHears.Service, service.name),
                ) { voice.pick(VoiceHears.Service) }
            }
        }
        Reveal(voice.refused) {
            Text(
                stringResource(R.string.voice_refused),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** It was asked and couldn't: why, instead of the same button again and again. */
@Composable
private fun cannot(
    voice: VoiceInput,
    who: VoiceHears,
    name: String,
): Greyed? =
    when (voice.cannot(who)) {
        null -> null
        VoiceFail.NotAllowed -> greyedUnless(false, stringResource(R.string.voice_cannot_microphone, name))
        else -> greyedUnless(false, stringResource(R.string.voice_cannot_language, name))
    }

/** The options' button in *Save*'s place: what it does now, and why it can't. */
@Composable
internal fun voiceGo(voice: VoiceInput): Pair<String, Greyed?> {
    val offer = voice.offer
    val here = voice.hears == VoiceHears.Phone
    // the service has no permission: it is given on its page in Android's settings
    val askElsewhere = !here && voice.cannot(voice.hears) == VoiceFail.NotAllowed
    val words =
        when {
            voice.refused || askElsewhere -> R.string.voice_settings
            here && offer?.phone == OnPhone.Download -> R.string.voice_download
            else -> R.string.voice_listen
        }
    val greyed =
        greyedUnless(offer != null, stringResource(R.string.voice_looking))
            ?: greyedUnless(!here || offer?.phone != OnPhone.Coming, stringResource(R.string.voice_here_coming))
            ?: greyedUnless(!here || offer?.phone != OnPhone.No, stringResource(R.string.voice_here_not))
            ?: cannot(
                voice,
                voice.hears,
                offer?.service?.name?.takeIf { !here } ?: stringResource(R.string.voice_this_phone),
            ).takeIf { !askElsewhere }
            ?: greyedUnless(!voice.waits || words != R.string.voice_listen, stringResource(R.string.voice_alert_ahead))
    return stringResource(words) to greyed
}
