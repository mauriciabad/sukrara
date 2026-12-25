// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import android.widget.TextView

const val SUKRARA = "app.mauri.sukrara"

/**
 * Sukrara's *Glucose and graph*, one placement of it that belongs to this app. The picture, its settings and its ageing are Sukrara's: with
 * a car connected it draws each reading at once, also with the phone's screen off, and strikes an old one through (docs/12, "In a car").
 */
object SukraraWidget {
    private const val HOST = 366
    private const val KEY = "widget"

    private var host: AppWidgetHost? = null

    private fun kept(context: Context) = context.applicationContext.getSharedPreferences("car", Context.MODE_PRIVATE)

    private fun manager(context: Context) = AppWidgetManager.getInstance(context.applicationContext)

    private fun host(context: Context) =
        host ?: object : AppWidgetHost(context.applicationContext, HOST) {
            override fun onCreateView(
                context: Context,
                appWidgetId: Int,
                appWidget: AppWidgetProviderInfo?,
            ): AppWidgetHostView = WidgetView(context)
        }.also { host = it }

    fun provider(context: Context): AppWidgetProviderInfo? =
        manager(context)
            .installedProviders
            .find { it.provider.packageName == SUKRARA && it.provider.className.endsWith(".CombinedWidgetReceiver") }

    /** The placement, once the person has allowed it; null before, and after Sukrara was removed. */
    fun id(context: Context): Int? =
        kept(context).getInt(KEY, AppWidgetManager.INVALID_APPWIDGET_ID).takeIf {
            it != AppWidgetManager.INVALID_APPWIDGET_ID && manager(context).getAppWidgetInfo(it) != null
        }

    /** Places it. Not null: Android's own question to the person, for a result ([answered]). */
    fun place(context: Context): Intent? {
        if (id(context) != null) return null
        val which = provider(context) ?: return null
        val id = host(context).allocateAppWidgetId()
        if (manager(context).bindAppWidgetIdIfAllowed(id, which.provider)) {
            keep(context, id)
            return null
        }
        return Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, which.provider)
    }

    fun answered(
        context: Context,
        asked: Intent,
        yes: Boolean,
    ) {
        val id = asked.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (yes) keep(context, id) else host(context).deleteAppWidgetId(id)
    }

    private fun keep(
        context: Context,
        id: Int,
    ) = kept(context).edit().putInt(KEY, id).apply()

    /** Its view, which follows Sukrara until [rest]; null: not placed yet. */
    fun view(context: Context): WidgetView? {
        val id = id(context) ?: return null
        val host = host(context)
        host.startListening()
        return host.createView(context, id, manager(context).getAppWidgetInfo(id)) as WidgetView
    }

    fun rest() {
        host?.stopListening()
    }
}

/**
 * The widget, with a watch on it. In a car Sukrara draws it at each reading and at each step of an old one's age, so [SILENT_MS] without
 * a new picture means that Sukrara itself stands still, and then nobody strikes the old value through. So it fades, and says why.
 */
class WidgetView(
    context: Context,
) : AppWidgetHostView(context) {
    private var notice: TextView? = null
    private var drawnAt = SystemClock.elapsedRealtime()
    private val silent = Runnable(::fade)

    fun noticeIn(view: TextView) {
        notice = view
        view.visibility = View.GONE
    }

    override fun updateAppWidget(remoteViews: RemoteViews?) {
        super.updateAppWidget(remoteViews)
        drawnAt = SystemClock.elapsedRealtime()
        alpha = 1f
        notice?.visibility = View.GONE
        fadeIn(SILENT_MS)
    }

    private fun fadeIn(ms: Long) {
        // null while the parent's constructor runs
        @Suppress("UNNECESSARY_SAFE_CALL", "SENSELESS_COMPARISON")
        if (silent == null) return
        removeCallbacks(silent)
        postDelayed(silent, ms)
    }

    private fun fade() {
        val left = drawnAt + SILENT_MS - SystemClock.elapsedRealtime()
        if (left > 0) return fadeIn(left)
        alpha = FADED
        notice?.run {
            text = "Nothing new from Sukrara for over ${SILENT_MS / 60_000} minutes. Look at the phone"
            visibility = View.VISIBLE
        }
    }

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        val density = resources.displayMetrics.density
        // Sukrara draws it anew for this size
        if (w > 0 && h > 0) post { updateAppWidgetSize(Bundle(), listOf(SizeF(w / density, h / density))) }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(silent)
        super.onDetachedFromWindow()
    }

    companion object {
        /** A sensor's slowest beat is 5 minutes. */
        const val SILENT_MS = 6 * 60_000L
        const val FADED = 0.3f
    }
}
