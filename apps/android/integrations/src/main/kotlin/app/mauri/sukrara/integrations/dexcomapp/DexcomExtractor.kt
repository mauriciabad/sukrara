// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomapp

import android.app.Notification
import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import app.mauri.sukrara.core.model.dexcomapp.DexcomPost
import app.mauri.sukrara.core.model.dexcomapp.DexcomView
import app.mauri.sukrara.integrations.notifications.PostViews

/**
 * One post of a Dexcom app → [DexcomPost], what `DexcomRead` decides on: its small and its big layout inflated each on its
 * own (off the main thread, on the readers' looper) and each view the reader knows by id: whether it shows up to the root,
 * its text, or which of the app's pictures it has. The pictures are compared before anything draws the views. Nothing else
 * of the post is read: a hidden view's text or picture is an old one, a description says *falling* whatever the arrow.
 */
object DexcomExtractor {
    fun post(
        context: Context,
        n: Notification,
        ongoing: Boolean,
        postTime: Long,
        app: LoadedDexcom,
    ): DexcomPost {
        val small = inflate(context, n.contentView)
        val big = inflate(context, n.bigContentView)
        return DexcomPost(
            postTime = postTime,
            // each on its own: one that can't be read says nothing of the other
            collapsed = small?.let { read(it, app) },
            expanded = big?.let { read(it, app) },
            ongoing = ongoing,
            channel = n.channelId,
            titled = !n.extras.getCharSequence(Notification.EXTRA_TITLE).isNullOrBlank(),
            // after the views are read: this draws the picture
            graph = listOfNotNull(big, small).firstNotNullOfOrNull { graph(it, app) },
        )
    }

    private fun inflate(
        context: Context,
        rv: RemoteViews?,
    ): View? = rv?.let { runCatching { PostViews.inflate(context, it) }.getOrNull() }

    private fun read(
        root: View,
        app: LoadedDexcom,
    ): Map<String, DexcomView>? = runCatching { views(root, app) }.getOrNull()

    /** The graph's picture as one number: only whether it changed is ever used. */
    private fun graph(
        root: View,
        app: LoadedDexcom,
    ): Int? {
        if (app.graph == 0) return null
        val image = root.findViewById<View>(app.graph) as? ImageView ?: return null
        return image.drawable?.let { d -> runCatching { PostViews.fingerprint(d) }.getOrNull() }
    }

    /** The views the reader knows in [root], by the app's names; one it doesn't have is left out. */
    fun views(
        root: View,
        app: LoadedDexcom,
    ): Map<String, DexcomView> =
        app.ids
            .mapNotNull { (name, id) ->
                val view = root.findViewById<View>(id) ?: return@mapNotNull null
                val shown = PostViews.shown(view, root)
                val pictures = app.layout.arrows[name]
                name to
                    when {
                        view is TextView -> DexcomView(shown, text = view.text?.toString())
                        view is ImageView && pictures != null -> DexcomView(shown, drawable = picture(view, pictures.keys, app))
                        else -> DexcomView(shown)
                    }
            }.toMap()

    /** Which of the view's [own] pictures it has; null = none at all, [DexcomView.OTHER] = another one. */
    private fun picture(
        image: ImageView,
        own: Set<String>,
        app: LoadedDexcom,
    ): String? {
        if (image.drawable == null) return null
        return PostViews.picture(image, app.masks.filterKeys { it in own }) ?: DexcomView.OTHER
    }
}
