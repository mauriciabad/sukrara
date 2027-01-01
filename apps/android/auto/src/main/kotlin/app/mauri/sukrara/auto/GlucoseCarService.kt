// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.auto

import android.content.Intent
import android.content.res.Configuration
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Header
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.validation.HostValidator
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.mauri.sukrara.car.CarDisplayHost
import app.mauri.sukrara.car.CarScene
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Survived
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

/** A read-only view of the connected sensor. No driving directions, media, phone intents or alarm actions. */
class GlucoseCarService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        HostValidator
            .Builder(applicationContext)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
            // Android Auto 18.2 uses a newer Google certificate than the library's sample list.
            .addAllowedHost("com.google.android.projection.gearhead", "1ca8dcc0bed3cbd872d2cb791200c0292ca9975768a82d676b8b424fb65b5295")
            .build()

    override fun onCreateSession(sessionInfo: SessionInfo): Session =
        object : Session() {
            private var page: SensorScreen? = null

            override fun onCreateScreen(intent: Intent): Screen =
                SensorScreen(carContext, sessionInfo.displayType == SessionInfo.DISPLAY_TYPE_MAIN).also { page = it }

            override fun onCarConfigurationChanged(newConfiguration: Configuration) {
                page?.refresh()
            }
        }
}

/** Fixed row titles and count make every update a refresh in Android Auto, including a loss of readings. */
@Suppress("DEPRECATION") // Car API 5 and 6 use the title field, before Header.
internal fun ReadingPane.template(title: String, api: Int = 7): PaneTemplate {
    val row =
        Row
            .Builder()
            .setTitle(title)
            .addText(text)
            .build()
    val pane = Pane.Builder().addRow(row)
    image?.let { pane.setImage(CarIcon.Builder(IconCompat.createWithBitmap(it)).build()) }
    return pane.build().withHeader(api)
}

/** The host can ask for a template before onStart, app initialization or connection confirmation. */
internal fun loadingTemplate(api: Int): PaneTemplate =
    Pane
        .Builder()
        .setLoading(true)
        .build()
        .withHeader(api)

@Suppress("DEPRECATION")
private fun Pane.withHeader(api: Int): PaneTemplate {
    val template = PaneTemplate.Builder(this)
    if (api >= 7) template.setHeader(Header.Builder().setTitle("Sukrara").build()) else template.setTitle("Sukrara")
    return template.build()
}

/** Optional centre-screen output. A Compact-only build never registers a surface. */
internal interface Area {
    val template: Template

    fun show(scene: CarScene, pane: ReadingPane)

    fun refresh()

    fun close()
}

/** Only the first frame can wait for startup. Never defer a disconnect after displaying a reading. */
internal class FirstFrame {
    var loading = true
        private set
    var delayed = false
        private set
    private var timeout: Job? = null

    fun start(scope: CoroutineScope, onTimeout: () -> Unit) {
        timeout?.cancel()
        loading = true
        delayed = false
        timeout =
            scope.launch {
                // AndroidCarLink can need one three-second retry. Don't wait forever for unlock or an empty flow.
                delay(5000)
                loading = false
                delayed = true
                onTimeout()
            }
    }

    fun pending(scene: CarScene): Boolean {
        if ((!loading && !delayed) || !scene.choices.screen) return false
        val g = scene.glucose
        if (g.service is ServiceState.Stopped || g.source is SourceStatus.Interrupted) return false
        when (g.sensor) {
            is SensorState.WarmingUp, SensorState.Ended -> return false
            SensorState.BluetoothOff, SensorState.CoreMissing, is SensorState.ActionNeeded -> return false
            SensorState.None, is SensorState.Active, is SensorState.PastEnd -> Unit
        }
        if (g.link?.revoked == true || g.link?.update != null || g.clockBehind != null) return false
        if (!scene.connected || g == GlucoseState.Initial) return true
        // At cold start, persisted source metadata arrives before the monitoring service attaches.
        val spec = g.spec ?: return false
        if (g.monitoringStartedAt == null) return false
        if (g.service == ServiceState.NotRunning) return true
        // A follower can receive a reading without starting a local sensor.
        return !spec.stream && (g.source == SourceStatus.NotStarted || (g.source == SourceStatus.Connecting && g.latest == null))
    }

    fun finish() {
        timeout?.cancel()
        timeout = null
        loading = false
        delayed = false
    }
}

private class SensorScreen(context: CarContext, private val mainDisplay: Boolean) :
    Screen(context), DefaultLifecycleObserver {
    private val first = FirstFrame()
    private var running: Job? = null
    private var pane: ReadingPane? = null
    private var area: Area? = null
    private var fallback = false

    init {
        lifecycle.addObserver(this)
    }

    override fun onGetTemplate(): Template {
        area?.let { return it.template }
        if (mainDisplay && first.loading) return loadingTemplate(carContext.carAppApiLevel)
        val title = if (fallback) R.string.auto_compact else R.string.auto_glucose
        val current = pane?.takeIf { it.validAt(Instant.now().epochSecond) }
        return (
            current ?: ReadingPane(
                carContext.getString(if (first.delayed) R.string.auto_starting else R.string.auto_wait),
            )
        ).template(carContext.getString(title), carContext.carAppApiLevel)
    }

    override fun onStart(owner: LifecycleOwner) {
        if (!mainDisplay) return
        start()
    }

    private fun compact() {
        area?.close()
        area = null
    }

    private fun present(scene: CarScene, frame: ReadingPane) {
        first.finish()
        pane = frame
        val wasFull = area != null
        if (!scene.choices.fullArea) {
            compact()
            fallback = false
        } else if (area == null && !fallback) {
            area =
                fullArea(carContext) {
                    fallback = true
                    compact()
                    runCatching { invalidate() }.onFailure { Survived.report("Android Auto fallback", it) }
                }
        }
        area?.show(scene, frame)
        if (!wasFull || area == null) invalidate()
    }

    fun refresh() {
        if (running == null) return
        val current = area
        // Refresh the pane without retrying a rejected surface on every theme change.
        if (current != null) current.refresh() else runCatching { invalidate() }.onFailure { Survived.report("Android Auto refresh", it) }
    }

    private fun start() {
        stop()
        running =
            CoroutineScope(Dispatchers.Main.immediate).launch {
                try {
                    first.start(this) {
                        runCatching { invalidate() }.onFailure { Survived.report("Android Auto startup", it) }
                    }
                    invalidate()
                    val app = carContext.applicationContext as CarDisplayHost
                    app.carDisplay().collectLatest { scene ->
                        if (first.pending(scene)) return@collectLatest
                        // Feed and time changes use the same path. Never extend the age of an unchanged reading.
                        while (true) {
                            val at = Instant.now()
                            val frame = withContext(Dispatchers.Default) { scene.toPane(carContext.applicationContext, at) }
                            val now = Instant.now()
                            if (!frame.validAt(now.epochSecond)) continue
                            present(scene, frame)
                            val next = frame.untilS ?: break
                            delay((next * 1000 - now.toEpochMilli()).coerceAtLeast(1))
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // A failed car display must leave the app's monitoring process running.
                    first.finish()
                    Survived.report("Android Auto display", e)
                    compact()
                    pane = null
                    runCatching { invalidate() }
                }
            }
    }

    private fun stop() {
        first.finish()
        compact()
        fallback = false
        running?.cancel()
        running = null
        pane = null
    }

    override fun onStop(owner: LifecycleOwner) = stop()

    override fun onDestroy(owner: LifecycleOwner) = stop()
}
