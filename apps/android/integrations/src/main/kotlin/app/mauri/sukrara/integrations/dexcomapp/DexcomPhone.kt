// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomapp

import android.content.Context
import app.mauri.sukrara.integrations.notifications.AndroidReaderPhone
import app.mauri.sukrara.integrations.notifications.AppCheckResult
import app.mauri.sukrara.integrations.notifications.ListenerAccess
import app.mauri.sukrara.integrations.notifications.ReaderPhone

/** What the phone tells the Dexcom app source (Android's; a fake in tests). */
interface DexcomPhone : ReaderPhone {
    /** Every Dexcom app Sukrara reads that is on this phone (`DexcomApps`), in the table's order. */
    fun apps(): List<String>

    /** [pkg]'s name as people see it (*Dexcom G7*). */
    fun name(pkg: String): String

    /** [pkg]'s words and pictures at [versionCode] (on [worker]), null when they can't be read. */
    fun load(
        pkg: String,
        versionCode: Long,
    ): LoadedDexcom?

    /** The self-check of [app] (on [worker]). */
    fun check(
        app: LoadedDexcom,
        progress: (Int, Int) -> Unit,
    ): AppCheckResult
}

/** [DexcomPhone] on Android: the installed Dexcom apps' own resources. */
class AndroidDexcomPhone(
    context: Context,
    access: ListenerAccess = ListenerAccess(context),
) : AndroidReaderPhone(context, DexcomApp, access),
    DexcomPhone {
    private val selfCheck = DexcomSelfCheck(context)

    override fun apps(): List<String> = DexcomApp.allInstalled(context.packageManager)

    override fun name(pkg: String): String = DexcomApp.name(pkg)

    override fun load(
        pkg: String,
        versionCode: Long,
    ): LoadedDexcom? {
        val layout = DexcomApp.layout(pkg) ?: return null
        return runCatching { DexcomLoader.load(context, pkg, versionCode, layout) }.getOrNull()
    }

    override fun check(
        app: LoadedDexcom,
        progress: (Int, Int) -> Unit,
    ): AppCheckResult = selfCheck.run(app, progress)
}
