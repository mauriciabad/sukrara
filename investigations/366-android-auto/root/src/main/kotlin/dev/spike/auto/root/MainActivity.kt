// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** The phone's side: what is on, what it looks like, and what the module found in the car. */
class MainActivity : Activity() {
    private lateinit var list: LinearLayout
    private val updates = ArrayList<(Setup) -> Unit>()
    private var updating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setContentView(
            ScrollView(this).apply {
                addView(list)
                setOnApplyWindowInsetsListener { v, i ->
                    val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    v.setPadding(b.left, b.top, b.right, b.bottom)
                    WindowInsets.CONSUMED
                }
            },
        )
        val draw = Draw.of(this)

        text(18f) { s ->
            when {
                s.real -> "Real readings from Sukrara"
                s.demoAt(System.currentTimeMillis()) != null -> "MADE-UP VALUES, until ${Draw.clock(s.demoUntil)}"
                else -> "No values chosen: nothing is shown in the car"
            }
        }
        text { s ->
            val lsposed = Lab.service
            when {
                lsposed == null -> "LSPosed: this module isn't on"
                GEARHEAD !in lsposed.scope -> "LSPosed: on, but Android Auto isn't ticked"
                else -> "LSPosed: on, for Android Auto"
            } + (Lab.why?.takeIf { !s.on }?.let { "\n$it" } ?: "")
        }
        switch("Use in Android Auto", "The main switch. Off: Android Auto is left alone from its next start.", Setup.ON, Lab::turn)

        heading("Where the values come from")
        switch("Real readings from Sukrara", "First allow \"Auto root lab\" in Sukrara: Share with apps, Broadcasts.", Setup.REAL, Lab::real)
        madeUp()

        heading("One card for the music")
        text {
            when (it.one ?: Keep.of(Lab.settings.getString(Setup.ONE, null))) {
                Keep.PLAYER -> "The music app's own card stays, with Sukrara's cover on it. Sukrara's copy goes."
                Keep.COPY -> "Sukrara's copy stays. The music app's own card goes, or is left empty."
                null -> "Both cards, as without this module."
            } + " From Android Auto's next start. Needs Glucose in the car on in Sukrara."
        }
        button("Change") {
            val all = listOf(null) + Keep.entries
            val next = all[(all.indexOf(Keep.of(Lab.settings.getString(Setup.ONE, null))) + 1) % all.size]
            Lab.set { putString(Setup.ONE, next?.name?.lowercase() ?: "none") }
        }

        heading("On the cover of whatever plays")
        switch("Glucose on the cover", "Only in the car. The phone keeps the real cover.", Setup.COVER)
        picture(180, 180) { snap, at -> draw.cover(null, snap, at) }

        heading("In the taskbar")
        switch("Value, arrow and time", "Always visible, at one end of the bar.", Setup.BAR)
        switch("At the other end", "Left instead of right, bottom instead of top.", Setup.BAR_OTHER)
        picture(80, 104) { snap, at -> draw(160, 208) { draw.bar(it, 160f, 208f, snap, at) } }

        heading("Floating card")
        switch("Small card", "Drag it on the car's screen, or place it here.", Setup.CARD)
        text { "On the car's part called ${it.cardDisplay}" }
        displays()
        slider("Left to right", Setup.CARD_X) { it.cardX }
        slider("Top to bottom", Setup.CARD_Y) { it.cardY }
        button("Size") { set -> Lab.set { putInt(Setup.CARD_DP, SIZES[(SIZES.indexOf(set.cardDp) + 1) % SIZES.size]) } }
        switch("In a window of its own", "Off: inside the window Android Auto has there.", Setup.CARD_WINDOW)
        picture(200, 120) { snap, at -> draw(600, 360) { draw.card(it, 600f, 360f, snap, at) } }

        heading("Android Auto's car widgets")
        switch("Car widgets and the new look", "Google hasn't released them. From Android Auto's next start; its settings then have Car widgets.", Setup.WIDGETS)
        switch("Widgets together with the other cards", "Reported to hide the side card on some screens.", Setup.WIDGETS_MORE)
        text { "Android Auto's class: ${Lab.found}" }
        button("Look for it again") { Lab.find(again = true) }

        heading("What the module says")
        text(12f) { Lab.report }.setTextIsSelectable(true)
        show()
    }

    override fun onStart() {
        super.onStart()
        Lab.onChange = { runOnUiThread(::show) }
        show()
    }

    override fun onStop() {
        Lab.onChange = {}
        super.onStop()
    }

    private fun show() {
        updating = true
        val s = Setup(Lab.settings)
        updates.forEach { it(s) }
        updating = false
    }

    /** What the car would show; with nothing chosen, how a missing reading looks. */
    private fun snap(s: Setup) = s.snap(System.currentTimeMillis(), Lab::readings) ?: Snap(emptyList(), null, demo = false)

    private fun px(dp: Int) = (dp * resources.displayMetrics.density).toInt()

    private fun add(
        v: View,
        w: Int = MATCH_PARENT,
        h: Int = WRAP_CONTENT,
    ) = list.addView(v, LinearLayout.LayoutParams(w, h).apply { setMargins(px(16), px(6), px(16), px(6)) })

    private fun text(
        sp: Float = 14f,
        say: (Setup) -> String,
    ) = TextView(this).also { v ->
        v.textSize = sp
        updates += { v.text = say(it) }
        add(v)
    }

    private fun heading(title: String) =
        add(
            TextView(this).apply {
                text = title
                textSize = 20f
                setPadding(0, px(20), 0, 0)
                isAccessibilityHeading = true
            },
        )

    private fun switch(
        title: String,
        does: String,
        key: String,
        save: (Boolean) -> Unit = { on -> Lab.set { putBoolean(key, on) } },
    ) {
        val v = Switch(this)
        v.text = "$title\n$does"
        v.setOnCheckedChangeListener { _, on ->
            if (!updating) save(on)
        }
        updates += { v.isChecked = Lab.settings.getBoolean(key, false) }
        add(v)
    }

    private fun button(
        title: String,
        does: (Setup) -> Unit,
    ) = Button(this).also {
        it.text = title
        it.setOnClickListener { does(Setup(Lab.settings)) }
        add(it, WRAP_CONTENT)
    }

    /** The first tap chooses made-up values, for an hour; each further one the next kind. */
    private fun madeUp() {
        val all = DemoKind.entries

        fun now(s: Setup) = s.demoAt(System.currentTimeMillis())
        val b = button("") { s -> Lab.demo(now(s)?.let { all[(it.ordinal + 1) % all.size] } ?: s.demo) }
        updates += { b.text = "Made-up value, for an hour: ${now(it)?.name?.lowercase() ?: "none"}" }
    }

    private fun slider(
        title: String,
        key: String,
        now: (Setup) -> Float,
    ) {
        text { title }
        val bar = SeekBar(this).apply { max = 100 }
        bar.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    b: SeekBar,
                    v: Int,
                    byPerson: Boolean,
                ) {
                    if (byPerson) Lab.set { putFloat(key, v / 100f) }
                }

                override fun onStartTrackingTouch(b: SeekBar) = Unit

                override fun onStopTrackingTouch(b: SeekBar) = Unit
            },
        )
        updates += { if (!bar.isPressed) bar.progress = (now(it) * 100).toInt() }
        add(bar)
    }

    /** One button per car display the module reported, by the name Android Auto gives it. */
    private fun displays() {
        val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        add(row)
        var shown: List<String>? = null
        updates += {
            val names =
                Lab.report
                    .lines()
                    .filter { it.startsWith("display: ") }
                    .map { it.removePrefix("display: ").substringBefore(" · ") }
                    .distinct()
            if (names != shown) {
                shown = names
                row.removeAllViews()
                for (n in names) {
                    row.addView(
                        Button(this).apply {
                            text = n
                            isAllCaps = false
                            setOnClickListener { Lab.set { putString(Setup.CARD_DISPLAY, n) } }
                        },
                    )
                }
            }
        }
    }

    private fun picture(
        w: Int,
        h: Int,
        paint: (Snap, Long) -> Bitmap,
    ) {
        val v = ImageView(this)
        updates += { v.setImageBitmap(paint(snap(it), System.currentTimeMillis())) }
        add(v, px(w), px(h))
    }

    private fun draw(
        w: Int,
        h: Int,
        paint: (Canvas) -> Unit,
    ): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { paint(Canvas(it)) }

    private companion object {
        /** The card's width in dp. */
        val SIZES = listOf(140, 200, 280, 360)
    }
}
