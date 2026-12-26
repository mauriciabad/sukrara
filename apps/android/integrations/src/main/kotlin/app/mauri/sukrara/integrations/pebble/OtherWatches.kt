// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Whether this phone's notifications may go to another watch too, which would miss what is for the phone only: an app that reads
 * them has *notification access*, or one of Android's own bridges is installed (as `:monitor`'s WatchReaders has it, docs/36 §15).
 */
internal object OtherWatches {
    fun on(context: Context): Boolean =
        runCatching {
            readers(context).any { p ->
                READERS.any(p::startsWith)
            } || BRIDGES.any { installed(context, it) }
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

    /** Gadgetbridge and its builds; Bangle.js's. */
    private val READERS = listOf("nodomain.freeyourgadget.gadgetbridge", "com.espruino.gadgetbridge")
    private val BRIDGES =
        listOf("com.google.android.wearable.app", "com.google.android.apps.wear.companion", "com.samsung.android.app.watchmanager")
}
