// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import androidx.annotation.StringRes
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.MuteLine
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.AlarmUp
import app.mauri.sukrara.core.model.AlarmsNow
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.LinkUpdate
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.WristRings
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.designsystem.alerts.AlertWords
import app.mauri.sukrara.designsystem.alerts.MuteText
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.Freshness
import app.mauri.sukrara.graph.TrendAngle
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.monitor.AlertActionReceiver
import app.mauri.sukrara.monitor.R
import app.mauri.sukrara.monitor.notify.AboutToSound
import app.mauri.sukrara.monitor.notify.AlertButton
import app.mauri.sukrara.monitor.notify.AppActivities
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.GlucoseAlert
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.notify.NotificationIds
import app.mauri.sukrara.monitor.notify.SoundGap
import app.mauri.sukrara.monitor.notify.fullScreenAllowed
import kotlinx.coroutines.delay
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * The alert notifications ([AlertPresenter]): one slot per [AlertGroup] (level, rate, no data), all in the `alerts`
 * notification group ([NotificationGroups]). Self-contained text: the headline names the alert, the text gives the
 * value, the arrow and what it means; the actions work from the lock screen without opening the app
 * ([AlertActionReceiver]). Alarm-level kinds (the kind's *alarm* setting) also get a full-screen intent, only when
 * Android allows it ([NotificationManager.canUseFullScreenIntent]; otherwise it is a heads-up and the reliability row
 * says so). The tap opens the app. When the alert can't be built or posted, the runtime falls back to [showPlain]
 * (same channel, fixed resources and plain values), then to [showProblem] (*Monitoring problems*).
 */
class AlertNotifier(
    private val ctx: Context,
    /** Whether each ring sounded, and the alert's sound where Android played none (#372). */
    private val rings: RingProof? = null,
    /** The person's glucose unit now (`general.unit`): the alert's value and rate are written in it. */
    private val unit: () -> GlucoseUnit = { GlucoseUnit.MGDL },
    /**
     * Whether this phone can add entries now (the wearer's; a follower with *Can add entries*): only then does a
     * low-side alert offer *Log carbs* (elsewhere the dialog would only open the app, which the tap already does).
     */
    private val canLog: () -> Boolean = { false },
    /**
     * LibreView is down for maintenance now (the source's [SourceStatus.Interrupted], its end when known): the no-data
     * alert's words say so (contracts/alerts/copy.json `why: maintenance`); when it rings is the engine's, unchanged.
     */
    private val maintenance: () -> SourceStatus.Interrupted? = { null },
    /**
     * A follower's link reads another version than the wearer's (docs/48 "When versions differ"): which app updates. The
     * no-data alert's words say so, with *Update* when it is this one (copy.json `why: update`); its timing is unchanged.
     */
    private val followUpdate: () -> LinkUpdate? = { null },
    /** Another app on this phone has the sensor too: no data says so (copy.json `why: two_apps`). */
    private val twoApps: () -> Boolean = { false },
    /**
     * A follower's link to the followed person (#265): no data says which side is quiet, their phone or its source
     * (copy.json `why: wearer_phone` / `wearer_<src>`, LibreView's maintenance with its end); its timing is unchanged.
     */
    private val followLink: () -> LinkState? = { null },
    /** The age (s) the newest reading turns old at ([GlucosePoint.staleS]): the value's look is the card's. */
    private val staleS: () -> Long? = { null },
    /** *Glucose on the lock screen* (`statusbar.lockScreen`, #94): off, a locked phone gets the alert's name without a value. */
    private val onLockScreen: () -> Boolean = { true },
    /** Whether the phone is locked or its screen off now. */
    private val locked: () -> Boolean = { PhoneLock.now(ctx) },
    /** Sukrara's own app on a watch that also gets the notifications: it says a ring there, or the notification does. */
    private val wrist: WristRings = WristRings.None,
    /** Whether an app that reads every notification puts them on a watch now ([WatchReaders], docs/36 §15). */
    private val watchReads: () -> Boolean = { WatchReaders.on(ctx) },
    /** Runs a block after a delay (ms): a note that has to take its alert off the watch a moment later ([showMuted]). */
    private val later: (Long, () -> Unit) -> Unit = { ms, run -> Handler(Looper.getMainLooper()).postDelayed(run, ms) },
    /** Told before a ring is asked of Android: the microphone gives way (#200). */
    private val ahead: AboutToSound? = null,
) : AlertPresenter {
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)

    /** The newest time a ring for such a watch said (ms), null: not known in this process yet ([lastSaid]). */
    @Volatile private var saidWhen: Long? = null

    /** The muted notes, by id, whose alert Android didn't let go yet ([showMuted]); any other post there ends the wait. */
    private val holding = ConcurrentHashMap<Int, Notification>()

    /**
     * The alert last put in each place, by id, [nothing] once it was muted or cleared and while a ring is being posted; absent: this
     * process put none there. [toWatch] goes by it: Android's own list is behind for a moment (#427), so right after a ring it may not
     * have it yet, and right after a mute still have what was there before.
     */
    private val put = ConcurrentHashMap<Int, Notification>()
    private val nothing = Notification()

    /** The app's words now, read once per post: a language change renames the next alert at once. */
    private fun words(): AlertWords = AlertWords.of(ctx, AlertWords.Ids + AlertCopy.Ids, strict = true)

    /**
     * The alert as a notification of its own (*Separate alert notifications*: a watch is bridged only to these; the glucose
     * notification then shows no alert). The same words, buttons and channel as the glucose notification's alert.
     */
    override fun show(
        firing: Firing,
        settings: AlertSettings,
        silent: Boolean,
        who: String?,
        relaxedMin: Int,
        now: Long,
    ) = show(firing, settings, silent, who, relaxedMin, now, onPage = false, own = true)

    /**
     * [show]; [onPage]: an alarm's ring that the page in front turns to ([quietForTheEye]). Not its [own]: it stands for the
     * glucose notification's for its ring window ([GlucoseAlertPresenter]), so with *Glucose on the lock screen* off it says
     * no value either while the phone is locked, whatever Android shows there; the glucose notification has it after the unlock.
     */
    fun show(
        firing: Firing,
        settings: AlertSettings,
        silent: Boolean,
        who: String?,
        relaxedMin: Int,
        now: Long,
        onPage: Boolean,
        own: Boolean = false,
    ) {
        val kind = firing.kind
        val words = words()
        val part = glucoseAlert(firing, settings, who, relaxedMin, now, words)
        val body = AlertCopy.bodyOf(firing, words, unit(), now = now, maintenanceEnds = maintenanceEnds(now), staleS = staleS())
        val text = if (body.strikeTo > 0) struck(body) else body.text
        // the header's age ("now", "3m", kept current by the system) is the reading's: the value's age, not the ring's
        val reading = firing.reading?.takeIf { kind != AlertKind.NO_DATA }
        val hidden = !own && !shownLocked() && runCatching(locked).getOrDefault(true)
        val b =
            base(kind, part.alarm, silent, firing.id)
                .setContentTitle(part.title)
                .setContentText(text.takeUnless { hidden })
                .setWhen((reading?.t ?: firing.at) * 1000)
                .setShowWhen(true)
                .setAutoCancel(true)
                .lockScreen(part.channel, part.title)
        part.sub?.takeUnless { hidden }?.let(b::setSubText)
        part.buttons.forEach { b.addAction(actions.action(kind, it, words, promoted = false)) }
        // also without a sound: that post stays on the phone ([forWatch]), and is what a watch gets when it takes the alert later
        if (watchReads()) b.extend(actions.onWatch(kind, part.buttons, words))
        if (onPage && !silent) {
            b.quietForTheEye(now)
        } else if (part.alarm && !silent && nm.fullScreenAllowed) {
            b.setFullScreenIntent(openAlarm(kind, part.title), true)
        }
        val quiet = !silent && expect(kind.group.wire, part.channel, kind, part.alarm)
        postAlert(kind, b, part.channel, silent, quiet)
        // the app's info notifications wait until Android's one-sound-per-second limit can't mute this one
        if (!silent) rang()
    }

    /**
     * What the glucose notification shows of [firing] (docs/36): the headline, the value line, the kind's channel and
     * category, the buttons in order (*Treatment* where this phone can add entries: the low side on Carbs, the high
     * side on Rapid; *Remind less* / *Remind as usual*; *Mute*) and the sub text (the followed person, the relaxed
     * interval). [now]: the value's look is the reading's at this time.
     */
    fun glucoseAlert(
        firing: Firing,
        settings: AlertSettings,
        who: String?,
        relaxedMin: Int,
        now: Long,
        words: AlertWords = words(),
    ): GlucoseAlert {
        val kind = firing.kind
        // #39: the wearer's very low nobody answered rings like an alarm here, whatever this kind's setting
        val alarm = settings.rule(kind).alarm || firing.escalated
        val relaxed =
            relaxedMin
                .takeIf { it > 0 }
                ?.let { ctx.getString(R.string.alert_relaxed_subtext, Durations.text(it.toLong(), words.durations)) }
        val why = why(now)
        val buttons =
            listOfNotNull(
                treatment(kind) ?: AlertButton.Update.takeIf { kind == AlertKind.NO_DATA && why == NoDataWhy.UpdateThisApp },
                when {
                    relaxedMin > 0 -> AlertButton.RemindAsUsual
                    settings.canRelax(kind) -> AlertButton.RemindLess
                    else -> null
                },
                AlertButton.Mute(settings.muteChoices()),
            )
        return GlucoseAlert(
            group = kind.group,
            kind = kind,
            firingId = firing.id,
            title = AlertCopy.headline(kind, firing.treated, words, firing.escalated, why),
            body = AlertCopy.bodyOf(firing, words, unit(), now = now, maintenanceEnds = maintenanceEnds(now), staleS = staleS()).text,
            channel = AlertChannels.id(ctx, kind, alarm),
            alarm = alarm,
            category = AlertCategory.of(alarm, AlertCategory.Dnd.of(nm)),
            buttons = buttons,
            sub = listOfNotNull(who, relaxed).takeIf { it.isNotEmpty() }?.joinToString(" · "),
            rangeSaid = kind.isLevel,
        )
    }

    /** Why no data comes now, when known: LibreView's maintenance, two apps on the sensor, else a follower's version mismatch. */
    private fun why(now: Long): NoDataWhy? =
        when {
            maintenance() != null -> {
                NoDataWhy.Maintenance
            }

            twoApps() -> {
                NoDataWhy.TwoApps
            }

            else -> {
                when (runCatching(followUpdate).getOrNull()) {
                    LinkUpdate.ThisApp -> NoDataWhy.UpdateThisApp
                    LinkUpdate.Wearer -> NoDataWhy.UpdateWearer
                    null -> runCatching(followLink).getOrNull()?.let { NoDataWhy.of(it, Instant.ofEpochSecond(now)) }
                }
            }
        }

    /** LibreView's maintenance on the followed person's phone, its end when known (#265). */
    private fun wearerMaintenance(now: Long): Instant? =
        runCatching(followLink)
            .getOrNull()
            ?.takeIf { it.active && it.connected(Instant.ofEpochSecond(now)) }
            ?.source
            ?.takeIf { it.st == "maintenance" }
            ?.until

    /** LibreView's maintenance end as the card writes a time (*23:00*), null = not in one or no end known. */
    private fun maintenanceEnds(now: Long): String? =
        wearerMaintenance(now)?.let { Freshness.timeText(it.epochSecond, now, ctx.resources.configuration.locales[0]) }
            ?: ownMaintenanceEnds(now)

    private fun ownMaintenanceEnds(now: Long): String? =
        maintenance()?.until?.let { Freshness.timeText(it.epochSecond, now, ctx.resources.configuration.locales[0]) }

    /** A side's muted note on the glucose notification: "Low alerts muted", its countdown, *Treatment* and *Unmute*. */
    fun mutedAlert(
        side: Side,
        kind: AlertKind,
        until: Long,
        settings: AlertSettings,
        words: AlertWords = words(),
    ): GlucoseAlert {
        val alarm = settings.rule(kind).alarm
        return GlucoseAlert(
            group = kind.group,
            kind = kind,
            firingId = null,
            title = MuteText.line(MuteLine.SideMuted(side, null), words),
            body = MuteText.line(MuteLine.NotifUntil(until), words, ::clockTime),
            channel = AlertChannels.id(ctx, kind, alarm),
            alarm = alarm,
            category = AlertCategory.of(alarm, AlertCategory.Dnd.of(nm)),
            buttons = listOfNotNull(treatment(kind), AlertButton.Unmute),
            mutedUntil = until,
            // "Lows muted" already names the side: no range word beside the value (nothing said twice)
            rangeSaid = kind.isLevel,
        )
    }

    /** *Treatment* on [kind]'s alert where this phone can add entries (no data has none: nothing logged answers it). */
    private fun treatment(kind: AlertKind): AlertButton? {
        if (kind == AlertKind.NO_DATA || !runCatching(canLog).getOrDefault(false)) return null
        return AlertButton.Treatment
    }

    /**
     * A post that rings on [channel] follows, or a [line] of one: the person's choices for it are read now, and its sound is watched. True:
     * by them it is silent here.
     */
    fun expect(
        slot: String,
        channel: String,
        kind: AlertKind,
        alarm: Boolean,
        line: Boolean = false,
    ): Boolean = rings?.expect(slot, channel, kind, alarm, line) == true

    /** Whether the person keeps [kind], an [alarm] or not, silent on this phone now ([RingProof.quiet]). */
    fun quiet(
        kind: AlertKind,
        alarm: Boolean,
    ): Boolean = rings?.quiet(AlertChannels.id(ctx, kind, alarm), kind, alarm) == true

    /** A ring went out: info sounds wait (one sound per second). */
    fun rang() = SoundGap.shared.alertRang()

    override suspend fun prove(due: List<DueRing>): List<Rang> = rings?.prove(due) ?: super.prove(due)

    override fun answered(slot: String?) {
        rings?.stop(slot)
    }

    override fun closed(slot: String) = rings?.close(slot).orEmpty()

    override fun rangAfterClose(slot: String) = rings?.rangAfterClose(slot) == true

    /** [group]'s newest ring was stopped ([RingProof.silenced]). */
    fun silenced(group: AlertGroup) = rings?.silenced(group.wire) == true

    override fun landed() {
        rings?.landed()
    }

    /** This one goes with its sound, and its alert shows again without. */
    override fun late(group: AlertGroup) = clearSlot(group)

    /** The words now, for the glucose notification's alert (read once per post). */
    fun wordsNow(): AlertWords = words()

    internal val actions = AlertActions(ctx)

    /**
     * [show]'s stand-in when it failed: "High glucose" / "220 mg/dL ↗" / *Open Sukrara*, from [headlineRes] and
     * [plainValue] only (no lookup by name, no format string), on the same channel, category, group and slot as the
     * alert, full screen where the alert would be. No Mute or Remind actions (they need the alert's words): the app
     * has them, one tap away. Once posted it counts as shown: what follows can't turn it into a failure.
     */
    override fun showPlain(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?) {
        val kind = firing.kind
        val alarm = settings.rule(kind).alarm || firing.escalated
        val channel = AlertChannels.id(ctx, kind, alarm)
        val open = openApp()
        val title = ctx.getString(headlineRes(kind))
        val b =
            base(kind, alarm, silent, firing.id)
                .setContentTitle(title)
                .setWhen(firing.at * 1000)
                .setShowWhen(true)
                .setAutoCancel(true)
                .addAction(Notification.Action.Builder(null, ctx.getString(R.string.monitor_action_open_app), open).build())
                .lockScreen(channel, title)
        plainValue(firing, unit())?.let(b::setContentText)
        who?.let(b::setSubText)
        if (alarm && !silent && nm.fullScreenAllowed) b.setFullScreenIntent(openAlarm(kind, title), true)
        val quiet = !silent && expect(kind.group.wire, channel, kind, alarm)
        postAlert(kind, b, channel, silent, quiet)
        if (!silent) runCatching { rang() }
    }

    /**
     * The last resort: "Sukrara couldn't show an alert" / "Open Sukrara to see your glucose." on `status` (*Monitoring
     * problems*: its own sound and importance, the person's Do Not Disturb choice for it), fixed words only, in
     * [group]'s slot but outside the alerts group, so a later alert replaces it and [clear] removes it. A silent
     * re-post doesn't sound again.
     */
    override fun showProblem(group: AlertGroup, kind: AlertKind, silent: Boolean) {
        Channels.createCore(ctx)
        val open = openApp()
        val n =
            Notification
                .Builder(ctx, Channels.STATUS)
                .setSmallIcon(DsR.drawable.ds_ic_status_sukrara)
                .setContentTitle(ctx.getString(R.string.alert_problem_title))
                .setContentText(ctx.getString(R.string.alert_problem_text))
                .setCategory(AlertCategory.of(alarm = false, AlertCategory.Dnd.of(nm)))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(open)
                .addAction(Notification.Action.Builder(null, ctx.getString(R.string.monitor_action_open_app), open).build())
                .setOnlyAlertOnce(silent)
                .setAutoCancel(true)
                .build()
        // Monitoring problems' own sound: Sukrara plays it where Android doesn't
        if (!silent) expect(group.wire, Channels.STATUS, kind, alarm = false)
        holding.remove(idOf(group))
        put[idOf(group)] = nothing
        forWatch(idOf(group), n, silent)
        nm.notify(idOf(group), n)
    }

    override suspend fun awake() {
        // first of all: what listens needs a moment to let go of the phone's sound, and the call below may take one too
        ahead?.begins()
        rings?.awake()
    }

    /** An info notification sounded less than a second ago: its sound would mute this alert's, so it waits the rest. */
    override suspend fun beforeRing() = delay(SoundGap.shared.alertWaitMs())

    override fun showMuted(group: AlertGroup, side: Side, kind: AlertKind, until: Long, settings: AlertSettings, now: Long) {
        val words = words()
        val part = mutedAlert(side, kind, until, settings, words)
        val b =
            base(kind, part.alarm, silent = true)
                .setContentTitle(part.title)
                .setContentText(part.body)
                .setWhen(until * 1000)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setOnlyAlertOnce(true)
                .setTimeoutAfter(((until - now) * 1000).coerceAtLeast(1_000))
        part.buttons.forEach { b.addAction(actions.action(kind, it, words, promoted = false)) }
        val n = b.build()
        put[idOf(group)] = nothing
        if (!watchReads()) return post(group, n, part.channel, silent = true)
        // the alert was answered: it leaves the watch, and a mute is no news to buzz about (the note stays on the phone)
        val held = replied(group)
        clearSlot(group)
        post(group, n, part.channel, silent = true)
        if (held) leaveWatch(idOf(group), n, part.channel)
    }

    /**
     * Whether a length was just picked on [group]'s notification. From Android 15 the system doesn't let an app take such a one away
     * until it was posted again (`FLAG_LIFETIME_EXTENDED_BY_DIRECT_REPLY`, hidden; `NotificationManagerService.cancelNotificationWithTag`).
     */
    private fun replied(group: AlertGroup): Boolean =
        runCatching { nm.activeNotifications.any { it.id == idOf(group) && it.notification.flags and REPLIED != 0 } }.getOrDefault(false)

    /** Now that [note] took the place of an alert that Android held, the alert is taken off the watch and the note put back. */
    private fun leaveWatch(
        id: Int,
        note: Notification,
        channelId: String,
    ) {
        holding[id] = note
        later(REPOSTED_MS) {
            if (holding.remove(id, note)) {
                runCatching {
                    NotificationGroups.cancel(ctx, id, NotificationGroups.Group.ALERTS)
                    NotificationGroups.postAlert(ctx, id, note, channelId)
                }
            }
        }
    }

    /**
     * Settings › an alert › *Send a test alert*: [kind]'s notification on its real channel (its sound, vibration and
     * Do Not Disturb behaviour), worded as a test with no reading in it, in its own slot ([NotificationIds.ALERT_TEST])
     * and without Mute / Remind actions, so it can't touch the alert runtime, replace a real alert or be taken for one.
     * No full-screen intent (the person is in the app). It goes away on a tap, a swipe or after [TEST_TIMEOUT_MS].
     * Same category rule as the real alert ([AlertCategory]), so it rings at full volume after another alert.
     * The caller [prove]s it like a real one, so it tells the person what an alert would do here and now. [ownSound] false:
     * the checklist's unlocked test, which must show what Android does while the phone is unlocked, so Sukrara doesn't add its
     * own sound (#183).
     */
    fun showTest(kind: AlertKind, settings: AlertSettings, ownSound: Boolean = true) {
        ahead?.begins()
        val alarm = settings.rule(kind).alarm
        val n =
            base(kind, alarm, silent = false)
                .setContentTitle(ctx.getString(R.string.alert_test_title, ctx.getString(headlineRes(kind))))
                .setContentText(ctx.getString(R.string.alert_test_text))
                .setShowWhen(true)
                .setAutoCancel(true)
                .setTimeoutAfter(TEST_TIMEOUT_MS)
                .build()
        val channel = AlertChannels.id(ctx, kind, alarm)
        if (ownSound) expect(DueRing.TEST, channel, kind, alarm)
        post(NotificationIds.ALERT_TEST, n, channel, silent = false)
        rang()
    }

    /** The body with its stale value struck through (the card's look from 5 min). */
    private fun struck(body: AlertBody): CharSequence =
        SpannableString(body.text).apply { setSpan(StrikethroughSpan(), 0, body.strikeTo, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }

    /**
     * SPEC §8: the wearer's pump alarm [kind] on *Pump alarms* ([Channels.ALERT_PUMP]: notification volume, the pack's
     * no-data sound), one notification per kind in the alerts group: the headline, what the wearer does on the pump,
     * the followed person, when the alarm began. The tap opens the app (the card shows the pump); no actions; a swipe
     * keeps it away until its next ring.
     */
    override fun showPump(kind: PumpAlertKind, cause: PumpAlarm, who: String?, silent: Boolean) {
        val w = words()
        val body = AlertCopy.pumpBody(cause.kind, w)
        val b =
            Notification
                .Builder(ctx, Channels.ALERT_PUMP)
                .setSmallIcon(DsR.drawable.ds_ic_status_sukrara)
                .setCategory(AlertCategory.of(alarm = false, AlertCategory.Dnd.of(nm)))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(openApp())
                .setDeleteIntent(pumpSeenIntent(kind))
                .setContentTitle(AlertCopy.pumpHeadline(kind, w))
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setWhen(cause.t * 1000)
                .setShowWhen(true)
                .setOnlyAlertOnce(silent)
                .setGroup(NotificationGroups.Group.ALERTS.key)
                .apply { if (silent) setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY) }
        who?.let(b::setSubText)
        if (!silent) expect(kind.wire, Channels.ALERT_PUMP, AlertKind.NO_DATA, alarm = false)
        post(NotificationIds.pumpAlert(kind.ordinal), b.build(), Channels.ALERT_PUMP, silent)
        if (!silent) runCatching { rang() }
    }

    override fun clearPump(kind: PumpAlertKind) =
        NotificationGroups.cancel(ctx, NotificationIds.pumpAlert(kind.ordinal), NotificationGroups.Group.ALERTS)

    /** The swipe of [kind]'s pump alarm: seen, it stays away until its next ring. */
    private fun pumpSeenIntent(kind: PumpAlertKind): PendingIntent =
        PendingIntent.getBroadcast(
            ctx,
            AlertActions.PUMP_SEEN_REQUEST + kind.ordinal,
            Intent(ctx, AlertActionReceiver::class.java)
                .setAction(AlertActionReceiver.PUMP_SEEN)
                .putExtra(AlertActionReceiver.KIND, kind.wire),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * SPEC §10: on no data's own channel, whose place it takes: its sound, vibration, volume, Do Not Disturb choice and, like an
     * alarm, the full screen, so it wakes whoever no data would. With no data off ([alarm] null) it is on *Sensor*, without
     * sound. It stays until it is swiped away or a reading comes, also beside the glucose notification.
     */
    override fun showSensorEnded(who: String?, sure: Boolean, alarm: Boolean?, silent: Boolean) {
        val w = words()
        val loud = alarm == true
        val quiet = silent || alarm == null
        val channel = if (alarm == null) Channels.SENSOR else AlertChannels.id(ctx, AlertKind.NO_DATA, loud)
        val title = AlertCopy.sensorEndedTitle(w, sure)
        val body = AlertCopy.sensorEndedBody(w, sure)
        val b =
            Notification
                .Builder(ctx, channel)
                .setSmallIcon(DsR.drawable.ds_ic_status_sukrara)
                .setCategory(if (alarm == null) Notification.CATEGORY_REMINDER else AlertCategory.of(loud, AlertCategory.Dnd.of(nm)))
                .lockScreen(channel, title)
                .setContentIntent(openApp())
                .setDeleteIntent(sensorEndedSeenIntent())
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setOnlyAlertOnce(quiet)
                .setGroup(NotificationGroups.Group.ALERTS.key)
                .apply { if (quiet) setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY) }
        who?.let(b::setSubText)
        if (loud && !quiet && nm.fullScreenAllowed) b.setFullScreenIntent(openAlarm(null, title), true)
        if (!quiet) expect(DueRing.SENSOR_ENDED, channel, AlertKind.NO_DATA, loud)
        post(NotificationIds.SENSOR_ENDED_THERE, b.build(), channel, quiet)
        if (!quiet) runCatching { rang() }
    }

    override fun clearSensorEnded() =
        NotificationGroups.cancel(ctx, NotificationIds.SENSOR_ENDED_THERE, NotificationGroups.Group.ALERTS)

    /** Its swipe. */
    private fun sensorEndedSeenIntent(): PendingIntent =
        PendingIntent.getBroadcast(
            ctx,
            AlertActions.SENSOR_ENDED_SEEN_REQUEST,
            Intent(ctx, AlertActionReceiver::class.java)
                .setAction(AlertActionReceiver.SENSOR_ENDED_SEEN)
                .putExtra(AlertActionReceiver.KIND, AlertActionReceiver.SENSOR_ENDED),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    override fun isShowing(group: AlertGroup): Boolean = nm.activeNotifications.any { it.id == idOf(group) }

    override fun clear(group: AlertGroup) = clearSlot(group)

    /** Whether Android lets an alarm-level alert open full screen now (the person can turn it off per app). */
    fun canFullScreen(): Boolean = runCatching { nm.fullScreenAllowed }.getOrDefault(false)

    /** [group]'s separate notification goes (a stand-in once the alert itself shows); a sound playing goes on. */
    fun clearSlot(group: AlertGroup) {
        holding.remove(idOf(group))
        put[idOf(group)] = nothing
        NotificationGroups.cancel(ctx, idOf(group), NotificationGroups.Group.ALERTS)
    }

    @Volatile private var channelsReady = false

    private fun post(
        group: AlertGroup,
        n: Notification,
        channelId: String,
        silent: Boolean,
    ) = post(idOf(group), n, channelId, silent)

    /** The channels exist before the first alert of this process (also created by AlertsModule.attach). */
    private fun ready() {
        if (channelsReady) return
        AlertChannels.ensure(ctx)
        channelsReady = true
    }

    /** A ring that Sukrara's own app on the watch takes ([wrist]) is a notification for this phone only; [quiet]: it makes no sound here. */
    private fun Notification.alsoOnWatch(
        kind: AlertKind,
        silent: Boolean,
        quiet: Boolean,
    ) = apply {
        if (!silent && runCatching { wrist.takes(kind.wire, runCatching(locked).getOrDefault(true), quiet) }.getOrDefault(false)) {
            flags = flags or Notification.FLAG_LOCAL_ONLY
        }
    }

    /** [kind] rang on the glucose notification, which no watch gets ([WristRings.missed]). */
    fun onGlucose(kind: AlertKind) {
        runCatching { wrist.missed(kind.wire, runCatching(locked).getOrDefault(true)) }
    }

    /** [kind]'s alert in its place: until its ring is up there, a watch that gives the ring back finds nothing to take ([toWatch]). */
    private fun postAlert(
        kind: AlertKind,
        b: Notification.Builder,
        channelId: String,
        silent: Boolean,
        quiet: Boolean,
    ) {
        val id = idOf(kind.group)
        if (!silent) put[id] = nothing
        val n = b.build().alsoOnWatch(kind, silent, quiet)
        post(id, n, channelId, silent)
        put[id] = n
    }

    /**
     * Sukrara's app on the watch didn't say [kind] after all: the notification that is up goes to the watch, without a sound or
     * a page here, whatever the glucose has done to its text since. False: it isn't up, not yet or no longer (swiped, muted, over).
     */
    fun toWatch(kind: AlertKind): Boolean {
        val id = idOf(kind.group)
        val last = put[id]
        if (last === nothing) return false
        val listed = nm.activeNotifications.firstOrNull { it.id == id }?.notification ?: return false
        val up = last ?: listed
        val n =
            Notification.Builder
                .recoverBuilder(ctx, up)
                .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                .setFullScreenIntent(null, false)
                .build()
        n.flags = n.flags and Notification.FLAG_LOCAL_ONLY.inv()
        // muted, over or told anew in this very moment: that stands
        if (!(if (last == null) put.putIfAbsent(id, n) == null else put.replace(id, last, n))) return false
        // not by [post]: what goes without sound is for the phone only there ([forWatch])
        NotificationGroups.postAlert(ctx, id, n, up.channelId)
        // or while Android took it: an alert that is over never stays
        if (put[id] === nothing) NotificationGroups.cancel(ctx, id, NotificationGroups.Group.ALERTS)
        return true
    }

    private fun post(
        id: Int,
        n: Notification,
        channelId: String,
        silent: Boolean,
    ) {
        ready()
        holding.remove(id)
        forWatch(id, n, silent)
        NotificationGroups.postAlert(ctx, id, n, channelId)
    }

    /**
     * One buzz on the watch for each ring of the phone (#417, docs/36 §15), where the watch's app reads the notifications by rules of
     * its own ([watchReads]; everywhere else nothing changes). Such an app takes every changed text for a new notification and one
     * that says the same for no news, without a look at whether Android sounded. So:
     * - what is posted without sound (the value now, *Remind less*, a milder kind) is for this phone only
     *   ([Notification.FLAG_LOCAL_ONLY]), and the watch keeps what it got with the ring;
     * - what rings is a new notification, the last one taken away first: a low that is still 62 buzzes again with its repeat, and
     *   the watch never has two of the same alert.
     *
     * Gadgetbridge takes only a notification whose time is later than the last one's: a repeat on the same reading, or a second
     * alert on it, says it a millisecond later. One of an older time, as a pump alarm that began before the last alert or the reading that
     * ends no data, does too, and then the phone shows no time for it rather than a wrong one; the next post without sound has its own
     * again. One that shows none anyway says an old one on purpose ([quietForTheEye]). Nothing that fails here stops the post itself.
     */
    private fun forWatch(
        id: Int,
        n: Notification,
        silent: Boolean,
    ) {
        if (!watchReads()) return
        val said = saidWhen ?: lastSaid().also { saidWhen = it }
        if (silent) {
            n.flags = n.flags or Notification.FLAG_LOCAL_ONLY
            n.extras.putLong(SAID, said)
            return
        }
        runCatching { NotificationGroups.cancel(ctx, id, NotificationGroups.Group.ALERTS) }
        val same = n.`when` / 1000 == said / 1000
        if (same || (n.`when` < said && n.extras.getBoolean(Notification.EXTRA_SHOW_WHEN))) {
            if (!same) n.extras.putBoolean(Notification.EXTRA_SHOW_WHEN, false)
            n.`when` = said + 1
        }
        n.extras.putLong(SAID, maxOf(said, n.`when`).also { saidWhen = it })
    }

    /** [saidWhen] of the process before this one, as what is still up carries it; 0: nothing does. */
    private fun lastSaid(): Long =
        runCatching { nm.activeNotifications.maxOfOrNull { it.notification.extras.getLong(SAID) } }.getOrNull() ?: 0L

    private fun base(
        kind: AlertKind,
        alarm: Boolean,
        silent: Boolean,
        firingId: String? = null,
    ): Notification.Builder =
        Notification
            .Builder(ctx, AlertChannels.id(ctx, kind, alarm))
            .setSmallIcon(DsR.drawable.ds_ic_status_sukrara)
            // read right before every post: exempt from Android's notification cooldown without changing DND
            .setCategory(AlertCategory.of(alarm, AlertCategory.Dnd.of(nm)))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openApp())
            .setDeleteIntent(tidy(kind, firingId))
            .setGroup(NotificationGroups.Group.ALERTS.key)
            // silent = what NotificationCompat.setSilent does: a child that defers alerting to the summary, which never
            // alerts (GROUP_ALERT_CHILDREN); a ringing alert keeps GROUP_ALERT_ALL and rings as a child
            .apply { if (silent) setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY) }

    private fun shownLocked(): Boolean = runCatching(onLockScreen).getOrDefault(false)

    /**
     * What a locked phone shows of it, as the glucose notification ([app.mauri.sukrara.monitor.LiveNotification]) and an
     * alarm's page do: all of it, or with *Glucose on the lock screen* off only [title], neither the value nor whose it is
     * (#370). Not known (the settings aren't read yet) counts as off. What rings is the same: [channel] is the alert's.
     */
    private fun Notification.Builder.lockScreen(
        channel: String,
        title: String,
    ): Notification.Builder {
        if (shownLocked()) return setVisibility(Notification.VISIBILITY_PUBLIC)
        return setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(
            Notification
                .Builder(ctx, channel)
                .setSmallIcon(DsR.drawable.ds_ic_status_sukrara)
                .setContentTitle(title)
                .build(),
        )
    }

    /**
     * An alarm's ring while an alarm's page is in front (#368): the page itself turns to the alert, so the notification rings
     * without coming down over the page's headline and number. Everything the ear and the hand get is the channel's and the
     * category's, untouched here. Android has no API for "sound without a heads-up" on one notification, but its System UI
     * never brings down one whose own time is over a day old, unless it opens full screen or is a foreground service's
     * (`PeekOldWhenSuppressor`, Android 14 to 17), while what sounds never looks at that time
     * (`NotificationAttentionHelper.buzzBeepBlinkLocked`). So it says an old time, and shows none; a phone whose System UI
     * differs shows the heads-up as before. No full-screen intent: the page it would open is there. It is up for the ring
     * window only ([GlucoseAlertPresenter]).
     */
    private fun Notification.Builder.quietForTheEye(now: Long): Notification.Builder =
        setWhen((now - TOO_OLD_TO_COME_DOWN_S) * 1000).setShowWhen(false)

    private fun clockTime(epochS: Long): String = ClockText.time(epochS)

    /** The chips of *Mute* ([AlertActions.muteChoices]). */
    internal fun muteChoices(kind: AlertKind, minutes: List<Int>, words: AlertWords = words()): Array<CharSequence> =
        actions.muteChoices(kind, minutes, words)

    /**
     * The swipe's broadcast, one per firing (#195): its own id rides along (a data URI keeps each firing's PendingIntent
     * apart), so the swipe of a notification a new ring already replaced can't hide the new one.
     */
    private fun tidy(
        kind: AlertKind,
        firingId: String?,
    ): PendingIntent =
        PendingIntent.getBroadcast(
            ctx,
            AlertActions.requestCode(kind, AlertActionReceiver.TIDY),
            Intent(ctx, AlertActionReceiver::class.java)
                .setAction(AlertActionReceiver.TIDY)
                .setData(Uri.fromParts("sukrara-alert", firingId ?: "none", null))
                .putExtra(AlertActionReceiver.KIND, kind.wire)
                .putExtra(AlertActionReceiver.FIRING, firingId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** The app (found before the first unlock too: from the lock screen Android asks for the unlock first). */
    fun openApp(): PendingIntent =
        PendingIntent.getActivity(
            ctx,
            1,
            AppActivities.launch(ctx).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            // Android may still have an earlier version's, without the mark of a person's tap
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /**
     * An alarm's own page over the lock screen (the app's [NavTargets.ACTION_ALARM], #368), for the full-screen intent of an
     * alert that rings *Like an alarm*: Android opens it with the phone locked or its screen off, and shows the notification on
     * top instead while the phone is in use, also over a call or an alarm clock on the lock screen. The app itself can't show
     * there without giving everything in it to whoever holds the phone. The page by its name, so that nothing in the
     * intent can keep Android from finding it (an address on it did: `AlarmIntentsTest` in `:app`). One request code per
     * [kind] (null: *Sensor ended*), so none changes another's; [title]: its headline.
     */
    private fun openAlarm(
        kind: AlertKind?,
        title: String,
    ): PendingIntent =
        PendingIntent.getActivity(
            ctx,
            AlertActions.ALARM_REQUEST + (kind?.ordinal ?: AlertKind.entries.size),
            Intent(NavTargets.ACTION_ALARM)
                .setClassName(ctx.packageName, NavTargets.ALARM_ACTIVITY)
                .putExtra(NavTargets.EXTRA_ALERT_KIND, kind?.wire ?: AlarmUp.SENSOR_ENDED)
                .putExtra(NavTargets.EXTRA_ALARM_TITLE, title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** [up] as an alarm's page says it: the notification's words and whether it offers *Treatment* ([glucoseAlert]). */
    fun alarmUp(
        up: AlertsUp.Alert,
        now: Long,
    ): AlarmUp {
        val kind = up.firing.kind
        val part = runCatching { glucoseAlert(up.firing, up.settings, up.who, up.relaxedMin, now) }.getOrNull()
        return AlarmUp(
            kind = kind.wire,
            title = part?.title ?: ctx.getString(headlineRes(kind)),
            // the card shows the value, its trend and since when none came; only LibreView's maintenance has more to say
            body = part?.body?.takeIf { kind == AlertKind.NO_DATA && maintenanceEnds(now) != null },
            who = up.who,
            alarm = up.settings.rule(kind).alarm || up.firing.escalated,
            treatment = part?.buttons?.contains(AlertButton.Treatment) == true,
            rangeSaid = kind.isLevel,
        )
    }

    fun alarmUp(up: AlertsUp.Ended): AlarmUp {
        // its words named in code when the look-up by name fails, as [showPlain]'s
        val title =
            runCatching { AlertCopy.sensorEndedTitle(words(), up.sure) }
                .getOrElse { ctx.getString(if (up.sure) R.string.sensor_ended_there_title else R.string.sensor_ended_unsure_title) }
        val body =
            runCatching { AlertCopy.sensorEndedBody(words(), up.sure) }
                .getOrElse { ctx.getString(if (up.sure) R.string.sensor_ended_there_text else R.string.sensor_ended_unsure_text) }
        return AlarmUp(kind = AlarmUp.SENSOR_ENDED, title = title, body = body, who = up.who, alarm = up.alarm)
    }

    companion object {
        /** One notification id per alert group ([NotificationIds]). */
        fun idOf(group: AlertGroup): Int = NotificationIds.ALERTS_BASE + group.ordinal

        const val TEST_TIMEOUT_MS = 2 * 60_000L

        /** [saidWhen] on each post, for the app's next process: Android may end this one while an alert is up. */
        private const val SAID = "app.mauri.sukrara.said"

        /** Android's `Notification.FLAG_LIFETIME_EXTENDED_BY_DIRECT_REPLY` ([replied]). */
        internal const val REPLIED = 0x00010000

        /** After this Android has taken a post in: it may wait 200 ms for what else reads it (`DELAY_FOR_ASSISTANT_TIME`). */
        private const val REPOSTED_MS = 1_000L

        /** Older than the day after which System UI brings no notification down ([quietForTheEye]). */
        const val TOO_OLD_TO_COME_DOWN_S = 25 * 3600L

        /** "Low", "Very high"…: the kind's name (the sound's title in Android's channel settings). */
        fun kindLabel(ctx: Context, kind: AlertKind): String =
            ctx.getString(
                when (kind) {
                    AlertKind.VERY_LOW -> R.string.alert_kind_very_low
                    AlertKind.LOW -> R.string.alert_kind_low
                    AlertKind.HIGH -> R.string.alert_kind_high
                    AlertKind.VERY_HIGH -> R.string.alert_kind_very_high
                    AlertKind.EXTREMELY_HIGH -> R.string.alert_kind_extremely_high
                    AlertKind.FALLING_FAST -> R.string.alert_kind_falling_fast
                    AlertKind.RISING_FAST -> R.string.alert_kind_rising_fast
                    AlertKind.NO_DATA -> R.string.alert_kind_no_data
                },
            )

        /**
         * "High glucose": the kind's headline as a resource the code names (the plain alert and the test alert), so
         * neither depends on a lookup by name the resource shrinker can't see.
         */
        @StringRes
        fun headlineRes(kind: AlertKind): Int =
            when (kind) {
                AlertKind.VERY_LOW -> R.string.alert_headline_very_low
                AlertKind.LOW -> R.string.alert_headline_low
                AlertKind.HIGH -> R.string.alert_headline_high
                AlertKind.VERY_HIGH -> R.string.alert_headline_very_high
                AlertKind.EXTREMELY_HIGH -> R.string.alert_headline_extremely_high
                AlertKind.FALLING_FAST -> R.string.alert_headline_falling_fast
                AlertKind.RISING_FAST -> R.string.alert_headline_rising_fast
                AlertKind.NO_DATA -> R.string.alert_headline_no_data
            }

        /**
         * The plain alert's text: "220 mg/dL ↗" (the value in [unit] with its symbol, then the arrow; a LO / HI as "< 40
         * mg/dL" / "> 400 mg/dL"), plain values only. Null without a reading and for no data (its last value isn't now).
         */
        fun plainValue(
            f: Firing,
            unit: GlucoseUnit,
            locale: Locale = Locale.getDefault(),
        ): String? {
            val r = f.reading?.takeIf { f.kind != AlertKind.NO_DATA } ?: return null
            val value =
                when {
                    r.isLo -> "< " + unit.text(GlucoseRange.FLOOR, locale)
                    r.isHi -> "> " + unit.text(GlucoseRange.CEILING, locale)
                    else -> unit.text(r.mgdl, locale)
                }
            return "$value ${unit.symbol} ${TrendAngle.text(r.arrowBand)}"
        }
    }
}

/** Each alert that is up as its notification says it ([AlertNotifier.alarmUp]); one whose words fail is told by its plain name. */
internal fun AlertsUp.told(
    notifier: AlertNotifier,
    now: Long,
): AlarmsNow = AlarmsNow(alerts.map { notifier.alarmUp(it, now) } + listOfNotNull(sensorEnded?.let(notifier::alarmUp)), quiet, calm)
