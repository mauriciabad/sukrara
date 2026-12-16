// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.omnipod

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Omnipod 5 on this phone (#292, docs/53 §3.4.1): Insulet's phone app, `com.insulet.myblue.pdm` (the US Android app;
 * Europe's locked Controller runs the same package but can't hold Sukrara). Its signing certificate isn't pinned: only
 * its string tables were read, and its posts only draw the pump (they never quiet an alert). A debug build may add a
 * stand-in ([fake]: Sukrara's own posts on [FAKE_CHANNEL], the `OMNIPOD` command); a release build never does.
 */
object Omnipod5App {
    const val PACKAGE = "com.insulet.myblue.pdm"

    /** The debug stand-in's channel: only its posts on it are read as Omnipod 5's. */
    const val FAKE_CHANNEL = "omnipod5-fake"

    /** A debug build's stand-in (Sukrara's own package), null = Omnipod 5 only. */
    @Volatile var fake: String? = null

    /** [pkg]'s post on [channel] is one the Omnipod 5 reader takes. */
    fun reads(
        pkg: String,
        channel: String?,
    ): Boolean = pkg == PACKAGE || (pkg == fake && channel == FAKE_CHANNEL)

    /** Omnipod 5's package when it's installed, else the debug stand-in when set; null = neither. */
    fun installed(pm: PackageManager): String? = PACKAGE.takeIf { runCatching { pm.getPackageInfo(it, 0) }.isSuccess } ?: fake

    fun versionCode(
        pm: PackageManager,
        pkg: String,
    ): Long? = runCatching { pm.getPackageInfo(pkg, 0).longVersionCode }.getOrNull()

    fun versionName(
        pm: PackageManager,
        pkg: String,
    ): String? = runCatching { pm.getPackageInfo(pkg, 0).versionName }.getOrNull()

    /** When [pkg] was installed (updates keep it; removed and installed again is a new one), null = it isn't here. */
    fun installedAt(
        pm: PackageManager,
        pkg: String,
    ): Long? = runCatching { pm.getPackageInfo(pkg, 0).firstInstallTime }.getOrNull()

    /** Opens Omnipod 5 (*Open Omnipod 5*), null when it can't be. */
    fun open(context: Context): Intent? =
        context.packageManager.getLaunchIntentForPackage(PACKAGE)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
