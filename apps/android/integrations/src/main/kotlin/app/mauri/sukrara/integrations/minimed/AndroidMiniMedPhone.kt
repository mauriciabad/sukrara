// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.content.Context
import android.content.res.Resources
import app.mauri.sukrara.integrations.notifications.AndroidReaderPhone
import app.mauri.sukrara.integrations.notifications.AppCheckResult
import app.mauri.sukrara.integrations.notifications.ListenerAccess
import kotlinx.coroutines.flow.Flow
import java.util.Locale

/** [MiniMedPhone] on Android: MiniMed's words, its self-check and Developer options, besides what every reader asks. */
class AndroidMiniMedPhone(
    context: Context,
    access: ListenerAccess = ListenerAccess(context),
    val devWatch: DevOptionsWatch = DevOptionsWatch(context),
) : AndroidReaderPhone(context, MiniMedApp, access),
    MiniMedPhone {
    private val selfCheck = MiniMedSelfCheck(context)

    override fun vocabulary(
        pkg: String,
        versionCode: Long,
    ): LoadedVocabulary? = runCatching { MiniMedVocabularyLoader.load(context, pkg, versionCode) }.getOrNull()

    override fun check(
        v: LoadedVocabulary,
        progress: (Int, Int) -> Unit,
    ): AppCheckResult = selfCheck.run(v, progress)

    override fun devOptionsOn(): Boolean = devWatch.on()

    // the system's, not Sukrara's own language (MiniMed follows the phone)
    override fun languages(): List<Locale> =
        Resources
            .getSystem()
            .configuration.locales
            .let { l -> List(l.size()) { l[it] } }

    override val devOptions: Flow<Boolean> = devWatch.flow
}
