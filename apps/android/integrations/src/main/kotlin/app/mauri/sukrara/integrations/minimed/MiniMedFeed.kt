// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.content.Context
import android.content.res.Resources
import android.service.notification.StatusBarNotification
import app.mauri.sukrara.core.model.minimed.MiniMedSnapshot
import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import app.mauri.sukrara.integrations.notifications.AppFeed
import app.mauri.sukrara.integrations.notifications.PerVersion
import java.time.Instant

/**
 * MiniMed Mobile's notifications on their way to [MiniMedSource] (docs/51): each post's layout read ([MiniMedExtractor]) with
 * MiniMed's own words ([MiniMedVocabularyLoader]). Its ongoing status notification goes to the glucose reader (the listener
 * lets every type but conversations through: Android files an ongoing status notification on a default-importance channel as
 * *Notifications*, not *Real-time*; docs/51 E7), its alerting posts to the alert reader (#288: the pump's alerts).
 */
object MiniMedFeed : AppFeed<MiniMedFeed.Receiver>(MiniMedApp) {
    /** What the listener tells the source. Every call comes on the readers' looper and only hands off. */
    interface Receiver {
        /** A post of a trusted package, [snapshot] read with [vocabulary] (its words at its [versionCode]). */
        fun posted(
            pkg: String,
            versionCode: Long,
            snapshot: MiniMedSnapshot,
            vocabulary: LoadedVocabulary,
        )

        /**
         * An alerting post (not ongoing) of a trusted package (#288): the pump's alerts on *Pump Notifications*, or any
         * other of MiniMed's notifications, read with MiniMed's words ([vocabulary]); [key] = the notification's key (its
         * removal clears the alarm).
         */
        fun alert(
            pkg: String,
            versionCode: Long,
            key: String,
            snapshot: MiniMedSnapshot,
            vocabulary: LoadedVocabulary,
        )

        /** The alerting post [key] went away (dismissed on the phone or by MiniMed). */
        fun alertRemoved(key: String)

        /** The alerting posts showing now ([keys]), after the listener handed them again at its connect. */
        fun alertsShowing(keys: Set<String>)

        /** A post Sukrara can't read: a package not signed by Medtronic, or one whose words didn't load. */
        fun refused(pkg: String)

        /** MiniMed's status notification went away, or isn't there when the listener connects. */
        fun removed()

        /** MiniMed was updated or installed: check the new version before trusting it. */
        fun updated(pkg: String)
    }

    /** MiniMed's resources, for its view ids' names in the diagnostic line. */
    private val names = PerVersion<Resources>()

    override fun posted(
        context: Context,
        receiver: Receiver,
        sbn: StatusBarNotification,
    ) {
        val pkg = sbn.packageName
        val ongoing = sbn.isOngoing
        val version = MiniMedApp.versionCode(context.packageManager, pkg) ?: return
        val read =
            runCatching {
                val v = MiniMedVocabularyLoader.load(context, pkg, version)
                val ids = runCatching { names.get(pkg, version) { context.createPackageContext(pkg, 0).resources } }.getOrNull()
                v to MiniMedExtractor.snapshot(context, sbn.notification, ongoing, Instant.ofEpochMilli(sbn.postTime), v, ids)
            }.getOrNull()
        when {
            read == null -> untrusted(receiver, sbn)
            ongoing -> receiver.posted(pkg, version, read.second, read.first)
            else -> receiver.alert(pkg, version, sbn.key, read.second, read.first)
        }
    }

    /** Only the status post says so: an alert that can't be read or trusted is skipped. */
    override fun untrusted(
        receiver: Receiver,
        sbn: StatusBarNotification,
    ) {
        if (sbn.isOngoing) receiver.refused(sbn.packageName)
    }

    override fun removed(
        receiver: Receiver,
        sbn: StatusBarNotification,
    ) = when {
        !sbn.isOngoing -> receiver.alertRemoved(sbn.key)
        isStatus(sbn) -> receiver.removed()
        else -> Unit
    }

    private fun isStatus(sbn: StatusBarNotification) =
        sbn.isOngoing &&
            sbn.notification.channelId
                .orEmpty()
                .startsWith(MiniMedVocabulary.STATUS_CHANNEL)

    /**
     * An alert that went while the listener was unbound is over, and so is what a status post said that went then or with the
     * phone's restart (#344: a warm-up message counts only while it is up).
     */
    override fun showing(
        receiver: Receiver,
        posts: List<StatusBarNotification>,
    ) {
        if (posts.none(::isStatus)) receiver.removed()
        receiver.alertsShowing(posts.filter { !it.isOngoing }.map { it.key }.toSet())
    }

    override fun updated(
        receiver: Receiver,
        pkg: String,
    ) {
        names.forget()
        receiver.updated(pkg)
    }
}
