// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.KindRule
import app.mauri.sukrara.alerts.Rules
import app.mauri.sukrara.core.model.AlertQuietReason
import app.mauri.sukrara.core.model.AlertQuietSide
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.designsystem.alerts.MuteText
import app.mauri.sukrara.designsystem.alerts.rememberAlertWords
import app.mauri.sukrara.designsystem.alerts.rememberCountdownNow
import app.mauri.sukrara.designsystem.banner.NoticeAction
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeDefaults
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.dialog.Choice
import app.mauri.sukrara.designsystem.dialog.ChoiceDialog
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.designsystem.rows.CheckboxRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsIntro
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedBySwitch
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.settings.SettingsSpec
import app.mauri.sukrara.core.designsystem.R as DsR

/** What an alert's page can do besides editing its rule. */
class AlertKindActions(
    val edit: ((app.mauri.sukrara.alerts.AlertSettings) -> app.mauri.sukrara.alerts.AlertSettings) -> Unit = {},
    val unmute: (AlertKind) -> Unit = {},
    val remindAsUsual: (AlertKind) -> Unit = {},
    val playback: AlertPlayback = AlertPlayback.None,
    /** Android's page for *Full-screen alerts* while it doesn't let an alarm open over the lock screen; null = it does. */
    val allowFullScreen: (() -> Unit)? = null,
)

/** *Like an alarm*'s description: what it does on this phone now ([blocked]: Android keeps it off the lock screen). */
@Composable
internal fun alarmSummary(blocked: Boolean): String =
    stringResource(if (blocked) R.string.st_alarm_summary_blocked else R.string.st_alarm_summary)

/** Above *Like an alarm* while it is on and Android keeps alarms off the lock screen: *Allow* opens its page there. */
@Composable
internal fun FullScreenBlocked(
    alarm: Boolean,
    allow: (() -> Unit)?,
) {
    if (!alarm || allow == null) return
    NoticeCard(
        null,
        Modifier.padding(NoticeDefaults.PageMargins),
        title = stringResource(R.string.st_alarm_blocked),
        tone = NoticeTone.Warning,
        action = NoticeAction(stringResource(DsR.string.ds_blocked_allow), allow),
    )
}

/** Turning these off removes a safety net: it asks first (ux §2 #9). */
internal val ConfirmOff = setOf(AlertKind.VERY_LOW, AlertKind.NO_DATA)

/**
 * The side's quiet state with its exit, worded by [MuteText] and counting down: "Low alerts muted · 12 min left ·
 * Unmute", "Low alerts muted after carbs · 12 min left · Alert me anyway".
 */
@Composable
fun QuietStrip(
    kind: AlertKind,
    quiet: AlertQuietSide,
    clock: Clock,
    actions: AlertKindActions,
) {
    val words = rememberAlertWords()
    val now = rememberCountdownNow(quiet.until, clock::now)
    val text = MuteText.side(quiet, now, words) ?: return
    val exit =
        when (quiet.reason) {
            AlertQuietReason.Muted -> stringResource(R.string.st_unmute) to { actions.unmute(kind) }
            null -> stringResource(R.string.st_remind_as_usual) to { actions.remindAsUsual(kind) }
            else -> stringResource(R.string.st_alert_anyway) to { actions.unmute(kind) }
        }
    // muted: the bell crossed out; quiet after a treatment, falling back or reminding less: snoozed
    val icon = if (quiet.reason == AlertQuietReason.Muted) DsR.drawable.ds_ic_notifications_off else DsR.drawable.ds_ic_snooze
    StateStrip(icon, text, listOf(exit), headline = true)
}

/** What sets [kind] off, as its row is titled: a glucose, how fast it moves, or how long without readings. */
@StringRes
fun thresholdTitle(kind: AlertKind): Int =
    when {
        kind.isLevel -> R.string.st_threshold
        kind == AlertKind.NO_DATA -> R.string.st_threshold_time
        else -> R.string.st_threshold_trend
    }

/** One alert's page: on, when it alerts, how often it reminds, like an alarm, its sound. */
@Composable
fun AlertKindContent(
    kind: AlertKind,
    ui: AlertsUi,
    clock: Clock,
    actions: AlertKindActions,
    /** Above the page's groups (a follower's *Settings from* note while [AlertsUi.mirrors] this kind). */
    header: @Composable () -> Unit = {},
    /**
     * The fast alerts' *How the trend is calculated* row (docs/35 §7: the same setting as Readings › Trend arrow), in a *Trend arrow*
     * group of its own whose footer says it is Readings' choice; null = the alert doesn't use the trend.
     */
    trend: (@Composable () -> Unit)? = null,
    onBack: () -> Unit,
) {
    val rule = ui.settings.rule(kind)
    val context = LocalContext.current
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    val thresholdSpec = SchemaPrefs.thresholdSpec(kind)
    val repeatSpec = SchemaPrefs.RepeatSpec
    val label = numberLabeler()
    val alertsOff = greyedUnless(ui.settings.on, stringResource(R.string.st_alerts_main_off))
    SettingsPage(kindName(kind), onBack) {
        ui.quietOf(kind)?.let { QuietStrip(kind, it, clock, actions) }
        header()
        // the page's main switch (SPA MainSwitchPreference); with every alert off, the page says why it can't be used
        MainSwitchRow(
            stringResource(R.string.st_kind_use, kindInSentence(kind)),
            rule.on,
            { on -> if (!on && kind in ConfirmOff) dialog = "off" else actions.edit(AlertEdits.kindOn(kind, on)) },
            greyed = alertsOff,
            readOnly = ui.mirrors(kind),
            note = alertsOff?.reason,
        )
        val off = alertsOff ?: greyedBySwitch(rule.on)
        SettingsGroup(title = stringResource(R.string.st_alert_when), greyedAbove = off) {
            ValueRow(
                stringResource(thresholdTitle(kind)),
                withSpans(thresholdSentence(kind, rule.threshold), spanWords().text(RangeSpans.ofAlert(kind, ui.settings))),
                { dialog = "threshold" },
                icon = DsR.drawable.ds_ic_dia_range,
                readOnly = ui.mirrors(kind),
            )
            ValueRow(
                stringResource(R.string.st_repeat),
                numberLabel(repeatSpec, rule.repeatMin.toDouble()),
                { dialog = "repeat" },
                icon = DsR.drawable.ds_ic_repeat,
                readOnly = ui.mirrors(kind),
            )
        }
        // *Sensor ended* goes by it too, so *No data* never greys it
        if (kind == AlertKind.NO_DATA) SettingsGroup { SameNumberRow(ui, rule, actions) }
        trend?.let { row ->
            SettingsGroup(title = stringResource(R.string.st_trend_title)) { row() }
            FooterText(stringResource(R.string.st_trend_shared_footer))
        }

        FullScreenBlocked(rule.alarm && off == null, actions.allowFullScreen)
        SettingsGroup(title = stringResource(R.string.st_sound_title)) {
            GreyedBelow(off) {
                SwitchRow(
                    stringResource(R.string.st_alarm),
                    rule.alarm,
                    { on -> if (!on && kind in ConfirmOff) dialog = "alarmOff" else actions.edit(AlertEdits.alarm(kind, on)) },
                    summary = alarmSummary(actions.allowFullScreen != null),
                    icon = DsR.drawable.ds_ic_notifications_active,
                )
                val own = ui.settings.sounds.perKind[kind]
                ValueRow(
                    stringResource(R.string.st_sound),
                    own?.let { packName(it) } ?: stringResource(R.string.st_sound_same, packName(ui.settings.sounds.pack)),
                    { dialog = "sound" },
                    icon = DsR.drawable.ds_ic_music_note,
                )
            }
            NavigationRow(
                stringResource(R.string.st_notification_settings),
                { context.openNotificationSettings() },
                summary = stringResource(R.string.st_notification_settings_summary),
                icon = DsR.drawable.ds_ic_settings,
            )
        }
        TryOutGroup(kind, ui.settings, actions.playback)
        FooterText(stringResource(if (kind.isLevel) R.string.st_kind_footer_level else R.string.st_kind_footer_other))
    }
    when (dialog) {
        "off" -> {
            ConfirmDialog(
                stringResource(R.string.st_kind_off_title, kindInSentence(kind)),
                stringResource(if (kind == AlertKind.NO_DATA) R.string.st_kind_off_text_no_data else R.string.st_kind_off_text_very_low),
                stringResource(R.string.st_turn_off),
                { dialog = null },
            ) { actions.edit(AlertEdits.kindOn(kind, false)) }
        }

        "alarmOff" -> {
            ConfirmDialog(
                stringResource(R.string.st_alarm_off_title, kindInSentence(kind)),
                stringResource(R.string.st_alarm_off_text),
                stringResource(R.string.st_turn_off),
                { dialog = null },
            ) { actions.edit(AlertEdits.alarm(kind, false)) }
        }

        "threshold" -> {
            val words = spanWords()

            fun spans(v: Double) = RangeSpans.ofAlert(kind, AlertEdits.threshold(kind, v)(ui.settings))
            NumberDialog(
                stringResource(thresholdTitle(kind)),
                thresholdInput(ui.settings, kind),
                rule.threshold,
                { label(thresholdSpec, it) },
                { dialog = null },
                sub = { words.text(spans(it).take(1)) },
                live = { words.text(spans(it)) },
            ) {
                actions.edit(AlertEdits.threshold(kind, it))
            }
        }

        "repeat" -> {
            NumberDialog(
                stringResource(
                    R.string.st_repeat,
                ),
                NumberInput(repeatSpec),
                rule.repeatMin.toDouble(),
                { label(repeatSpec, it) },
                {
                    dialog =
                        null
                },
            ) {
                actions.edit(AlertEdits.repeat(kind, it))
            }
        }

        "sound" -> {
            val same = stringResource(R.string.st_sound_same, packName(ui.settings.sounds.pack))
            val alarm = ui.settings.rule(kind).alarm
            val playback = actions.playback
            DisposableEffect(playback) { onDispose { playback.stop() } }
            val options =
                listOf(Choice<String?>(same, null, trailing = soundPreview(kind, ui.settings.sounds.pack, alarm, playback))) +
                    SettingsSpec.OPTIONS.getValue("soundPack").map {
                        Choice<String?>(packName(it), it, trailing = soundPreview(kind, it, alarm, playback))
                    }
            // a sound chosen in the channel's Android settings plays whatever the pack: every ▶ sounds the same, say why
            val android = stringResource(R.string.st_sound_chosen_in_android).takeIf { playback.soundChosenInAndroid(kind, alarm) }
            ChoiceDialog(stringResource(R.string.st_sound), options, ui.settings.sounds.perKind[kind], { dialog = null }, android) {
                actions.edit(AlertEdits.sound(kind, it))
            }
        }
    }
}

/**
 * No data › *Wait while the number repeats* (contracts/alerts/SPEC.md §1 "The same number", docs/56 D12): this phone's own,
 * greyed with its reason for any source but the Dexcom app's notification. Off, or from 45 min on, *No data* has nothing to wait
 * for, and *Sensor ended* (SPEC §10) still has. What it costs is written, not only what it spares: an old number can hold the alert back.
 */
@Composable
private fun SameNumberRow(
    ui: AlertsUi,
    rule: KindRule,
    actions: AlertKindActions,
) {
    val on = ui.settings.waitForSameNumber
    val label = numberLabeler()
    val after = label(SchemaPrefs.thresholdSpec(AlertKind.NO_DATA), rule.threshold)
    val rings = rule.on && ui.settings.on
    SwitchRow(
        stringResource(R.string.st_same_number),
        on,
        { w -> actions.edit { it.copy(waitForSameNumber = w) } },
        summary =
            stringResource(
                when {
                    on && (!rings || rule.threshold >= Rules.SAME_NUMBER_MAX_MIN) -> R.string.st_same_number_ended_on
                    !on && !rings -> R.string.st_same_number_ended_off
                    on && ui.follower -> R.string.st_same_number_on_theirs
                    on -> R.string.st_same_number_on
                    ui.follower -> R.string.st_same_number_off_theirs
                    else -> R.string.st_same_number_off
                },
                after,
            ),
        icon = DsR.drawable.ds_ic_hourglass_top,
        greyed = greyedUnless(ui.dexcomApp, stringResource(R.string.st_same_number_only)),
    )
}

/**
 * Hear it before it matters: *Play sound* (its sound on the volume it rings on, with its vibration while *Play with
 * vibration* is on; stops when the page closes), *Send a test alert* (the real notification, worded as a test, nothing
 * else changes) and its Android notification channel (sound, vibration, Do Not Disturb override).
 */
@Composable
private fun TryOutGroup(
    kind: AlertKind,
    settings: app.mauri.sukrara.alerts.AlertSettings,
    playback: AlertPlayback,
) {
    val context = LocalContext.current
    val rule = settings.rule(kind)
    val pack = settings.sounds.soundOf(kind)
    var vibrate by rememberSaveable { mutableStateOf(true) }
    DisposableEffect(playback) { onDispose { playback.stop() } }
    val volume = stringResource(if (rule.alarm) R.string.st_volume_alarm else R.string.st_volume_notification)
    SettingsGroup(title = stringResource(R.string.st_try_title)) {
        val silenced = playback.silenced(kind, rule.alarm)
        ValueRow(
            stringResource(R.string.st_play_sound),
            if (silenced) stringResource(R.string.st_silenced_by_android) else listOf(packName(pack), volume).joinToString(" · "),
            { playback.play(kind, pack, rule.alarm, vibrate) },
            icon = DsR.drawable.ds_ic_play_arrow,
            greyed = greyedUnless(pack != "none" || vibrate, stringResource(R.string.st_needs_sound)),
        )
        CheckboxRow(stringResource(R.string.st_play_vibrate), vibrate, { vibrate = it }, icon = DsR.drawable.ds_ic_vibration)
        TestAlertRow(
            settings,
            playback,
            kind.takeIf { settings.on },
            summary = stringResource(R.string.st_send_test_summary),
            why = stringResource(R.string.st_needs_alerts),
        )
        playback.channelId(kind, rule.alarm)?.let { channel ->
            NavigationRow(
                stringResource(R.string.st_channel_settings),
                { context.openChannelSettings(channel) },
                summary = stringResource(R.string.st_channel_settings_summary),
                icon = DsR.drawable.ds_ic_notification_settings,
            )
        }
    }
}

/**
 * The ▶ beside a sound option in a sound dialog: plays [pack] as [kind] rings (its volume, no vibration), so the
 * person hears each option before choosing; the dialog stops it when it closes. *None* has nothing to play.
 */
internal fun soundPreview(
    kind: AlertKind,
    pack: String,
    alarm: Boolean,
    playback: AlertPlayback,
): (@Composable () -> Unit)? =
    // a silenced channel plays nothing: the page's *Play sound* row says why, a ▶ that does nothing would only confuse
    if (pack == "none" || playback === AlertPlayback.None || playback.silenced(kind, alarm)) {
        null
    } else {
        {
            val haptics = rememberHaptics()
            IconButton(onClick = {
                haptics.tick()
                playback.play(kind, pack, alarm, vibrate = false)
            }) {
                Icon(painterResource(DsR.drawable.ds_ic_play_arrow), stringResource(R.string.st_play_option, packName(pack)))
            }
        }
    }

/** Opens Android's settings of one notification channel of this app. */
fun android.content.Context.openChannelSettings(channel: String) {
    openPage(
        android.content
            .Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
            .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, channel)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
