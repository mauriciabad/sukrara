// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.help

import android.app.Application

/**
 * The process of the pages that must open when Sukrara can't (`android:process=":help"`: *Sukrara can't open*, the
 * report and the files it hands to the email app). It never builds the [app.mauri.sukrara.AppGraph]: no service, no
 * database, no sensor, only files.
 */
internal object HelpProcess {
    private const val NAME = ":help"

    val here: Boolean get() = Application.getProcessName().endsWith(NAME)
}
