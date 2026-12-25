// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.util.Log
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

const val TAG = "SukraraCarApp"

/** SHA-256 of the certificate that signs Android Auto 18.2.664664. */
private const val GEARHEAD_KEY = "1ca8dcc0bed3cbd872d2cb791200c0292ca9975768a82d676b8b424fb65b5295"

/**
 * "Sukrara" in Android Auto's app list. A weather app by its category, because those get a free surface beside Google Maps (seen on the
 * bench, docs of the investigation); what it shows is Sukrara's own widget *Glucose and graph*, drawn by Sukrara.
 */
class SukraraCarService : CarAppService() {
    /** Only Android Auto and Google's other hosts: whoever binds gives the surface that the glucose is drawn on. */
    override fun createHostValidator(): HostValidator =
        HostValidator
            .Builder(applicationContext)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
            // the library's list has only the key before this one, which 18.2 still names in its history
            .addAllowedHost("com.google.android.projection.gearhead", GEARHEAD_KEY)
            .build()

    override fun onCreateSession(sessionInfo: SessionInfo): Session =
        object : Session() {
            private var screen: GlucoseScreen? = null

            override fun onCreateScreen(intent: Intent): Screen = GlucoseScreen(carContext).also { screen = it }

            /** Day and night, by the car. */
            override fun onCarConfigurationChanged(newConfiguration: Configuration) {
                screen?.look()
            }
        }
}

internal class GlucoseScreen(
    carContext: CarContext,
) : Screen(carContext),
    DefaultLifecycleObserver,
    SurfaceCallback {
    private var shown: OnSurface? = null
    private var area: Rect? = null

    init {
        lifecycle.addObserver(this)
    }

    override fun onCreate(owner: LifecycleOwner) = carContext.getCarService(AppManager::class.java).setSurfaceCallback(this)

    override fun onDestroy(owner: LifecycleOwner) = close()

    override fun onGetTemplate(): Template = template(carContext, ::again)

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        close()
        val surface = surfaceContainer.surface ?: return
        Log.i(TAG, "surface: ${surfaceContainer.width}x${surfaceContainer.height} at ${surfaceContainer.dpi} dpi")
        try {
            shown = OnSurface(carContext, surface, surfaceContainer.width, surfaceContainer.height).also { it.show(carContext.isDarkMode, area) }
        } catch (e: RuntimeException) {
            // an empty pane, never a crash in the car
            Log.w(TAG, "nothing could be shown", e)
        }
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        area = visibleArea
        look()
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) = close()

    fun look() {
        shown?.show(carContext.isDarkMode, area)
    }

    /** The one button: everything anew. */
    private fun again() {
        shown?.anew(carContext.isDarkMode, area)
    }

    private fun close() {
        shown?.close()
        shown = null
    }

    companion object {
        /** The whole pane is ours but for the one button that the template asks for. */
        fun template(
            context: Context,
            onTap: () -> Unit,
        ): Template {
            val icon = CarIcon.createTintedIcon(IconCompat.createWithResource(context, R.drawable.ic_drop))
            return NavigationTemplate
                .Builder()
                .setActionStrip(
                    ActionStrip
                        .Builder()
                        .addAction(
                            Action
                                .Builder()
                                .setIcon(icon)
                                .setOnClickListener(onTap)
                                .build(),
                        ).build(),
                ).build()
        }
    }
}
