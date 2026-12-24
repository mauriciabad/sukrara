// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.AppUpdates
import app.mauri.sukrara.feature.settings.Distribution

/**
 * The Google Play build (docs/20-publishing.md › Flavors): every feature of the GitHub build but other apps' glucose from
 * Health Connect ([HEALTH_OTHER_APPS]), root and the LSPosed
 * module in System UI included (#142; approved by Play with 0.14.5), but no updater: Play brings the updates (an app
 * on Play may not update itself any other way), so `:update` isn't even a dependency of this flavor: no update check,
 * notification, download or install, no REQUEST_INSTALL_PACKAGES (ManifestTest; verify-apk.sh --play on the bundle
 * from tools/release/play-bundle.sh).
 */
internal object Store {
    val distribution = Distribution.GooglePlay

    /** Sukrara's listing, for the page that opens when Sukrara can't. */
    const val UPDATES_URL = "market://details?id=app.mauri.sukrara"

    /**
     * Import history reads back only what Sukrara itself saved in Health Connect: reading other apps' glucose is a new
     * data type for Play's health declaration, and it waits until Play has accepted a version again (docs/57 Q1). Its
     * permissions aren't in this build's manifest (src/play/AndroidManifest.xml); its page says so.
     */
    const val HEALTH_OTHER_APPS = false

    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    fun updates(graph: AppGraph): AppUpdates? = null

    @Suppress("UNUSED_PARAMETER")
    fun start(graph: AppGraph) = Unit
}
