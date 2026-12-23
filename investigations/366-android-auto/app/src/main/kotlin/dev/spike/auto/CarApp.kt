// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import android.view.Surface
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Banner
import androidx.car.app.model.BannerSection
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridSection
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SectionedItemTemplate
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/** Experiment 2: one car app behind every category's component (and behind the icons of experiment 1). */
class GlucoseCarService : CarAppService() {
    /** The manifest's component this instance stands for ([LabFactory]): "car.Weather", "icon.car.V120_FLAT". */
    var component = ""

    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(sessionInfo: SessionInfo): Session {
        Log.i(TAG, "car session: $component display=${sessionInfo.displayType}")
        return GlucoseSession(component)
    }
}

private class GlucoseSession(
    private val component: String,
) : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        val look =
            when {
                Lab.look != CarLook.AUTO -> Lab.look
                component == "car.Iot" -> CarLook.GRID
                component == "car.Nav" -> CarLook.FULL
                else -> CarLook.MAP
            }
        Log.i(TAG, "car app: $component look=$look api=${carContext.carAppApiLevel}")
        return GlucoseScreen(this, look)
    }

    override fun onCarConfigurationChanged(newConfiguration: Configuration) = Hub.publish()
}

private class GlucoseScreen(
    session: Session,
    private val look: CarLook,
) : Screen(session.carContext),
    SurfaceCallback {
    private val draw = Draw(carContext)
    private val api = carContext.carAppApiLevel
    private var surface: Surface? = null
    private var width = 0
    private var height = 0
    private var visible: Rect? = null
    private val onChange = {
        paint()
        invalidate()
    }

    init {
        lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onCreate(owner: LifecycleOwner) {
                    if (look == CarLook.FULL || look == CarLook.MAP) {
                        runCatching { carContext.getCarService(AppManager::class.java).setSurfaceCallback(this@GlucoseScreen) }
                            .onFailure { Log.w(TAG, "no surface for this category: $it") }
                    }
                }

                override fun onStart(owner: LifecycleOwner) {
                    Hub.listen(onChange)
                    invalidate()
                }

                override fun onStop(owner: LifecycleOwner) = Hub.forget(onChange)
            },
        )
    }

    private val s get() = Hub.snap
    private val colours get() = Draw.Look(carContext.isDarkMode)

    override fun onGetTemplate(): Template = Templates(carContext, api, colours, onChange).of(look)

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        surface = surfaceContainer.surface
        width = surfaceContainer.width
        height = surfaceContainer.height
        Log.i(TAG, "surface: ${width}x$height dpi=${surfaceContainer.dpi}")
        paint()
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        Log.i(TAG, "visible area: $visibleArea")
        visible = visibleArea
        paint()
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        surface = null
    }

    private fun paint() {
        val to = surface?.takeIf { it.isValid } ?: return
        val cv = runCatching { to.lockCanvas(null) }.getOrNull() ?: return
        try {
            val c = colours
            cv.drawColor(c.bg)
            val area = visible?.takeIf { !it.isEmpty }?.let(::RectF) ?: RectF(0f, 0f, width.toFloat(), height.toFloat())
            draw.card(cv, area, s, c)
        } finally {
            to.unlockCanvasAndPost(cv)
        }
    }
}

/** The car app's pages; apart from the screen so that [check] can build them without a car. */
class Templates(
    private val context: Context,
    private val api: Int,
    private val colours: Draw.Look,
    private val onTap: () -> Unit,
) {
    private val s = Hub.snap
    private val draw = Draw(context)
    private val title get() = if (s.demo) "Glucose (demo)" else "Glucose"

    private fun icon(b: Bitmap) = CarIcon.createOriginalIcon(IconCompat.createWithBitmap(b))

    fun of(look: CarLook): Template =
        when {
            look == CarLook.FULL -> full()
            look == CarLook.MAP && api >= 7 -> MapWithContentTemplate.Builder().setContentTemplate(pane(picture = false)).build()
            look == CarLook.GRID -> grid()
            look == CarLook.MESSAGE -> message()
            look == CarLook.SECTIONS && api >= 8 -> sections()
            else -> pane(picture = true)
        }

    /** The navigation template: the whole screen is our surface, but for one button. */
    private fun full() =
        NavigationTemplate
            .Builder()
            .setActionStrip(
                ActionStrip
                    .Builder()
                    .addAction(
                        Action
                            .Builder()
                            .setIcon(CarIcon.createTintedIcon(IconCompat.createWithResource(context, R.drawable.ic_drop)))
                            .setOnClickListener(onTap)
                            .build(),
                    ).build(),
            ).build()

    /** Rows with their titles always the same, so that a new reading is a refresh and not another step. */
    @Suppress("DEPRECATION")
    private fun pane(picture: Boolean): Template {
        val p = Pane.Builder()
        p.addRow(
            Row
                .Builder()
                .setTitle("Glucose")
                .addText(if (s.old) s.line else s.text)
                .build(),
        )
        p.addRow(
            Row
                .Builder()
                .setTitle("Active insulin")
                .addText(s.iobText ?: "Not known")
                .build(),
        )
        if (picture && api >= 4) p.setImage(icon(draw.cardBitmap(560, 420, s, colours, corner = 28f)))
        return PaneTemplate
            .Builder(p.build())
            .setTitle(title)
            .setHeaderAction(Action.APP_ICON)
            .build()
    }

    @Suppress("DEPRECATION")
    private fun grid(): Template =
        GridTemplate
            .Builder()
            .setTitle(title)
            .setHeaderAction(Action.APP_ICON)
            .setSingleList(ItemList.Builder().apply { items().forEach(::addItem) }.build())
            .build()

    private fun items() =
        listOf(
            GridItem
                .Builder()
                .setTitle("Glucose")
                .setText(if (s.old) s.line else s.text)
                .setImage(icon(draw.badge(256, s, colours)), GridItem.IMAGE_TYPE_LARGE)
                .build(),
            GridItem
                .Builder()
                .setTitle("Last 3 h")
                .setText(s.iobText?.let { "$it active" } ?: "Insulin not known")
                .setImage(icon(draw.chartBitmap(256, 256, s, colours)), GridItem.IMAGE_TYPE_LARGE)
                .build(),
        )

    @Suppress("DEPRECATION")
    private fun message(): Template =
        MessageTemplate
            .Builder(s.line)
            .setTitle(title)
            .setHeaderAction(Action.APP_ICON)
            .setIcon(icon(draw.badge(256, s, colours, ground = false)))
            .build()

    /** The newest template: a banner (Car API 9) over two extra large tiles. */
    private fun sections(): Template {
        val b = SectionedItemTemplate.Builder()
        b.setHeader(
            Header
                .Builder()
                .setTitle(title)
                .setStartHeaderAction(Action.APP_ICON)
                .build(),
        )
        if (api >= 9) {
            b.addSection(
                BannerSection
                    .Builder()
                    .addItem(
                        Banner
                            .Builder()
                            .setTitle(s.line)
                            .setSubtitle("Last 3 h")
                            .setLeadingImage(icon(draw.badge(256, s, colours)), Banner.IMAGE_TYPE_LARGE)
                            .build(),
                    ).build(),
            )
        }
        b.addSection(
            GridSection
                .Builder()
                .setItemSize(GridSection.ITEM_SIZE_EXTRA_LARGE)
                .apply { items().forEach(::addItem) }
                .build(),
        )
        return b.build()
    }

    companion object {
        /** Builds every page at the oldest and the newest level: the builders throw when a rule is broken. */
        fun check(context: Context) {
            for (api in listOf(1, 6, 7, 8, 9)) {
                for (look in CarLook.entries) {
                    runCatching { Templates(context, api, Draw.Look(dark = true)) {}.of(look) }
                        .onSuccess { Log.i(TAG, "template api $api $look: ${it.javaClass.simpleName}") }
                        .onFailure { Log.e(TAG, "template api $api $look: $it") }
                }
            }
        }
    }
}
