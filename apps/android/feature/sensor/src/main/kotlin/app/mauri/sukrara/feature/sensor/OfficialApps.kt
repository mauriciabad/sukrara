// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sensor

import android.content.pm.PackageManager
import app.mauri.sukrara.sensor.source.ReaderApps

/**
 * Abbott's apps that read a Libre sensor (the Libre 3 app, the new Libre app, LibreLink; regional builds included: [ReaderApps.OFFICIAL]). Each one
 * needs a `<queries>` entry in this module's manifest (OfficialAppsTest keeps them equal).
 */
object OfficialApps {
    val PACKAGES = ReaderApps.OFFICIAL

    fun anyInstalled(pm: PackageManager): Boolean = PACKAGES.any { pm.isInstalled(it) }

    /** The first one installed (its App info: Force stop before a takeover), null = none. */
    fun installed(pm: PackageManager): String? = PACKAGES.firstOrNull { pm.isInstalled(it) }

    private fun PackageManager.isInstalled(name: String): Boolean =
        try {
            getPackageInfo(name, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
}
