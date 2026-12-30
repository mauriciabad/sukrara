// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.app.Presentation
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.Gravity
import android.view.Surface
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Sukrara's widget on the car's [surface]: a display of our own on it (private, so Android never blanks it, also with the phone's screen
 * off: VirtualDisplayAdapter), a window on that, and the widget's view in the window.
 *
 * Its density makes every pane about [WIDE_DP] wide: the size at which *Glucose and graph* has its large value, the arrow, the rings and
 * the graph, whatever pixels the car has. So a wide pane has larger digits, not more of them.
 */
class OnSurface(
    context: Context,
    surface: Surface,
    private val width: Int,
    private val height: Int,
) : OnCar {
    private val display: VirtualDisplay =
        context.getSystemService(DisplayManager::class.java).createVirtualDisplay(
            "Sukrara",
            width,
            height,
            dpi(width),
            surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
        )
    private val window = Presentation(context, display.display)
    private val root = FrameLayout(window.context)
    private var dark: Boolean? = null

    init {
        window.setContentView(root)
        window.show()
    }

    override fun show(
        dark: Boolean,
        area: Rect?,
    ) {
        if (dark != this.dark) fill(dark)
        val bounds = Rect(0, 0, width, height)
        val a = area?.takeIf { !it.isEmpty && bounds.contains(it) } ?: bounds
        root.setPadding(a.left, a.top, bounds.right - a.right, bounds.bottom - a.bottom)
    }

    private fun fill(dark: Boolean) {
        this.dark = dark
        root.removeAllViews()
        root.setBackgroundColor(if (dark) Color.BLACK else Color.WHITE)
        // the car's day or night, not the phone's: Sukrara sends a picture for each, and the view's context picks
        val themed =
            window.context.createConfigurationContext(
                Configuration(window.context.resources.configuration).apply {
                    uiMode =
                        uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or
                        if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                },
            )
        val widget = SukraraWidget.view(themed)
        if (widget != null) {
            root.addView(widget, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            root.addView(notice(dark, "").also(widget::noticeIn), FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        } else {
            val says =
                if (SukraraWidget.provider(themed) ==
                    null
                ) {
                    "Sukrara isn't on this phone"
                } else {
                    "Open Sukrara car lab on the phone once, to allow Sukrara's widget here"
                }
            root.addView(notice(dark, says), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
    }

    private fun notice(
        dark: Boolean,
        says: String,
    ) = TextView(root.context).apply {
        text = says
        textSize = 18f
        gravity = Gravity.CENTER
        setTextColor(if (dark) Color.WHITE else Color.BLACK)
        setPadding(24, 24, 24, 24)
    }

    override fun close() {
        root.removeAllViews()
        window.dismiss()
        display.release()
        SukraraWidget.rest()
    }

    companion object {
        const val WIDE_DP = 400

        fun dpi(width: Int) = (width * 160 / WIDE_DP).coerceIn(120, 640)
    }
}
