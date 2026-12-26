// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.widget.RemoteViews
import androidx.datastore.core.CorruptionException
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.compose
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LockLook
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.stats.GlucosePoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import java.io.File

/**
 * The home-screen widgets' and the lock-screen widget's objects (apps/android/README.md "DI"): built by `AppGraph`
 * from what the widgets read. [glucose] = the hub's state; [treatments] = recent treatments; [graphConfig] = the graph
 * settings; [freshnessTicks] = monitor's freshness steps; [store] = the typed state file "widgets"; [lockLook] = the
 * lock-screen widget's background and appearance. [start] once storage is ready.
 */
class WidgetsModule(
    private val context: Context,
    private val scope: CoroutineScope,
    clock: Clock,
    glucose: Flow<GlucoseState>,
    treatments: Flow<List<Treatment>>,
    graphConfig: Flow<GraphConfig>,
    storedHistory: Flow<List<Reading>>,
    freshnessTicks: Flow<Unit>,
    store: StateStore<WidgetPlacements>,
    lockLook: Flow<LockLook>,
    /** The stored days before [storedHistory] (up to 90), as points: a metric over more than 31 days counts them. */
    olderHistory: Flow<List<GlucosePoint>> = flowOf(emptyList()),
    /** The pump hub's state (docs/54 G7): every widget and the lock-screen widget draw a pump card from it. */
    pump: Flow<PumpState> = flowOf(PumpState.None),
    /** The phone is connected to Android Auto (`:car`'s `CarState`). It says nothing of which widgets are on the car's screen. */
    private val connected: Flow<Boolean> = flowOf(false),
) {
    val settings = WidgetSettingsStore(store)

    val presence = WidgetPresence(context, scope)

    /** The size each placement really has (Pixel Launcher reports another one, docs/10 "the launcher's reported size"). */
    private val probe = WidgetProbe(context, settings)

    /** The lock-screen widget's ids, as last read (the redraw alarm runs while one is hosted too). */
    @Volatile private var lockIds: Set<Int> = emptySet()

    /** In a car (#366) somebody looks at the widgets although the phone's own screen is off. */
    private val inCar = MutableStateFlow(false)

    private val redrawAlarm = WidgetRedrawAlarm(context, lockHosted = { lockIds.isNotEmpty() }, inCar = { inCar.value })

    val updater =
        WidgetUpdater(
            scope = scope,
            clock = clock,
            glucose = glucose,
            treatments = treatments,
            config = graphConfig,
            placements = settings.placements,
            stored = storedHistory,
            freshnessTicks = merge(freshnessTicks, inCar.map { }),
            screenOn = screenOn(context),
            dark = { isDark(context) },
            redraw = ::redrawPlaced,
            nextRedraw = { at -> redrawAlarm.set(at?.let(clock::here)) },
            lockLook = lockLook,
            older = olderHistory,
            pump = pump,
            car = { inCar.value },
        )

    /**
     * Glance's list of widget kinds (its own Preferences file, with no way back from damage): a damaged one is deleted, Glance
     * writes it again at the next widget broadcast. Until then every broadcast of a widget would fail.
     */
    private suspend fun healGlance() {
        try {
            GlanceAppWidgetManager(context).getGlanceIds(ValueWidget::class.java)
        } catch (e: CorruptionException) {
            Survived.report("glance's widget list", e)
            File(context.filesDir, "datastore")
                .listFiles { f -> f.name.startsWith("GlanceAppWidgetManager") }
                ?.forEach { it.delete() }
        }
    }

    fun start() {
        scope.launch { healGlance() }
        presence.refresh()
        // before Android 17 a car shows no widgets
        if (Build.VERSION.SDK_INT >= CAR_WIDGETS_SDK) scope.keep("widgets in the car") { connected.collect { inCar.value = it } }
        updater.start()
        scope.keep("widgets") { settings.placements.collect { lockIds = it.lock } }
        // the picker's generated previews (Android 15+), drawn by the renderer from a sample day
        scope.keep("widgets") { publishPreviews(context) }
    }

    /**
     * System UI's module hosts the lock-screen widget under [appWidgetIds] (it bound one, or sent its options): remember
     * them, once storage is [ready], so every redraw reaches them.
     */
    fun lockHosted(
        appWidgetIds: Collection<Int>,
        ready: suspend () -> Unit,
    ) {
        if (appWidgetIds.isEmpty()) return
        // forgotten, the lock screen's card would never be drawn again: an old value there as if it were now
        scope.keep("lock widget") {
            ready()
            settings.rememberLock(appWidgetIds)
        }
    }

    /**
     * Placement [appWidgetId] was placed or resized: once the launcher has applied Glance's update for its new options,
     * measure its real size again (the next redraw does, while the screen is on).
     */
    fun resized(
        appWidgetId: Int,
        ready: suspend () -> Unit,
    ) {
        scope.keep("widget size") {
            ready()
            delay(RESIZE_SETTLE_MS)
            probe.allow(appWidgetId)
            settings.forgetMeasured(appWidgetId)
        }
    }

    /** A placement was removed (storage is ready): forget its settings, recheck the banner. */
    suspend fun forget(appWidgetId: Int) {
        settings.forget(intArrayOf(appWidgetId))
        presence.refresh()
    }

    /** One placement's settings changed (Reconfigure): save them, then the updater redraws it. */
    suspend fun saveOverrides(
        appWidgetId: Int,
        overrides: WidgetOverrides,
    ) = settings.set(appWidgetId, overrides)

    /**
     * Redraws every placed widget, one update per placement (never a blanket updateAll per reading), and the lock-screen
     * widget by its remembered ids (Glance's own list never has a widget System UI's module bound, docs/17); an id the
     * system no longer knows is forgotten.
     */
    private suspend fun redrawPlaced() {
        // a placement without a measured size (just placed, resized, or the app was updated): measure it first, while a
        // launcher is on screen to answer; the measurement redraws it at its real size
        if (context.getSystemService(PowerManager::class.java).isInteractive) {
            runCatching { probe.measureDue(settings.placements.first()) }.onFailure { Log.w(TAG, "probe: $it") }
        }
        val manager = GlanceAppWidgetManager(context)
        val placed = AppWidgetManager.getInstance(context)
        for (kind in WidgetKind.entries) {
            val widget = kind.widget()
            // Android's own list: Glance's is a file of its own, and damaged it ended the process at every redraw (#315)
            for (id in placed.getAppWidgetIds(ComponentName(context, kind.receiver))) {
                draw(widget, manager, id).onFailure { Survived.report("widget ${kind.name}", it) }
            }
        }
        val lock = LockWidget()
        for (id in settings.placements.first().lock) {
            runCatching { lock.update(context, manager.getGlanceIdBy(id)) }.onFailure {
                Log.w(TAG, "redraw lock screen widget: ${it.javaClass.simpleName}")
                settings.forget(intArrayOf(id))
            }
        }
    }

    /**
     * Glance's own update; it runs as a WorkManager job, whose database a full phone can't open (#315): then the picture is
     * made and handed to the launcher here, so a widget never goes on showing an old value as current.
     */
    private suspend fun draw(
        widget: GlanceAppWidget,
        manager: GlanceAppWidgetManager,
        id: Int,
    ): Result<Unit> =
        runCatching { widget.update(context, manager.getGlanceIdBy(id)) }
            .recoverCatching { e ->
                if (e is CancellationException) throw e
                AppWidgetManager.getInstance(context).updateAppWidget(id, widget.compose(context, manager.getGlanceIdBy(id)))
            }.onFailure { if (it !is CancellationException) blank(id) }

    /** Widgets that can't be drawn: empty, a tap opens the app. The picture on them would go on as if it were now (#98). */
    private fun blank(id: Int) {
        val empty =
            RemoteViews(context.packageName, R.layout.widget_probe).apply {
                val tap = WidgetTap.intent(context, WidgetTap.OpenApp)
                setOnClickPendingIntent(R.id.probe_root, PendingIntent.getActivity(context, 0, tap, PendingIntent.FLAG_IMMUTABLE))
            }
        runCatching { AppWidgetManager.getInstance(context).updateAppWidget(id, empty) }
    }

    /** Every placed widget emptied ([blank]): what they are drawn from failed, so no picture of now can come. */
    fun blankAll() {
        val placed = AppWidgetManager.getInstance(context)
        for (kind in WidgetKind.entries) placed.getAppWidgetIds(ComponentName(context, kind.receiver)).forEach(::blank)
    }

    private companion object {
        const val TAG = "Sukrara.widgets"

        /** How long after a resize the probe waits for the launcher to apply Glance's own update (PoC: 1.5 s). */
        const val RESIZE_SETTLE_MS = 1_500L

        /** Screen on / off from the system broadcasts (registered while the app runs), starting from now. */
        fun screenOn(context: Context): Flow<Boolean> =
            callbackFlow {
                val receiver =
                    object : BroadcastReceiver() {
                        override fun onReceive(
                            c: Context,
                            intent: Intent,
                        ) {
                            trySend(intent.action == Intent.ACTION_SCREEN_ON)
                        }
                    }
                val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                trySend(context.getSystemService(PowerManager::class.java).isInteractive)
                awaitClose { context.unregisterReceiver(receiver) }
            }.distinctUntilChanged()
    }
}

/** The `Application` gives the widgets' Android components (receivers, the Reconfigure activity) their module. */
interface WidgetsHost {
    val widgets: WidgetsModule

    /** Completes when the app's storage and modules are ready. */
    suspend fun awaitReady()
}

internal val Context.widgetsHost: WidgetsHost get() = applicationContext as WidgetsHost
