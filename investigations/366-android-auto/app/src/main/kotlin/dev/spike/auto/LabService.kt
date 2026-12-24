// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto

import android.app.Notification
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.car.app.connection.CarConnection
import androidx.lifecycle.Observer

/**
 * Keeps the process alive, moves the made-up series, watches the car connection, and takes adb's commands:
 *
 * `am start-foreground-service -n dev.spike.auto/.LabService` with
 * - `--es on|off <experiments, comma separated, or all>`
 * - `--ei v 62 --es trend down --ef iob 1.2 --ei age 0` a fixed made-up value; `--ez move true` moves again
 * - `--ei every 6` seconds between made-up readings
 * - `--es source demo|sukrara`
 * - `--es look auto|full|map|pane|grid|message|sections` the car app
 * - `--es artsize 820x1400`, `--es ground cover|grey|black|white|clear` for the covers `card` and `test`
 * - `--es art full|band|corner|card|test`, `--es text none|title|subtitle`, `--ez artbitmap true` the media card
 * - `--ez play true|false`, `--ez sound true` our own media card; `--ez bare true` its session without the car's service
 * - `--ez alert true` every reading pops up again
 * - `--es ring alarm|notification|channel|player|vibrate|music|stop` one alert (#372): as a notification, or by the app itself;
 *   `--es use alarm|notification|event|ringtone|assistance|guidance|accessibility|media` (channel, player, vibrate),
 *   `--ez insist true` the notification repeats, `--ez again true` posts the last one again, `--ei secs 6 --es focus none|duck|pause` the player
 * - `--ez quiet true` the conversation in a silent channel, `--ez samemessage true` its message keeps its time
 * - `--ez caronly false` the icon carries the value without a car too
 * - `--ez templates true` builds every template of the car app once and logs the ones that fail
 * - `--ez stop true` everything off, and the service ends
 */
class LabService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var connection: CarConnection
    private val onCar =
        Observer<Int> { type ->
            Lab.car = type != CarConnection.CONNECTION_TYPE_NOT_CONNECTED
            Log.i(TAG, "car connection: $type")
            Hub.publish()
        }

    /** A made-up reading when it is due; the real source is only drawn again, so that it grows old in time. */
    private val tick =
        object : Runnable {
            override fun run() {
                if (Lab.source == Source.DEMO) Hub.step() else Hub.publish()
                main.postDelayed(this, if (Lab.source == Source.DEMO) Lab.every * 1000L else 30_000L)
            }
        }

    override fun onCreate() {
        super.onCreate()
        connection = CarConnection(this)
        connection.type.observeForever(onCar)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        startForeground(Notes.HOLD, hold())
        if (intent?.getBooleanExtra("stop", false) == true) {
            Lab.on = emptySet()
            Hub.held = null
            Hub.publish()
            stopSelf()
            return START_NOT_STICKY
        }
        intent?.let(::command)
        startForeground(Notes.HOLD, hold())
        main.removeCallbacks(tick)
        Hub.publish()
        main.postDelayed(tick, if (Lab.source == Source.DEMO) Lab.every * 1000L else 30_000L)
        Log.i(TAG, "on=${Lab.on} source=${Lab.source} value=${Hub.snap.line} look=${Lab.look} art=${Lab.art} text=${Lab.text}")
        return START_STICKY
    }

    private fun command(i: Intent) {
        i.getStringExtra("off")?.let { list -> named(list).forEach { Lab.set(it, false) } }
        i.getStringExtra("on")?.let { list -> named(list).forEach { Lab.set(it, true) } }
        i.getStringExtra("source")?.let { s -> entry<Source>(s)?.let { source(it) } }
        i.getStringExtra("look")?.let { s -> entry<CarLook>(s)?.let { Lab.look = it } }
        i.getStringExtra("art")?.let { s -> entry<Draw.Art>(s)?.let { Lab.art = it } }
        i.getStringExtra("artsize")?.let { s ->
            Regex("(\\d{2,4})x(\\d{2,4})").matchEntire(s)?.let { m -> Lab.artSize = m.groupValues[1].toInt() to m.groupValues[2].toInt() }
        }
        i.getStringExtra("ground")?.let { s -> entry<Draw.Ground>(s)?.let { Lab.ground = it } }
        i.getStringExtra("text")?.let { s -> entry<CardText>(s)?.let { Lab.text = it } }
        if (i.hasExtra("every")) Lab.every = i.getIntExtra("every", 6)
        if (i.hasExtra("artbitmap")) Lab.artBitmap = i.getBooleanExtra("artbitmap", false)
        if (i.hasExtra("bare")) Lab.bare = i.getBooleanExtra("bare", false)
        if (i.getBooleanExtra("templates", false)) Templates.check(this)
        if (i.hasExtra("sound")) Lab.sound = i.getBooleanExtra("sound", false)
        if (i.hasExtra("alert")) Lab.alert = i.getBooleanExtra("alert", false)
        i.getStringExtra("ring")?.let { how ->
            val use = i.getStringExtra("use")?.let { entry<Ring.Use>(it) } ?: Ring.Use.ALARM
            val insist = i.getBooleanExtra("insist", false)
            val again = i.getBooleanExtra("again", false)
            when (how) {
                "alarm" -> Ring.post(this, Ring.Use.ALARM, insist, again)
                "notification" -> Ring.post(this, Ring.Use.NOTIFICATION, insist, again)
                "channel" -> Ring.post(this, use, insist, again)
                "music" -> Ring.music(this, i.getIntExtra("secs", 60))
                "player" -> Ring.play(this, use, i.getIntExtra("secs", 6), i.getStringExtra("focus")?.let { entry<Ring.Focus>(it) } ?: Ring.Focus.NONE)
                "vibrate" -> Ring.vibrate(this, use)
                "stop" -> Ring.clear(this)
            }
        }
        if (i.hasExtra("mutehint")) Mirror.muteAsAndroidAuto(i.getBooleanExtra("mutehint", false))
        if (i.hasExtra("quiet")) Lab.quiet = i.getBooleanExtra("quiet", false)
        if (i.hasExtra("samemessage")) Lab.sameMessage = i.getBooleanExtra("samemessage", false)
        if (i.hasExtra("caronly")) Lab.carOnly = i.getBooleanExtra("caronly", true)
        if (i.hasExtra("play")) Cards.play(i.getBooleanExtra("play", true))
        if (i.getBooleanExtra("move", false)) Hub.held = null
        if (i.hasExtra("v") || i.hasExtra("trend") || i.hasExtra("iob") || i.hasExtra("age")) {
            val was = Hub.held
            Hub.held =
                Hub.Held(
                    mgdl = i.getIntExtra("v", was?.mgdl ?: Hub.snap.now?.mgdl ?: 120).coerceIn(20, 600),
                    trend = i.getStringExtra("trend")?.let { entry<Trend>(it) } ?: was?.trend ?: Trend.FLAT,
                    iob = if (i.hasExtra("iob")) i.getFloatExtra("iob", 0f).toDouble().takeIf { it >= 0 } else was?.iob ?: 1.2,
                    ageMin = i.getIntExtra("age", 0),
                )
        }
    }

    private fun named(list: String): List<Exp> =
        if (list == "all") {
            Exp.entries
        } else {
            list.split(",").mapNotNull { k -> entry<Exp>(k.trim()) }
        }

    private inline fun <reified T : Enum<T>> entry(s: String): T? =
        enumValues<T>().find { it.name.equals(s, ignoreCase = true) }.also { if (it == null) Log.w(TAG, "unknown: $s") }

    private fun hold(): Notification =
        Notes.hold(this, if (Lab.source == Source.DEMO) "Made-up values" else "Real readings from Sukrara")

    override fun onDestroy() {
        main.removeCallbacks(tick)
        connection.type.removeObserver(onCar)
        Lab.car = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(
            context: Context,
            extras: Intent.() -> Unit = {},
        ) {
            context.startForegroundService(Intent(context, LabService::class.java).apply(extras))
        }

        /** Changes the source; the real readings are forgotten when it goes back to made-up ones. */
        fun source(s: Source) {
            if (s == Source.DEMO) Hub.clearReal()
            Lab.source = s
        }
    }
}

/**
 * Real readings from the installed Sukrara (docs/22-ecosystem-outputs.md: `glucodata.Minute` and xDrip+'s
 * `BgEstimate`), once this app is allowed in its settings. Ignored unless the source is set to Sukrara. Any app on the
 * phone could send these: a lab's trade-off.
 */
class SukraraReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (Lab.source != Source.SUKRARA) return
        when (intent.action) {
            "glucodata.Minute" -> {
                val p = Point(intent.getLongExtra("glucodata.Minute.Time", 0), intent.getIntExtra("glucodata.Minute.mgdl", 0))
                Hub.onReal(p, intent.getFloatExtra("glucodata.Minute.Rate", Float.NaN).toDouble().takeIf { !it.isNaN() })
            }

            "com.eveningoutpost.dexdrip.BgEstimate" -> {
                val x = "com.eveningoutpost.dexdrip.Extras"
                val p = Point(intent.getLongExtra("$x.Time", 0), intent.getDoubleExtra("$x.BgEstimate", 0.0).toInt())
                // xDrip+'s slope is mg/dL per millisecond
                Hub.onReal(p, if (intent.hasExtra("$x.BgSlope")) intent.getDoubleExtra("$x.BgSlope", 0.0) * 60_000 else null)
            }
        }
    }
}
