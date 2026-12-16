// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.app.Notification
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import app.mauri.sukrara.core.model.minimed.MiniMedAlerts
import app.mauri.sukrara.core.model.minimed.MiniMedPicture
import app.mauri.sukrara.core.model.minimed.MiniMedSnapshot
import app.mauri.sukrara.core.model.minimed.MiniMedView
import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import java.time.Instant

/**
 * One post of MiniMed's notification → [MiniMedSnapshot] (the snapshot notification.json's reader takes): its
 * custom layout inflated ([RemoteViews.apply], off the main thread, on the MiniMed looper), each of MiniMed's views by id
 * with whether it shows up to the layout's root, its text, and for the arrow the name of MiniMed's arrow picture it
 * matches by shape. The arrow is masked before anything draws the inflated view (docs/49 rule 4); nothing here draws it.
 * Alerting posts (#288) are read the same way, by the alert layout's view ids ([MiniMedAlerts.VIEWS]); every text a post
 * shows is kept by MiniMed's id name ([MiniMedSnapshot.texts]) for the diagnostic line of a post Sukrara doesn't know.
 */
object MiniMedExtractor {
    fun snapshot(
        context: Context,
        n: Notification,
        ongoing: Boolean,
        postTime: Instant,
        v: LoadedVocabulary,
        names: Resources? = null,
    ): MiniMedSnapshot {
        val rv = n.bigContentView ?: n.contentView
        val root = rv?.let { r -> runCatching { r.apply(context, FrameLayout(context)) }.getOrNull() }
        val big = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        return MiniMedSnapshot(
            ongoing = ongoing,
            channel = n.channelId,
            postTime = postTime,
            title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            views = root?.let { views(it, v) },
            // after the views: the arrow is masked by then, and a picture is drawn from a copy
            pictures = root?.let { pictures(it, v) }.orEmpty(),
            texts = (root?.let { texts(it, names) }.orEmpty()) + listOfNotNull(big?.let { "android.bigText" to it }),
        )
    }

    /** MiniMed's views in [root] by name (the status layout's and the alert layout's); a view the layout lacks is left out. */
    fun views(
        root: View,
        v: LoadedVocabulary,
    ): Map<String, MiniMedView> =
        (MiniMedVocabulary.VIEWS + MiniMedAlerts.VIEWS)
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

    /** The pictures of the pump's state [root] shows ([MiniMedPicture.VIEWS]), as facts. */
    fun pictures(
        root: View,
        v: LoadedVocabulary,
    ): Map<String, MiniMedPicture> =
        MiniMedPicture.VIEWS
            .mapNotNull { name ->
                val image = v.id(name).takeIf { it != 0 }?.let { root.findViewById<View>(it) } as? ImageView ?: return@mapNotNull null
                if (!shown(image, root)) return@mapNotNull null
                runCatching { picture(image) }.getOrNull()?.let { name to it }
            }.toMap()

    private fun picture(image: ImageView): MiniMedPicture? {
        val d = image.drawable ?: return null
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: return null
        val h = d.intrinsicHeight.takeIf { it > 0 } ?: return null
        val scale = minOf(1f, PICTURE_MAX / maxOf(w, h))
        val sw = maxOf(1, (w * scale).toInt())
        val sh = maxOf(1, (h * scale).toInt())
        val bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val copy = d.constantState?.newDrawable()?.mutate() ?: return null
        copy.setBounds(0, 0, sw, sh)
        copy.draw(Canvas(bmp))
        val px = IntArray(sw * sh)
        bmp.getPixels(px, 0, sw, 0, 0, sw, sh)
        bmp.recycle()
        return MiniMedPicture.of(px, sw, sh)
    }

    /** A picture is read at its own size, up to this (px). */
    private const val PICTURE_MAX = 128f

    /** Every non-blank text view's text in [root] by its id's name in MiniMed's [names] (else its id), for the diagnostic line. */
    private fun texts(
        root: View,
        names: Resources?,
    ): Map<String, String> {
        val out = LinkedHashMap<String, String>()

        fun walk(view: View) {
            if (view is TextView) {
                val text = view.text?.toString()
                if (!text.isNullOrBlank()) {
                    val id = view.id
                    val name =
                        if (id ==
                            View.NO_ID
                        ) {
                            "?"
                        } else {
                            names?.let { r -> runCatching { r.getResourceEntryName(id) }.getOrNull() }
                                ?: "0x%x".format(id)
                        }
                    out[if (name in out) "$name#${out.size}" else name] = text
                }
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(root)
        return out
    }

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
