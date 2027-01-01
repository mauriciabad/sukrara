// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.auto

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Parcel
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Surface
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import app.mauri.sukrara.car.CarDisplayHost
import app.mauri.sukrara.car.CarScene
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.graph.fullAreaImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

internal fun fullArea(context: CarContext, fallback: () -> Unit): Area? {
    var area: CentreScreen? = null
    return try {
        CentreScreen(context, fallback).also {
            area = it
            it.open()
        }
    } catch (e: RuntimeException) {
        area?.close()
        fallback()
        null
    }
}

/** A visible rectangle alone proves nothing. Bound the wait for each actual post, including after a resize. */
internal class FrameDeadline(private val scope: CoroutineScope, private val fallback: () -> Unit) {
    private var waiting: Job? = null

    fun awaitPost() {
        // Repeated callbacks from a stuck host must not keep pushing the deadline back.
        if (waiting?.isActive == true) return
        waiting =
            scope.launch {
                delay(6000)
                fallback()
            }
    }

    fun posted() {
        waiting?.cancel()
        waiting = null
    }
}

/** Draw only in the main host's visible rectangle. Never request guidance, location or the instrument cluster. */
private class CentreScreen(
    private val context: CarContext,
    private val fallback: () -> Unit,
) : Area, SurfaceCallback {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val deadline = FrameDeadline(scope, fallback)
    private var drawing: Job? = null
    private var target: SurfaceContainer? = null
    private var visible: Rect? = null
    private var stable: Rect? = null
    private var frame: Pair<CarScene, ReadingPane>? = null
    private var closed = false
    private val manager get() = context.getCarService(AppManager::class.java)

    override val template =
        NavigationTemplate
            .Builder()
            .setActionStrip(
                ActionStrip
                    .Builder()
                    .addAction(
                        Action
                            .Builder()
                            .setIcon(CarIcon.Builder(IconCompat.createWithResource(context, R.drawable.auto_drop)).build())
                            .setOnClickListener {
                                if (frame?.first?.choices?.screen == true) {
                                    scope.launch {
                                        try {
                                            (context.applicationContext as CarDisplayHost).toggleCarReadingSize()
                                        } catch (e: Exception) {
                                            if (e !is CancellationException) Survived.report("Android Auto layout", e)
                                        }
                                    }
                                }
                            }.build(),
                    ).build(),
            ).build()

    fun open() {
        deadline.awaitPost()
        manager.setSurfaceCallback(this)
    }

    override fun refresh() = draw()

    override fun show(scene: CarScene, pane: ReadingPane) {
        frame = scene to pane
        draw()
    }

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        if (closed) {
            surfaceContainer.surface?.release()
            return
        }
        val surface = surfaceContainer.surface
        val previous = target
        if (previous == null || previous.surface !== surface) {
            release()
        } else if (previous.width != surfaceContainer.width || previous.height != surfaceContainer.height) {
            visible = null
            stable = null
        }
        target = surfaceContainer
        deadline.awaitPost()
        draw()
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        visible = Rect(visibleArea)
        draw()
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        stable = Rect(stableArea)
        draw()
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        // The host may pass a different Java wrapper for the same surface.
        if (surfaceContainer.surface !== target?.surface) surfaceContainer.surface?.release()
        release()
        if (!closed) deadline.awaitPost()
    }

    private fun draw() {
        if (closed) return
        deadline.awaitPost()
        drawing?.cancel()
        val dest = target ?: return
        val surface = dest.surface ?: return
        val (scene, pane) = frame ?: return
        val width = dest.width
        val height = dest.height
        if (width <= 0 || height <= 0 || !surface.isValid) return
        val inset = visibleRegion(width, height, visible, stable)
        drawing =
            scope.launch {
                try {
                    val dark = context.isDarkMode
                    val posted =
                        withContext(painter) {
                            if (inset == null) return@withContext surface.post(null)
                            if (pane.model == null) surface.post(null)
                            val bitmap =
                                pane.model?.let {
                                    scene.choices.fullAreaImage(it, scene.config, width, height, dark, inset)
                                } ?: notice(pane.text, width, height, dark, inset)
                            ensureActive()
                            surface.post(bitmap, pane)
                        }
                    ensureActive()
                    if (posted && target === dest) deadline.posted()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    ensureActive()
                    Survived.report("Android Auto surface", e)
                    fallback()
                }
            }
    }

    private fun release() {
        drawing?.cancel()
        visible = null
        stable = null
        val previous = target?.surface
        target = null
        // Queued behind any post in progress. Never block the phone's main thread waiting on the car.
        if (previous != null) {
            CoroutineScope(painter).launch {
                try {
                    if (previous.isValid) previous.post(null)
                } catch (_: Exception) {
                    // A disconnected host can have already abandoned the surface.
                } finally {
                    previous.release()
                }
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        frame = null
        scope.cancel()
        release()
        runCatching { manager.setSurfaceCallback(null) }
    }
}

/** Before the first visible-area callback and during resizes, clear the whole surface. */
internal fun visibleRegion(width: Int, height: Int, visible: Rect?, stable: Rect? = null): Rect? {
    val region = Rect(0, 0, width, height)
    if (visible == null || !region.intersect(visible)) return null
    // Keep the reading still when the drop fades. A new overlay can still shrink the usable area.
    if (stable != null && !stable.isEmpty && !region.intersect(stable)) return null
    return region.takeIf { it.width() >= 64 && it.height() >= 64 }
}

// One writer across host resizes and reconnects. A clear always follows the last frame for its surface.
private val painter = Dispatchers.IO.limitedParallelism(1)

/** A canvas holds the producer connection until its Surface is released. Let it go after every post. */
private suspend fun Surface.post(bitmap: Bitmap?, pane: ReadingPane? = null): Boolean {
    val parcel = Parcel.obtain()
    val writer =
        try {
            writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            Surface.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    try {
        val canvas = writer.lockCanvas(null)
        try {
            canvas.drawColor(Color.BLACK)
            if (bitmap != null && currentCoroutineContext().isActive && pane?.validAt(Instant.now().epochSecond) == true) {
                canvas.drawBitmap(bitmap, null, Rect(0, 0, canvas.width, canvas.height), null)
                return true
            }
            return false
        } finally {
            writer.unlockCanvasAndPost(canvas)
        }
    } finally {
        writer.release()
    }
}

internal fun notice(text: String, width: Int, height: Int, dark: Boolean, inset: Rect?): Bitmap {
    val output = createBitmap(width, height)
    output.eraseColor(if (dark) Color.BLACK else Color.WHITE)
    val free = Rect(0, 0, width, height)
    if (inset != null && !free.intersect(inset)) return output
    val paint =
        TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.WHITE else Color.BLACK
            textSize = minOf(free.width() / 16f, free.height() / 9f)
        }
    val lines =
        StaticLayout.Builder
            .obtain(text, 0, text.length, paint, (free.width() * 0.9f).toInt())
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
    val canvas = android.graphics.Canvas(output)
    canvas.clipRect(free)
    canvas.translate(free.exactCenterX() - lines.width / 2f, free.exactCenterY() - lines.height / 2f)
    lines.draw(canvas)
    return output
}
