// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.content.Context
import android.content.res.Resources
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/** [MiniMedPhone] on Android: the package manager, Sukrara's notification access, MiniMed's looper. */
class AndroidMiniMedPhone(
    private val context: Context,
    val access: ListenerAccess = ListenerAccess(context),
    val devWatch: DevOptionsWatch = DevOptionsWatch(context),
) : MiniMedPhone {
    private val loader = MiniMedVocabularyLoader(context)
    private val selfCheck = MiniMedSelfCheck(context)

    override fun installed(): String? = MiniMedApp.installed(context.packageManager)

    override fun versionCode(pkg: String): Long? = MiniMedApp.versionCode(context.packageManager, pkg)

    override fun versionName(pkg: String): String? = MiniMedApp.versionName(context.packageManager, pkg)

    override fun accessGranted(): Boolean = access.granted()

    override fun restriction(): AccessRestriction = access.restriction()

    override fun vocabulary(
        pkg: String,
        versionCode: Long,
    ): LoadedVocabulary? = runCatching { loader.load(pkg, versionCode) }.getOrNull()

    override fun check(
        v: LoadedVocabulary,
        progress: (Int, Int) -> Unit,
    ): MiniMedCheckResult = selfCheck.run(v, progress)

    override fun devOptionsOn(): Boolean = devWatch.on()

    // the system's, not Sukrara's own language (MiniMed follows the phone)
    override fun languages(): List<Locale> =
        Resources
            .getSystem()
            .configuration.locales
            .let { l -> List(l.size()) { l[it] } }

    override val devOptions: Flow<Boolean> = devWatch.flow

    override val connected: StateFlow<Boolean> = MiniMedFeed.connected

    override val worker: CoroutineDispatcher get() = MiniMedFeed.dispatcher

    override fun rebind() = access.rebind()

    override fun toggle() = access.toggle()
}
