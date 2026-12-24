// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews

/** Reading the custom layout of another app's post, as the notification shade would show it (off the main thread). */
object PostViews {
    /** The pictures' size when compared: always this, never the view's (docs/49 rule 4). */
    const val M = 48

    /** A graph's width when only whether it changed matters: its newest dot moves by more than a pixel. */
    private const val W = 384

    /** [rv] as views; throws when it can't be shown (a view it names is gone). */
    fun inflate(
        context: Context,
        rv: RemoteViews,
    ): View = rv.apply(context, FrameLayout(context))

    /** Visible up to [root]: every parent shows too. */
    fun shown(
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

    /** The name of the picture of [masks] that [image] shows, exactly by shape; null = it shows none, or none matches. */
    fun picture(
        image: ImageView,
        masks: Map<String, BooleanArray>,
    ): String? {
        val bits = mask(image.drawable ?: return null)
        return masks.entries.firstOrNull { (_, m) -> m.contentEquals(bits) }?.key
    }

    /** [d] as one number: the same picture gives the same one (small, colours too), another one almost never. */
    fun fingerprint(d: Drawable): Int {
        val bmp = Bitmap.createBitmap(W, M, Bitmap.Config.ARGB_8888)
        val copy = d.constantState?.newDrawable()?.mutate() ?: d
        copy.setBounds(0, 0, W, M)
        copy.draw(Canvas(bmp))
        val px = IntArray(W * M)
        bmp.getPixels(px, 0, W, 0, 0, W, M)
        bmp.recycle()
        return px.contentHashCode()
    }

    /** [d]'s shape at [M] × [M] (alpha > 127), drawn from a copy so the view's own drawable is never drawn first. */
    fun mask(d: Drawable): BooleanArray {
        val bmp = Bitmap.createBitmap(M, M, Bitmap.Config.ARGB_8888)
        val copy = d.constantState?.newDrawable()?.mutate() ?: d
        copy.setBounds(0, 0, M, M)
        copy.draw(Canvas(bmp))
        val px = IntArray(M * M)
        bmp.getPixels(px, 0, M, 0, 0, M, M)
        bmp.recycle()
        return BooleanArray(M * M) { Color.alpha(px[it]) > 127 }
    }
}
