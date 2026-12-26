// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.content.res.Resources
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
 * The microphone beside the note, outside every field: Material's microphone *inside* a field says that field takes
 * speech, and this one fills in the form. [note] is the field it stands beside; while it listens, what it hears is there.
 */
@Composable
internal fun VoiceRow(
    voice: VoiceInput?,
    onTap: () -> Unit,
    onOptions: () -> Unit,
    note: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val reduced = LocalReducedMotion.current
        AnimatedContent(
            voice?.takeIf { it.listening },
            Modifier.weight(1f),
            // the words change under it, only the change to and from it moves
            contentKey = { it != null },
            transitionSpec = { Motion.fadeThrough(reduced) },
            label = "voice",
        ) { on -> if (on != null) ListeningBox(on, onOptions) else note() }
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
    val box by animateColorAsState(if (on) colors.primary else colors.surfaceBright, Motion.defaultEffects(reduced), "box")
    val ink by animateColorAsState(if (on) colors.onPrimary else colors.onSurface, Motion.defaultEffects(reduced), "ink")
    val corner by animateFloatAsState(if (on) 16f else 28f, Motion.fastSpatial(reduced), label = "corner")
    val loud by animateFloatAsState(if (on && !reduced) voice.level else 0f, Motion.fastSpatial(reduced), label = "loud")
    val halo = colors.primary.copy(alpha = 0.24f)
    val says = stringResource(if (on) R.string.voice_stop else R.string.voice_start)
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
                    .semantics { contentDescription = says }
                    .testTag("treatment-voice"),
            shape = RoundedCornerShape(corner.coerceAtLeast(0f).dp),
            color = if (usable) box else box.copy(alpha = 0.38f),
            contentColor = if (usable) ink else ink.copy(alpha = 0.38f),
            border = if (highContrast()) BorderStroke(1.dp, colors.outline) else null,
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (on && voice.ended) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = ink, strokeWidth = 2.dp)
                } else {
                    Icon(painterResource(if (on) DsR.drawable.ds_ic_stop else DsR.drawable.ds_ic_mic), contentDescription = null)
                }
            }
        }
    }
}

/** In the note's place and look: the language and who hears it as its label (a tap changes them), then the words as they come. */
@Composable
private fun ListeningBox(
    voice: VoiceInput,
    onOptions: () -> Unit,
) {
    val change = stringResource(R.string.voice_change)
    val who = "${voice.language.label} · ${whoText(voice)}"
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onOptions,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$who. $change" }.testTag("treatment-listening"),
        shape = OutlinedTextFieldDefaults.roundedShape,
        color = colors.surfaceContainerLowest,
        border = BorderStroke(2.dp, colors.primary),
    ) {
        Column(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(who, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall, color = colors.primary)
                Icon(
                    painterResource(DsR.drawable.ds_ic_arrow_drop_down),
                    contentDescription = null,
                    Modifier.size(16.dp),
                    tint = colors.primary,
                )
            }
            if (voice.words.isEmpty()) {
                Text(
                    stringResource(if (voice.ready) R.string.voice_listening else R.string.voice_starting),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurfaceVariant,
                )
            } else {
                Text(voice.words, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun whoText(voice: VoiceInput): String {
    val name = voice.offer?.service?.name
    return if (voice.hears == VoiceHears.Service && name != null) name else stringResource(R.string.voice_here)
}

/**
 * Under the fields: what was heard, and what of it needs a look. TalkBack hears what went into the form first
 * ([filled], in words): the digits are elsewhere on the screen.
 */
@Composable
internal fun VoiceLines(
    voice: VoiceInput?,
    filled: (List<SaidTreatment>) -> String,
) {
    val result = voice?.result
    // keeps the last lines while they slide out
    var last by remember { mutableStateOf<VoiceResult?>(null) }
    if (result != null) last = result
    Reveal(result != null) {
        val r = last ?: return@Reveal
        val res = LocalResources.current
        val problems = problems(res, r, voice?.offer?.service?.name)
        val heard = r.words.ifEmpty { null }?.let { stringResource(R.string.voice_heard, it) }
        val went =
            r.said
                ?.treatments
                .orEmpty()
                .ifEmpty { null }
                ?.let { stringResource(R.string.voice_filled, filled(it)) }
        val spoken = (listOfNotNull(went, heard) + problems).joinToString(". ")
        Column(
            Modifier
                .padding(top = 16.dp)
                .semantics(mergeDescendants = true) {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = spoken
                }.testTag("treatment-heard"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            heard?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            problems.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        }
    }
}

/** What to look at after a sentence, in the texts every app has (contracts/assistants/sentences/texts.json). */
internal fun problems(
    res: Resources,
    r: VoiceResult,
    service: String?,
): List<String> =
    buildList {
        when (r.fail) {
            null -> Unit
            VoiceFail.Silence -> add(res.getString(R.string.voice_silence))
            VoiceFail.NoConnection -> add(res.getString(R.string.voice_no_connection, service ?: "Internet"))
            VoiceFail.NoMicrophone -> add(res.getString(R.string.voice_no_microphone))
            VoiceFail.Alert -> add(res.getString(R.string.voice_alert))
            VoiceFail.NotAllowed, VoiceFail.NoLanguage, VoiceFail.Again -> add(res.getString(R.string.voice_again))
        }
        r.said
            ?.treatments
            .orEmpty()
            .forEach { t -> t.odd?.let { add("${kindText(res, t)}: ${res.getString(oddText(it))}") } }
        r.said
            ?.unclear
            ?.takeIf { it.why != Why.Odd }
            ?.let { add(unclearText(res, it)) }
        if (r.times && r.said?.unclear?.why != Why.Time) add(res.getString(R.string.voice_why_time))
    }

private fun kindText(
    res: Resources,
    t: SaidTreatment,
) = EntryWords.one(res, NewEntry(t.kind, t.amount), emptyList())

internal fun oddText(odd: OddAmount): Int =
    when (odd) {
        OddAmount.Far -> R.string.voice_odd_far
        OddAmount.OtherInsulin -> R.string.voice_odd_other_insulin
    }

internal fun whyText(why: Why): Int =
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

private fun unclearText(
    res: Resources,
    u: Unclear,
): String = res.getString(whyText(u.why), u.words)

/** Before the first time, and from the listening box: what it does, the language, and who hears it. */
@Composable
internal fun VoiceOptions(voice: VoiceInput) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 16.dp).testTag("treatment-voice-options")) {
        Text(
            stringResource(R.string.voice_about, stringResource(voice.language.example)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ChoiceButtons(
            VoiceLanguage.entries.map { ButtonChoice(listOf(it.label)) },
            voice.language.ordinal,
            { voice.pick(VoiceLanguage.entries[it]) },
        )
        val offer = voice.offer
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
                greyed = greyedUnless(offer?.phone != OnPhone.No, stringResource(R.string.voice_here_not)),
            ) { voice.pick(VoiceHears.Phone) }
            offer?.service?.let { service ->
                DialogRadio(
                    text = service.name,
                    sub = stringResource(if (service.keeps) R.string.voice_service_keeps else R.string.voice_service_about, service.name),
                    selected = voice.hears == VoiceHears.Service,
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
            ?: greyedUnless(!voice.waits || words != R.string.voice_listen, stringResource(R.string.voice_alert_ahead))
    return stringResource(words) to greyed
}
