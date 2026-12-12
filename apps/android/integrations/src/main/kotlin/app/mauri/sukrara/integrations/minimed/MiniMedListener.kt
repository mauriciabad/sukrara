// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Reads MiniMed Mobile's ongoing status notification (docs/51 "Notification listener, in detail"): only its packages
 * ([MiniMedApp.packages], Medtronic's pinned certificate), only ongoing posts (`default_filter_types` lets every type but conversations through: Android files an ongoing
 * status notification on a default-importance channel as *Notifications*, not *Real-time*; docs/51 E7), everything else
 * returns on the first line and is never logged. Callbacks run on the main thread and only hand off to MiniMed's looper,
 * where the layout is read ([MiniMedExtractor]) with MiniMed's words ([MiniMedVocabularyLoader]); [MiniMedSource] decides.
 * While MiniMed isn't the source the listener unbinds itself; the app rebinds it ([ListenerAccess]). Read-only: it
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
                MiniMedFeed.handler.post { MiniMedFeed.receiver?.updated(pkg) }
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
        // not wanted (MiniMed isn't the source): unbind until the app asks again
        s.launch {
            MiniMedFeed.wanted.filter { it == false }.first()
            android.util.Log.i(TAG, "not wanted: unbinding")
            requestUnbind()
        }
        // the current value: MiniMed posts it again only at its next reading
        MiniMedFeed.reread = { runCatching { activeNotifications }.getOrNull().orEmpty().forEach(::handle) }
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
        if (sbn.packageName !in MiniMedApp.packages || !sbn.isOngoing) return
        val pkg = sbn.packageName
        if (!(sbn.notification.channelId ?: "").startsWith(MiniMedVocabulary.STATUS_CHANNEL)) return
        MiniMedFeed.handler.post { MiniMedFeed.receiver?.removed(pkg) }
    }

    private fun handle(sbn: StatusBarNotification) {
        if (sbn.packageName !in MiniMedApp.packages || !sbn.isOngoing) return
        val pkg = sbn.packageName
        val n = sbn.notification
        val at = Instant.ofEpochMilli(sbn.postTime)
        MiniMedFeed.handler.post {
            val receiver = MiniMedFeed.receiver ?: return@post
            if (!MiniMedApp.trusted(packageManager, pkg)) {
                receiver.refused(pkg)
                return@post
            }
            val version = MiniMedApp.versionCode(packageManager, pkg) ?: return@post
            val read =
                runCatching {
                    val v = loader.load(pkg, version)
                    v to MiniMedExtractor.snapshot(this, n, true, at, v)
                }.getOrNull()
            if (read == null) receiver.refused(pkg) else receiver.posted(pkg, version, read.second, read.first)
        }
    }
}

private const val TAG = "Sukrara.MiniMed"
