// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.omnipod

import android.content.Context
import app.mauri.sukrara.core.model.omnipod.Omnipod5Read
import app.mauri.sukrara.core.model.omnipod.Omnipod5Words
import app.mauri.sukrara.integrations.notifications.AppResources
import app.mauri.sukrara.integrations.notifications.PerVersion

/**
 * Omnipod 5's words as the installed app carries them (#292): every resource [Omnipod5Read.ALL] names, by name, in its
 * default resources and in every language it carries ([AppResources]: Omnipod 5 never runs), through
 * [Omnipod5Read.words]. Kept in memory per package and version code: an update loads them again. Nothing here is a
 * table of Omnipod's texts.
 */
object Omnipod5Loader {
    private val memory = PerVersion<Omnipod5Words>()

    /** [pkg]'s words at [versionCode]; null when its resources can't be read. */
    fun load(
        context: Context,
        pkg: String,
        versionCode: Long,
    ): Omnipod5Words? = runCatching { memory.get(pkg, versionCode) { fresh(AppResources(context, pkg)) } }.getOrNull()

    private fun fresh(app: AppResources): Omnipod5Words {
        val names = Omnipod5Read.ALL.filter { app.id(it, "string") != 0 }
        return Omnipod5Read.words(
            app.languages.map { tag ->
                val lr = app.localised(tag)
                names.mapNotNull { name -> app.string(lr, name)?.let { name to it } }.toMap()
            },
        )
    }
}
