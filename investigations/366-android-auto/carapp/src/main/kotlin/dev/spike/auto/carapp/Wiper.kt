// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.util.Log
import android.view.Surface

/**
 * A second process of this app that only waits for the first one to die or to hang, and then wipes its glucose off the car's surfaces.
 * Android Auto keeps the last picture of an app that crashed on the display behind the wheel (OsmAnd met it:
 * https://github.com/osmandapp/OsmAnd/pull/27510), and an old number must not stay there.
 *
 * A surface takes pictures from one process at a time. The first one lets go of it after each picture ([copy]), or it would stay taken for good
 * once that one is dead. One that hangs is ended first: it may hang while it draws.
 */
class Wiper : Service() {
    private class Watched(
        val surface: Surface,
        val dark: Boolean,
    )

    private val watched = HashMap<String, Watched>()
    private var first: IBinder? = null
    private var pid = 0
    private val main = Handler(Looper.getMainLooper(), ::on)
    private val silent = Runnable(::hangs)

    override fun onBind(intent: Intent): IBinder = Messenger(main).binder

    private fun on(m: Message): Boolean {
        val b = m.data.apply { classLoader = Surface::class.java.classLoader }
        val key = b.getString(KEY)
        when (m.what) {
            WATCH -> {
                b
                    .getParcelable(
                        SURFACE,
                        Surface::class.java,
                    )?.let { watched.put(key!!, Watched(it, b.getBoolean(DARK)))?.surface?.release() }
            }

            FORGET -> {
                watched.remove(key)?.surface?.release()
            }
        }
        val from = b.getBinder(FROM)
        if (from != null && from !== first) {
            first = from
            pid = b.getInt(PID)
            runCatching { from.linkToDeath({ main.post(::wipe) }, 0) }.onFailure { wipe() }
        }
        main.removeCallbacks(silent)
        if (watched.isNotEmpty()) main.postDelayed(silent, SILENT_MS)
        return true
    }

    private fun hangs() {
        Log.w(TAG, "the app hangs: ended, so that its surfaces can be wiped")
        Process.killProcess(pid)
    }

    private fun wipe() {
        main.removeCallbacks(silent)
        for ((key, w) in watched) {
            val done =
                runCatching {
                    val cv = w.surface.lockCanvas(null)
                    cv.drawColor(if (w.dark) Color.BLACK else Color.WHITE)
                    w.surface.unlockCanvasAndPost(cv)
                }
            Log.w(TAG, "$key: the app is gone, wiped by its second process: ${done.isSuccess}", done.exceptionOrNull())
            w.surface.release()
        }
        watched.clear()
        first = null
        stopSelf()
    }

    /** The first process's side. Main thread only. */
    companion object : ServiceConnection {
        private const val WATCH = 1
        private const val FORGET = 2
        private const val ALIVE = 3
        private const val KEY = "key"
        private const val SURFACE = "surface"
        private const val DARK = "dark"
        private const val FROM = "from"
        private const val PID = "pid"

        private const val ALIVE_MS = 5_000L

        /** So long without a word, and the first process hangs. */
        private const val SILENT_MS = 20_000L

        private val me = Binder()
        private val main = Handler(Looper.getMainLooper())
        private val alive = Runnable(::lives)
        private val mine = LinkedHashMap<String, Bundle>()
        private var wiper: Messenger? = null
        private var bound = false

        fun watch(
            context: Context,
            key: String,
            surface: Surface,
            dark: Boolean,
        ) {
            val b =
                Bundle().apply {
                    putString(KEY, key)
                    putParcelable(SURFACE, surface)
                    putBoolean(DARK, dark)
                }
            mine[key] = b
            if (!bound) bound = context.applicationContext.bindService(Intent(context, Wiper::class.java), this, Context.BIND_AUTO_CREATE)
            send(WATCH, b)
            main.removeCallbacks(alive)
            main.postDelayed(alive, ALIVE_MS)
        }

        fun forget(key: String) {
            if (mine.remove(key) != null) send(FORGET, Bundle().apply { putString(KEY, key) })
            if (mine.isEmpty()) main.removeCallbacks(alive)
        }

        private fun lives() {
            send(ALIVE, Bundle())
            main.postDelayed(alive, ALIVE_MS)
        }

        private fun send(
            what: Int,
            b: Bundle,
        ) {
            b.putBinder(FROM, me)
            b.putInt(PID, Process.myPid())
            runCatching {
                wiper?.send(
                    Message.obtain().apply {
                        this.what = what
                        data = b
                    },
                )
            }
        }

        override fun onServiceConnected(
            name: ComponentName,
            service: IBinder,
        ) {
            wiper = Messenger(service)
            mine.values.forEach { send(WATCH, it) }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            wiper = null
        }
    }
}
