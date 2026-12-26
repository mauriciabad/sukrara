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
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

const val TAG = "SukraraCarApp"

/** SHA-256 of the certificate that signs Android Auto 18.2.664664. */
private const val GEARHEAD_KEY = "1ca8dcc0bed3cbd872d2cb791200c0292ca9975768a82d676b8b424fb65b5295"

/** An app in Android Auto's list, with a free surface that this app draws on. */
abstract class CarSurfaceService : CarAppService() {
    override fun onCreate() {
        super.onCreate()
        Choices.init(this)
    }

    /** Only Android Auto and Google's other hosts: whoever binds gives the surface that the glucose is drawn on. */
    override fun createHostValidator(): HostValidator =
        HostValidator
            .Builder(applicationContext)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
            // the library's list has only the key before this one, which 18.2 still names in its history
            .addAllowedHost("com.google.android.projection.gearhead", GEARHEAD_KEY)
            .build()

    protected inner class Shows(
        private val place: Place,
        private val button: Place,
        private val guides: Boolean,
    ) : Session() {
        private var screen: GlucoseScreen? = null

        override fun onCreateScreen(intent: Intent): Screen {
            Log.i(TAG, "$place: a screen, asked by $intent")
            return GlucoseScreen(carContext, place, button, guides).also { screen = it }
        }

        /** Day and night, by the car. */
        override fun onCarConfigurationChanged(newConfiguration: Configuration) {
            screen?.look()
        }
    }
}

/**
 * "Sukrara" in Android Auto's app list. A weather app by its category, because those get a free surface beside Google Maps (seen on the
 * bench, docs of the investigation).
 */
class SukraraCarService : CarSurfaceService() {
    override fun onCreateSession(sessionInfo: SessionInfo): Session = Shows(Place.CENTRE, button = Place.CENTRE, guides = false)
}

/**
 * "Sukrara wheel": a navigation app by its category, because only those get Android Auto's display behind the wheel (#419), each display a
 * session of its own. It takes the place of the map there and on the centre screen.
 */
class WheelCarService : CarSurfaceService() {
    override fun onCreateSession(sessionInfo: SessionInfo): Session {
        Log.i(TAG, "a session for $sessionInfo")
        return if (sessionInfo.displayType == SessionInfo.DISPLAY_TYPE_CLUSTER) {
            Shows(Place.WHEEL, button = Place.WHEEL, guides = false)
        } else {
            Shows(Place.CENTRE, button = Place.WHEEL, guides = true)
        }
    }
}

/** [button]: the place that the car's one button changes. [mayGuide]: this screen may say that it guides ([Choices.guides]). */
internal class GlucoseScreen(
    carContext: CarContext,
    private val place: Place,
    private val button: Place,
    private val mayGuide: Boolean,
) : Screen(carContext),
    DefaultLifecycleObserver,
    SurfaceCallback {
    private var on: SurfaceContainer? = null
    private var shown: OnCar? = null
    private var isWidget = false
    private var area: Rect? = null
    private var guiding = false
    private val chosen: () -> Unit = ::choice

    init {
        lifecycle.addObserver(this)
    }

    override fun onCreate(owner: LifecycleOwner) {
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(this)
        Choices.listen(chosen)
        if (mayGuide) guide()
    }

    override fun onStart(owner: LifecycleOwner) {
        Log.i(TAG, "$place: in view")
    }

    override fun onStop(owner: LifecycleOwner) {
        Log.i(TAG, "$place: out of view")
    }

    override fun onDestroy(owner: LifecycleOwner) {
        Log.i(TAG, "$place: over")
        Choices.forget(chosen)
        close()
    }

    override fun onGetTemplate(): Template = template(carContext) { Choices.next(button) }

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        Log.i(TAG, "$place: surface ${surfaceContainer.width}x${surfaceContainer.height} at ${surfaceContainer.dpi} dpi")
        on = surfaceContainer
        open()
    }

    private fun open() {
        close()
        val c = on ?: return
        val surface = c.surface ?: return
        isWidget = Choices.show(place) == Show.WIDGET
        try {
            shown = if (isWidget) OnSurface(carContext, surface, c.width, c.height) else Painted(carContext, surface, c.width, c.height, place)
            look()
        } catch (e: RuntimeException) {
            // an empty pane, never a crash in the car
            Log.w(TAG, "$place: nothing could be shown", e)
        }
    }

    private fun choice() {
        // the widget is a window of its own on the surface; the others draw what is chosen by themselves
        if ((Choices.show(place) == Show.WIDGET) != isWidget) open()
        if (mayGuide) guide()
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        Log.i(TAG, "$place: free $visibleArea")
        area = visibleArea
        look()
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        Log.i(TAG, "$place: always free $stableArea")
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        Log.i(TAG, "$place: surface gone")
        close()
        on = null
    }

    fun look() {
        shown?.show(carContext.isDarkMode, area)
    }

    private fun close() {
        shown?.close()
        shown = null
    }

    private fun guide() {
        if (Choices.guides == guiding) return
        val car = carContext.getCarService(NavigationManager::class.java)
        guiding = Choices.guides
        if (!guiding) return car.navigationEnded()
        car.setNavigationManagerCallback(
            object : NavigationManagerCallback {
                override fun onStopNavigation() {
                    Log.i(TAG, "$place: another app guides now")
                    guiding = false
                    Choices.guides = false
                }
            },
        )
        car.navigationStarted()
        Log.i(TAG, "$place: says that it guides")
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
