// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.notify

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.mauri.sukrara.monitor.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Glucose alerts are never bundled with other notifications (0.11.53 lesson). Android 16+ force-groups an app's
 * notifications per shade section (AOSP `GroupHelper`): ≥ 2 *ungrouped* notifications go into one system bundle, and
 * ≥ 3 *sparse* app groups (1–2 children each) are merged too. So every alerting notification of Sukrara is in one of
 * two app groups, each with its own summary: [Group.ALERTS] (every alert and muted card; two alerts at once still
 * each ring and show their own title, the summary never alerts: `GROUP_ALERT_CHILDREN`) and [Group.INFO] (sensor end
 * and its countdowns, status). One group per alert would be sparse groups and get merged with anything (measured on
 * API 36/37). The ongoing glucose notification is the one ungrouped notification: a second one (a sensor countdown,
 * #156) and Android bundles both. A group child can still be a Live Update (only a group summary can't). A post in
 * [Group.INFO] that would sound waits for [SoundGap], so it never mutes an alert. It is also the one place that knows what
 * every info notice says, so a new language reaches them all here ([retell]).
 */
object NotificationGroups {
    enum class Group(val key: String, val summaryId: Int, private val nameRes: Int) {
        ALERTS("app.mauri.sukrara.ALERTS", NotificationIds.ALERTS_SUMMARY, R.string.monitor_group_alerts),
        INFO("app.mauri.sukrara.INFO", NotificationIds.INFO_SUMMARY, R.string.notification_group_info),
        ;

        fun name(ctx: Context): String = ctx.getString(nameRes)
    }

    /** A notice as last posted, so [retell] can build it again. */
    private class Told(
        val group: Group,
        val channelId: String,
        val build: () -> Notification.Builder,
    ) {
        /** When it was last handed to Android (elapsed ms): its timeout counts from there. */
        @Volatile var postedAt = 0L
    }

    /** THE app's info notices by id, each until it is cancelled ([retell] looks at what Android still shows). */
    private val told = ConcurrentHashMap<Int, Told>()

    /**
     * Posts an info notification after its group's summary; one that would sound after [SoundGap]'s wait (a failure is
     * logged: the caller has moved on). [build] reads its words itself, every time: it runs as the notice is posted, and
     * again when the app's language changes ([retell]).
     */
    fun post(ctx: Context, id: Int, channelId: String, build: () -> Notification.Builder) {
        val t = tell(id, channelId, build)
        SoundGap.shared.submit(id, SoundGap.sounds(ctx, channelId)) { posted(ctx, id, t) }
    }

    /** [post] for an info notification that can't wait for its turn to sound; the next alert waits instead. */
    fun postNow(ctx: Context, id: Int, channelId: String, build: () -> Notification.Builder) {
        val t = tell(id, channelId, build)
        SoundGap.shared.postNow(id, SoundGap.sounds(ctx, channelId)) { posted(ctx, id, t) }
    }

    /** An alert ([n] built with `setGroup(ALERTS.key)`), at once; a failure throws. The alert runtime tells it again. */
    fun postAlert(ctx: Context, id: Int, n: Notification, channelId: String) {
        check(n.group == Group.ALERTS.key) { "notification $id is not in ${Group.ALERTS.key}" }
        notify(ctx, id, n, Group.ALERTS, channelId)
    }

    /** Whether info notice [id] was posted by this process and not cancelled since: it may be up, or still wait to be. */
    fun holds(id: Int): Boolean = told.containsKey(id)

    private fun tell(id: Int, channelId: String, build: () -> Notification.Builder) =
        Told(Group.INFO, channelId, build).also { synchronized(told) { told[id] = it } }

    /**
     * Hands [t] to Android, unless it was cancelled or posted anew meanwhile. [cancel] may come at any moment of it (a post holds
     * no lock, [SoundGap]): one that comes while Android takes the post would be undone by it, so it is done again.
     */
    private fun posted(ctx: Context, id: Int, t: Told) {
        runCatching {
            val n = t.build().setGroup(t.group.key).build()
            if (told[id] !== t) return
            notify(ctx, id, t, n)
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val cancelled = synchronized(told) { (!holds(id)).also { if (it) nm.cancel(id) } }
            if (cancelled) tidy(ctx, t.group, except = id)
        }.onFailure { Log.w(TAG, "post $id: ${it.javaClass.simpleName}") }
    }

    /**
     * The app's language changed: every info notice that is up says the same in the new one, in place, without a sound, with
     * the time it had and what was left of its timeout. One posted before this process started isn't known here: it changes
     * with its next post.
     */
    fun retell(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val up = runCatching { nm.activeNotifications.associateBy { it.id } }.getOrDefault(emptyMap())
        for ((id, t) in told.toMap()) {
            val shown = up[id] ?: continue
            runCatching {
                val b = t.build().setGroup(t.group.key).setWhen(shown.notification.`when`)
                // an update that never sounds, also when it was swiped away this moment
                b.setOnlyAlertOnce(true).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                val timeout = shown.notification.timeoutAfter
                if (timeout > 0) b.setTimeoutAfter((t.postedAt + timeout - SystemClock.elapsedRealtime()).coerceAtLeast(1))
                val n = b.build()
                // cancelled or posted anew meanwhile: that stands
                synchronized(told) { if (told[id] === t) notify(ctx, id, t, n) }
            }.onFailure { Log.w(TAG, "retell $id: ${it.javaClass.simpleName}") }
        }
    }

    private fun notify(ctx: Context, id: Int, t: Told, n: Notification) {
        t.postedAt = SystemClock.elapsedRealtime()
        notify(ctx, id, n, t.group, t.channelId)
    }

    private fun notify(ctx: Context, id: Int, n: Notification, group: Group, channelId: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.notify(group.summaryId, summary(ctx, group, channelId, n.smallIcon.resId))
        nm.notify(id, n)
    }

    /**
     * Cancels [id] (and a post of it still waiting in [SoundGap]), and its group's summary once no child is left (a
     * summary alone counts as ungrouped).
     */
    fun cancel(ctx: Context, id: Int, group: Group) {
        SoundGap.shared.cancel(id)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        synchronized(told) {
            told.remove(id)
            nm.cancel(id)
        }
        tidy(ctx, group, except = id)
    }

    /** Removes [group]'s summary when it has no child (also after a swipe: the children's delete intent calls this). */
    fun tidy(ctx: Context, group: Group, except: Int? = null) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val children = nm.activeNotifications.count { it.notification.group == group.key && it.id != group.summaryId && it.id != except }
        if (children == 0) nm.cancel(group.summaryId)
    }

    private fun summary(ctx: Context, group: Group, channelId: String, icon: Int): Notification =
        Notification
            .Builder(ctx, channelId)
            .setSmallIcon(icon)
            .setContentTitle(group.name(ctx))
            .setGroup(group.key)
            .setGroupSummary(true)
            .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
            .setOnlyAlertOnce(true)
            .build()
}

private const val TAG = "Sukrara.notify"
