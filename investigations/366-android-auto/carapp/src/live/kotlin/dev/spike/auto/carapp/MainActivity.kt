// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import app.mauri.sukrara.graph.A11y
import app.mauri.sukrara.graph.CardModel
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.Freshness
import dev.spike.auto.carapp.LiveFeed.Mode
import kotlin.math.roundToInt

/** A local preview first. Car visibility is a separate choice, never inherited from the lab. */
class MainActivity : Activity() {
    private val dark get() = resources.configuration.isNightModeActive
    private val ink get() = if (dark) Color.WHITE else 0xff17201c.toInt()
    private val secondary get() = if (dark) 0xffc1c9c4.toInt() else 0xff4a5851.toInt()
    private val green get() = if (dark) 0xff54dc92.toInt() else 0xff006538.toInt()
    private val paper get() = if (dark) 0xff1c1c1e.toInt() else Color.WHITE
    private lateinit var page: LinearLayout
    private lateinit var pictures: Pictures
    private lateinit var preview: ImageView
    private lateinit var status: TextView
    private lateinit var setup: LinearLayout
    private lateinit var instructions: TextView
    private lateinit var connect: Button
    private lateinit var retry: Button
    private lateinit var share: Switch
    private lateinit var shareHint: TextView
    private lateinit var layouts: RadioGroup
    private lateinit var disconnect: Button
    private lateinit var serverHint: TextView
    private val update = Runnable(::show)
    private val changed: () -> Unit = ::show

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun shape(ground: Int) =
        GradientDrawable().apply {
            setColor(ground)
            cornerRadius = dp(18).toFloat()
        }

    private fun <T : View> LinearLayout.row(item: T, top: Int = 0): T {
        addView(item, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) })
        return item
    }

    private fun LinearLayout.label(id: Int, size: Int = 15, top: Int = 8, strong: Boolean = false) =
        row(
            TextView(this@MainActivity).apply {
                setText(id)
                textSize = size.toFloat()
                setTextColor(if (strong) ink else secondary)
                if (strong) {
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    isAccessibilityHeading = true
                }
                setLineSpacing(0f, 1.1f)
            },
            top,
        )

    private fun LinearLayout.panel() =
        row(
            LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                background = shape(paper)
                setPadding(dp(18), dp(14), dp(18), dp(18))
            },
            16,
        )

    private fun LinearLayout.action(id: Int, primary: Boolean = false, tapped: () -> Unit) =
        row(
            Button(this@MainActivity).apply {
                setText(id)
                isAllCaps = false
                textSize = 16f
                minHeight = dp(50)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setTextColor(if (primary) (if (dark) Color.BLACK else Color.WHITE) else green)
                background = RippleDrawable(ColorStateList.valueOf(0x356b9e82), shape(if (primary) green else paper), null)
                setOnClickListener { tapped() }
            },
            12,
        )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        Choices.init(this)
        pictures = Pictures(this)
        page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setContentView(
            ScrollView(this).apply {
                addView(page)
                setBackgroundColor(if (dark) 0xff101311.toInt() else 0xfff0f4f1.toInt())
                setOnApplyWindowInsetsListener { view, i ->
                    val bars = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    view.setPadding(bars.left + dp(18), bars.top + dp(14), bars.right + dp(18), bars.bottom + dp(24))
                    WindowInsets.CONSUMED
                }
            },
        )
        page.label(R.string.phone, 29, 0, true).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_drop_green, 0, 0, 0)
            compoundDrawablePadding = dp(6)
        }
        page.label(R.string.parked, 15, 2).setTextColor(green)
        status = page.label(R.string.ready, 21, 20, true)
        preview =
            page.row(
                ImageView(this).apply {
                    adjustViewBounds = true
                    maxHeight = dp(330)
                    background = shape(paper)
                    clipToOutline = true
                },
                10,
            )
        setup = page.panel()
        instructions = setup.label(R.string.steps, 16, 0)
        setup.label(R.string.privacy, 14)
        connect = setup.action(R.string.connect, true) { Readings.change(Mode.PHONE) }
        retry = setup.action(R.string.retry) { Readings.restart() }

        val car = page.panel()
        share =
            car.row(
                Switch(this).apply {
                    setText(R.string.share)
                    textSize = 18f
                    setTextColor(ink)
                    minHeight = dp(48)
                    switchPadding = dp(12)
                    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
                    thumbTintList = ColorStateList(states, intArrayOf(green, secondary))
                    trackTintList =
                        ColorStateList(states, intArrayOf(green and 0xffffff or 0x55000000, secondary and 0xffffff or 0x33000000))
                    setOnCheckedChangeListener { _, checked ->
                        if (checked == (Readings.mode == Mode.CAR)) return@setOnCheckedChangeListener
                        Readings.change(if (checked) Mode.CAR else Mode.PHONE)
                        if (isChecked && Readings.mode != Mode.CAR) {
                            isChecked = false
                            Toast.makeText(context, R.string.needs_reading, Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
        shareHint = car.label(R.string.needs_reading, 15, 2)
        car.label(R.string.centre, 18, 18, true)
        layouts = car.row(RadioGroup(this))
        for (choice in Place.CENTRE.shows) {
            layouts.addView(
                RadioButton(this).apply {
                    id = if (choice == Show.CARD) R.id.whole else R.id.large
                    setText(if (choice == Show.CARD) R.string.card else R.string.trace)
                    minHeight = dp(48)
                    setTextColor(ink)
                    textSize = 16f
                    setPaddingRelative(dp(8), 0, 0, 0)
                    buttonTintList = ColorStateList.valueOf(green)
                    setOnClickListener { Choices.choose(Place.CENTRE, choice) }
                },
                MATCH_PARENT,
                WRAP_CONTENT,
            )
        }
        car.label(R.string.layout_hint, 14, 4)
        disconnect = page.action(R.string.disconnect) { Readings.change(Mode.OFF) }
        serverHint = page.label(R.string.server_hint, 14)
        page.label(R.string.car_help, 14, 18)
        if (!runCatching { Record.of(this).accepted }.getOrDefault(false)) page.label(R.string.installer, 14)
    }

    override fun onStart() {
        super.onStart()
        Choices.listen(changed)
        Readings.listen(changed, phone = true)
        show()
    }

    override fun onStop() {
        Choices.forget(changed)
        Readings.forget(changed)
        page.removeCallbacks(update)
        preview.setImageDrawable(null)
        preview.contentDescription = null
        super.onStop()
    }

    private fun View.shown(yes: Boolean) {
        visibility = if (yes) View.VISIBLE else View.GONE
    }

    private fun show() {
        page.removeCallbacks(update)
        val ms = System.currentTimeMillis()
        val now = ms / 1000
        val frame = Readings.frame(now, inCar = false)
        val mode = Readings.mode
        val connected = mode != Mode.OFF
        val ready = Readings.canShare(now)
        val choice = Choices.show(Place.CENTRE)
        layouts.check(if (choice == Show.CARD) R.id.whole else R.id.large)
        status.setText(
            when {
                !connected -> R.string.setup
                frame.notice != null -> frame.notice
                !ready -> R.string.old
                else -> R.string.ready
            },
        )
        share.isChecked = mode == Mode.CAR
        shareHint.text =
            when {
                share.isChecked -> getString(R.string.sharing_on, ClockText.time(Readings.endTimeS))
                ready -> getString(R.string.sharing_off)
                else -> getString(R.string.needs_reading)
            }
        serverHint.shown(connected)
        disconnect.shown(connected)
        connect.shown(!connected)
        setup.shown(frame.notice != null)
        instructions.setText(
            when (frame.notice) {
                R.string.checking -> R.string.checking
                R.string.missing -> R.string.missing_detail
                R.string.invalid -> R.string.invalid_detail
                R.string.empty -> R.string.empty_detail
                else -> R.string.steps
            },
        )
        retry.shown(connected)
        preview.shown(frame.notice == null)
        if (frame.notice != null) {
            preview.setImageDrawable(null)
            preview.contentDescription = null
            return
        }
        val model = CardModel(frame.points, emptyList(), now, CardWords.of(resources))
        val description = A11y.value(model, frame.config.bands, CardSurface.MUSIC_COVER, frame.config.unit, badge = false)
        val time = Freshness.timeText(checkNotNull(model.latest).t, now)
        preview.contentDescription = getString(R.string.spoken_preview, description, time)
        val image = Bitmap.createBitmap(1170, 984, Bitmap.Config.ARGB_8888)
        val next =
            pictures.glucose(
                Canvas(image),
                image.width,
                image.height,
                null,
                Place.CENTRE,
                checkNotNull(choice.look),
                dark,
                now,
                frame,
            )
        preview.setImageBitmap(image)
        if (next != null) page.postDelayed(update, (next * 1000 - ms).coerceIn(250, 60_000))
    }
}
