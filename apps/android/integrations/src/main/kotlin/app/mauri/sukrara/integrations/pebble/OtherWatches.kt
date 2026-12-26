// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import app.mauri.sukrara.core.model.WatchApps

/**
 * Whether this phone's notifications may go to another watch too, which would miss what is for the phone only: an app that reads
 * them has *notification access*, or one of Android's own bridges is installed (as `:monitor`'s WatchReaders has it, docs/36 §15).
 */
internal object OtherWatches {
    fun on(context: Context): Boolean =
        runCatching {
            readers(context).any(OTHERS::contains) || WatchApps.BRIDGES.any { installed(context, it) }
        }.getOrDefault(true)

    /** Whether the app [pkg] reads this phone's notifications (*notification access*). */
    fun reads(
        context: Context,
        pkg: String,
    ): Boolean = runCatching { pkg in readers(context) }.getOrDefault(false)

    private fun readers(context: Context): List<String> =
        Settings.Secure
            .getString(context.contentResolver, "enabled_notification_listeners")
            .orEmpty()
            .split(':')
            .mapNotNull { ComponentName.unflattenFromString(it)?.packageName }

    private fun installed(
        context: Context,
        pkg: String,
    ) = runCatching { context.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0)) }.isSuccess

    /** Those that read the notifications for a watch of their own: all but the Pebble apps the link speaks with. */
    private val OTHERS = WatchApps.READERS - PebblePhoneApp.entries.map { it.pkg }.toSet()
}
