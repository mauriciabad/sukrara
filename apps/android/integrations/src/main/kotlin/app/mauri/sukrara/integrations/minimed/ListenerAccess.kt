// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.service.notification.NotificationListenerService

/**
 * Sukrara's notification access (docs/51 "Access", "Rebind after process death or an update"): whether it is
 * granted, the page that grants it, whether Android may block it as a restricted setting (an app not installed by a
 * store: *Allow restricted settings* in App info first), and the rebind the system doesn't do by itself after the
 * process died or Sukrara updated.
 */
class ListenerAccess(
    private val context: Context,
) {
    val component = ComponentName(context, MiniMedListener::class.java)

    fun granted(): Boolean = context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component)

    /** The access page for Sukrara's listener alone (*Allow*, *Turn off*). */
    fun page(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
            .addFlags(OWN_TASK)

    /** Every app's notification access: when the detail page isn't there. */
    fun list(): Intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(OWN_TASK)

    /** Sukrara's App info: *⋮ › Allow restricted settings*. */
    fun appInfo(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(OWN_TASK)

    /**
     * Android blocks notification access for an app installed from a file until *Allow restricted settings* (Android
     * 13+): true when no store installed Sukrara (the GitHub build), so the help shows; Play installs never need it.
     */
    fun mayBeRestricted(): Boolean {
        val installer =
            runCatching {
                context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
            }.getOrNull()
        return installer == null || installer !in STORES
    }

    /** Asks the system to bind the listener again (after [NotificationListenerService.requestUnbind], or a lost bind). */
    fun rebind() {
        runCatching { NotificationListenerService.requestRebind(component) }
    }

    /**
     * The other listeners' fix when a rebind isn't enough after an update (docs/51 [10]): the component off and back to
     * its default, which makes the system bind it again. At most once per process.
     */
    fun toggle() {
        if (toggled) return
        toggled = true
        val pm = context.packageManager
        runCatching {
            pm.setComponentEnabledSetting(component, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            pm.setComponentEnabledSetting(component, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
        }
    }

    private companion object {
        val STORES = setOf("com.android.vending", "org.fdroid.fdroid", "com.aurora.store")

        @Volatile var toggled = false
    }
}

/**
 * A system page in a task of its own: Back returns to Sukrara, never to a Settings page another app left open in
 * Settings' task (the field test, 2026-12-12); it leaves Recents when it closes.
 */
internal const val OWN_TASK = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
