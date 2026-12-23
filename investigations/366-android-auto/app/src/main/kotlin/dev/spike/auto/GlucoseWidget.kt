// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Experiment 6: the card as a home screen widget. Google announced phone widgets for Android Auto (May 2026), not out
 * yet: this is ready for the bench if its Android Auto has them. It follows the readings while the lab runs.
 */
class GlucoseWidget : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
    ) = ids.forEach { draw(context, manager, it) }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        options: Bundle,
    ) = draw(context, manager, id)

    companion object {
        fun refresh(context: Context) {
            val m = AppWidgetManager.getInstance(context) ?: return
            m.getAppWidgetIds(ComponentName(context, GlucoseWidget::class.java)).forEach { draw(context, m, it) }
        }

        private fun draw(
            context: Context,
            m: AppWidgetManager,
            id: Int,
        ) {
            val o = m.getAppWidgetOptions(id)
            val sizes =
                o
                    .getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                    ?.distinct()
                    ?.take(3)
                    ?.takeIf { it.isNotEmpty() } ?: listOf(SizeF(280f, 140f))
            m.updateAppWidget(id, RemoteViews(sizes.associateWith { views(context, it) }))
        }

        private fun views(
            context: Context,
            size: SizeF,
        ): RemoteViews {
            val dp = context.resources.displayMetrics.density
            // the pictures of all sizes together have to stay under a screen and a half
            val k = min(dp, 800f / maxOf(size.width, size.height))
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val w = (size.width * k).roundToInt().coerceAtLeast(1)
            val h = (size.height * k).roundToInt().coerceAtLeast(1)
            return RemoteViews(context.packageName, R.layout.widget).apply {
                setImageViewBitmap(R.id.card, Draw(context).cardBitmap(w, h, Hub.snap, Draw.Look(night), corner = 24 * k))
                setContentDescription(R.id.card, Hub.snap.line)
                setOnClickPendingIntent(
                    R.id.card,
                    PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
                )
            }
        }
    }
}
