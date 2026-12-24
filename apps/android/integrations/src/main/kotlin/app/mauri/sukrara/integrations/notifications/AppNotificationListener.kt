// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * THE notification listener (docs/51 "Notification listener, in detail"): reads the notifications of the apps in [AppFeeds]
 * and of no other. Every other app's post returns on the first line and is never looked at. Callbacks run on the main thread
 * and only hand off to the readers' looper ([AppNotifications]), where the app's [AppFeed] checks who signed it and reads it.
 * While no source wants it the listener unbinds itself; the app rebinds it ([ListenerKeeper]). Read-only: it never acts on,
 * dismisses or snoozes a notification. The component Android knows, and people granted the access to, is
 * [app.mauri.sukrara.integrations.minimed.MiniMedListener].
 */
abstract class AppNotificationListener : NotificationListenerService() {
    private var scope: CoroutineScope? = null

    /** [updates] is registered. */
    private var receiving = false

    /** One of the apps updated or installed (not delivered to manifest receivers since API 26: registered while bound). */
    private val updates =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                val pkg = intent.data?.schemeSpecificPart ?: return
                AppFeeds.all.filter { it.app.has(pkg) }.forEach { it.onUpdated(pkg) }
            }
        }

    override fun onListenerConnected() {
        Log.i(TAG, "connected")
        // bound again without a goodbye for the time before
        end()
        registerReceiver(
            updates,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addDataScheme("package")
            },
            RECEIVER_NOT_EXPORTED,
        )
        receiving = true
        // on the main thread, as every callback: an unbind and a new connection never cross
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { scope = it }
        // not wanted (none of the apps is a source now): unbind until the app asks again
        s.launch {
            AppFeeds.unwanted.filter { it }.first()
            Log.i(TAG, "not wanted: unbinding")
            runCatching {
                unbindForGood(
                    { requestRebind(ComponentName(applicationContext, this@AppNotificationListener.javaClass)) },
                    ::requestUnbind,
                )
            }
            // Android may say nothing after it (no onListenerDisconnected): whoever wants the listener next has to ask for
            // it (ListenerKeeper). Said after the request, so that a rebind asked for right now comes after it
            leave()
        }
        // the current posts: an app posts its next one only at its next reading
        AppNotifications.joined(this) { only ->
            // a read that fails says nothing: not that every post is gone
            val now = runCatching { activeNotifications }.getOrNull()?.toList() ?: return@joined
            now.filter { only == null || only.app.reads(it) }.forEach(::handle)
            // after the posts above (one looper, in order): what went while unbound is over
            for (feed in AppFeeds.all) if (only == null || feed === only) feed.onShowing(now.filter(feed.app::reads))
        }
        // only here: a source that asks for the posts again lost none meanwhile
        for (feed in AppFeeds.all) feed.onConnected()
        AppNotifications.reread?.invoke(null)
    }

    override fun onListenerDisconnected() {
        Log.i(TAG, "disconnected")
        leave()
    }

    /** Not bound any more: this listener's own end, also when it comes twice or after a newer one's start. */
    private fun leave() {
        AppNotifications.left(this)
        end()
    }

    private fun end() {
        if (receiving) runCatching { unregisterReceiver(updates) }
        receiving = false
        scope?.cancel()
        scope = null
    }

    override fun onDestroy() {
        leave()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        AppFeeds.of(sbn)?.onRemoved(sbn)
    }

    private fun handle(sbn: StatusBarNotification) {
        AppFeeds.of(sbn)?.onPosted(this, sbn)
    }
}

private const val TAG = "Sukrara.Notifications"
