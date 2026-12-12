// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.app.Notification
import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import app.mauri.sukrara.core.model.minimed.MiniMedSnapshot
import app.mauri.sukrara.core.model.minimed.MiniMedView
import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import java.time.Instant

/**
 * One post of MiniMed's notification → [MiniMedSnapshot] (the snapshot notification.json's reader takes): its
 * custom layout inflated ([RemoteViews.apply], off the main thread, on the MiniMed looper), each of MiniMed's views by id
 * with whether it shows up to the layout's root, its text, and for the arrow the name of MiniMed's arrow picture it
 * matches by shape. The arrow is masked before anything draws the inflated view (docs/49 rule 4); nothing here draws it.
 */
object MiniMedExtractor {
    fun snapshot(
        context: Context,
        n: Notification,
        ongoing: Boolean,
        postTime: Instant,
        v: LoadedVocabulary,
    ): MiniMedSnapshot {
        val rv = n.bigContentView ?: n.contentView
        val root = rv?.let { r -> runCatching { r.apply(context, FrameLayout(context)) }.getOrNull() }
        return MiniMedSnapshot(
            ongoing = ongoing,
            channel = n.channelId,
            postTime = postTime,
            title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            views = root?.let { views(it, v) },
        )
    }

    /** MiniMed's views in [root] by name; a view the layout lacks is left out. */
    fun views(
        root: View,
        v: LoadedVocabulary,
    ): Map<String, MiniMedView> =
        MiniMedVocabulary.VIEWS
            .mapNotNull { name ->
                val view = v.id(name).takeIf { it != 0 }?.let { root.findViewById<View>(it) } ?: return@mapNotNull null
                val shown = shown(view, root)
                name to
                    when (view) {
                        is TextView -> MiniMedView(shown, text = view.text?.toString())
                        is ImageView -> MiniMedView(shown, drawable = if (name == "sg_trend") arrow(view, v) else null)
                        else -> MiniMedView(shown)
                    }
            }.toMap()

    /** Visible up to [root]: every parent shows too. */
    private fun shown(
        view: View,
        root: View,
    ): Boolean {
        var x: View? = view
        while (x != null) {
            if (x.visibility != View.VISIBLE) return false
            if (x === root) return true
            x = x.parent as? View
        }
        return true
    }

    /** The name of MiniMed's arrow picture [image] shows, exactly by shape; null = none matches. */
    private fun arrow(
        image: ImageView,
        v: LoadedVocabulary,
    ): String? {
        val d = image.drawable ?: return null
        val bits = MiniMedVocabularyLoader.mask(d)
        return v.masks.entries
            .firstOrNull { (_, m) -> m.contentEquals(bits) }
            ?.key
    }
}
