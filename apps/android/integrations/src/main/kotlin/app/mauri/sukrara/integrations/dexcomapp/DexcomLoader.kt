// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomapp

import android.content.Context
import app.mauri.sukrara.core.model.dexcomapp.DexcomLayout
import app.mauri.sukrara.core.model.dexcomapp.DexcomWords
import app.mauri.sukrara.integrations.notifications.AppResources
import app.mauri.sukrara.integrations.notifications.PerVersion
import app.mauri.sukrara.integrations.notifications.PostViews

/**
 * What the reader compares a Dexcom app's posts with, as the installed app itself has it: its [layout]'s view ids ([ids],
 * a name it lacks is left out), its [words] in every language, its arrow pictures' shapes ([masks]) and its own name for
 * the notification with the glucose ([settingName], in the language the app shows; null = it has none).
 */
class LoadedDexcom(
    val pkg: String,
    val versionCode: Long,
    val layout: DexcomLayout,
    val ids: Map<String, Int>,
    val words: DexcomWords,
    val masks: Map<String, BooleanArray>,
    val settingName: String? = null,
    /** The id of the graph's picture, 0 = the app has none ([DexcomLayout.GRAPH]). */
    val graph: Int = 0,
)

/**
 * Loads [LoadedDexcom] from the installed app ([AppResources]: the Dexcom app never runs), kept in memory per version: an
 * update loads it again. Nothing here is a table of Dexcom's texts or pictures, only which resource is what.
 */
object DexcomLoader {
    private val memory = PerVersion<LoadedDexcom>()

    /** [pkg] at [versionCode]; throws when its resources can't be read. */
    fun load(
        context: Context,
        pkg: String,
        versionCode: Long,
        layout: DexcomLayout,
    ): LoadedDexcom {
        val kept = memory.get(pkg, versionCode) { fresh(AppResources(context, pkg), versionCode, layout) }
        // the debug stand-in changes its layout without a new version
        return if (kept.layout == layout) kept else fresh(AppResources(context, pkg), versionCode, layout)
    }

    private fun fresh(
        app: AppResources,
        versionCode: Long,
        layout: DexcomLayout,
    ): LoadedDexcom {
        val languages =
            app.languages.map { tag ->
                val res = app.localised(tag)
                layout.strings.all
                    .mapNotNull { name -> app.string(res, name)?.let { name to it } }
                    .toMap()
            }
        val masks = HashMap<String, BooleanArray>()
        for (name in layout.arrows.values.flatMap { it.keys }) {
            val id = app.id(name, "drawable")
            if (id != 0) runCatching { masks[name] = PostViews.mask(app.res.getDrawable(id, null)) }
        }
        return LoadedDexcom(
            pkg = app.pkg,
            versionCode = versionCode,
            layout = layout,
            ids = layout.views.associateWith { app.id(it, "id") }.filterValues { it != 0 },
            words = DexcomWords.of(layout.strings, languages),
            masks = masks,
            settingName = app.string(app.res, layout.strings.settingName)?.takeIf { it.isNotBlank() },
            graph = app.id(DexcomLayout.GRAPH, "id"),
        )
    }

    /** The app was installed again, maybe at the same version: what is loaded points into its old files. */
    fun forget() = memory.forget()
}
