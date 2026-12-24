// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The two places of our own on the car's screen: a piece of the taskbar, and the floating card. Each goes inside the
 * window that Android Auto already has on that display (it gets the touches there, and no second window can cover
 * anything); a display without a window of this process gets a small window of ours. All on the main thread.
 */
class Places(
    private val snap: () -> Snap?,
    private val draw: () -> Draw,
    private val moved: (Float, Float) -> Unit,
    private val say: (String) -> Unit,
) {
    private var bar: Bar? = null
    private var card: Card? = null

    /** Displays that refused our window: not asked again in this drive. */
    private val refused = HashSet<Int>()

    /** The root of our own window: not one of Android Auto's. */
    fun owns(root: View) = card?.window?.window?.decorView === root

    fun fill(
        context: Context,
        setup: Setup,
        displays: List<Display>,
        windows: List<View>,
    ) {
        runCatching { fillBar(setup, displays, windows) }.onFailure { say("taskbar failed: $it") }
        runCatching { fillCard(context, setup, displays, windows) }.onFailure { say("card failed: $it") }
    }

    /** Each on its own: one that fails must not keep the other's old value on the screen. */
    fun redraw() {
        for (view in listOfNotNull(bar?.view, card?.view)) runCatching { view.invalidate() }.onFailure { say("drawing again failed: $it") }
    }

    fun clear() {
        runCatching { bar?.remove() }.onFailure { say("taskbar: taking ours away failed: $it") }
        runCatching { card?.remove() }.onFailure { say("card: taking ours away failed: $it") }
        bar = null
        card = null
        refused.clear()
    }

    /** The main window on a display: a tooltip or a menu can be there too. */
    private fun windowOn(
        d: Display,
        windows: List<View>,
    ) = windows.filter { it.display?.displayId == d.displayId && it.width > 0 && it.height > 0 }.maxByOrNull { it.width * it.height }

    /** Views may only be touched on their window's own thread; from another one a half-added view would stay behind. */
    private fun mine(root: View) = root.handler?.looper?.isCurrentThread == true

    // --- the taskbar ------------------------------------------------------------------------------------------------

    /** Our piece of the bar, and what the bar's own content gave up for it. */
    private class Bar(
        val root: FrameLayout,
        val view: View,
        val other: Boolean,
        val thick: Int,
        val undo: () -> Unit,
    ) {
        fun remove() {
            undo()
            root.removeView(view)
        }
    }

    private fun fillBar(
        setup: Setup,
        displays: List<Display>,
        windows: List<View>,
    ) {
        val d = displays.find { Session.BAR in it.name }
        val root = if (setup.bar && d != null) windowOn(d, windows) else null
        val had = bar
        if (had != null && (root == null || had.root !== root || !had.view.isAttachedToWindow || had.other != setup.barOther || had.thick != min(root.width, root.height))) {
            had.remove()
            bar = null
        }
        if (bar != null || !setup.bar) return
        if (d == null) return say("taskbar: no display called ${Session.BAR}")
        if (root == null) return say("taskbar: no window of this process on it")
        if (root !is FrameLayout) return say("taskbar: its window is a ${root.javaClass.name}: left alone")
        if (!mine(root)) return say("taskbar: its window belongs to another thread: left alone")
        bar = attachBar(root, setup.barOther)
    }

    private fun attachBar(
        root: FrameLayout,
        other: Boolean,
    ): Bar {
        val wide = root.width > root.height
        val thick = min(root.width, root.height)
        // in a bar along the bottom number and arrow side by side, else the arrow below; the time under them in both
        val long = (thick * if (wide) 1.7f else 1.3f).roundToInt()
        val gravity =
            when {
                wide -> if (other) Gravity.LEFT else Gravity.RIGHT
                else -> if (other) Gravity.BOTTOM else Gravity.TOP
            }
        val view = GlucoseView(root.context, snap) { cv, w, h, s, at -> draw().bar(cv, w, h, s, at) }
        // Android Auto's content covers its window's own ground, white by default: ours must too where the content gave way
        @Suppress("DEPRECATION")
        if (root.background?.opacity == PixelFormat.OPAQUE) view.setBackgroundColor(Color.BLACK)
        // Android's own frame around a window's content: narrower, so that nothing of the bar is covered
        val content = root.findViewById<View>(android.R.id.content)
        val was = content?.run { intArrayOf(paddingLeft, paddingTop, paddingRight, paddingBottom) }
        val undo = { if (was != null) content.setPadding(was[0], was[1], was[2], was[3]) }
        try {
            root.addView(view, FrameLayout.LayoutParams(if (wide) long else thick, if (wide) thick else long, gravity))
            if (was != null) {
                content.setPadding(
                    was[0] + if (gravity == Gravity.LEFT) long else 0,
                    was[1] + if (gravity == Gravity.TOP) long else 0,
                    was[2] + if (gravity == Gravity.RIGHT) long else 0,
                    was[3] + if (gravity == Gravity.BOTTOM) long else 0,
                )
            }
        } catch (t: Throwable) {
            // nothing half done may stay: nobody would take it away
            root.removeView(view)
            undo()
            throw t
        }
        say("taskbar: shown, ${if (wide) "wide" else "tall"} bar of $thick px, ${if (was != null) "beside" else "over"} its content")
        return Bar(root, view, other, thick, undo)
    }

    // --- the floating card --------------------------------------------------------------------------------------------

    private class Card(
        val display: Int,
        val root: View?,
        val view: View,
        val window: Presentation?,
        val dp: Int,
        val put: (Float, Float) -> Unit,
    ) {
        var x = -1f
        var y = -1f

        fun remove() {
            runCatching { window?.dismiss() }
            (root as? ViewGroup)?.removeView(view)
        }
    }

    private fun fillCard(
        context: Context,
        setup: Setup,
        displays: List<Display>,
        windows: List<View>,
    ) {
        val d = displays.takeIf { setup.card }?.find { setup.cardDisplay in it.name }
        val root =
            if (d == null || setup.cardWindow) {
                null
            } else {
                (windowOn(d, windows) as? FrameLayout)?.takeIf(::mine)
            }
        val had = card
        if (had != null && (had.display != d?.displayId || had.root !== root || had.dp != setup.cardDp || had.window?.isShowing == false)) {
            had.remove()
            card = null
        }
        if (!setup.card) return
        if (d == null) return say("card: no display called ${setup.cardDisplay}")
        if (card == null) {
            if (d.displayId in refused) return
            card = if (root is FrameLayout) inside(root, d, setup.cardDp) else window(context, d, setup.cardDp)
        }
        // where it was dragged or put on the phone; not on every look, or a drag in progress would jump back
        card?.run {
            if (x != setup.cardX || y != setup.cardY) {
                x = setup.cardX
                y = setup.cardY
                put(x, y)
            }
        }
    }

    private fun view(
        context: Context,
        drag: (MotionEvent) -> Unit,
    ) = Dragged(context, snap, { cv, w, h, s, at -> draw().card(cv, w, h, s, at) }, drag)

    private fun inside(
        root: FrameLayout,
        d: Display,
        dp: Int,
    ): Card {
        val w = min((dp * root.resources.displayMetrics.density).roundToInt(), root.width)
        val h = min((w * SHAPE).roundToInt(), root.height)
        var fromX = 0f
        var fromY = 0f
        lateinit var view: View
        view =
            view(root.context) { e ->
                val roomX = max(1, root.width - w).toFloat()
                val roomY = max(1, root.height - h).toFloat()
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        fromX = e.rawX - view.translationX
                        fromY = e.rawY - view.translationY
                    }

                    MotionEvent.ACTION_MOVE -> {
                        view.translationX = (e.rawX - fromX).coerceIn(0f, roomX)
                        view.translationY = (e.rawY - fromY).coerceIn(0f, roomY)
                    }

                    MotionEvent.ACTION_UP -> moved(view.translationX / roomX, view.translationY / roomY)
                }
            }
        root.addView(view, FrameLayout.LayoutParams(w, h, Gravity.TOP or Gravity.LEFT))
        say("card: shown inside ${d.name}'s window, $w x $h px")
        return Card(d.displayId, root, view, null, dp) { x, y ->
            view.translationX = x * (root.width - w)
            view.translationY = y * (root.height - h)
        }
    }

    /** A window of our own, as small as the card: it takes no focus, and touches beside it go where they went before. */
    private fun window(
        context: Context,
        d: Display,
        dp: Int,
    ): Card? {
        @Suppress("DEPRECATION")
        val m = android.util.DisplayMetrics().also(d::getRealMetrics)
        val w = min((dp * m.density).roundToInt(), m.widthPixels)
        val h = min((w * SHAPE).roundToInt(), m.heightPixels)
        val roomX = max(1, m.widthPixels - w)
        val roomY = max(1, m.heightPixels - h)
        var fromX = 0f
        var fromY = 0f
        lateinit var shown: Presentation

        fun put(
            x: Int,
            y: Int,
        ) = shown.window!!.run {
            attributes =
                attributes.also {
                    it.x = x.coerceIn(0, roomX)
                    it.y = y.coerceIn(0, roomY)
                }
        }
        val card =
            view(context) { e ->
                val at = shown.window!!.attributes
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        fromX = e.rawX - at.x
                        fromY = e.rawY - at.y
                    }

                    MotionEvent.ACTION_MOVE -> put((e.rawX - fromX).roundToInt(), (e.rawY - fromY).roundToInt())
                    MotionEvent.ACTION_UP -> moved(at.x.toFloat() / roomX, at.y.toFloat() / roomY)
                }
            }
        shown =
            object : Presentation(context, d) {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    window!!.run {
                        // Android's own is an opaque sheet
                        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                        clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                        addFlags(
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        )
                        setGravity(Gravity.TOP or Gravity.LEFT)
                        setLayout(w, h)
                    }
                    setContentView(card, ViewGroup.LayoutParams(w, h))
                }
            }
        return try {
            shown.show()
            say("card: shown in its own window on ${d.name}, $w x $h px")
            Card(d.displayId, null, card, shown, dp) { x, y -> put((x * roomX).roundToInt(), (y * roomY).roundToInt()) }
        } catch (t: Throwable) {
            runCatching { shown.dismiss() }
            refused += d.displayId
            say("card: ${d.name} takes no window of ours: $t")
            null
        }
    }

    /** The card, moved by a finger: the one place that takes touches. */
    @SuppressLint("ViewConstructor")
    private class Dragged(
        context: Context,
        snap: () -> Snap?,
        paint: (Canvas, Float, Float, Snap, Long) -> Unit,
        private val drag: (MotionEvent) -> Unit,
    ) : GlucoseView(context, snap, paint) {
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            runCatching { drag(event) }
            return true
        }
    }

    private companion object {
        /** The card's height for its width. */
        const val SHAPE = .6f
    }
}
