// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomapp

import app.mauri.sukrara.core.model.dexcomapp.DexcomApps
import app.mauri.sukrara.core.model.dexcomapp.DexcomLayout
import app.mauri.sukrara.integrations.notifications.ReadApp
import app.mauri.sukrara.integrations.notifications.ReadPackage

/**
 * The Dexcom apps on this phone whose notification has the glucose ([DexcomApps], docs/56), each with its pinned signing
 * certificate. A debug build's stand-in (tools/dexcom-fake) has every layout in one package: [standInLayout] says which
 * one it is now.
 */
object DexcomApp : ReadApp(
    known = DexcomApps.ALL.map { ReadPackage(it.id, it.name, it.certificates) },
    standInFirst = true,
) {
    override val name: String get() = "Dexcom"

    @Volatile var standInLayout: DexcomLayout = DexcomApps.QuickGlance

    /** How [pkg] builds its notification, null = Sukrara doesn't read it. */
    fun layout(pkg: String): DexcomLayout? = DexcomApps.ALL.firstOrNull { it.id == pkg }?.layout ?: standInLayout.takeIf { pkg == standIn }
}
