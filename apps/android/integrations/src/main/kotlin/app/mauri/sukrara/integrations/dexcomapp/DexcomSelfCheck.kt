// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomapp

import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.dexcomapp.DexcomPost
import app.mauri.sukrara.core.model.dexcomapp.DexcomRead
import app.mauri.sukrara.core.model.dexcomapp.DexcomReading
import app.mauri.sukrara.core.model.dexcomapp.DexcomState
import app.mauri.sukrara.integrations.notifications.AppCheckResult
import app.mauri.sukrara.integrations.notifications.AppResources
import app.mauri.sukrara.integrations.notifications.PostViews
import app.mauri.sukrara.integrations.notifications.SelfCheckCase
import app.mauri.sukrara.integrations.notifications.runSelfCheck
import java.text.NumberFormat
import java.util.Locale

/**
 * The on-phone check before Sukrara trusts a version of a Dexcom app (contracts/sources/dexcom-app/apps.json `selfCheck`,
 * docs/56): it is signed by Dexcom, its layouts, words and arrow pictures are there by name and mean one thing each, and its
 * own layout filled the way the app fills it, in every language it has, reads back as it was filled. Needs only the app's installed resources:
 * it never runs. There is no way to read it without them, so there is no reduced pass.
 */
class DexcomSelfCheck(
    private val context: Context,
) {
    /** What one language shows: its texts, and its way to write a number. */
    private data class Texts(
        val mgdl: String,
        val mmol: String,
        val high: List<String>,
        val low: List<String>,
        val whole: String,
        val decimal: String,
    )

    /** A post filled for the check: the glucose's text, the unit's, the arrow showing (its view, its picture). */
    private class Filled(
        val value: String,
        val unit: String,
        val arrow: Pair<String, String>? = null,
    )

    /** Runs the check of [app] (the readers' looper), telling [progress] each case done of the total. */
    fun run(
        app: LoadedDexcom,
        progress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): AppCheckResult {
        val res = AppResources(context, app.pkg)
        val cases = ArrayList<SelfCheckCase>()

        fun case(
            name: String,
            passes: () -> Boolean,
        ) {
            cases += SelfCheckCase(name, passes)
        }
        // first: the listener refuses every post of a package that isn't signed by Dexcom, whatever its resources say
        case("signature") { DexcomApp.trusted(context.packageManager, app.pkg) }
        for (name in app.layout.layouts) case("layout $name") { complete(res, name, app) }
        for (name in with(app.layout.strings) { high + low + empty + mgdl + mmol }) case("text $name") { name !in app.words.missing }
        case("one meaning per word") { app.words.clashes.isEmpty() }
        val pictures =
            app.layout.arrows.values
                .flatMap { it.keys }
        for (name in pictures) case("picture $name") { distinct(name, app) }
        for ((language, t) in languages(res, app)) {
            val units = listOf(Triple(GlucoseUnit.MGDL, t.mgdl, t.whole), Triple(GlucoseUnit.MMOL, t.mmol, t.decimal))
            for ((unit, text, number) in units) {
                for ((trend, arrow) in arrows(app)) {
                    val want = DexcomReading(DexcomState.Value, MGDL, unit, trend)
                    case("$language ${unit.symbol} arrow ${trend ?: "none"}") { read(res, app, Filled(number, text, arrow)) == want }
                }
            }
            for (w in t.high) case("$language high") { read(res, app, Filled(w, t.mgdl)) == HIGH }
            for (w in t.low) case("$language low") { read(res, app, Filled(w, t.mgdl)) == LOW }
        }
        return runSelfCheck(cases, progress = progress)
    }

    /** The layout is there, inflates, and has the reader's views as what they are read as. */
    private fun complete(
        res: AppResources,
        layout: String,
        app: LoadedDexcom,
    ): Boolean {
        val id = res.id(layout, "layout")
        if (id == 0) return false
        val root = PostViews.inflate(context, RemoteViews(app.pkg, id))

        fun view(name: String) = app.ids[name]?.let { root.findViewById<View>(it) }
        val texts = listOf(app.layout.value, app.layout.unit) + app.layout.status
        return texts.all { view(it) is TextView } &&
            app.layout.arrows.keys
                .all { view(it) is ImageView }
    }

    /** An arrow's picture loads, isn't blank, and no other one looks the same. */
    private fun distinct(
        name: String,
        app: LoadedDexcom,
    ): Boolean {
        val mask = app.masks[name] ?: return false
        return mask.any { it } && app.masks.none { (other, m) -> other != name && m.contentEquals(mask) }
    }

    /** The trend's band → the view and picture that show it; no arrow too. */
    private fun arrows(app: LoadedDexcom): List<Pair<Int?, Pair<String, String>?>> =
        buildList {
            add(null to null)
            for ((view, own) in app.layout.arrows) for ((picture, band) in own) add(band to (view to picture))
        }

    /** Every language of the app that shows something of its own, by its tag (many only repeat the default's texts). */
    private fun languages(
        res: AppResources,
        app: LoadedDexcom,
    ): List<Pair<String, Texts>> =
        res.languages
            .mapNotNull { tag ->
                val r = res.localised(tag)

                fun all(names: List<String>) = names.mapNotNull { res.string(r, it) }.distinct()
                val s = app.layout.strings
                val mgdl = all(s.mgdl).firstOrNull() ?: return@mapNotNull null
                val mmol = all(s.mmol).firstOrNull() ?: return@mapNotNull null
                val locale = if (tag.isEmpty()) Locale.ENGLISH else Locale.forLanguageTag(tag)

                fun number(
                    n: Double,
                    decimals: Int,
                ) = NumberFormat
                    .getNumberInstance(locale)
                    .apply {
                        minimumFractionDigits = decimals
                        maximumFractionDigits = decimals
                    }.format(n)
                tag.ifEmpty { "default" } to Texts(mgdl, mmol, all(s.high), all(s.low), number(MGDL.toDouble(), 0), number(MMOL, 1))
            }.distinctBy { it.second }

    /** What the reader says of the app's own layouts filled with [f], the small and the big one. */
    private fun read(
        res: AppResources,
        app: LoadedDexcom,
        f: Filled,
    ): DexcomReading {
        val layouts = app.layout.layouts.map { filled(res, app, it, f) }
        return DexcomRead.decide(DexcomPost(0, layouts.last(), layouts.first()), app.layout, app.words)
    }

    private fun filled(
        res: AppResources,
        app: LoadedDexcom,
        layout: String,
        f: Filled,
    ) = PostViews.inflate(context, RemoteViews(app.pkg, res.id(layout, "layout")).apply { fill(res, app, f) }).let { root ->
        // the app shows the glucose's own groups itself: which ones they are is its business
        for (name in listOfNotNull(app.layout.value, app.layout.unit, f.arrow?.first)) reveal(root, app.ids.getValue(name))
        DexcomExtractor.views(root, app)
    }

    private fun RemoteViews.fill(
        res: AppResources,
        app: LoadedDexcom,
        f: Filled,
    ) {
        setTextViewText(app.ids.getValue(app.layout.value), f.value)
        setTextViewText(app.ids.getValue(app.layout.unit), f.unit)
        for (name in app.layout.status) setViewVisibility(app.ids.getValue(name), View.GONE)
        for (view in app.layout.arrows.keys) setViewVisibility(app.ids.getValue(view), View.GONE)
        f.arrow?.let { (view, picture) -> setImageViewResource(app.ids.getValue(view), res.id(picture, "drawable")) }
    }

    /** Shows [id]'s view and everything it is in, up to [root]. */
    private fun reveal(
        root: View,
        id: Int,
    ) {
        var view: View? = root.findViewById(id)
        while (view != null) {
            view.visibility = View.VISIBLE
            view = if (view === root) null else view.parent as? View
        }
    }

    private companion object {
        /** The glucose filled in: the same one in both units (7.9 mmol/L reads back as 142 mg/dL). */
        const val MGDL = 142
        const val MMOL = 7.9

        val HIGH = DexcomReading(DexcomState.High, GlucoseRange.HI)
        val LOW = DexcomReading(DexcomState.Low, GlucoseRange.LO)
    }
}
