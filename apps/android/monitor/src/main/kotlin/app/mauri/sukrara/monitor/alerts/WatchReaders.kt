// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import app.mauri.sukrara.core.model.WatchApps

/**
 * Whether a watch gets this phone's notifications through an app that reads them itself ([WatchApps.READERS]: Pebble's, Gravel,
 * Gadgetbridge), docs/36 §15. Only then does [AlertNotifier] say which of its posts are for the watch: every other phone's are as
 * they always were. The app has to have *notification access* now, which Android tells any app without a permission; installed isn't
 * enough.
 *
 * With one of Android's own bridges on the phone too ([WatchApps.BRIDGES]) the answer is no: what a Wear OS watch makes of an alert
 * that is posted again for this phone only is written nowhere, and it may be the watch that is worn.
 */
internal object WatchReaders {
    fun on(ctx: Context): Boolean =
        runCatching {
            withAccess(ctx).any(WatchApps.READERS::contains) && WatchApps.BRIDGES.none { installed(ctx, it) }
        }.getOrDefault(false)

    /**
     * The apps with *notification access*. What `NotificationManagerCompat.getEnabledListenerPackages` reads, which goes on naming the
     * last ones once the setting is empty.
     */
    private fun withAccess(ctx: Context): List<String> =
        Settings.Secure
            .getString(ctx.contentResolver, "enabled_notification_listeners")
            .orEmpty()
            .split(':')
            .mapNotNull { ComponentName.unflattenFromString(it)?.packageName }

    private fun installed(
        ctx: Context,
        pkg: String,
    ): Boolean = runCatching { ctx.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0)) }.isSuccess
}
