// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.content.res.Resources
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.layout.onVisibilityChanged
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
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.motion.Reveal
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * The microphone at the end of the note's line, outside every field and in a colour of its own: Material's microphone *inside* a
 * field says that field takes speech, and this one fills in the form. What it hears is not here but over the amounts ([VoiceBox]).
 */
@Composable
internal fun VoiceRow(
    voice: VoiceInput?,
    onTap: () -> Unit,
    note: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { note() }
        voice?.let { VoiceButton(it, onTap) }
    }
}

/** Starts and stops it; around it, how loud it hears. */
@Composable
private fun VoiceButton(
    voice: VoiceInput,
    onTap: () -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val haptics = rememberHaptics()
    val colors = MaterialTheme.colorScheme
    val on = voice.listening
    // now it can be said: felt, so a screen reader needs no words over it
    LaunchedEffect(voice.ready) { if (voice.ready) haptics.toggle(true) }
    LaunchedEffect(voice.result) {
        val r = voice.result ?: return@LaunchedEffect
        // the alert vibrates by itself
        if (r.fail == VoiceFail.Alert) return@LaunchedEffect
        if (r.changed) haptics.confirm() else haptics.reject()
    }
    val box by animateColorAsState(if (on) colors.primary else colors.secondaryContainer, Motion.defaultEffects(reduced), "box")
    val ink by animateColorAsState(if (on) colors.onPrimary else colors.onSecondaryContainer, Motion.defaultEffects(reduced), "ink")
    val corner by animateFloatAsState(if (on) 16f else 28f, Motion.fastSpatial(reduced), label = "corner")
    val loud by animateFloatAsState(if (on && !reduced) voice.level else 0f, Motion.fastSpatial(reduced), label = "loud")
    val halo = colors.primary.copy(alpha = 0.24f)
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
                    .size(56.dp)
                    .drawBehind { if (loud > 0f) drawCircle(halo, radius = size.minDimension / 2 * (1f + loud * 0.45f)) }
                    .semantics {
                        role = Role.Button
                        contentDescription = says
                    }.testTag("treatment-voice"),
            shape = RoundedCornerShape(corner.coerceAtLeast(0f).dp),
            color = if (usable) box else box.copy(alpha = 0.38f),
            contentColor = if (usable) ink else ink.copy(alpha = 0.38f),
            border = if (highContrast()) BorderStroke(1.dp, colors.outline) else null,
        ) {
            Box(contentAlignment = Alignment.Center) {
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
    onOptions: () -> Unit,
    filled: (List<SaidTreatment>) -> String,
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
    Reveal(voice != null && show && (on || voice.result != null)) {
        if (voice == null) return@Reveal
        Surface(
            modifier = Modifier.padding(top = 16.dp).fillMaxWidth().testTag(if (on) "treatment-listening" else "treatment-heard"),
            shape = OutlinedTextFieldDefaults.roundedShape,
            color = colors.surfaceContainerLowest,
            border = line,
        ) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                WhoHears(voice, onOptions)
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
    val text = Modifier.fillMaxWidth().clickable(onClickLabel = stop) { voice.tap() }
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
        )
    } else {
        Text(voice.words, text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun HeardLines(
    r: VoiceResult,
    filled: (List<SaidTreatment>) -> String,
) {
    val problems = problems(LocalResources.current, r)
    val heard = r.words.ifEmpty { null }?.let { stringResource(R.string.voice_heard, it) }
    val went =
        r.said
            ?.treatments
            .orEmpty()
            .ifEmpty { null }
            ?.let { stringResource(R.string.voice_filled, filled(it)) }
    val spoken = (listOfNotNull(went, heard) + problems).joinToString(". ")
    Column(
        Modifier.semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
            contentDescription = spoken
        },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        heard?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        problems.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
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
    val reduced = LocalReducedMotion.current
    val result = voice?.result
    val tint = remember { Animatable(0f) }
    // seen too when its own time goes: the time button has set one for all
    val own = form.own[kind]
    var had by remember { mutableStateOf(own) }
    LaunchedEffect(result, own) {
        val went = had != null && own == null
        had = own
        if (reduced || (!went && result?.put?.contains(kind) != true)) return@LaunchedEffect
        tint.snapTo(TINT)
        tint.animateTo(0f, tween(TINT_MS))
    }
    val color = MaterialTheme.colorScheme.primary
    val shape = OutlinedTextFieldDefaults.roundedShape
    return bringIntoViewRequester(bring).onVisibilityChanged(minFractionVisible = 0.6f) { voice?.sees(kind, it) }.drawWithContent {
        drawContent()
        if (tint.value > 0f) drawOutline(shape.createOutline(size, layoutDirection, this), color, alpha = tint.value)
    }
}

private const val TINT = 0.32f
private const val TINT_MS = 900

/** What to look at after a sentence, in the texts every app has (contracts/assistants/sentences/texts.json). */
internal fun problems(
    res: Resources,
    r: VoiceResult,
): List<String> =
    buildList {
        failText(r)?.let { add(res.getString(it, r.service)) }
        r.said
            ?.treatments
            .orEmpty()
            .forEach { t -> t.odd?.let { add(oddText(res, t, it)) } }
        r.said
            ?.unclear
            ?.takeIf { it.why != Why.Odd }
            ?.let { add(whyText(res, it, r.language)) }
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

/** Why an amount wants a look: *¿18u de rápida? Es lo que sueles ponerte de lenta*. */
internal fun oddText(
    res: Resources,
    t: SaidTreatment,
    odd: OddAmount,
): String =
    when (odd) {
        OddAmount.Far -> {
            "${EntryWords.one(res, NewEntry(t.kind, t.amount), emptyList())}. ${res.getString(R.string.voice_odd_far)}"
        }

        OddAmount.OtherInsulin -> {
            val rapid = res.getString(R.string.voice_kind_rapid)
            val long = res.getString(R.string.voice_kind_long)
            val (kind, other) = if (t.kind == TreatmentKind.LongInsulin) long to rapid else rapid to long
            res.getString(R.string.voice_odd_other_insulin, EntryWords.amount(res, t.kind, t.amount), kind, other)
        }
    }

private fun whyText(why: Why): Int =
    when (why) {
        Why.Nothing -> R.string.voice_why_nothing
        Why.Question -> R.string.voice_why_question
        Why.Denied -> R.string.voice_why_denied
        Why.Plan -> R.string.voice_why_plan
        Why.Correction -> R.string.voice_why_correction
        Why.Kind -> R.string.voice_why_kind
        Why.NoAmount -> R.string.voice_why_no_amount
        Why.FoodWeight -> R.string.voice_why_food_weight
        Why.Each -> R.string.voice_why_each
        Why.Twice -> R.string.voice_why_twice
        Why.Limit -> R.string.voice_why_limit
        Why.Time -> R.string.voice_why_time
        Why.SameAmount -> R.string.voice_why_same_amount
        Why.Unknown -> R.string.voice_why_unknown
        Why.Odd -> R.string.voice_why_odd
    }

/** Why the sentence isn't clear, and what to say instead, in the [language] that is listened to. */
internal fun whyText(
    res: Resources,
    u: Unclear,
    language: VoiceLanguage,
): String = res.getString(whyText(u.why), u.words, res.getString(language.sentence), res.getString(language.carbs))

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
                        ?: cannot(voice, VoiceHears.Phone, stringResource(R.string.voice_here)),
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
    val words =
        when {
            voice.refused -> R.string.voice_settings
            here && offer?.phone == OnPhone.Download -> R.string.voice_download
            else -> R.string.voice_listen
        }
    val greyed =
        greyedUnless(offer != null, stringResource(R.string.voice_looking))
            ?: greyedUnless(!here || offer?.phone != OnPhone.Coming, stringResource(R.string.voice_here_coming))
            ?: greyedUnless(!here || offer?.phone != OnPhone.No, stringResource(R.string.voice_here_not))
            ?: cannot(voice, voice.hears, offer?.service?.name?.takeIf { !here } ?: stringResource(R.string.voice_here))
            ?: greyedUnless(!voice.waits || words != R.string.voice_listen, stringResource(R.string.voice_alert_ahead))
    return stringResource(words) to greyed
}
