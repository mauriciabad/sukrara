// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.RectF
import app.mauri.sukrara.core.model.LockLook

/** As beside Android's system colours (SystemColors.kt). */
internal fun Path.ink(): RectF = RectF().also { computeBounds(it) }

/** Android's lock-screen widget picture (frosted glass): only its settings page's example asks for it. */
object LockWidgetArt {
    fun image(w: Int, h: Int, d: Float, hole: LockHole, m: CardModel, c: CardStyle, l: LockLook, dark: Boolean, s: CardSurface): Bitmap = error("Android only")
}

/** Android's notification card (its buttons' and shade's colours): only its settings page's example asks for it. */
class NotificationPicture

object NotificationCard {
    fun picture(c: android.content.Context, m: CardModel, g: GraphConfig, a: Boolean, b: Boolean, w: Float) = NotificationPicture()
}
