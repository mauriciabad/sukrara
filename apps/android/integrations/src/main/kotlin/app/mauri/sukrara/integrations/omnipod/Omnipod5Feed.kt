// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.omnipod

import android.app.Notification
import android.content.Context
import android.service.notification.StatusBarNotification
import app.mauri.sukrara.core.model.omnipod.Omnipod5Post
import app.mauri.sukrara.integrations.notifications.AppFeed

/** Omnipod 5's notifications on their way to [Omnipod5Source]: each post's texts as Android keeps them, handed on. */
object Omnipod5Feed : AppFeed<Omnipod5Feed.Receiver>(Omnipod5App) {
    /** What the listener tells the source. Every call comes on the readers' looper and only hands off. */
    interface Receiver {
        /** A post of Omnipod 5 ([pkg]: its package, or the debug stand-in), [key] = the notification's key. */
        fun posted(
            pkg: String,
            key: String,
            post: Omnipod5Post,
        )

        /** The post [key] went away (dismissed on the phone or by the app). */
        fun removed(key: String)

        /** Omnipod 5's posts showing now ([keys]), handed again at the listener's connect. */
        fun showing(keys: Set<String>)
    }

    override fun posted(
        context: Context,
        receiver: Receiver,
        sbn: StatusBarNotification,
    ) {
        val n = sbn.notification
        // a group's summary (Android's own when an app posts several) says nothing of its own
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val x = n.extras
        receiver.posted(
            sbn.packageName,
            sbn.key,
            Omnipod5Post(
                ongoing = sbn.isOngoing,
                channel = n.channelId,
                postTime = sbn.postTime / 1000,
                title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                text = x.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
                bigText = x.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            ),
        )
    }

    override fun removed(
        receiver: Receiver,
        sbn: StatusBarNotification,
    ) = receiver.removed(sbn.key)

    override fun showing(
        receiver: Receiver,
        posts: List<StatusBarNotification>,
    ) = receiver.showing(posts.map { it.key }.toSet())
}
