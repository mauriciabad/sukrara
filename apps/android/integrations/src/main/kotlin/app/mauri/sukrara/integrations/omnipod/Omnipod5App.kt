// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.omnipod

import android.content.pm.PackageManager
import app.mauri.sukrara.integrations.notifications.ReadApp
import app.mauri.sukrara.integrations.notifications.ReadPackage

private const val INSULET = "com.insulet.myblue.pdm"
private const val STAND_IN = "omnipod5-fake"

/**
 * Omnipod 5 on this phone (#292, docs/53 §3.4.1): Insulet's phone app, `com.insulet.myblue.pdm` (the US Android app;
 * Europe's locked Controller runs the same package but can't hold Sukrara). Its signing certificate isn't pinned: only
 * its string tables were read, and its posts only draw the pump (they never quiet an alert). A debug build's stand-in is
 * Sukrara's own package, its posts on [FAKE_CHANNEL] (the `OMNIPOD` command), read where the real app isn't.
 */
object Omnipod5App : ReadApp(
    known = listOf(ReadPackage(INSULET, "Omnipod 5")),
    standInChannel = STAND_IN,
) {
    const val PACKAGE = INSULET

    /** The debug stand-in's channel: only its posts on it are read as Omnipod 5's. */
    const val FAKE_CHANNEL = STAND_IN

    /** When [pkg] was installed (updates keep it; removed and installed again is a new one), null = it isn't here. */
    fun installedAt(
        pm: PackageManager,
        pkg: String,
    ): Long? = runCatching { pm.getPackageInfo(pkg, 0).firstInstallTime }.getOrNull()
}
