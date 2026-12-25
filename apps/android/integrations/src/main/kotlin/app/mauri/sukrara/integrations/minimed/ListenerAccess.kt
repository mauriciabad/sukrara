// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.Settings
import android.service.notification.NotificationListenerService
import app.mauri.sukrara.core.model.minimed.AccessRestriction

/**
 * Sukrara's notification access (docs/51 "Access", "Restricted settings", "Rebind after process death or an update"):
 * whether it is granted, the page that grants it, whether Android blocks it as a restricted setting (an install from a
 * file: *Allow restricted settings* in App info first, [restriction]), and the rebind the system doesn't do by itself
 * after the process died or Sukrara updated.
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

    /**
     * Sukrara's App info: *⋮ › Allow restricted settings*. On Android 13 and 14 the page looks for the block by the uid it is given
     * (Settings' `AppInfoDashboardFragment.getUid`, an extra without a public name), and without one the menu lacks the item (#371).
     */
    fun appInfo(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .putExtra("uId", Process.myUid())
            .addFlags(OWN_TASK)

    /**
     * Whether Android blocks the access as a restricted setting (docs/51 "Restricted settings"), from how Sukrara was
     * installed: Android's own state (the `android:access_restricted_settings` app-op) is hidden from apps.
     */
    fun restriction(): AccessRestriction {
        val source = runCatching { context.packageManager.getInstallSourceInfo(context.packageName) }.getOrNull()
        return restrictionOf(source?.packageSource, source?.installingPackageName)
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

    internal companion object {
        private val STORES = setOf("com.android.vending", "org.fdroid.fdroid", "com.aurora.store")

        @Volatile private var toggled = false

        /**
         * [AccessRestriction] from the install's [packageSource] and its [installer]: a file install (the system's
         * package installer, from a browser's download or a file manager) is restricted on Android 13+; a store's never
         * (Play, or a store that says so: `PACKAGE_SOURCE_STORE`); anything else (adb, an installer app) only where the
         * phone's maker lists trusted installers, which Sukrara can't see.
         */
        fun restrictionOf(
            packageSource: Int?,
            installer: String?,
        ): AccessRestriction =
            when {
                packageSource == PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE ||
                    packageSource == PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE -> AccessRestriction.Restricted

                packageSource == PackageInstaller.PACKAGE_SOURCE_STORE || installer in STORES -> AccessRestriction.None

                else -> AccessRestriction.Unsure
            }
    }
}

/**
 * A system page in a task of its own: Back returns to Sukrara, never to a Settings page another app left open in
 * Settings' task (the field test, 2026-12-12); it leaves Recents when it closes.
 */
internal const val OWN_TASK = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
