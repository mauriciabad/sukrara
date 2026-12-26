// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.feature.treatments.FromWatch
import app.mauri.sukrara.feature.treatments.TreatmentsModule
import app.mauri.sukrara.feature.treatments.UndoFromWatch
import app.mauri.sukrara.integrations.garmin.NotLogged
import app.mauri.sukrara.integrations.garmin.WatchEntries
import app.mauri.sukrara.integrations.garmin.WatchEntry
import app.mauri.sukrara.integrations.garmin.WatchLogged
import app.mauri.sukrara.integrations.garmin.WatchQuiet
import app.mauri.sukrara.integrations.garmin.WatchUndone
import app.mauri.sukrara.integrations.garmin.notLoggedText
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.notify.NotificationIds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR
import app.mauri.sukrara.integrations.R as IntegrationsR

/**
 * Sukrara on the watch logs through the phone's own Add treatment (the treatments module is built later: [treatments]).
 * [late]: an entry that this phone answered *too old*, which the watch lets go; [forget]: the person took one back on the watch, and it
 * isn't in the log, so it isn't offered here any more either.
 */
class WatchTreatments(
    private val treatments: () -> TreatmentsModule,
    private val late: suspend (NotLogged) -> Unit,
    private val forget: suspend (id: String) -> Unit = {},
) : WatchEntries {
    override val open: Flow<Boolean> = flow { emitAll(treatments().canAddFlow) }

    override suspend fun add(e: WatchEntry): WatchLogged =
        when (val r = treatments().fromWatch(e.id, e.kind, e.amount, e.at, e.force, e.since)) {
            is FromWatch.Stored -> WatchLogged.Stored(r.treatment)
            is FromWatch.Known -> WatchLogged.Known(r.treatment)
            is FromWatch.Pen -> WatchLogged.Pen(r.entry.t, r.entry.units)
            FromWatch.Amount -> WatchLogged.Amount
            FromWatch.When -> WatchLogged.When
            FromWatch.Off -> WatchLogged.Off
        }

    /** Only where the person could log it here: a phone that takes no entries has nothing to offer. */
    override suspend fun notLogged(e: WatchEntry) {
        if (treatments().canAdd()) late(NotLogged.of(e))
    }

    // the watch's Undo: the phone's own delete, only for an entry the watch logged
    override suspend fun undo(id: String): WatchUndone =
        when (treatments().undoFromWatch(id)) {
            UndoFromWatch.Done -> WatchUndone.Done
            UndoFromWatch.Gone -> WatchUndone.Gone
            UndoFromWatch.Unknown -> WatchUndone.Unknown.also { forget(id) }
            UndoFromWatch.Foreign -> WatchUndone.Foreign
            UndoFromWatch.Off -> WatchUndone.Off
        }

    // THE kinds' order from the same facts as the phone's Add treatment (the watch's log list)
    override suspend fun facts() = treatments().kindFacts()

    // the Add treatment's quiet line, from the same rules (the watch's hold and Logged screens)
    override suspend fun quiet() =
        treatments()
            .hints.quiet
            .first()
            .let { WatchQuiet(it.afterInsulinMin, it.afterCarbsMin) }
}

/**
 * *Not logged from your watch* · *4.5u rapid insulin, 20:41 · 30g carbs, 19:10*: a tap opens the page of the watch that sent the last one
 * ([watchPage]), where each can still be logged and where they stay until the person logs or removes them. Silent, on *Unsaved
 * treatments*' channel, and private on the lock screen (only the title shows there).
 */
internal object NotLoggedNotice {
    private const val REQUEST = 431

    fun show(
        ctx: Context,
        all: List<NotLogged>,
        now: Instant,
        /** The one that has just come. */
        last: NotLogged? = all.firstOrNull(),
    ) {
        if (all.isEmpty() || last == null) return
        NotificationGroups.post(ctx, NotificationIds.WATCH_NOT_LOGGED, Channels.TREATMENT_DRAFT) {
            val title = ctx.getString(IntegrationsR.string.in_garmin_late_group)
            val text = notLoggedText(ctx, all, now)
            val page =
                Intent(NavTargets.ACTION_WATCH_PAGE)
                    .setClass(ctx, MainActivity::class.java)
                    .putExtra(NavTargets.EXTRA_WATCH, last.watch.name)
                    .putExtra(NavTargets.EXTRA_BY_PERSON, true)
            val open =
                PendingIntent.getActivity(
                    ctx,
                    REQUEST,
                    page,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            val public =
                Notification
                    .Builder(ctx, Channels.TREATMENT_DRAFT)
                    .setSmallIcon(DsR.drawable.ds_ic_status_sukrara)
                    .setContentTitle(title)
                    .build()
            Notification
                .Builder(ctx, Channels.TREATMENT_DRAFT)
                .setSmallIcon(DsR.drawable.ds_ic_status_sukrara)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setShowWhen(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(public)
        }
    }

    fun cancel(ctx: Context) = NotificationGroups.cancel(ctx, NotificationIds.WATCH_NOT_LOGGED, NotificationGroups.Group.INFO)
}
