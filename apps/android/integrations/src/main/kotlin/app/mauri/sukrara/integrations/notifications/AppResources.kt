// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

/**
 * The resources of an installed app, by name, in every language it carries (`createPackageContext`: the app never runs). A
 * reader compares with the words and pictures the app itself has, so nothing here is a table of another app's texts. Throws
 * when [pkg] isn't here.
 */
class AppResources(
    context: Context,
    val pkg: String,
) {
    private val pctx = context.createPackageContext(pkg, 0)

    val res: Resources = pctx.resources

    /** The languages it is translated to (BCP 47 tags), "" = its default resources, first. */
    val languages: List<String> =
        listOf("") +
            pctx.assets.locales
                .filter { it.isNotEmpty() }
                .distinct()

    /** The id of [name] (`string`, `layout`, `drawable`, `id`), 0 = the app has none. */
    fun id(
        name: String,
        type: String,
    ): Int = res.getIdentifier(name, type, pkg)

    /** Its resources in the language [tag] ("" = its default). */
    fun localised(tag: String): Resources {
        val conf = Configuration(res.configuration)
        conf.setLocale(if (tag.isEmpty()) Locale.ROOT else Locale.forLanguageTag(tag))
        return pctx.createConfigurationContext(conf).resources
    }

    /** The text of [name] in [localised] resources, null when the app has none. */
    fun string(
        localised: Resources,
        name: String,
    ): String? = id(name, "string").takeIf { it != 0 }?.let { runCatching { localised.getString(it) }.getOrNull() }
}

/** The newest thing loaded from an app, kept for one package at one version: an update loads it again. */
class PerVersion<T : Any> {
    private class Kept<T>(
        val pkg: String,
        val versionCode: Long,
        val value: T,
    )

    @Volatile private var kept: Kept<T>? = null

    /** What was loaded for [pkg] at [versionCode], else [load]'s (kept unless it throws). */
    fun get(
        pkg: String,
        versionCode: Long,
        load: () -> T,
    ): T {
        kept?.takeIf { it.pkg == pkg && it.versionCode == versionCode }?.let { return it.value }
        return load().also { kept = Kept(pkg, versionCode, it) }
    }

    /** The app was installed again, maybe at the same version: what points into its old files is loaded again. */
    fun forget() {
        kept = null
    }
}
