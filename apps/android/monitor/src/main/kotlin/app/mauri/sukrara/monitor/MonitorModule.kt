// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import android.content.Context
import android.os.SystemClock
import app.mauri.sukrara.core.model.ChipBeside
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.keptReading
import app.mauri.sukrara.core.model.pump.PumpGlucose
import app.mauri.sukrara.core.model.pump.PumpHub
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourcing
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.monitor.hub.GlucoseHistory
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import app.mauri.sukrara.monitor.hub.PumpHubImpl
import app.mauri.sukrara.monitor.hub.ReadingsTrace
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.notify.SharingLine
import app.mauri.sukrara.monitor.readaloud.ReadAloud
import app.mauri.sukrara.monitor.service.AndroidAlarms
import app.mauri.sukrara.monitor.service.AndroidServiceLauncher
import app.mauri.sukrara.monitor.service.AndroidStoppedNotice
import app.mauri.sukrara.monitor.service.FreshnessTicker
import app.mauri.sukrara.monitor.service.HealthCheck
import app.mauri.sukrara.monitor.service.MonitorStarter
import app.mauri.sukrara.monitor.service.Readiness
import app.mauri.sukrara.monitor.systemui.SystemUiRoot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.shareIn

/**
 * The monitor's objects (DI module): the hub, the service's starter, the health check, the freshness ticker and
 * the glucose notification. `AppGraph` builds one and the `Application` exposes it through [MonitorHost].
 *
 * [source] is the one reading source of whose glucose and where from (docs/44): the sensor or Juggluco → the sensor
 * module's source, a Sukrara stream → the follower engine;
 * null = nothing set up to monitor (no sensor paired, not following anyone), so the service doesn't run. The service
 * asks for it again on a source change and on every [sourceChanges] (another glucose source chosen, the sensor
 * forgotten): nothing left to read stops it.
 */
class MonitorModule(
    private val context: Context,
    scope: CoroutineScope,
    /** Also the monitoring service's: it runs on [DispatcherProvider.default], its receivers register on `main`. */
    val dispatchers: DispatcherProvider,
    val clock: Clock,
    readings: ReadingsRepository,
    record: StateStore<MonitorRecord>,
    spec: Flow<SourceSpec?>,
    val source: suspend (SourceSpec) -> ReadingSource?,
    /** What [source] has to read now, without building it (the starter asks on every start and health check). */
    readiness: suspend (SourceSpec) -> Readiness,
    settings: SettingsRepository,
    treatments: Flow<List<Treatment>>,
    val graphConfig: Flow<GraphConfig>,
    /** The wearer's followers and nearby devices for the notification's sub text (null: not sharing). */
    sharing: Flow<SharingLine?> = flowOf(null),
    /** What the chip does beside other apps' Live Updates (Settings › Status bar › *Hide the chip*). */
    chipBeside: Flow<ChipBeside> = flowOf(ChipBeside.ALONE),
    /** The reading source may have changed (Settings › Source, the sensor forgotten): the service picks it again. */
    val sourceChanges: Flow<Unit> = emptyFlow(),
    /** Import history added readings: the stored days are read again at once (not at the next hourly reload). */
    historyChanges: Flow<Unit> = emptyFlow(),
    /** The stored history can be read: false from a start before the first unlock until the unlock ([GlucoseHistory]). */
    historyOpen: StateFlow<Boolean> = MutableStateFlow(true),
    /** [readings] without their trends: the stored days older than home's 31, only counted (metrics, the report). */
    rawReadings: ReadingsRepository = readings,
    /**
     * A pump app on this phone that broadcasts its pump (AAPS, docs/54 I3), whatever the glucose source: the source while
     * it speaks, null while it doesn't. Read only while the glucose is yours (her phone runs her pump).
     */
    val phonePumps: Flow<PumpSource?> = emptyFlow(),
    /** Whose glucose shows and where from, as the pump hub's person rule reads it ([PumpHubImpl]); null = nobody's. */
    pumpGlucose: Flow<PumpGlucose?> = flowOf(null),
    /** A debug build's made-up pump, shown with anyone's glucose (release: none). */
    madeUpPumps: Set<String> = emptySet(),
    /** What this phone read is lost (both copies of the source damaged): the starter says that nothing is monitored. */
    sourceLost: () -> Boolean = { false },
    /** THE wake-ups of what waits for something outside the phone: [SourceReadReceiver] and the screen coming on ring them. */
    val wakes: Wakes = Wakes.none(SystemClock::elapsedRealtime),
    /** The diagnostic log: starts, stores that failed and when readings came ([ReadingsTrace]), never values. */
    private val diag: (String) -> Unit = {},
) {
    val hubImpl = GlucoseHubImpl(scope, dispatchers, clock, readings, record, spec)

    /** What every other module reads. */
    val hub: GlucoseHub get() = hubImpl

    /** THE pump hub, beside the glucose hub (docs/54 A2): the pump sources attach to it, every pump surface reads it. */
    val pumpHubImpl =
        PumpHubImpl(scope, dispatchers, clock, pumpGlucose, madeUpPumps, log = {
            android.util.Log.w("Sukrara.pump", it)
            diag(it)
        })
    val pumpHub: PumpHub get() = pumpHubImpl

    private val glucoseHistory = GlucoseHistory(clock, readings, hubImpl.state.map { it.recent }, historyChanges, rawReadings, historyOpen)

    /** One read of the stored days, shared by [storedHistory] and [olderHistory]. */
    private val storedReads =
        glucoseHistory.reads
            .keptReading(
                "stored days",
            ).shareIn(scope, SharingStarted.WhileSubscribed(HISTORY_STOP_MS), replay = 1)

    /**
     * The last 31 days before the live window (home's scroll and zoom, the multi-day slots), re-read hourly: a surface
     * that follows the hub joins them with `GlucoseState.recent` itself (`ReadingHistory.join`), so a new reading
     * redraws it once, not twice.
     */
    val storedHistory: Flow<List<Reading>> = storedReads.map { it.readings }.distinctUntilChanged()

    /**
     * The stored days before [storedHistory] up to 90 days back, as points (re-read with it): a metric beside
     * the value set over more than 31 days and the 90-day report count them (`MetricsCache`'s `older`).
     */
    val olderHistory: Flow<List<GlucosePoint>> = storedReads.map { it.older }.distinctUntilChanged()

    val notification = LiveNotification(context, { hubImpl.state.value })

    private val alarms = AndroidAlarms(context)

    val starter =
        MonitorStarter(
            hub = hubImpl,
            readiness = readiness,
            launcher = AndroidServiceLauncher(context),
            notice = AndroidStoppedNotice(context),
            log = {
                android.util.Log.i("Sukrara.monitor", it)
                diag(it)
            },
            spec = { spec.first() },
            sourceLost = sourceLost,
        )

    val healthCheck = HealthCheck(alarms, starter)
    val freshnessTicker = FreshnessTicker(alarms)

    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /**
     * A freshness step passed without a new reading, how a time is written changed (12/24-hour, time zone, language) or
     * the theme switched: surfaces that show the value redraw (notification, widgets) if their picture changed.
     */
    val freshnessTicks: SharedFlow<Unit> = ticks

    private val screenOn = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /**
     * What the glucose notification draws besides the hub state: the status-bar settings, the treatments, the graph
     * settings and the stored days (the custom card and its 7–30-day slots, the same windows as home and the widgets),
     * as one value that changes when any of them does. The stored days start empty so a slow read never holds the post.
     */
    val notificationInputs: Flow<NotificationInputs> =
        notificationInputsOf(settings, treatments, graphConfig, sharing, storedHistory, olderHistory, chipBeside) {
            android.util.Log.w("Sukrara.monitor", "notification inputs failed: ${it.javaClass.simpleName}")
        }

    /**
     * Post the glucose notification again even if unchanged: the screen came on (its card isn't drawn while it's off),
     * the phone was unlocked or blur turned on or off (its ground follows System UI's, [ShadeColor][app.mauri.sukrara.monitor.notify.ShadeColor]),
     * the text or display size changed (what fits in its chip), or the person swiped it away.
     */
    val repostTicks: SharedFlow<Unit> = screenOn

    internal fun repost() {
        screenOn.tryEmit(Unit)
    }

    /**
     * Root for Sukrara, the System UI module and the value in the status bar with root (Settings › Status bar, the home
     * restart card).
     */
    val root: SystemUiRoot =
        SystemUiRoot(
            context = context,
            scope = scope,
            io = dispatchers.io,
            clock = clock,
            hub = hubImpl.state,
            settings = settings,
            graphConfig = graphConfig,
            freshnessTicks = freshnessTicks,
            repostNotification = ::repost,
            pump = pumpHub.state,
        )

    /** *Read glucose aloud*: the sentence by text-to-speech from the app shortcut. */
    val readAloud = ReadAloud(context)

    /**
     * Channels and the hub's inputs; call from `AppGraph` off the main thread. Needs only device-protected storage, so
     * it also runs before the first unlock after a restart (the wearer's phone monitors then, #160).
     */
    suspend fun ready() {
        // the hub whatever the channels do: called again after a failure, it starts once
        val channels = runCatching { Channels.create(context) }
        hubs
        // starters must see the real source from disk, not the initial "setup not done"
        hubImpl.awaitInputs()
        channels.getOrThrow()
    }

    private val hubs by lazy {
        hubImpl.start()
        pumpHubImpl.start()
        scope.keep("readings trace") {
            val trace = ReadingsTrace()
            hubImpl.state
                .mapNotNull { it.latest?.t }
                .distinctUntilChanged()
                .collect { trace.arrived(clock.now()).forEach(diag) }
        }
    }

    /**
     * Reads [source] into the glucose hub until cancelled, and beside it the pumps that come with it: the source's own
     * (Nightscout) and a pump app on this phone, which the hub reads only while it is known to be the person's whose glucose
     * shows (`PumpPerson`: yours, or a child's on the parent's phone once said). A pump that fails starts over by itself: the glucose beside
     * it never stops for it (#315).
     */
    suspend fun read(
        source: ReadingSource,
    ) = coroutineScope {
        (source as? PumpSourcing)?.let { ps ->
            keep("source pump") { ps.pumps.collectLatest { p -> p?.let { pumpHub.attach(it) } } }
        }
        keep("phone pump") { phonePumps.collectLatest { p -> p?.let { pumpHub.attach(it) } } }
        hubImpl.attach(source)
    }

    /**
     * What waits for the unlock: the root status bar (its settings and System UI's module) and the *Read glucose aloud*
     * shortcut (Android's shortcuts refuse a locked user). Call once the phone is unlocked, after [ready].
     */
    fun readyUnlocked() {
        root.start()
        readAloud.publish()
    }

    /**
     * The language changed (the phone's or Sukrara's own): every channel and group gets its name in the new language
     * (Android keeps the person's channel settings, only the name changes), the glucose notification and the widgets
     * are redrawn, the *Read glucose aloud* shortcut is named again. Every other notification that is up says the same in
     * the new language: the notices ([NotificationGroups.retell]) and the alerts ([AlertRuntime.retell][app.mauri.sukrara.monitor.alerts.AlertRuntime.retell]).
     */
    suspend fun onLocaleChanged() {
        Channels.create(context)
        repost()
        ticks.tryEmit(Unit)
        readAloud.publish()
        NotificationGroups.retell(context)
        context.awaitAlertsModule()?.runtime?.retell()
    }

    /**
     * The phone switched between the light and the dark theme: the widgets and the glucose notification's card are
     * pictures in one palette, so they redraw at once instead of at the next reading.
     */
    fun onThemeChanged() {
        ticks.tryEmit(Unit)
    }

    /**
     * The text size, the display size, the font or the screen may have changed: the glucose notification is posted again,
     * because what fits in its chip changed too ([ChipRoom][app.mauri.sukrara.monitor.notify.ChipRoom]).
     */
    fun onDisplayChanged() = repost()

    /**
     * The clock, Settings' 12/24-hour or the time zone changed: the widgets redraw their times at once (the notification
     * too), and a clock set back leaves out the readings from before it ([GlucoseHubImpl.onClockChanged]).
     */
    internal suspend fun onClockChanged() {
        ticks.tryEmit(Unit)
        hubImpl.onClockChanged()
    }

    internal fun onFreshnessStep() {
        freshnessTicker.fired()
        ticks.tryEmit(Unit)
    }
}

/** The `Application` gives the monitor's Android components (service, receivers) their module. */
interface MonitorHost {
    val monitor: MonitorModule

    /** Completes when the app's storage and modules are ready ([MonitorModule.ready] has run). */
    suspend fun awaitReady()

    /**
     * Completes when monitoring can run: as [awaitReady] on an unlocked phone; before the first unlock after a restart,
     * once the device-protected part is ([MonitorModule.ready]: the role and the hub).
     */
    suspend fun awaitMonitor()
}

/** Home left for this long (rotation, a quick switch) keeps the month in memory. */
private const val HISTORY_STOP_MS = 5_000L

internal val Context.monitorHost: MonitorHost get() = applicationContext as MonitorHost
