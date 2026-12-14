// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import app.mauri.sukrara.core.model.omnipod.Omnipod5Post
import app.mauri.sukrara.integrations.omnipod.Omnipod5App
import app.mauri.sukrara.integrations.omnipod.Omnipod5Feed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Reads MiniMed Mobile's and Omnipod 5's notifications (docs/51 "Notification listener, in detail"; Omnipod 5, #292:
 * [Omnipod5Feed], its posts handed on as they are). The class keeps MiniMed's name: renaming the component would take
 * away the access people granted. For MiniMed: only its packages
 * ([MiniMedApp.packages], Medtronic's pinned certificate); every other app's post returns on the first line and is never
 * looked at. Its ongoing status notification goes to the glucose reader (`default_filter_types` lets every type but
 * conversations through: Android files an ongoing status notification on a default-importance channel as
 * *Notifications*, not *Real-time*; docs/51 E7), its alerting posts to the alert reader (#288: the pump's alerts). Callbacks run on the main thread and only hand off to MiniMed's looper,
 * where the layout is read ([MiniMedExtractor]) with MiniMed's words ([MiniMedVocabularyLoader]); [MiniMedSource] decides.
 * While neither MiniMed is the source nor the Omnipod 5 reader is on, the listener unbinds itself; the app rebinds it
 * ([ListenerAccess]). Read-only: it
 * never acts on, dismisses or snoozes a notification.
 */
class MiniMedListener : NotificationListenerService() {
    private var scope: CoroutineScope? = null

    private val loader by lazy { MiniMedVocabularyLoader(applicationContext) }

    /** MiniMed updated or installed (not delivered to manifest receivers since API 26: registered while bound). */
    private val updates =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                val pkg = intent.data?.schemeSpecificPart ?: return
                if (pkg !in MiniMedApp.packages) return
                MiniMedFeed.handler.post {
                    res = null
                    MiniMedFeed.receiver?.updated(pkg)
                }
            }
        }

    override fun onListenerConnected() {
        android.util.Log.i(TAG, "connected")
        MiniMedFeed.connected.value = true
        registerReceiver(
            updates,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addDataScheme("package")
            },
            RECEIVER_NOT_EXPORTED,
        )
        val s = CoroutineScope(SupervisorJob()).also { scope = it }
        // not wanted (MiniMed isn't the source, the Omnipod 5 reader is off): unbind until the app asks again
        s.launch {
            combine(MiniMedFeed.wanted, Omnipod5Feed.wanted) { m, o -> m == false && o == false }.filter { it }.first()
            android.util.Log.i(TAG, "not wanted: unbinding")
            requestUnbind()
        }
        // the current value: MiniMed posts it again only at its next reading
        MiniMedFeed.reread = {
            val now = runCatching { activeNotifications }.getOrNull().orEmpty()
            now.forEach(::handle)
            // after the posts above (one looper, in order): an alert that went while unbound is over
            val keys = now.filter { it.packageName in MiniMedApp.packages && !it.isOngoing }.map { it.key }.toSet()
            MiniMedFeed.handler.post { MiniMedFeed.receiver?.alertsShowing(keys) }
            val pods = now.filter { Omnipod5App.reads(it.packageName, it.notification.channelId) }.map { it.key }.toSet()
            MiniMedFeed.handler.post { Omnipod5Feed.receiver?.showing(pods) }
        }
        MiniMedFeed.reread?.invoke()
    }

    override fun onListenerDisconnected() {
        android.util.Log.i(TAG, "disconnected")
        MiniMedFeed.connected.value = false
        MiniMedFeed.reread = null
        runCatching { unregisterReceiver(updates) }
        scope?.cancel()
        scope = null
    }

    override fun onDestroy() {
        MiniMedFeed.connected.value = false
        scope?.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (Omnipod5App.reads(sbn.packageName, sbn.notification.channelId)) {
            val key = sbn.key
            MiniMedFeed.handler.post { Omnipod5Feed.receiver?.removed(key) }
            return
        }
        if (sbn.packageName !in MiniMedApp.packages) return
        if (!sbn.isOngoing) {
            val key = sbn.key
            MiniMedFeed.handler.post { MiniMedFeed.receiver?.alertRemoved(key) }
            return
        }
        val pkg = sbn.packageName
        if (!(sbn.notification.channelId ?: "").startsWith(MiniMedVocabulary.STATUS_CHANNEL)) return
        MiniMedFeed.handler.post { MiniMedFeed.receiver?.removed(pkg) }
    }

    private fun handle(sbn: StatusBarNotification) {
        if (Omnipod5App.reads(sbn.packageName, sbn.notification.channelId)) return omnipod(sbn)
        if (sbn.packageName !in MiniMedApp.packages) return
        val pkg = sbn.packageName
        val n = sbn.notification
        val ongoing = sbn.isOngoing
        val key = sbn.key
        val at = Instant.ofEpochMilli(sbn.postTime)
        MiniMedFeed.handler.post {
            val receiver = MiniMedFeed.receiver ?: return@post
            if (!MiniMedApp.trusted(packageManager, pkg)) {
                // an untrusted alert is never read; only the status post says so
                if (ongoing) receiver.refused(pkg)
                return@post
            }
            val version = MiniMedApp.versionCode(packageManager, pkg) ?: return@post
            val read =
                runCatching {
                    val v = loader.load(pkg, version)
                    v to MiniMedExtractor.snapshot(this, n, ongoing, at, v, names(pkg))
                }.getOrNull()
            when {
                read == null -> if (ongoing) receiver.refused(pkg)
                ongoing -> receiver.posted(pkg, version, read.second, read.first)
                else -> receiver.alert(pkg, version, key, read.second, read.first)
            }
        }
    }

    /** An Omnipod 5 post: its title, text and big text as Android keeps them, handed on (the source reads them). */
    private fun omnipod(sbn: StatusBarNotification) {
        val n = sbn.notification
        // a group's summary (Android's own when an app posts several) says nothing of its own
        if (n.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0) return
        val x = n.extras
        val post =
            Omnipod5Post(
                ongoing = sbn.isOngoing,
                channel = n.channelId,
                postTime = sbn.postTime / 1000,
                title = x.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString(),
                text = x.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString(),
                bigText = x.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)?.toString(),
            )
        val pkg = sbn.packageName
        val key = sbn.key
        MiniMedFeed.handler.post { Omnipod5Feed.receiver?.posted(pkg, key, post) }
    }

    /** MiniMed's resources, for its view ids' names in the diagnostic line (MiniMed's looper only). */
    private var res: Pair<String, Resources>? = null

    private fun names(pkg: String): Resources? =
        res?.takeIf { it.first == pkg }?.second
            ?: runCatching { createPackageContext(pkg, 0).resources }.getOrNull()?.also { res = pkg to it }
}

private const val TAG = "Sukrara.MiniMed"
