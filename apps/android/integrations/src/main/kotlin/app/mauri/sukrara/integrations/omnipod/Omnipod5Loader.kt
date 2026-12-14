// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.omnipod

import android.content.Context
import android.content.res.Configuration
import app.mauri.sukrara.core.model.omnipod.Omnipod5Read
import app.mauri.sukrara.core.model.omnipod.Omnipod5Words
import java.util.Locale

/**
 * Omnipod 5's words as the installed app carries them (#292): every resource [Omnipod5Read.ALL] names, by name, in its
 * default resources and in every language it carries (`createPackageContext`: Omnipod 5 never runs), through
 * [Omnipod5Read.words]. Kept in memory per package and version code: an update loads them again. Nothing here is a
 * table of Omnipod's texts.
 */
class Omnipod5Loader(
    private val context: Context,
) {
    @Volatile private var memory: Triple<String, Long, Omnipod5Words>? = null

    /** [pkg]'s words at [versionCode]; null when its resources can't be read. */
    fun load(
        pkg: String,
        versionCode: Long,
    ): Omnipod5Words? {
        memory?.takeIf { it.first == pkg && it.second == versionCode }?.let { return it.third }
        val w = runCatching { fresh(pkg) }.getOrNull() ?: return null
        memory = Triple(pkg, versionCode, w)
        return w
    }

    private fun fresh(pkg: String): Omnipod5Words {
        val pctx = context.createPackageContext(pkg, 0)
        val res = pctx.resources
        val ids = Omnipod5Read.ALL.associateWith { res.getIdentifier(it, "string", pkg) }.filterValues { it != 0 }
        val languages = ArrayList<Map<String, String>>()
        val tags =
            listOf("") +
                pctx.assets.locales
                    .filter { it.isNotEmpty() }
                    .distinct()
        for (tag in tags) {
            val conf = Configuration(res.configuration)
            conf.setLocale(if (tag.isEmpty()) Locale.ROOT else Locale.forLanguageTag(tag))
            val lr = pctx.createConfigurationContext(conf).resources
            languages += ids.mapNotNull { (name, id) -> runCatching { lr.getString(id) }.getOrNull()?.let { name to it } }.toMap()
        }
        return Omnipod5Read.words(languages)
    }
}
