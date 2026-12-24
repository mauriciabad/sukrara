// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.widgets

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Display
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/*
 * Widgets on another screen than the phone's (#366, docs/12 "In a car"): Android Auto shows the phone's widgets on the car's
 * screen, from Android 17 on. Since that version a widget's host also says which display it is on.
 */

/** Android 17: the first where a widget knows its display, and the first whose widgets Android Auto shows. */
private const val CAR_WIDGETS_SDK = 37

/** The screen one placement is on. [density] = the pixels per dp to draw it with (null: the phone's); [car] = a car's. */
data class WidgetScreen(
    val density: Float? = null,
    val car: Boolean = false,
) {
    companion object {
        /** The phone's own; also when the host doesn't say. */
        val PHONE = WidgetScreen()

        /**
         * For a car's screen whose density nobody tells: Android Auto's displays are private, so [DisplayManager] answers other
         * apps with nothing. 160 dpi is usual there, where the small print of a picture made for a phone (420 dpi and up) turns
         * ragged as it is shrunk; this one is halved cleanly, and is sharp up to 320 dpi.
         */
        const val CAR_DENSITY = 2f

        /** The screen that a host's [options] name; [inCar] = the phone is connected to Android Auto now. */
        fun of(
            context: Context,
            options: Bundle,
            inCar: Boolean,
        ): WidgetScreen {
            val id = displayId(options)
            // a car's or a monitor's that is gone by now: nobody sees it there, and the phone's look is right wherever it returns
            return if (id == Display.DEFAULT_DISPLAY) PHONE else WidgetScreen(density(context, id) ?: CAR_DENSITY.takeIf { inCar }, inCar)
        }

        /** Whether the screen in [options] is the phone's or one that this app can see: not a car's, on or gone. */
        fun seen(
            context: Context,
            options: Bundle,
        ): Boolean = displayId(options).let { it == Display.DEFAULT_DISPLAY || density(context, it) != null }

        private fun displayId(options: Bundle): Int =
            if (Build.VERSION.SDK_INT < CAR_WIDGETS_SDK) {
                Display.DEFAULT_DISPLAY
            } else {
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_DISPLAY_ID, Display.DEFAULT_DISPLAY)
            }

        private fun density(
            context: Context,
            displayId: Int,
        ): Float? =
            context.getSystemService(DisplayManager::class.java).getDisplay(displayId)?.let {
                context
                    .createDisplayContext(it)
                    .resources.displayMetrics.density
            }
    }
}

/**
 * Whether the phone is connected to Android Auto, which tells it to any app (`androidx.car.app.connection.CarConnection`; the same
 * question as `:monitor`'s `AndroidRingPhone`). It says nothing of which widgets are on the car's screen.
 */
internal class CarConnection(
    private val context: Context,
) {
    private val state = MutableStateFlow(false)

    val connected: StateFlow<Boolean> = state.asStateFlow()

    /** Follows Android Auto for as long as it runs; at once done before Android 17, where a car shows no widgets. */
    suspend fun watch() {
        if (Build.VERSION.SDK_INT < CAR_WIDGETS_SDK) return
        changes().conflate().collect { state.value = withContext(Dispatchers.IO) { ask() } }
    }

    /**
     * Now, and whenever Android Auto says that something changed. While connected also as the phone's screen goes on or off: a
     * goodbye that never came would keep the widgets redrawing for nobody. Exported for Android Auto; whoever else sends it only
     * has the question asked again.
     */
    private fun changes(): Flow<Unit> =
        callbackFlow {
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(
                        c: Context,
                        intent: Intent,
                    ) {
                        if (intent.action == UPDATED || state.value) trySend(Unit)
                    }
                }
            val filter = IntentFilter(UPDATED)
            filter.addAction(Intent.ACTION_SCREEN_ON)
            filter.addAction(Intent.ACTION_SCREEN_OFF)
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            trySend(Unit)
            awaitClose { context.unregisterReceiver(receiver) }
        }

    /** Through an unstable client: `ContentResolver.query` would end this app with Android Auto when Play updates it meanwhile. */
    private fun ask(): Boolean =
        runCatching {
            val provider = Uri.parse("content://androidx.car.app.connection")
            context.contentResolver.acquireUnstableContentProviderClient(provider)?.use { auto ->
                auto.query(provider, arrayOf(STATE), null, null, null)?.use {
                    it.moveToFirst() && it.getInt(it.getColumnIndexOrThrow(STATE)) == PROJECTION
                }
            }
        }.getOrNull() == true

    private companion object {
        const val UPDATED = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"
        const val STATE = "CarConnectionState"
        const val PROJECTION = 2
    }
}
