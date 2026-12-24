// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** The phone's side: whether the values are made up, what the pictures look like, and a switch per experiment. */
class MainActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var banner: TextView
    private lateinit var card: ImageView
    private lateinit var art: ImageView
    private lateinit var icon: ImageView
    private lateinit var draw: Draw
    private val switches = HashMap<Exp, Switch>()
    private val texts = ArrayList<() -> Unit>()
    private val onChange = { show() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        draw = Draw(this)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(list) }
        scroll.setOnApplyWindowInsetsListener { v, i ->
            val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsets.CONSUMED
        }
        setContentView(scroll)

        banner = text("", 18f).apply { setPadding(px(16), px(12), px(16), px(12)) }
        list.addView(banner, MATCH_PARENT, WRAP_CONTENT)
        card = ImageView(this).also { list.addView(it, MATCH_PARENT, px(220)) }
        heading("The cover, as the media card gets it")
        art = ImageView(this).also { list.addView(it, MATCH_PARENT, px(260)) }

        heading("The app's icon, as the car gets it")
        icon = ImageView(this).also { list.addView(it, px(96), px(96)) }

        heading("Where the values come from")
        switch("Real readings from Sukrara", "Allow this app first in Sukrara, where it sends readings to other apps. Off: made-up values.") {
            LabService.source(if (it) Source.SUKRARA else Source.DEMO)
        }.isChecked = Lab.source == Source.SUKRARA

        heading("Experiments, one at a time")
        for (e in Exp.entries) switches[e] = switch(e.title, e.does) { Lab.set(e, it) }
        button("6 Widget: add it to the home screen") {
            val m = getSystemService(AppWidgetManager::class.java)
            m.requestPinAppWidget(ComponentName(this, GlucoseWidget::class.java), null, null)
        }

        heading("How they look")
        cycle("Car app", { Lab.look }) { Lab.look = it }
        cycle("Cover", { Lab.art }) { Lab.art = it }
        cycle("Mirror's text", { Lab.text }) { Lab.text = it }
        switch("Our own card plays", "The car then treats it as the player in use.") { Cards.play(it) }
        switch("Only its session", "Without the service that car media apps have, as any phone player.") { Lab.bare = it }.isChecked = Lab.bare
        switch("With silent audio", "Real playback, without pausing the other player.") { Lab.sound = it }.isChecked = Lab.sound
        switch("Notifications pop up at every reading", "Off: they update quietly.") { Lab.alert = it }.isChecked = Lab.alert
        switch("Icon only while the car is connected", "Off: it carries the value all the time.") { Lab.carOnly = it }.isChecked = Lab.carOnly

        heading("What Android has to allow")
        button("Notifications (5)") { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0) }
        button("Notification access (4, to read the other player)") {
            startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(this, Mirror::class.java).flattenToString(),
                ),
            )
        }
        button("Everything off") {
            Lab.on = emptySet()
            changed()
        }
    }

    override fun onStart() {
        super.onStart()
        Hub.listen(onChange)
        LabService.start(this)
        show()
    }

    override fun onStop() {
        Hub.forget(onChange)
        super.onStop()
    }

    private fun show() {
        val s = Hub.snap
        banner.text = if (s.demo) "MADE-UP VALUES\n${s.line}" else "Real readings from Sukrara\n${s.line}"
        banner.setTextColor(Color.BLACK)
        banner.setBackgroundColor(if (s.demo) 0xFFF5A524.toInt() else 0xFFDADADF.toInt())
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        card.setImageBitmap(draw.cardBitmap(960, 520, s, Draw.Look(night), ground = false))
        art.setImageBitmap(draw.art(480, 480, s, if (Cards.mirroring) Cards.mirrored?.cover else null, Lab.art, Lab.ground))
        icon.setImageDrawable(Lab.icon(this))
        for ((e, v) in switches) if (v.isChecked != Lab.has(e)) v.isChecked = Lab.has(e)
        texts.forEach { it() }
    }

    /** Every switch goes through the service, so that a car sees it at once. */
    private fun changed() = LabService.start(this)

    private fun switch(
        title: String,
        does: String,
        set: (Boolean) -> Unit,
    ): Switch {
        val v =
            Switch(this).apply {
                text = "$title\n$does"
                setPadding(px(16), px(8), px(16), px(8))
                setOnClickListener {
                    set(isChecked)
                    changed()
                }
            }
        list.addView(v, MATCH_PARENT, WRAP_CONTENT)
        return v
    }

    private inline fun <reified T : Enum<T>> cycle(
        title: String,
        crossinline get: () -> T,
        crossinline set: (T) -> Unit,
    ) {
        val b =
            button("") {
                val all = enumValues<T>()
                set(all[(get().ordinal + 1) % all.size])
                changed()
            }
        texts += { b.text = "$title: ${get().name.lowercase()}" }
    }

    private fun button(
        title: String,
        tap: () -> Unit,
    ) = Button(this).apply {
        text = title
        isAllCaps = false
        setOnClickListener { tap() }
        list.addView(this, MATCH_PARENT, WRAP_CONTENT)
    }

    private fun heading(t: String): View = text(t, 16f).also { it.setPadding(px(16), px(20), px(16), px(4)) }.also { list.addView(it) }

    private fun text(
        t: String,
        sp: Float,
    ) = TextView(this).apply {
        text = t
        textSize = sp
    }

    private fun px(dp: Int) = (dp * resources.displayMetrics.density).toInt()
}
