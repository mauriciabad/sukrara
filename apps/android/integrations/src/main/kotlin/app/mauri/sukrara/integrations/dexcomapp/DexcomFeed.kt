// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomapp

import android.app.Notification
import android.content.Context
import android.os.Process
import android.service.notification.StatusBarNotification
import app.mauri.sukrara.core.model.dexcomapp.DexcomPost
import app.mauri.sukrara.integrations.notifications.AppFeed

/**
 * The Dexcom apps' notifications on their way to the Dexcom source: each post's layouts read ([DexcomExtractor]) with the
 * app's own words and pictures ([DexcomLoader]). Which posts have the glucose is the reader's to say (`DexcomRead`), not the
 * channel's, the id's or *ongoing*: those changed between versions.
 */
object DexcomFeed : AppFeed<DexcomFeed.Receiver>(DexcomApp) {
    /** What the listener tells the source. Every call comes on the readers' looper and only hands off. */
    interface Receiver {
        /** The listener (re)connected: what it hands next may be old (`DexcomReadings.connect`). */
        fun connected()

        /** A post of a trusted package at its [versionCode], read with [app]; [key] = the notification's key. */
        fun posted(
            pkg: String,
            versionCode: Long,
            key: String,
            post: DexcomPost,
            app: LoadedDexcom,
        )

        /** A post Sukrara can't read ([key]): of a package not signed by Dexcom, or one whose resources didn't load. */
        fun refused(
            pkg: String,
            key: String,
        )

        /** The post [key] went away (dismissed on the phone or by the app). */
        fun removed(key: String)

        /** The app's posts showing now ([keys]), after the listener handed each of them again. */
        fun showing(keys: Set<String>)

        /** The app was updated or installed: check the new version before trusting it. */
        fun updated(pkg: String)
    }

    /** Another Android user's app is another person's, and Android's own group over an app's posts has nothing of its own. */
    private fun counts(sbn: StatusBarNotification): Boolean =
        sbn.user == Process.myUserHandle() && sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0

    override fun connected(receiver: Receiver) = receiver.connected()

    override fun posted(
        context: Context,
        receiver: Receiver,
        sbn: StatusBarNotification,
    ) {
        // bound for another reader: loading the Dexcom app's words and pictures would hold up its posts for nothing. They are
        // handed again once this one is wanted
        if (!counts(sbn) || wanted.value != true) return
        val pkg = sbn.packageName
        val version = DexcomApp.versionCode(context.packageManager, pkg) ?: return
        val layout = DexcomApp.layout(pkg) ?: return
        val app = runCatching { DexcomLoader.load(context, pkg, version, layout) }.getOrNull() ?: return receiver.refused(pkg, sbn.key)
        // the post's own time, never the time it got here: an old number handed again is old
        val post = DexcomExtractor.post(context, sbn.notification, sbn.isOngoing, sbn.postTime / 1000, app)
        receiver.posted(pkg, version, sbn.key, post, app)
    }

    override fun untrusted(
        receiver: Receiver,
        sbn: StatusBarNotification,
    ) {
        if (counts(sbn)) receiver.refused(sbn.packageName, sbn.key)
    }

    override fun removed(
        receiver: Receiver,
        sbn: StatusBarNotification,
    ) {
        if (counts(sbn)) receiver.removed(sbn.key)
    }

    override fun showing(
        receiver: Receiver,
        posts: List<StatusBarNotification>,
    ) = receiver.showing(posts.filter(::counts).map { it.key }.toSet())

    override fun updated(
        receiver: Receiver,
        pkg: String,
    ) {
        DexcomLoader.forget()
        receiver.updated(pkg)
    }
}
