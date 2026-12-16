// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.source

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowDrawable
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.io.File

/**
 * App icons in a review gallery are round, as on a phone: Robolectric's mask is a square, read again by every icon, so it is
 * replaced when the icon gets its bounds. Never in a golden.
 */
@Implements(AdaptiveIconDrawable::class)
class RoundIcons : ShadowDrawable() {
    @RealObject private lateinit var icon: AdaptiveIconDrawable

    @Implementation
    protected fun onBoundsChange(bounds: Rect) {
        // the mask's box is 100 x 100. Only here, where nothing keeps it: CategoryIcon caches its shape for every test after
        val circle = Path().apply { addCircle(50f, 50f, 50f, Path.Direction.CW) }
        ReflectionHelpers.setStaticField(AdaptiveIconDrawable::class.java, "sMask", circle)
        Shadow.directlyOn<Unit, AdaptiveIconDrawable>(
            icon,
            AdaptiveIconDrawable::class.java,
            "onBoundsChange",
            ClassParameter.from(Rect::class.java, bounds),
        )
    }
}

/** Sukrara's own icon in place of the test app's robot. */
internal fun ownIcon() {
    val app = RuntimeEnvironment.getApplication()
    val art = BitmapFactory.decodeFile(File("../../../../assets/brand/sukrara/android/play-store-512.png").path)
    val round = Bitmap.createBitmap(art.width, art.height, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    Canvas(round).drawCircle(art.width / 2f, art.height / 2f, art.width / 2f, paint)
    app.applicationInfo.icon = OWN_ICON
    shadowOf(app.packageManager).addDrawableResolution(app.packageName, OWN_ICON, BitmapDrawable(app.resources, round))
}

/** No resource of the module's: the app's icon lives in :app. */
private const val OWN_ICON = 0x7fffffff
