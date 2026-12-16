// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.content.Context
import android.content.Intent
import android.provider.Settings
import app.mauri.sukrara.designsystem.openPage

/** Android's settings screen [action] (Bluetooth, date & time), or the phone's Settings on a phone without it. */
internal fun openSystemScreen(
    context: Context,
    action: String,
) = open(context, Intent(action), Intent(Settings.ACTION_SETTINGS))

/** [openPage], inside this app when an intent names an action of ours. */
internal fun open(
    context: Context,
    vararg intents: Intent,
) {
    for (intent in intents) if (intent.action?.startsWith("app.mauri.sukrara.") == true) intent.setPackage(context.packageName)
    context.openPage(*intents)
}
