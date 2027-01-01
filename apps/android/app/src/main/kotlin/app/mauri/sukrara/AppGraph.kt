// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.content.Intent
import android.nfc.Tag
import android.view.View
import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSettingsCodec
import app.mauri.sukrara.alerts.PumpSetNow
import app.mauri.sukrara.car.CarInflow
import app.mauri.sukrara.car.CarModule
import app.mauri.sukrara.car.CarRecord
import app.mauri.sukrara.core.data.DataModule
import app.mauri.sukrara.core.data.history.FillMemory
import app.mauri.sukrara.core.data.libreview.email
import app.mauri.sukrara.core.data.readings.HistoryFence
import app.mauri.sukrara.core.data.readings.TrendReadings
import app.mauri.sukrara.core.data.settings.CarSettings
import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.data.settings.RootSettings
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.data.settings.SetReminderSettings
import app.mauri.sukrara.core.data.settings.SettingsFrom
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.data.userUnlocked
import app.mauri.sukrara.core.model.AlertControls
import app.mauri.sukrara.core.model.AppUpdates
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.core.model.LinkPath
import app.mauri.sukrara.core.model.MoveRules
import app.mauri.sukrara.core.model.PenDuplicates
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.PumpArrows
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorConflict
import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.WristPost
import app.mauri.sukrara.core.model.WristRingsLater
import app.mauri.sukrara.core.model.endsAt
import app.mauri.sukrara.core.model.flow.FlowClinic
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.keptReading
import app.mauri.sukrara.core.model.minimed.AccessReader
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.orAgain
import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpGlucose
import app.mauri.sukrara.core.model.pump.PumpLink
import app.mauri.sukrara.core.model.pump.PumpOf
import app.mauri.sukrara.core.model.pump.PumpPerson
import app.mauri.sukrara.core.model.pump.PumpRings
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.UploadHold
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.version.AppBuildInfo
import app.mauri.sukrara.feature.home.HomeAction
import app.mauri.sukrara.feature.home.MiniMedHome
import app.mauri.sukrara.feature.home.PenRead
import app.mauri.sukrara.feature.home.PhoneAppProblem
import app.mauri.sukrara.feature.home.SensorApp
import app.mauri.sukrara.feature.home.alarm.AlarmGlucose
import app.mauri.sukrara.feature.home.banners.BannerKind
import app.mauri.sukrara.feature.home.banners.BlockedTaps
import app.mauri.sukrara.feature.home.banners.HistoryPlace
import app.mauri.sukrara.feature.home.banners.PumpTip
import app.mauri.sukrara.feature.home.banners.SharingUpdateTip
import app.mauri.sukrara.feature.sensor.SensorUiModule
import app.mauri.sukrara.feature.settings.AlertPlayback
import app.mauri.sukrara.feature.settings.AlertSettingsStore
import app.mauri.sukrara.feature.settings.AppOutput
import app.mauri.sukrara.feature.settings.BackupState
import app.mauri.sukrara.feature.settings.OverviewSharing
import app.mauri.sukrara.feature.settings.SettingsModule
import app.mauri.sukrara.feature.settings.sensor.LifeRows
import app.mauri.sukrara.feature.sharing.DirectOffer
import app.mauri.sukrara.feature.sharing.EngineOwnerSharing
import app.mauri.sukrara.feature.sharing.SetupGarmin
import app.mauri.sukrara.feature.sharing.SetupModule
import app.mauri.sukrara.feature.sharing.SetupPens
import app.mauri.sukrara.feature.sharing.SetupPump
import app.mauri.sukrara.feature.sharing.SharingDeps
import app.mauri.sukrara.feature.sharing.ended
import app.mauri.sukrara.feature.sharing.setup.SetupMachine
import app.mauri.sukrara.feature.sharing.setup.SetupRecord
import app.mauri.sukrara.feature.sharing.setup.SetupStep
import app.mauri.sukrara.feature.sharing.setup.label
import app.mauri.sukrara.feature.sharing.setup.summary
import app.mauri.sukrara.feature.treatments.AndroidDraftNotice
import app.mauri.sukrara.feature.treatments.DialogPen
import app.mauri.sukrara.feature.treatments.DraftNotificationPorts
import app.mauri.sukrara.feature.treatments.SetCare
import app.mauri.sukrara.feature.treatments.TreatmentDraft
import app.mauri.sukrara.feature.treatments.TreatmentsModule
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.help.SupportKeeper
import app.mauri.sukrara.integrations.CurrentSensor
import app.mauri.sukrara.integrations.IntegrationsModule
import app.mauri.sukrara.integrations.aaps.AapsFeed
import app.mauri.sukrara.integrations.broadcasts.BcState
import app.mauri.sukrara.integrations.broadcasts.LiveReading
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareConfig
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareState
import app.mauri.sukrara.integrations.garmin.ConnectIq
import app.mauri.sukrara.integrations.garmin.GarminWatches
import app.mauri.sukrara.integrations.healthconnect.HcState
import app.mauri.sukrara.integrations.history.CareLinkImportProgress
import app.mauri.sukrara.integrations.history.LastImport
import app.mauri.sukrara.integrations.librelinkup.LluSourceConfig
import app.mauri.sukrara.integrations.librelinkup.LluSourceSettings
import app.mauri.sukrara.integrations.librelinkup.LluSourceState
import app.mauri.sukrara.integrations.libreview.LvGlucose
import app.mauri.sukrara.integrations.libreview.LvReadings
import app.mauri.sukrara.integrations.libreview.LvState
import app.mauri.sukrara.integrations.libreview.LvUnsent
import app.mauri.sukrara.integrations.localserver.LanPin
import app.mauri.sukrara.integrations.localserver.LanState
import app.mauri.sukrara.integrations.medtrum.EasyViewState
import app.mauri.sukrara.integrations.minimed.CareLinkAccount
import app.mauri.sukrara.integrations.minimed.CareLinkConfig
import app.mauri.sukrara.integrations.minimed.CareLinkSettings
import app.mauri.sukrara.integrations.minimed.CareLinkState
import app.mauri.sukrara.integrations.minimed.MiniMedApp
import app.mauri.sukrara.integrations.minimed.MiniMedSourceState
import app.mauri.sukrara.integrations.nightscout.NsState
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSite
import app.mauri.sukrara.integrations.nightscout.site.NsPump
import app.mauri.sukrara.integrations.nightscout.site.NsSourceConfig
import app.mauri.sukrara.integrations.nightscout.site.NsSourceSettings
import app.mauri.sukrara.integrations.nightscout.site.NsSourceState
import app.mauri.sukrara.integrations.omnipod.Omnipod5Memory
import app.mauri.sukrara.integrations.omnipod.Omnipod5Pump
import app.mauri.sukrara.integrations.pebble.PebbleHost
import app.mauri.sukrara.integrations.pebble.PebbleLink
import app.mauri.sukrara.integrations.pebble.PebbleMemory
import app.mauri.sukrara.integrations.pebble.PebbleOffer
import app.mauri.sukrara.integrations.tidepool.TpState
import app.mauri.sukrara.monitor.MonitorModule
import app.mauri.sukrara.monitor.alerts.AlertEventSink
import app.mauri.sukrara.monitor.alerts.AlertRecord
import app.mauri.sukrara.monitor.alerts.AlertsModule
import app.mauri.sukrara.monitor.alerts.PhoneLock
import app.mauri.sukrara.monitor.hub.MonitorRecord
import app.mauri.sukrara.monitor.notify.AboutToSound
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.MaintenanceNotice
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.notify.NotificationIds
import app.mauri.sukrara.monitor.notify.SharingLine
import app.mauri.sukrara.monitor.pumpcare.PumpClockNow
import app.mauri.sukrara.monitor.pumpcare.SetCareActions
import app.mauri.sukrara.monitor.pumpcare.SetCareInputs
import app.mauri.sukrara.monitor.pumpcare.SetCareMemory
import app.mauri.sukrara.monitor.sensorend.CalendarRecord
import app.mauri.sukrara.monitor.sensorend.SensorCalendar
import app.mauri.sukrara.monitor.sensorend.SensorEndMemory
import app.mauri.sukrara.monitor.service.AndroidAlarms
import app.mauri.sukrara.monitor.service.Readiness
import app.mauri.sukrara.monitor.service.StartReason
import app.mauri.sukrara.pen.PenLog
import app.mauri.sukrara.pen.PenNotificationPorts
import app.mauri.sukrara.pen.PenTag
import app.mauri.sukrara.pen.PenTapHint
import app.mauri.sukrara.pen.PensModule
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.AlertCodec
import app.mauri.sukrara.protocol.event.SensorLife
import app.mauri.sukrara.protocol.follow.LeaveOutbox
import app.mauri.sukrara.sensor.SensorInfo
import app.mauri.sukrara.sensor.SensorModule
import app.mauri.sukrara.sensor.SensorProfile
import app.mauri.sukrara.sensor.ble.SensorGlucose
import app.mauri.sukrara.sensor.juggluco.JugglucoStatus
import app.mauri.sukrara.sensor.juggluco.JugglucoTurns
import app.mauri.sukrara.sensor.pairing.PairingLoad
import app.mauri.sukrara.sensor.pairing.ReceiverIdState
import app.mauri.sukrara.sensor.source.ReaderApps
import app.mauri.sukrara.sensor.source.SensorSourceKind
import app.mauri.sukrara.sensor.source.SensorStatus
import app.mauri.sukrara.settings.SettingsSpec
import app.mauri.sukrara.share.FollowerModule
import app.mauri.sukrara.share.ShareOwnerModule
import app.mauri.sukrara.share.ble.AndroidNearbyCentral
import app.mauri.sukrara.share.ble.NearbyStatus
import app.mauri.sukrara.share.crypto.SdkNostrCrypto
import app.mauri.sukrara.share.follower.FollowState
import app.mauri.sukrara.share.follower.FollowerNotifications
import app.mauri.sukrara.share.follower.LeaveNotifications
import app.mauri.sukrara.share.follower.LeaveSender
import app.mauri.sukrara.share.follower.LeaveWorker
import app.mauri.sukrara.share.follower.PumpAttach
import app.mauri.sukrara.share.follower.WearerSettingsCache
import app.mauri.sukrara.share.owner.OwnerShareState
import app.mauri.sukrara.share.owner.SeenWraps
import app.mauri.sukrara.share.owner.followSource
import app.mauri.sukrara.share.owner.requests.AndroidRequestNotifications
import app.mauri.sukrara.share.transport.AndroidNetworkWatch
import app.mauri.sukrara.widgets.WidgetPlacements
import app.mauri.sukrara.widgets.WidgetsModule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant

/**
 * The app's object graph (manual DI, docs/ARCHITECTURE.md §Android DI, apps/android/README.md "DI").
 *
 * - Each area owns ONE module class in its own Gradle module (e.g. `DataModule` in `:core:data`, `MonitorModule` in
 *   `:monitor`) that builds its objects from constructor parameters. `AppGraph` only composes them, in dependency
 *   order (data → source → sensor → monitor → alerts → home → …): one `val x by lazy { XModule(…) }` block per module.
 * - Built in [App.onCreate] on the main thread, so the constructor does no I/O: everything is `lazy`, and work
 *   that reads disk happens in [monitorReady] and [ready] on the IO dispatcher.
 * - [scope] lives as long as the process; a failing child doesn't cancel the others.
 * - **Before the first unlock after a restart** ([unlocked] false, docs/30-direct-boot.md, #160) only the part that
 *   needs nothing but device-protected storage runs: the source, the hub (its readings from `HubReadings`), the sensor
 *   source, the monitor (service, glucose notification) and the alert runtime, on the wearer's phone reading its own
 *   sensor ([monitorsLocked]). Their credential-encrypted inputs (treatments, sharing, the follower engine) wait
 *   ([whenUnlocked]); nothing else is built. At the unlock ([onUnlocked]) the readings taken before it go into the
 *   history and the same graph becomes the full one: the service, the hub, the source and the alerts go on.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppGraph(
    val app: Application,
    val dispatchers: DispatcherProvider = DefaultDispatchers,
    val clock: Clock = SystemClock,
    /** The phone was unlocked since it started (credential-encrypted storage is readable). */
    private val userUnlocked: () -> Boolean = { app.userUnlocked },
) : SharingDeps {
    val scope = CoroutineScope(SupervisorJob() + dispatchers.default)

    val appVersion: String = BuildConfig.VERSION_NAME

    /** What this launch may reach (release: the public relays; debug: only the `RELAYS` command's choice). */
    val launch by lazy { LaunchPlan.of(BuildConfig.DEBUG, BuildVariant.relayChoice(app)) }

    /** The app's languages; [App] sets it on a language change so words made outside Compose are made again. */
    val locales = MutableStateFlow(app.resources.configuration.locales)

    // ---- modules (one line each; construction does no I/O) ----

    val data by lazy {
        DataModule(app, appVersion, dispatchers, clock, userUnlocked = userUnlocked).also { d ->
            // every store of readings respects the kept history's fence (the history opens after the unlock, as it)
            d.fence = { historyFence.data.first().at }
        }
    }

    /**
     * The kept history's fence (`history.json`, [HistoryFence]): set at a source change for the same person and at a
     * Sukrara link left with *Keep it* (contracts/sources/link.json `fence`, docs/44 Appendix G finding 5).
     */
    val historyFence: StateStore<HistoryFence> by lazy {
        data.typedStore("history", HistoryFence.serializer(), HistoryFence(), whenCorrupt = HistoryFence())
    }

    /** Fences the history at [at] (its last kept reading; null = none: the history went). */
    suspend fun setFence(at: Instant?) = historyFence.update { HistoryFence.at(at) }

    /**
     * The credential-encrypted storage is open to the graph: from the start on an unlocked phone; after a start before
     * the first unlock, from [onUnlocked] (the readings taken before it are in the history by then).
     */
    val unlocked: StateFlow<Boolean> get() = data.unlocked

    /** [after]'s values once [unlocked], [before] until then (an input kept in credential-encrypted storage). */
    private fun <T> whenUnlocked(
        before: T,
        after: () -> Flow<T>,
    ): Flow<T> = unlocked.flatMapLatest { if (it) after() else flowOf(before) }

    /** [after]'s values once [unlocked], nothing until then. */
    private fun <T> onceUnlocked(after: () -> Flow<T>): Flow<T> = unlocked.flatMapLatest { if (it) after() else emptyFlow() }

    /**
     * A Sukrara stream: how the other phone's readings come now (home's header mark), from the Bluetooth link and the
     * relays; null for every other source and before the unlock (the follower engine is credential-encrypted).
     */
    private fun followPath(): Flow<LinkPath?> =
        combine(spec, unlocked) { r, u -> r?.stream == true && u }
            .distinctUntilChanged()
            .flatMapLatest { on ->
                if (!on) {
                    flowOf(null)
                } else {
                    combine(follower.engine.nearbyStatus, follower.engine.state) { n, s ->
                        val relays = (s as? FollowState.Following)?.relays?.takeIf { it.isNotEmpty() }
                        LinkPath.of(n is NearbyStatus.Connected, relays?.values?.count { it.connected })
                    }
                }
            }

    /** Another glucose source was chosen or the sensor forgotten: the monitoring service picks its source again. */
    private val sourceChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /**
     * The readings (the current person's: a change of whose glucose deletes the others), with THE trend: what the
     * history, the report, the export and the uploads read.
     */
    val readings by lazy { TrendReadings(data.readings, trendUse) }

    /**
     * The *Trend arrow* in use (`glucose.trendSame`, `glucose.trend`; a follower's per *Settings from*): every read of
     * [readings] and the hub's readings comes with THE trend under it ([TrendReadings], contracts/trend).
     */
    private val trendUse by lazy { TrendReadings.use(followerSettings.settings, pumpArrows) }

    /**
     * The readings come from a pump that sends its own arrow ([PumpArrows], #289): MiniMed is the source, or the followed
     * wearer's source is (its source status; the follow is read once unlocked). What *Same as your pump* goes by: the
     * trend and the arrow's look.
     */
    val pumpArrows: Flow<Boolean> by lazy {
        combine(spec, unlocked) { s, u -> s to u }
            .distinctUntilChanged()
            .flatMapLatest { (s, u) ->
                if (s?.stream == true && u) {
                    follower.engine.state.map { PumpArrows.of(s.kind, (it as? FollowState.Following)?.source?.kind) }
                } else {
                    flowOf(PumpArrows.of(s?.kind, null))
                }
            }.distinctUntilChanged()
            .keptReading("pump arrows") { false }
            .shareIn(scope, SharingStarted.WhileSubscribed(SHARE_STOP_MS), replay = 1)
    }

    /** THE hub's readings with THE trend: what the hub, and the xDrip+ broadcast's live reading, read. */
    private val hubTrendReadings by lazy { TrendReadings(hubReadings, trendUse) }

    /**
     * THE hub's readings ([app.mauri.sukrara.core.data.readings.HubReadings]): [readings] once [unlocked], before that
     * this phone's own recent readings in device-protected storage; every own reading also stays there for the next
     * restart. A change of whose glucose clears it too.
     */
    val hubReadings by lazy { data.hubReadings() }

    /**
     * Whose glucose and where from (docs/44 "Person × Source"), as answered in setup or Settings › Source (written with
     * `source.update`); empty = not answered. Two copies, so one damaged file (reported on home) never stops
     * monitoring ([SourceStore]).
     */
    val source by lazy {
        SourceStore(
            primary = data.typedStore("source", SourceRecord.serializer(), SourceRecord(), whenCorrupt = SourceRecord()),
            backup = data.typedStore("source-backup", SourceRecord.serializer(), SourceRecord(), whenCorrupt = SourceRecord()),
        )
    }

    /**
     * What this phone is already set up to read while no answer is stored ([inferSource]); null inside = nothing (a new
     * install: setup asks), a null value = not decided yet.
     */
    private val inferred = MutableStateFlow<Inferred?>(null)

    private data class Inferred(val spec: SourceSpec?)

    /**
     * The person's side of [kind]'s sensor life (docs/44 decision 10, the source file): whose glucose THE source is, the
     * source's wear length and the manual start (only while [kind] is THE source).
     */
    fun lifeSettings(kind: SourceKind): Flow<LifeSettings> =
        combine(spec, source.data) { running, record -> record.lifeOf(kind, running) }.distinctUntilChanged()

    /** [spec] once read ([SpecLoad.spec] null = no source): screens that wait for it before drawing. */
    val specLoaded: Flow<SpecLoad> by lazy { spec.map(::SpecLoad) }

    /**
     * THE source everything runs on: the answer, else what the phone is already set up to read (an install updated
     * from before the question, a damaged file): monitoring never stops for want of an answer, and setup asks once
     * more, preselected with it. Waits for that decision (made in [monitorReady]), so nothing sees "no source" first.
     */
    val spec: Flow<SourceSpec?> by lazy {
        source.data
            .map { it.spec }
            .distinctUntilChanged()
            .flatMapLatest { s -> if (s != null) flowOf(s) else inferred.filterNotNull().map { it.spec } }
            .distinctUntilChanged()
    }

    /**
     * [spec] for everything that leaves this phone (sharing, uploads, the local servers, Health Connect, broadcasts, the watch): null
     * while a change of whose glucose isn't finished ([outgoingSource], #402). A new sender takes this, never [spec].
     */
    val outgoing: Flow<SourceSpec?> by lazy { outgoingSource(source.data, inferred.filterNotNull().map { it.spec }) }

    /** Whether all that is stored here is of the person shown now ([outgoing]'s gate alone). */
    private val settled: Flow<Boolean> by lazy { source.data.map { it.settled }.distinctUntilChanged() }

    /** While a change of whose glucose isn't finished, its moment: what is older is the person's before. */
    private val leftAt: Flow<Instant?> by lazy {
        source.data.map { r -> r.leftAt.takeIf { it > 0 }?.let(Instant::ofEpochMilli) }.distinctUntilChanged()
    }

    /** That change couldn't be finished for a while (a full phone): home says what waits for it. */
    val changeUnfinished: Flow<Boolean> by lazy {
        settled.transformLatest { done ->
            if (!done) delay(CHANGE_LASTS_MS)
            emit(!done)
        }
    }

    /**
     * What this phone reads when no answer is stored ([inferredSource]): following another Sukrara (once unlocked: the
     * follow is credential-encrypted), what it read itself last (once unlocked: the history), a sensor pairing,
     * Juggluco on this phone after setup began (its welcome answered), else whose the history is. Not a migration:
     * today's facts of the modules that hold them, read again at every start, so a damaged source file never stops
     * monitoring either. Nothing found = a new install (setup asks).
     */
    private suspend fun inferSource() {
        if (source.data.first().spec != null) return run { inferred.value = Inferred(null) }
        val open = unlocked.value
        val found =
            inferredSource(
                following = { open && follower.engine.isFollowing() },
                readings = if (open) data.readings else null,
                paired = { sensor.pairings.exists() },
                jugglucoAfterSetup = {
                    open &&
                        setup.setupStore.data
                            .first()
                            .completed
                            .isNotEmpty() &&
                        jugglucoInstalled()
                },
            )
        inferred.value = Inferred(found)
    }

    /**
     * The sensor screens chose another source (pairing a sensor, *Use Juggluco*), stored for the same person. A kind that
     * can't bring that person's glucose would change whose glucose and delete their history: never done here, unasked
     * (the new-sensor flow opens setup's source step for that, with *Delete the earlier history?*: Appendix G finding 11).
     */
    private suspend fun setSourceKind(kind: SourceKind) {
        val person = spec.first()?.person ?: Person.Yours
        val next = SourceSpec.of(person, kind)
        if (next == null) {
            data.diagLog.log("source", "kept: ${kind.id} can't bring ${person.id} glucose")
            return
        }
        setup.sources.set(next)
    }

    /** The Nightscout source's site and treatments switch, kept in [source] next to the answer. */
    val nightscoutSourceConfig: NsSourceConfig =
        object : NsSourceConfig {
            override val data: Flow<NsSourceSettings> =
                source.data.map { NsSourceSettings(it.nightscoutUrl, it.nightscoutTreatments) }.distinctUntilChanged()

            override suspend fun set(settings: NsSourceSettings) =
                source.update { it.copy(nightscoutUrl = settings.url, nightscoutTreatments = settings.treatments) }
        }

    /**
     * Whose glucose shows and where from, for THE rule of whose pump shows ([app.mauri.sukrara.core.model.pump.PumpPerson]):
     * a Nightscout site's pump is that site's person's alone.
     */
    private val pumpGlucose: Flow<PumpGlucose?> by lazy {
        combine(spec, source.data) { s, r ->
            s?.let {
                val root = if (it.kind == SourceKind.Nightscout) NightscoutSite.parse(r.nightscoutUrl).root else ""
                r.pumpGlucose(it, root.takeIf(String::isNotEmpty)?.let(NsPump::sourceId))
            }
        }.distinctUntilChanged()
    }

    /** Where the glucose goes on to (the clinic), and whether the maps may suggest it: not once its tip is closed. */
    private val flowClinic: Flow<FlowClinic> by lazy {
        combine(integrations.clinicSends, integrations.clinicUploadSet, home.bannerMemory.data) { sends, set, memory ->
            FlowClinic(sends, suggest = set == false && !memory.dismissed(BannerKind.ShareWithClinic, clock.now()))
        }.distinctUntilChanged()
    }

    /** The pump used, whose it is, and the sensor and the pump as Settings › Source shows them. */
    val pump: AppPump by lazy {
        AppPump(
            data.settings,
            spec,
            pumpGlucose,
            flow { emitAll(monitor.hub.state) },
            flow { emitAll(monitor.pumpHub.state) },
            easyView = { integrations.medtrumPump.view },
            omnipodBlocked = {
                integrations.omnipod5.view
                    .map { v -> v.on && (!v.access || v.words == false) }
                    .distinctUntilChanged()
            },
            miniMed = {
                combine(
                    source.data.map { it.careLinkOnly },
                    spec,
                    integrations.miniMedSource.page.map { it.channel },
                    integrations.careLinkChannel.health,
                ) { only, s, channel, careLink ->
                    if (s?.kind == SourceKind.MiniMed) {
                        MiniMedWays(channel.takeIf { s.person == Person.Yours && !only }, careLink)
                    } else {
                        MiniMedWays()
                    }
                }.distinctUntilChanged()
            },
            sensor = { sensorSettings.state },
            clinic = { flowClinic },
            other = {
                follower.engine.state
                    .map { (it as? FollowState.Following)?.source }
                    .distinctUntilChanged()
            },
            changed = { chosen -> forgetRings { chosen } },
        )
    }

    /** What says that a pump is used here while none was chosen; null = one was (*No pump* too), or someone else's glucose shows. */
    val pumpSigns: Flow<PumpSigns?> by lazy {
        combine(
            combine(pump.chosen, spec, ::Pair),
            combine(data.earlierSwitch("graph", "pumpUser"), data.earlierSwitch("integrations", "pumpOmnipod5"), ::Pair),
            combine(integrations.medtrumPump.view.map { it.signedIn }, monitor.pumpHub.state, ::Pair),
            combine(mySets.map { it.isNotEmpty() }, data.treatments.since(clock.now().minusSeconds(SetCare.RECENT_S))) { mine, log ->
                mine || PumpCard.siteEntries(log).any { !it.deleted }
            },
        ) { (chosen, s), (user, omnipod5), (easyView, read), sets ->
            PumpSigns(
                switched = user,
                omnipod5 = omnipod5,
                miniMed = s?.kind == SourceKind.MiniMed,
                medtrum = easyView,
                heard = read.status != null || read.withheld.isNotEmpty(),
                sets = sets,
            ).takeIf { it.counts(chosen, s) }
        }.distinctUntilChanged()
    }

    /**
     * A pump is used by the person whose glucose shows (chosen, or only signs of one; followed, a set change in the log or a
     * pump nobody said is theirs) and the hub has nothing of it: no surface says *Take insulin* then
     * ([GlucoseHubImpl.setPumpUnheard][app.mauri.sukrara.monitor.hub.GlucoseHubImpl.setPumpUnheard]).
     */
    val pumpUnheard: Flow<Boolean> by lazy {
        combine(
            pump.system,
            pumpSigns,
            spec,
            monitor.pumpHub.state,
            data.treatments.since(clock.now().minusSeconds(SetCare.RECENT_S)),
            PumpUnheard::of,
        ).distinctUntilChanged()
    }

    /**
     * Home's *Choose your pump*: the signs without an answer, while no pump's data shows (a pump that speaks answers by itself,
     * and has a moment to after a start).
     */
    private val pumpTip: Flow<PumpTip?> by lazy {
        combine(
            pumpSigns,
            monitor.pumpHub.state
                .map { it.status != null }
                .distinctUntilChanged(),
        ) { signs, shows ->
            signs?.takeIf { !shows }?.let { PumpTip(it.pump) }
        }.distinctUntilChanged()
            .transformLatest { tip ->
                if (tip != null) delay(PUMP_SPEAKS_MS)
                emit(tip)
            }
    }

    /** The pump in use beside your own glucose, for [ringsHold]; null = none, or not known yet (then nothing holds). */
    private val alarmPump = MutableStateFlow<PumpSystem?>(null)

    /** Whether where the alarms ring, answered about [answeredFor], still holds (SPEC §2 "Alert sources"). */
    private fun ringsHold(
        answeredFor: String,
        now: Long,
    ) = PumpRings.holds(answeredFor, alarmPump.value, monitor.pumpHub.state.value, now)

    /**
     * Where the alarms ring was answered about another pump than [pump] ("" = none): the answer goes, every alert rings as set
     * and home asks again, also when its tip was closed for the pump before. [pump] is read after the answer, and only the
     * answer it was read for goes: one given about a pump chosen meanwhile stays.
     */
    private suspend fun forgetRings(pump: suspend () -> String) {
        val said = alerts.store.settings.first()
        if (said.rings.isEmpty()) return
        val now = pump()
        if (now.isNotEmpty() && said.ringsPump == now) return
        alerts.store.updateSettings {
            if (it.rings == said.rings && it.ringsPump == said.ringsPump) it.copy(rings = emptySet()) else it
        }
        askRingsAgain()
    }

    private suspend fun askRingsAgain() = home.bannerMemory.update { it.restore(BannerKind.AlertSources) }

    /**
     * However the pump in use changed (chosen, with the glucose's source, with the person shown, an earlier version's answer
     * that names none): an answer about another one goes.
     */
    private suspend fun keepRings() =
        combine(
            pump.alarms,
            alerts.store.settings
                .map { it.rings to it.ringsPump }
                .distinctUntilChanged(),
        ) { p, _ -> p }
            .collect {
                alarmPump.value = PumpSystem.of(it)
                // not [it]: right after a choice the settings can come here first, with the pump before
                forgetRings { pump.alarms.first() }
            }

    /**
     * The person said whose pump source [pump] is ([PumpPerson]): the one's whose glucose shows ([same]) or someone else's,
     * whose rows go from the stores once it is off the card.
     */
    suspend fun answerPump(
        pump: String,
        same: Boolean,
    ) {
        source.update { it.answerPump(pump, same) }
        // an account's pump shows from this yes on: where the alarms ring was said of none, or of the person's before
        if (same && PumpPerson.of(pump) == PumpOf.Account) forgetRings { "" }
        if (!same) monitor.pumpHubImpl.restart(pump)
    }

    /** Omnipod 5 was installed again: what was said of it goes, and it is off the card before its first post is read. */
    private suspend fun omnipod5Again() {
        source.update { it.askPumpAgain(Omnipod5Pump.ID) }
        if (Omnipod5Pump.ID !in source.data.first().pumpWhose) return
        withTimeoutOrNull(OFF_CARD_MS) { monitor.pumpHub.state.first { it.source?.id != Omnipod5Pump.ID } }
    }

    /**
     * A follow is left with its history, or begins: another person's data is here from now on. What was said of a pump was of the one
     * before, and their rows go; what a watch still has of theirs is no longer taken ([SourceRecord.cameAt]) nor offered to log.
     */
    private suspend fun forgetPump() {
        source.update { it.anotherShown().copy(cameAt = clock.now().toEpochMilli()) }
        integrations.leaveWatches()
        monitor.pumpHubImpl.forget()
    }

    /** Whom the LibreLinkUp source reads, kept in [source] next to the answer. */
    val libreLinkUpConfig: LluSourceConfig =
        object : LluSourceConfig {
            override val data: Flow<LluSourceSettings> =
                source.data.map { LluSourceSettings(it.libreLinkUpPatient) }.distinctUntilChanged()

            override val person: Flow<Person?> = source.data.map { it.spec?.person }.distinctUntilChanged()

            override suspend fun set(settings: LluSourceSettings) =
                source.update { r ->
                    val next = r.copy(libreLinkUpPatient = settings.patient)
                    if (settings.patient == r.libreLinkUpPatient) next else next.maybeAnother(SourceKind.LibreLinkUp)
                }
        }

    /** Which account the Dexcom Share source reads, kept in [source] next to the answer. */
    val dexcomShareConfig: DexcomShareConfig =
        object : DexcomShareConfig {
            override val account: Flow<String> = source.data.map { it.dexcomShareAccount }.distinctUntilChanged()

            override suspend fun set(
                account: String,
                samePerson: Boolean,
            ) = source.update { r ->
                val next = r.copy(dexcomShareAccount = account)
                // signing out says nothing of another person
                val another = account.isNotEmpty() && account != r.dexcomShareAccount
                if (another && !samePerson) next.maybeAnother(SourceKind.DexcomShare) else next
            }
        }

    /**
     * THE switch between your MiniMed's two ways (schema `source.careLinkOnly`): [on] = MiniMed Mobile's notification is
     * read too (*MiniMed Mobile + CareLink*), off = CareLink alone (*MiniMed CareLink*). The CareLink sign-in stays
     * either way. Home's tip, Settings › Source's switch and the picker's two rows all end here.
     */
    suspend fun readMiniMedNotification(on: Boolean) = source.update { it.copy(careLinkOnly = !on) }

    /** The MiniMed source's CareLink channel reads while MiniMed is the source; its country and whose glucose. */
    val careLinkConfig: CareLinkConfig =
        object : CareLinkConfig {
            override val data: Flow<CareLinkSettings?> =
                source.data
                    .map { r ->
                        CareLinkSettings(r.careLinkCountry, r.careLinkPatient, r.careLinkTreatments).takeIf {
                            r.spec?.kind ==
                                SourceKind.MiniMed
                        }
                    }.distinctUntilChanged()

            override suspend fun setPatient(patient: String) =
                source.update { r ->
                    val next = r.copy(careLinkPatient = patient)
                    if (patient == r.careLinkPatient) next else next.maybeAnother(SourceKind.MiniMed)
                }

            override suspend fun anotherAccount() = source.update { it.maybeAnother(SourceKind.MiniMed) }

            override suspend fun setCountry(country: String) = source.update { it.copy(careLinkCountry = country) }

            override suspend fun setTreatments(on: Boolean) = source.update { it.copy(careLinkTreatments = on) }
        }

    /**
     * The app on this phone that starts a new sensor for your glucose from [s], with its package: someone else's sensor is
     * started on their phone, a Nightscout site doesn't say its app, and Sukrara's own sensor is paired here.
     */
    private fun sensorApp(s: SourceSpec?): Pair<SensorApp, String>? {
        if (s?.person != Person.Yours) return null
        val a =
            when (s.kind) {
                SourceKind.MiniMed -> SensorApp.MiniMedMobile
                SourceKind.LibreLinkUp -> SensorApp.Libre
                SourceKind.DexcomApp, SourceKind.DexcomShare -> SensorApp.Dexcom
                SourceKind.PhoneApp -> SensorApp.Juggluco
                SourceKind.Nightscout, SourceKind.Sensor, SourceKind.Sukrara -> return null
            }
        return sensorApp(a)?.let { a to it }
    }

    private fun sensorApp(a: SensorApp): String? =
        when (a) {
            SensorApp.MiniMedMobile -> integrations.miniMedPhone.installed()
            SensorApp.Libre -> ReaderApps.OFFICIAL.firstOrNull(::appInstalled)
            SensorApp.Dexcom -> Service.Dexcom.packages.firstOrNull(::appInstalled)
            SensorApp.Juggluco -> JUGGLUCO_PACKAGE
        }?.takeIf { launch(it) != null }

    private fun launch(pkg: String): Intent? =
        app.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun jugglucoInstalled(): Boolean = app.packageManager.getLaunchIntentForPackage(JUGGLUCO_PACKAGE) != null

    /** THE one wake-up of everything that waits for something outside the phone (the sources, the link, the sensor). */
    private val wakes = Wakes(android.os.SystemClock::elapsedRealtime, AndroidAlarms(app)::sourceRead)

    val sensor: SensorModule by lazy {
        SensorModule(
            context = app,
            secure = data.secureStore,
            // losing it only asks for the LibreView sign-in again
            receiverIds = data.typedStore("receiver-ids", ReceiverIdState.serializer(), ReceiverIdState(), ReceiverIdState()),
            libreViewLogin = data.libreViewLogin,
            // Juggluco on this phone is read through the sensor module's source; every other source reads the sensor
            sourceKind = spec.map { if (it?.kind == SourceKind.PhoneApp) SensorSourceKind.Juggluco else SensorSourceKind.Direct },
            http = data.http,
            clock = clock,
            dispatchers = dispatchers,
            // a takeover from the Libre app: LibreLinkUp's sensor start, should the sensor's answer lack one
            knownStart = {
                if (spec.first()?.kind == SourceKind.LibreLinkUp) {
                    integrations.libreLinkUpSource.sensorLife
                        .first()
                        ?.start
                        ?.epochSecond
                } else {
                    null
                }
            },
            libreViewServer = BuildVariant.libreLinkUpServer(app),
            jugglucoWearMin = { jugglucoWear.value },
            // a lost memory reads Juggluco's history once more (what is stored already isn't added twice)
            jugglucoHistory = data.typedStore("juggluco-history", FillMemory.serializer(), FillMemory(), whenCorrupt = FillMemory()),
            // a lost memory: the sensor that has run longest counts, as the first time
            jugglucoSensors =
                data.typedStore("juggluco-sensors", JugglucoTurns.serializer(), JugglucoTurns(), whenCorrupt = JugglucoTurns()),
            wakes = wakes,
            // the pairing is saved: a storage that refuses this must not stop it
            scanned = {
                try {
                    monitor.hubImpl.sensorScanned()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    data.diagLog.log("monitor", "the scan isn't noted: ${e.javaClass.simpleName}")
                }
            },
            diag = { data.diagLog.log("sensor", it) },
        )
    }

    /**
     * How long a sensor read through Juggluco lasts (Settings › Sensor › *Lasts*): read at each connection; a change
     * while Juggluco is the source reconnects, so the end moves at once.
     */
    private val jugglucoWear: StateFlow<Int> by lazy {
        var read = false
        lifeSettings(SourceKind.PhoneApp)
            .map { it.wearMin }
            .distinctUntilChanged()
            .onEach {
                // a change, not the first read at start
                if (read && spec.first()?.kind == SourceKind.PhoneApp) sensor.source.retry()
                read = true
            }.keptReading("sensor wear")
            .stateIn(scope, SharingStarted.Eagerly, SensorTiming.DEFAULT_WEAR_MIN)
    }

    val monitor: MonitorModule by lazy {
        MonitorModule(
            context = app,
            scope = scope,
            dispatchers = dispatchers,
            clock = clock,
            // THE trend on every reading the hub reads (the card, every surface, the glucose notification, the alerts)
            readings = hubTrendReadings,
            // a damaged record keeps the no-data alarm armed (from now) instead of silently disarming it
            record =
                data.typedStore(
                    "monitor-record",
                    MonitorRecord.serializer(),
                    MonitorRecord(),
                    whenCorrupt = MonitorRecord(startedAtEpochMs = clock.now().toEpochMilli()),
                ),
            spec = spec,
            source = ::readingSource,
            readiness = ::sourceReadiness,
            wakes = wakes,
            settings = followerSettings.settings,
            // before the unlock the treatments are locked away: the card shows none (they come at the unlock)
            treatments = cardTreatments,
            graphConfig = graphConfig,
            // cold: the owner engine is built when the service first draws the notification (not before the unlock: the
            // sharing identity is credential-encrypted)
            sharing =
                whenUnlocked(null) {
                    combine(
                        flow {
                            val owner = shareOwner.ownerEngine
                            emitAll(
                                combine(owner.state, owner.nearbyLinks) { s, links ->
                                    (s as? OwnerShareState.Sharing)?.let { SharingLine(it.followers.count { f -> f.active }, links.size) }
                                },
                            )
                        },
                        // the Nightscout API open to the home Wi-Fi: said on the notification while it listens there
                        flow { emitAll(integrations.nightscoutApi.lan) }.map { it is LanState.Listening },
                    ) { line, wifi -> if (line == null && !wifi) null else (line ?: SharingLine(0, 0)).copy(wifi = wifi) }
                        .distinctUntilChanged()
                },
            sourceChanges = sourceChanges,
            // an import added readings, or a damaged history got its rows back
            historyChanges = merge(onceUnlocked { flow { emitAll(integrations.historyAdded) } }, data.historyBroughtBack),
            // monitoring that began before the first unlock reads the stored days as soon as they open (#315)
            historyOpen = unlocked,
            rawReadings = hubReadings,
            // AAPS's broadcast, unless another pump (or none) was chosen
            phonePumps = combine(AapsFeed.pumps, pump.aaps) { p, on -> p.takeIf { on } }.distinctUntilChanged(),
            pumpGlucose = pumpGlucose,
            madeUpPumps = BuildVariant.madeUpPumps,
            sourceLost = { data.sourceLost },
            diag = { data.diagLog.log("monitor", it) },
        )
    }

    /** Sukrara on a Pebble once the integrations run: a ring before that is a notification as ever. */
    private val pebbleNow = MutableStateFlow<PebbleLink?>(null)

    /** The same for the alerts: what rings before it runs reaches the watch then, where the alerts go to one. */
    private val wrist = WristRingsLater()

    /** This phone's alerts go to a Pebble: they are notifications of their own, for when Sukrara isn't open there. */
    private val alertsOnPebble = pebbleNow.flatMapLatest { it?.state?.map { s -> s.alerts } ?: flowOf(false) }.distinctUntilChanged()

    /** What the Pebble app's messages need; null = not started yet: the watch keeps them and tries again. */
    val pebbleIncoming: PebbleHost.Incoming?
        get() = pebbleNow.value?.let { PebbleHost.Incoming(it, scope) }

    val alerts: AlertsModule by lazy {
        AlertsModule(
            context = app,
            hub = monitor.hub,
            alertSettings = followerSettings.settings,
            // a damaged record starts the machine over; the hub re-arms it as soon as the service runs
            alertRecord = data.typedStore("alert_state", AlertRecord.serializer(), AlertRecord(), whenCorrupt = AlertRecord()),
            // a damaged memory can only repeat a sensor-end warning
            sensorEndRecord = data.typedStore("sensor_end", SensorEndMemory.serializer(), SensorEndMemory(), SensorEndMemory()),
            // before the unlock no dose or carbs mute an alert (they are locked away): an alert may ring that a treatment
            // would have muted, never the other way round
            treatments = recentTreatments,
            // the alert alarm found the service dead: bring it back (a refusal shows "Monitoring stopped")
            restarter = { startMonitoring(StartReason.AlertCheck) },
            clock = clock,
            // the diagnostic log; every line reaches logcat too (AlertsModule)
            diagLog = { data.diagLog.log("alerts", it) },
            logEvent = { data.diagLog.log("alerts", it) },
            scope = scope,
            dispatchers = dispatchers,
            needsBluetooth = needsBluetooth(),
            // a follower's runtime: the mirrored values *Settings from* chooses and the wearer's `alert` events (its own
            // mute stays here)
            wearerSettings = followerSettings.alertMirror,
            remoteEvents =
                onceUnlocked {
                    flow {
                        emitAll(
                            follower.engine.alerts,
                        )
                    }
                }.mapNotNull { AlertEvent.decode(AlertCodec.encode(it)) },
            // the wearer's pump alarms from the newest pump event (contracts/alerts/SPEC.md §8): this phone's to ring
            // only while it follows someone
            pumpAlarms = onceUnlocked { flow { emitAll(follower.engine.pumpAlarms) } },
            // the wearer's `alert` events (what its rules decide without this phone's actions, escalations included) to
            // every follower at once, over the relays and Bluetooth (PROTOCOL-v2 "Alerts"); none before the unlock (the
            // sharing identity is credential-encrypted): followers then get the readings at the unlock
            events =
                object : AlertEventSink {
                    override fun publish(event: AlertEvent) {
                        if (unlocked.value) {
                            // a follower's phone rings by it: tried again while it is still news, and told if it can't go
                            val by = clock.now() + ALERT_NEWS
                            scope.keep("alert to followers", vital = true) {
                                if (clock.now().isBefore(by)) {
                                    shareOwner.ownerEngine.publishAlert(AlertCodec.decode(AlertEvent.encode(event)))
                                }
                            }
                        }
                    }

                    // the history line says *your followers were told* only while someone follows (a follower that left
                    // isn't counted: PROTOCOL-v2 "Leave")
                    override fun listening(): Boolean =
                        unlocked.value && shareOwner.ownerEngine.running && shareOwner.ownerEngine.followerCount() > 0
                },
            // a low-side alert's *Log carbs* only where it opens the dialog (never before the unlock: the log is locked)
            wrist = wrist,
            onPebble = alertsOnPebble,
            canLogTreatments = { userUnlocked() && runCatching { treatments.canAdd() }.getOrDefault(false) },
            // the glucose notification IS the alert while one is up (docs/36), unless *Separate alert notifications*
            glucose = monitor.notification,
            warmup = monitor.notification,
            // the set's reminders and the reservoir prompt: inputs once the stores are open (the pump hub replayed, the
            // log unlocked), so a restart never takes the set for a new one
            setCareRecord = data.typedStore("set_care", SetCareMemory.serializer(), SetCareMemory(), SetCareMemory()),
            setCareInputs =
                flow {
                    ready.await()
                    emitAll(setCareInputs())
                },
            setCareActions =
                object : SetCareActions {
                    override suspend fun changed(at: Long?) = treatments.sets.changed(at?.let(Instant::ofEpochSecond)) != null

                    override suspend fun turnOff() {
                        val c = SetReminderSettings.flow(data.settings).first()
                        SetReminderSettings.set(data.settings, c.copy(on = false))
                    }

                    override suspend fun clockOff() = data.settings.set(GraphSettings.Pump.ClockPrompt, false)
                },
            // the unexplained-high checklist (contracts/alerts/SPEC.md §9): her own glucose with a pump (she said so, or
            // one is linked or a set is logged) and when the set went in
            pumpSet =
                flow {
                    ready.await()
                    emitAll(
                        combine(setCareInputs(), GraphSettings.usesPump(data.settings)) { i, user ->
                            if (i.wearer && (user || i.site != null)) PumpSetNow(i.site?.start) else null
                        },
                    )
                },
            ringsPump = { pump.alarms.first() },
            ringsHold = ::ringsHold,
        )
    }

    /** What the set's reminders plan with: the wearer's set now (the card's), the pump's refills and insulin left. */
    internal fun setCareInputs(): Flow<SetCareInputs> =
        combine(
            monitor.hub.state
                .map { it.spec?.owner == true }
                .distinctUntilChanged(),
            monitor.pumpHub.state,
            data.treatments.since(clock.now().minusSeconds(SetCare.RECENT_S)),
            graphConfig.map { it.pumpParams() }.distinctUntilChanged(),
            // the new-time-zone prompt: the pump's clock as CareLink last placed it (UTC − pump-local, negated)
            combine(careLinkClock(), pump.chosen.map { it == PumpSystem.NONE }.distinctUntilChanged(), ::Pair),
        ) { owner, pump, tr, params, (pumpClock, none) ->
            val now = clock.now().epochSecond
            // no pump (she says so, and none is linked): nothing to remind about; her changes stay in the log. Until she says
            // anything (an update) the set she logged goes on being counted
            val site = if (pump.source == null && none) null else PumpCard.site(pump, now, params, PumpCard.siteEntries(tr))
            SetCareInputs(
                wearer = owner,
                site = site,
                refill =
                    pump.parts
                        .filter {
                            it.kind == PartKind.Insulin && it.by == PartBy.Pump && it.start <= now
                        }.maxOfOrNull { it.start },
                units = pump.status?.insulin?.units,
                unitsT = pump.status?.insulin?.t,
                clock = pumpClock.takeIf { pump.source?.id == "minimed" },
            )
        }

    /** The CareLink channel's state (its pump clocks too: the new-time-zone prompt reads them). */
    private val careLinkState by lazy {
        data.typedStore("carelink-source", CareLinkState.serializer(), CareLinkState(), whenCorrupt = CareLinkState())
    }

    /** CareLink's newest pump clock ([PumpClockNow]; null = none): the channel's last anchor. */
    private fun careLinkClock(): Flow<PumpClockNow?> =
        careLinkState.data
            .map { s ->
                s.clocks.anchors
                    .lastOrNull()
                    ?.let { PumpClockNow(-it.offsetS, it.lastS) }
            }.distinctUntilChanged()

    /**
     * A follower's *Settings from*: the settings the cards, the notification and the alerts use (the wearer's, the
     * defaults or this phone's own for the mirrored rows). Inputs are cold, so building it builds nothing else.
     */
    val followerSettings: FollowerSettingsBridge by lazy {
        FollowerSettingsBridge(
            own = data.settings,
            alerts =
                object : FollowerSettingsBridge.AlertsAccess {
                    override val settings get() = alerts.store.settings

                    override suspend fun update(transform: (AlertSettings) -> AlertSettings) = alerts.store.updateSettings(transform)
                },
            role = spec,
            unlocked = unlocked,
            wearer = flow { emitAll(follower.engine.wearerSettings) },
            wearerName = flow { emitAll(monitor.hub.state) }.map { it.link?.wearerName }.distinctUntilChanged(),
        )
    }

    /**
     * THE updater of the GitHub version (#188, `:update`: the daily check, the notification, the checked install); null
     * in the Google Play build (Play brings the updates). [App] starts it.
     */
    val updates: AppUpdates? by lazy { Store.updates(this) }

    /**
     * The suggestion to turn the updater's daily check on (it is opt-in): setup's step, home's and the Settings
     * start page's banner; null without an updater (the Google Play build).
     */
    val updateSuggestion: UpdateSuggestion? by lazy {
        updates?.let { UpdateSuggestion(data.settings, { home.bannerMemory }, clock, scope) }
    }

    val settingsUi by lazy {
        SettingsModule(
            // the pages show the settings in use (a follower's mirrored rows per *Settings from*); writes go to this phone's own
            settings = followerSettings.settings,
            alertSettings =
                object : AlertSettingsStore {
                    override val settings = alerts.store.settings

                    override suspend fun update(transform: (AlertSettings) -> AlertSettings) = alerts.store.updateSettings(transform)
                },
            alertControls = alerts.controls,
            alertState = monitor.hub.state.map { it.alerts },
            readiness = alerts.readiness,
            appVersion = appVersion,
            appBuild = AppBuildInfo.build(app),
            clock = clock,
            sensor = monitor.hub.state.map { it.sensor },
            recent =
                monitor.hub.state
                    .map { it.recent }
                    .distinctUntilChanged(),
            // Settings › Metrics' coverage (a metric hidden for want of readings says why)
            stored = { from -> data.readings.window(from) },
            systemAccess = monitor.root.access,
            car = { car.port },
            distribution = Store.distribution,
            carSetup = Store.CAR_SETUP,
            updates = { updates },
            pensAvailable = { pens.available() },
            pens = { pens.port.takeIf { pens.available() } },
            // until a pump source ships (docs/54 I1) only debug builds, with their synthetic pump, have the pump's page
            pumpOffered = PUMP_OFFERED,
            alertsOnPebble = alertsOnPebble,
            infusionSet = infusionSet,
            pump = monitor.pumpHub.state,
            sourceNow = flow { emitAll(pump.now) },
            hiddenCountdowns = alerts.sensorEnd.hidden,
            clinicBanner =
                combine(integrations.clinicUploadSet, home.bannerMemory.data) { set, memory ->
                    set == false && !memory.dismissed(BannerKind.ShareWithClinic, clock.now())
                },
            dismissClinicBanner = { scope.launch { home.bannerMemory.update { it.dismiss(BannerKind.ShareWithClinic, clock.now()) } } },
            restoreClinicBanner = { scope.launch { home.bannerMemory.update { it.restore(BannerKind.ShareWithClinic) } } },
            // while Settings' Finish setup names the updates step, its own banner doesn't ask the same again
            updatesBanner =
                updateSuggestion?.banner?.let { banner ->
                    combine(banner, setup.extrasLeft) { on, left -> on && SetupStep.Updates !in left }
                } ?: flowOf(false),
            turnOnUpdates = { updateSuggestion?.turnOn() },
            dismissUpdatesBanner = { updateSuggestion?.dismiss() },
            restoreUpdatesBanner = { updateSuggestion?.restore() },
            closedTips = home.bannerMemory.data.map { it.closed },
            // setup's optional steps left for later (#181): Settings' *Finish setup* row
            setupExtras = setup.extrasLeft.map { left -> left.takeIf { it.isNotEmpty() }?.summary(app) },
            restoreClosedTips = { scope.launch { home.bannerMemory.update { it.restoreAll() } } },
            sensorCalendar = { sensorCalendar },
            sensorLook = flow { emitAll(sensorSettings.state) }.map { it.worn.look }.distinctUntilChanged(),
            // Share with apps' rows, which the settings search finds too (their strings are :integrations')
            moreSearch = AppsSearch.entries(pebble = PebbleOffer.on(AppBuildInfo.build(app))),
            source = spec,
            sourceName = flow { emitAll(monitor.hub.state) }.map { it.name }.distinctUntilChanged(),
            pumpArrows = pumpArrows,
            accessReader =
                combine(source.data.map { it.careLinkOnly }, flow { emitAll(pump.now) }) { careLinkOnly, now ->
                    AccessReader.of(now.spec, careLinkOnly, now.pump)
                }.distinctUntilChanged(),
            advanced = {
                AppAdvanced(
                    spec,
                    shareOwner.ownerEngine,
                    follower.engine,
                    shareOwner.crypto,
                    data.diagLog,
                    // an imported alert settings value passes their codec (SPEC §3) or is refused; where the alarms ring was
                    // said of the pump beside another phone, or an earlier one: asked again here
                    data.settingsTransfer(
                        mapOf(
                            "alerts:alerts" to { t ->
                                AlertSettingsCodec.decode(t)?.let { s ->
                                    scope.launch { askRingsAgain() }
                                    AlertSettingsCodec.encode(s.copy(rings = emptySet(), ringsPump = ""))
                                }
                            },
                        ),
                    ),
                    monitor.notification.counts,
                    { data.readings.spanOf(setOf(SourceId.Relay)).count },
                )
            },
            overviewSharing =
                combine(spec, shareOwner.ownerEngine.state) { r, own ->
                    val sharing = own as? OwnerShareState.Sharing
                    val backup =
                        when (own) {
                            is OwnerShareState.Sharing -> if (own.backedUp) BackupState.Saved else BackupState.NotSaved
                            is OwnerShareState.IdentityUnreadable -> BackupState.Unreadable
                            is OwnerShareState.AnotherAppSharingAsYou -> BackupState.Paused
                            OwnerShareState.Loading, OwnerShareState.NoIdentity -> BackupState.NoIdentity
                        }
                    OverviewSharing(r?.owner != false, sharing?.profile?.name, sharing?.profile?.avatar, backup)
                },
            alertPlayback =
                object : AlertPlayback {
                    override fun play(
                        kind: AlertKind,
                        pack: String,
                        alarm: Boolean,
                        vibrate: Boolean,
                    ) = alerts.tryOut.play(kind, pack, alarm, vibrate)

                    override fun stop() = alerts.tryOut.stop()

                    override fun silenced(
                        kind: AlertKind,
                        alarm: Boolean,
                    ) = alerts.tryOut.silenced(kind, alarm)

                    override fun soundChosenInAndroid(
                        kind: AlertKind,
                        alarm: Boolean,
                    ) = alerts.tryOut.soundChosenInAndroid(kind, alarm)

                    override fun sendTest(
                        kind: AlertKind,
                        settings: AlertSettings,
                    ) = alerts.tryOut.sendTest(kind, settings)

                    override fun channelId(
                        kind: AlertKind,
                        alarm: Boolean,
                    ) = alerts.tryOut.channelId(kind, alarm)
                },
            featureChecks = { featureChecks },
            appsShared =
                integrations.summary.map { s ->
                    setOfNotNull(
                        AppOutput.LibreView.takeIf { s.libreView },
                        AppOutput.NightscoutUpload.takeIf { s.nightscoutUpload },
                        AppOutput.XdripServer.takeIf { s.xdripServer },
                        AppOutput.NightscoutApi.takeIf { s.nightscoutApi },
                        AppOutput.Tidepool.takeIf { s.tidepool },
                        AppOutput.Broadcasts.takeIf { s.broadcastApps > 0 },
                        AppOutput.HealthConnect.takeIf { s.healthConnect },
                    )
                },
            settingsFrom = followerSettings,
        )
    }

    /** Uploads, the local xDrip+ server and export (each off until switched on in Settings › Share with apps). */
    val integrations: IntegrationsModule by lazy {
        IntegrationsModule(
            context = app,
            settings = data.settings,
            secure = data.secureStore,
            // losing it only costs one comparison with the site (nothing is sent twice: the site is checked first)
            nightscoutState = data.typedStore("nightscout-upload", NsState.serializer(), NsState(), whenCorrupt = NsState()),
            // a lost state re-sends nothing old (each part starts again from now) but can't retract versions sent before
            libreViewState = data.typedStore("libreview-upload", LvState.serializer(), LvState(), whenCorrupt = LvState()),
            // a lost one only loses history the sensor's own backfill may bring back
            libreViewUnsent = data.typedStore("libreview-unsent", LvUnsent.serializer(), LvUnsent(), whenCorrupt = LvUnsent()),
            // a lost state re-sends the last 30 days; Tidepool replaces each datum by its origin id (no duplicates)
            tidepoolState = data.typedStore("tidepool-upload", TpState.serializer(), TpState(), whenCorrupt = TpState()),
            // a lost state may send the current reading once more (the throttle and life count start again)
            broadcastState = data.typedStore("broadcasts", BcState.serializer(), BcState(), whenCorrupt = BcState()),
            // a lost state writes the stored history again (idempotent: one record per minute)
            healthState = data.typedStore("health-connect", HcState.serializer(), HcState(), whenCorrupt = HcState()),
            // a lost pin pauses the home-network option ("another Wi-Fi") until Allow on this Wi-Fi: never a silent move
            nightscoutLan = data.typedStore("nightscout-lan", LanPin.serializer(), LanPin(), whenCorrupt = LanPin()),
            // a lost state forgets which site entries were taken (read again: same ids, no copies) and which of this
            // phone's went up (sent again: replaced by identifier)
            nightscoutSourceState =
                data.typedStore("nightscout-source", NsSourceState.serializer(), NsSourceState(), whenCorrupt = NsSourceState()),
            nightscoutSourceConfig = nightscoutSourceConfig,
            // a lost state forgets the person's name and the sensor LibreLinkUp said: both come back with the next call
            libreLinkUpState =
                data.typedStore("librelinkup-source", LluSourceState.serializer(), LluSourceState(), whenCorrupt = LluSourceState()),
            libreLinkUpConfig = libreLinkUpConfig,
            // a lost state forgets whose readings these are (another account isn't asked about once) and a lock's end
            dexcomShareState =
                data.typedStore("dexcomshare-source", DexcomShareState.serializer(), DexcomShareState(), whenCorrupt = DexcomShareState()),
            dexcomShareConfig = dexcomShareConfig,
            dexcomShareServer = { BuildVariant.dexcomShareServer(app) },
            // a lost state checks MiniMed Mobile again and learns the pump's grid again: nothing is read wrong meanwhile
            miniMedState =
                data.typedStore(
                    "minimed-source",
                    MiniMedSourceState.serializer(),
                    MiniMedSourceState(),
                    whenCorrupt = MiniMedSourceState(),
                ),
            anotherLluPerson = { anotherPersonRead(SourceKind.LibreLinkUp) },
            // a lost state only reads CareLink's 24 hours again
            careLinkState = careLinkState,
            needsSetReport = { alerts.setCare?.needsReport(it) == true },
            detectedSet = { signal, filled, set ->
                alerts.setCare?.detected(signal, filled) { treatments.sets.detected(filled, set) }
            },
            // a lost one asks CareLink again for windows already stored (nothing is added twice)
            careLinkImport =
                data.typedStore(
                    "carelink-import",
                    CareLinkImportProgress.serializer(),
                    CareLinkImportProgress(),
                    whenCorrupt = CareLinkImportProgress(),
                ),
            // a lost one only forgets what the last import said (the history it added stays)
            lastImport = data.typedStore("history-import-last", LastImport.serializer(), LastImport(), whenCorrupt = LastImport()),
            careLinkConfig = careLinkConfig,
            anotherCareLinkPerson = { anotherPersonRead(SourceKind.MiniMed) },
            sensorLife = ::lifeSettings,
            appVersion = appVersion,
            readings = readings,
            storedReadings = data.readings,
            treatments = data.treatments,
            historyImport = data.historyImport,
            sensor =
                combine(
                    sensor.source.sensorInfo,
                    // the family the uploads name (a sensor read through Juggluco counts as a Libre 3, as before)
                    sensor.source.detail
                        .map { d ->
                            when (d) {
                                is SensorStatus.Direct -> d.profile.source
                                else -> null
                            }
                        }.distinctUntilChanged(),
                ) { info, source ->
                    info?.let {
                        CurrentSensor(
                            it.serial,
                            Instant.ofEpochSecond(it.startEpoch),
                            Instant.ofEpochSecond(it.endEpoch),
                            source ?: SourceId.Libre3,
                            // the length the sensor itself reports; Juggluco reports none (its is the person's setting)
                            if (source != null) it.wearMin else 0,
                            it.scannedEpoch.takeIf { s -> s > 0 }?.let(Instant::ofEpochSecond),
                        )
                    }
                },
            libreReadings =
                sensor.source.sensorGlucose.map { b ->
                    fun g(x: SensorGlucose) = LvGlucose(x.lifeCount, x.mgdl, x.epochSec, x.rate)
                    LvReadings(b.serial, b.current?.let(::g), b.history.map(::g), b.everyMinute)
                },
            // the Libre 3's live reading with THE trend the hub has for it (contracts/trend; never the sensor's own rate),
            // keeping the serial and life count only the sensor bridge knows (never Juggluco's: it broadcasts them itself)
            libreLive =
                combine(sensor.source.sensorGlucose.filter { !it.everyMinute }, hubTrendReadings.latest()) { b, latest ->
                    b.current?.takeIf { latest != null && latest.t.epochSecond == it.epochSec }?.let {
                        LiveReading(it.mgdl, latest?.rate, Instant.ofEpochSecond(it.epochSec), b.serial, it.lifeCount)
                    }
                }.filterNotNull().distinctUntilChanged(),
            libreViewLogin = data.libreViewLogin,
            role = outgoing,
            settled = settled,
            cameAt = { source.data.first().cameAt },
            stores = { data.storage.trouble.first() == null },
            jugglucoIsSource = spec.map { it?.kind == SourceKind.PhoneApp },
            http = data.http,
            clock = clock,
            dispatchers = dispatchers,
            log = { data.diagLog.log("integrations", it) },
            // a pen entry waits for its session to close (the pens module is built on first use)
            uploadHold = UploadHold { pens.uploadHold.until(it) },
            // Sukrara Aura shows what the card and the glucose notification show, and never a reading of the person before
            glucose =
                flow {
                    emitAll(
                        combine(monitor.hub.state, leftAt) { g, at ->
                            if (at == null) {
                                g
                            } else {
                                g.copy(latest = g.latest?.takeIf { it.t >= at }, recent = g.recent.filter { it.t >= at })
                            }
                        },
                    )
                },
            connectIq =
                BuildVariant.connectIq(app) { data.diagLog.log("integrations", it) }
                    ?: ConnectIq(app) { data.diagLog.log("integrations", it) },
            libreLinkUpServer = BuildVariant.libreLinkUpServer(app),
            miniMedPackage = BuildVariant.miniMedPackage(app),
            careLinkServer = BuildVariant.careLinkServer(app),
            wakes = wakes,
            lowLimit = { runningAlertsNow?.lowLimit() },
            tandemServer = BuildVariant.tandemServer(app),
            easyViewServer = BuildVariant.easyViewServer(app),
            // a lost one only opens the modes and alarms said now again (the stored rows stay)
            easyViewState = data.typedStore("medtrum-pump", EasyViewState.serializer(), EasyViewState(), whenCorrupt = EasyViewState()),
            // a lost one only forgets the alarms and modes said before (the stored rows stay); the next post says them again
            omnipod5State = data.typedStore("omnipod5", Omnipod5Memory.serializer(), Omnipod5Memory(), whenCorrupt = Omnipod5Memory()),
            omnipod5Fake = BuildVariant.omnipod5Fake(app),
            omnipod5Again = ::omnipod5Again,
            importedPump = { info, u -> monitor.pumpHubImpl.imported(info, u) },
            restartPump = { id -> monitor.pumpHubImpl.restart(id) },
            movePump = { from, to -> monitor.pumpHubImpl.moved(from, to) },
            omnipod5On = pump.omnipod5,
            whosePump = flow { emitAll(pump.whose) },
            answerPump = ::answerPump,
            careLinkWebView = BuildVariant.careLinkWebView(app),
            libreViewWeb = BuildVariant.libreViewWeb(app),
            // a lost one only makes each watch follow the app's settings again
            pebbleOffered = PebbleOffer.on(AppBuildInfo.build(app)),
            // a lost one forgets which of Sukrara's Pebble apps spoke, until the next one does
            pebbleMemory = data.typedStore("pebble", PebbleMemory.serializer(), PebbleMemory(), whenCorrupt = PebbleMemory()),
            pebblePost =
                object : WristPost {
                    override fun toWatch(kind: String) = AlertKind.fromWire(kind)?.let(alerts.presenter::toWatch) ?: false

                    override fun quiet(kind: String) = AlertKind.fromWire(kind)?.let(alerts::quiet) ?: false
                },
            phoneLocked = { PhoneLock.now(app) },
            garminWatches = data.typedStore("watches", GarminWatches.serializer(), GarminWatches(), whenCorrupt = GarminWatches()),
            // Sukrara on the watch shows the pump's active insulin and state as the card does (docs/54 P3)
            pump = flow { emitAll(monitor.pumpHub.state) },
            // the one heads-up an hour before LibreView's maintenance stops LibreLinkUp (docs/45)
            maintenanceAhead = { w -> MaintenanceNotice.post(app, w.start, w.end) },
            // Sukrara on the watch logs through the phone's own Add treatment (the treatments module is built later)
            watchEntries =
                WatchTreatments(
                    treatments = { treatments },
                    late = { e ->
                        val kept = integrations.watchSettings
                        if (kept?.keep(e) == true) NotLoggedNotice.show(app, kept.notLogged.first(), clock.now(), last = e)
                    },
                    forget = { id -> integrations.watchSettings?.forget(id) },
                ),
            // and mutes through the alert runtime's own actions, the ones `st` reports
            alertControls =
                object : AlertControls {
                    override suspend fun mute(
                        kind: String,
                        minutes: Int,
                    ) = alerts.controls.mute(kind, minutes)

                    override suspend fun unmute(kind: String) = alerts.controls.unmute(kind)

                    override suspend fun remindLess(kind: String) = alerts.controls.remindLess(kind)

                    override suspend fun remindAsUsual(kind: String) = alerts.controls.remindAsUsual(kind)

                    override suspend fun muteAll(minutes: Int?) = alerts.controls.muteAll(minutes)

                    override suspend fun unmuteAll() = alerts.controls.unmuteAll()
                },
        )
    }

    val sensorUi by lazy {
        SensorUiModule(
            app,
            sensor,
            ::setSourceKind,
            clock,
            scope,
            glucose = monitor.hub.state,
            graphConfig = graphConfig,
            startMonitoring = { startMonitoring(StartReason.App) },
            takeoverFromLibreApp = { spec.first()?.officialAppUploads == true },
        )
    }

    /**
     * Whose glucose and where from, and THE change of it. The hub's readings: it also clears this phone's recent readings kept for the
     * next restart.
     */
    internal val sources: AppSources by lazy {
        AppSources(
            source,
            spec,
            hubReadings,
            data.treatments,
            leaving = integrations::leavePerson,
            left = { resetMonitoring() },
            anotherPerson = { was, now ->
                // the other person's site is only offered to confirm
                if (now.kind == SourceKind.Nightscout && was.nightscoutUrl.isNotEmpty()) siteSource.confirm(was.nightscoutUrl)
                // still the same link (yours ↔ someone else's): the wearer's history comes again
                if (now.stream) follower.engine.refetch()
            },
            setFence = ::setFence,
            // the other person's pump history goes with their glucose
            forgetPump = { monitor.pumpHubImpl.forget() },
            reread = { checkNotNull(withTimeoutOrNull(REREAD_MS) { monitor.hubImpl.reread() }) { "the hub still holds the readings" } },
            late = { if (spec.first()?.stream == true) follower.engine.refetch() },
            clock = clock,
            scope = scope,
        )
    }

    /**
     * [kind] (LibreLinkUp, CareLink) reads another person from now on (the person said so): the one before's history goes
     * first, and the other sources' site and sign-ins were theirs.
     */
    private suspend fun anotherPersonRead(kind: SourceKind) = sources.another(kind)

    override val setup by lazy {
        SetupModule(
            context = app,
            setupStore = data.typedStore("setup", SetupRecord.serializer(), SetupRecord(), whenCorrupt = SetupRecord()),
            sources = sources,
            hub = monitor.hub,
            sharing =
                EngineOwnerSharing(shareOwner.ownerEngine, scope, data.settings, diag = { data.diagLog.log("sharing", it) }) {
                    clock.now().epochSecond
                },
            alertSettings = AppAlertSettings(alerts.store),
            settings = data.settings,
            resetAlerts = alerts::reset,
            startMonitoring = { scope.launch { startMonitoring(StartReason.App) } },
            // THE alert checklist: the same instance home's reliability row and Settings › Alert reliability read
            readiness = alerts.readiness,
            clock = clock,
            follower =
                AppFollowerSharing(
                    follower.engine,
                    resetMonitoring = ::resetMonitoring,
                    startMonitoring = { startMonitoring(StartReason.App) },
                ),
            // the updates step (the GitHub version only)
            updates = updateSuggestion?.setup(),
            // the optional insulin pens step (a phone with NFC)
            pens = SetupPens(pens.setupAnswer, pens::turnOnReading),
            // *Do you use an insulin pump?*: only where Settings › Insulin pump exists
            pump =
                if (PUMP_OFFERED) {
                    SetupPump(
                        chosen = pump.system,
                        sets = mySets.map { it.isNotEmpty() },
                        held = flow { emitAll(pump.now) }.map { it.held != null }.distinctUntilChanged(),
                        answered = pump.chosen.map { it.isNotEmpty() },
                        suggested = flow { emitAll(pumpSigns) }.map { it?.pump }.distinctUntilChanged(),
                        choose = pump::choose,
                    )
                } else {
                    null
                },
            // the optional Garmin step (Garmin Connect on this phone, or a watch with one of Sukrara's apps)
            garmin =
                SetupGarmin(
                    offered =
                        integrations.aura.state
                            .map(AppGarmin::offered)
                            .distinctUntilChanged(),
                    on = integrations.aura.on,
                    setOn = integrations.aura::setOn,
                    apps = integrations.aura.state.map { AppGarmin.apps(it) },
                    update =
                        integrations.aura.state
                            .map(AppGarmin::setupUpdate)
                            .distinctUntilChanged(),
                ),
            // the root step and the status bar text
            systemAccess = monitor.root.access,
            // the Nightscout source's Connect step and *Bring back 90 days*
            site = siteSource,
            // LibreLinkUp's Connect step (its own account; *Sign in as …* with THE LibreView account)
            llu = AppLluSource(integrations.libreLinkUpSource, data.libreViewLogin),
            // Dexcom Share's Connect step
            dexcom = AppDexcomSource(integrations.dexcomShareSource),
            miniMed =
                AppMiniMedSetup(
                    app,
                    integrations.miniMedSource,
                    integrations.careLinkChannel,
                    integrations.miniMedPhone,
                    data.settings,
                    appVersion,
                    careLinkOnly = source.data.map { it.careLinkOnly }.distinctUntilChanged(),
                    storeCareLinkOnly = { on -> readMiniMedNotification(!on) },
                ),
            // what a source change says stays: a sensor's pairing only when one is paired
            sensorPaired = { sensor.pairings.exists() },
            sourceReads = { sourceReadiness(it) != Readiness.Nothing },
            sensorRead = { (sensor.pairings.load() as? PairingLoad.Ok)?.pairing?.profile?.id },
            libre3Read = { (sensor.pairings.load() as? PairingLoad.Ok)?.pairing?.profile == SensorProfile.Libre3 },
            // *Read your sensor directly?*: the LibreLinkUp account's sensor when known, else the Libre 3 app here
            directOffer = {
                val (family, l3) = integrations.libreLinkUpSource.knownSensor.first()
                val libre3Here = ReaderApps.LIBRE_3.firstOrNull(::appInstalled)
                DirectOffer(
                    recommended =
                        MoveRules.recommendDirect(
                            loopApp = MoveRules.LOOP_APPS.any { appInstalled(it) },
                            testedFamily = family,
                            libre3App = l3,
                            libre3AppHere = libre3Here != null,
                        ),
                    libreApp = libre3Here,
                )
            },
            link = link,
            untoldLeave = untoldLeave,
            clinic = flow { emitAll(flowClinic) },
            sourceLost = combine(data.sourceLosses, spec) { lost, s -> lost && s == null }.distinctUntilChanged(),
        )
    }

    /**
     * The wearer of a follow this phone left while its `leave` waits for a relay or their phone (offline: PROTOCOL-v2
     * "Leave"), once the first attempt is over (never a flash); null = none. Setup and Settings › Source say it, as the
     * notification does, until it goes.
     */
    val untoldLeave: Flow<String?> =
        flow {
            val sender = follower.leaves
            if (sender == null) {
                emit(null)
            } else {
                emitAll(
                    sender.outbox
                        .map { o -> o.untold?.let { it.wearer to it.expiry } }
                        .distinctUntilChanged()
                        .flatMapLatest { untold ->
                            flow {
                                // after the first attempt only (from when the leave was made): never a flash while a
                                // relay is about to answer, and at once on a page opened later
                                if (untold != null) {
                                    val madeMs = (untold.second - Wire.TTL_LEAVE) * 1000
                                    delay((madeMs + LeaveSender.WAIT_MS - clock.now().toEpochMilli()).coerceAtLeast(0))
                                }
                                emit(untold?.first)
                            }
                        },
                )
            }
        }

    /**
     * Leaving the Sukrara link (one person, one link: contracts/sources/link.json): *Stop following*, another source
     * picked while linked, a follow found behind another source at start ([followFoundBehind]).
     */
    val link: AppLink by lazy {
        AppLink(
            follow = follower.engine.state,
            running = spec,
            readings = hubReadings,
            treatments = data.treatments,
            settings =
                object : LeaveSettings {
                    override suspend fun state() = followerSettings.leaveSettings()

                    override suspend fun keepTheirs() {
                        followerSettings.copyWearer()
                    }

                    override suspend fun defaults() = followerSettings.resetToDefault()

                    override suspend fun forNextLink() = followerSettings.choose(SettingsFrom.Wearer)
                },
            setFence = ::setFence,
            leaveLink = ::leaveLink,
            afterLeave = { next ->
                resetMonitoring(fence = true)
                if (next == null) clearSource()
            },
        )
    }

    /**
     * Leaves the Sukrara link: the one call of the follower engine's leave (the record and key go; the PROTOCOL-v2
     * `leave` in the outbox tells the wearer's phone). [keepHistory]: the readings and treatments stay, as [kept] leaves them; a history
     * found damaged meanwhile gives them back the same way.
     */
    private suspend fun leaveLink(
        keepHistory: Boolean,
        kept: suspend () -> Unit,
    ): Boolean {
        if (!follower.engine.unfollow(keepHistory = keepHistory)) return false
        if (keepHistory) data.linkLeft(kept)
        return true
    }

    /**
     * No source (*Stop following* alone): setup asks again, from the person step. Whose glucose is kept in the record,
     * so the history kept is compared with the next answer (another person's asks to delete it).
     */
    private suspend fun clearSource() {
        inferred.value = Inferred(null)
        source.update { r -> r.with(null).copy(person = r.person) }
    }

    /**
     * A live follow found at start behind the source in use (an install updated from before one person, one link):
     * that source, while Settings › Source asks *Keep following {name}?* (link.json `behind`); null = nothing to ask.
     * Asked once per launch, kept until answered.
     */
    private val _followBehind = MutableStateFlow<SourceSpec?>(null)
    val followBehind: StateFlow<SourceSpec?> = _followBehind

    /**
     * A follow record found at start behind another source (one person, one link can't have it). A live one is asked
     * about ([followBehind]): a leave is final and tells the wearer, so it never happens unasked. One that ended has no
     * one to keep following: left at once, the source in use staying, the history kept, the settings untouched (they
     * weren't in use).
     */
    private suspend fun followFoundBehind() {
        val stored = source.data.first().spec
        val state = follower.engine.state.value
        when (AppLink.behind(stored, follower.engine.isFollowing(), state.ended)) {
            Link.Behind.KeepFollowing -> {
                _followBehind.value = stored
                data.diagLog.log("source", "a live follow behind ${stored?.kind?.id}: asking")
            }

            Link.Behind.Leave -> {
                if (AppLink.leaveBehind(::leaveLink, data.treatments)) {
                    data.diagLog.log("source", "left the ended follow behind ${stored?.kind?.id}")
                }
            }

            null -> {
                Unit
            }
        }
    }

    /** *Keep following* on a follow found behind the source in use: the link is the source again (that source's account kept). */
    suspend fun keepFollowingBehind() {
        val inUse = _followBehind.value ?: return
        _followBehind.value = null
        setup.sources.set(SourceSpec(inUse.person, SourceKind.Sukrara))
        resetMonitoring()
        startMonitoring(StartReason.App)
    }

    /** *Stop following* on a follow found behind the source in use: left (the wearer told), that source staying. */
    suspend fun stopFollowingBehind(): Boolean {
        if (_followBehind.value == null) return true
        if (!link.leaveBehind()) return false
        _followBehind.value = null
        return true
    }

    /** The Nightscout source's Connect step and *Bring back 90 days* (setup), and the site to confirm after a person change. */
    private val siteSource by lazy {
        AppSiteSource(
            integrations.nightscoutAccount,
            integrations.nightscoutSource,
            nightscoutSourceConfig,
            unasked = { source.update { it.maybeAnother(SourceKind.Nightscout) } },
        )
    }

    /** A Sukrara stream: joins, the other phone's stream while the service runs, Stop following. */
    val follower by lazy {
        val info = NotificationGroups.Group.INFO
        val notifications =
            FollowerNotifications(app, Channels.REQUESTS, info.key) {
                NotificationGroups.post(app, NotificationIds.FOLLOWING, Channels.REQUESTS, it)
            }
        FollowerModule(
            network = AndroidNetworkWatch(app),
            nearby = { identity -> AndroidNearbyCentral(app, SdkNostrCrypto(), identity) },
            secure = data.secureStore,
            http = data.http,
            // the database first: before the unlock it refuses, and this block runs again at the next use (the typed
            // store below can be made only once)
            readings = data.readings,
            treatments = data.treatments,
            // a damaged copy reads as none: the record (when readable) has the same settings
            wearerSettings =
                data.typedStore("wearer_settings", WearerSettingsCache.serializer(), WearerSettingsCache(), WearerSettingsCache()),
            hub = monitor.hub,
            clock = clock,
            dispatchers = dispatchers,
            notices = notifications::show,
            relayAccess = launch.relays,
            // *Stop following*'s `leave` keeps going after the follow is gone, also with the app closed (WorkManager)
            leaveOutbox = data.typedStore("follower_leaves", LeaveOutbox.serializer(), LeaveOutbox(), LeaveOutbox()),
            scope = scope,
            scheduleLeaves = { LeaveWorker.schedule(app) },
            // the wearer's pump card (docs/54 P1): their pump is one source of this phone's hub while followed
            pumpHub = PumpAttach(monitor.pumpHub::attach),
            forgetPump = ::forgetPump,
            wakes = wakes,
            pumpGone = { monitor.pumpHubImpl.detach(PumpPerson.FOLLOWED) },
        )
    }

    /**
     * A `leave` this phone couldn't hand to any relay or the wearer's phone yet (offline after *Stop following*): *Ana
     * hasn't been told yet*, once the first attempt is over (never a flash while a relay is about to answer), gone
     * once one took it (PROTOCOL-v2 "Leave").
     */
    private fun followUntoldLeaves() {
        val sender = follower.leaves ?: return
        val info = NotificationGroups.Group.INFO
        val untold = LeaveNotifications(app, Channels.REQUESTS, info.key)
        scope.keep("leaving a follow") {
            sender.resume()
            sender.outbox.map { it.untold?.wearer }.distinctUntilChanged().collectLatest { wearer ->
                if (wearer == null) {
                    NotificationGroups.cancel(app, NotificationIds.LEAVE_UNTOLD, info)
                } else {
                    delay(LeaveSender.WAIT_MS)
                    NotificationGroups.post(app, NotificationIds.LEAVE_UNTOLD, Channels.REQUESTS) { untold.untold(wearer) }
                }
            }
        }
    }

    /**
     * No alarm armed from what came before (another person's glucose, a follow that ended): alert state and "monitoring since"
     * go. [fence]: an ending (a follow ended or stopped, nearby codes that differed): readings still on their way from
     * it can't arm no data again (#128); never on a join.
     */
    private suspend fun resetMonitoring(fence: Boolean = false) {
        alerts.reset()
        monitor.hubImpl.resetMonitoring(fence)
    }

    /**
     * THE sensor's life where it is read beside the hub (*Sensor end in calendar*, followers' sensor life): the sensor
     * module's (a sensor Sukrara reads, Juggluco), or a Nightscout site's *Sensor Start* (docs/44 step 1).
     */
    private val currentSensorInfo: Flow<SensorInfo?> by lazy {
        spec
            .map { it?.kind }
            .distinctUntilChanged()
            .flatMapLatest { kind ->
                val online =
                    when (kind) {
                        SourceKind.Nightscout -> integrations.nightscoutSource.sensorLife
                        SourceKind.LibreLinkUp -> integrations.libreLinkUpSource.sensorLife
                        SourceKind.DexcomShare -> integrations.dexcomShareSource.sensorLife
                        SourceKind.MiniMed -> integrations.miniMedSource.sensorLife
                        else -> null
                    }
                online?.map { life ->
                    life?.let { SensorInfo(it.id, it.start.epochSecond, it.end.epochSecond, it.warmupEnd.epochSecond) }
                } ?: sensor.source.sensorInfo
            }
    }

    /** *Sensor end in calendar*: the wearer's events and the settings rows. */
    val sensorCalendar by lazy {
        val record = data.typedStore("sensor-calendar", CalendarRecord.serializer(), CalendarRecord(), whenCorrupt = CalendarRecord())
        AppSensorCalendar(
            app,
            SensorCalendar(app, record),
            record,
            data.settings,
            spec,
            currentSensorInfo,
            clock,
            scope,
            dispatchers.io,
        )
    }

    val sensorSettings by lazy {
        SensorSettingsBridge(
            sensors = SensorModulePort(sensor),
            spec = spec,
            setKind = ::setSourceKind,
            scope = scope,
            service =
                monitor.hub.state
                    .map { it.service }
                    .distinctUntilChanged(),
            startMonitoring = { startMonitoring(StartReason.App) },
            resetMonitoring = { monitor.hubImpl.resetMonitoring(fence = true) },
            sourceChanged = { sourceChanges.tryEmit(Unit) },
            hubSensor =
                monitor.hub.state
                    .map { it.sensor }
                    .distinctUntilChanged(),
            life = lifeRows,
            saveWear = { minutes -> spec.first()?.kind?.let { kind -> source.update { it.withWear(kind, minutes) } } },
            picked =
                combine(spec, source.data) { s, r -> s?.kind?.let { r.sensorLook[it.id] } }
                    .distinctUntilChanged(),
            saveSensor = { id -> spec.first()?.kind?.let { kind -> source.update { it.withSensor(kind, id) } } },
            lluLibre3 =
                spec
                    .map { it?.kind == SourceKind.LibreLinkUp }
                    .distinctUntilChanged()
                    .flatMapLatest { if (it) integrations.libreLinkUpSource.testedFamily else flowOf(false) },
            saveStart = { start -> source.update { it.copy(manualStart = start?.epochSecond ?: 0) } },
            moveExtras =
                combine(
                    sensorConflict,
                    moveBack.progress,
                    combine(
                        spec,
                        sensor.source.detail
                            .map { it::class }
                            .distinctUntilChanged(),
                    ) { s, _ -> s }.map { s ->
                        s?.owner == true && s.readsSensor &&
                            (sensor.pairings.load() as? PairingLoad.Ok)?.pairing?.profile == SensorProfile.Libre3
                    },
                    ::Triple,
                ),
        )
    }

    /**
     * Settings › Sensor's *Started*, *Lasts* and *Ends* for THE source when it doesn't say all of its sensor's life
     * (docs/44 decision 10): an online source's sensor (its start or yours), Juggluco's, with the source's wear length.
     */
    private val lifeRows: Flow<LifeRows?> by lazy {
        spec.distinctUntilChanged().flatMapLatest { running ->
            val kind = running?.kind
            val wearKey = kind?.wear
            if (running == null || kind == null || wearKey == null) return@flatMapLatest flowOf(null)
            val said: Flow<Triple<Instant?, Instant?, Boolean>> =
                when (kind) {
                    SourceKind.Nightscout -> integrations.nightscoutSource.sensorLife
                    SourceKind.LibreLinkUp -> integrations.libreLinkUpSource.sensorLife
                    SourceKind.DexcomShare -> integrations.dexcomShareSource.sensorLife
                    SourceKind.MiniMed -> integrations.miniMedSource.sensorLife
                    else -> null
                }?.map { Triple(it?.start, it?.end, it?.manual == true) }
                    ?: sensor.source.sensorInfo.map { i ->
                        Triple(i?.startEpoch?.let(Instant::ofEpochSecond), i?.endEpoch?.let(Instant::ofEpochSecond), false)
                    }
            val wearId = SettingsSpec.SETTINGS.first { it.android == "state:$wearKey" }.id
            combine(said, lifeSettings(kind)) { (start, end, manual), lf ->
                LifeRows(start, end, manual, kind.life.manualStart && running.person == Person.Yours, lf.wearMin, wearId)
            }
        }
    }

    /** The person's graph settings: THE [GraphConfig] every card surface draws with (home, widgets). */
    val graphConfig: Flow<GraphConfig> by lazy {
        // the pump's days start when THE night window ends (alerts.night.to, docs/50 "The infusion set")
        // (the default until the alert settings are read: the card never waits for them)
        val dayStart =
            flow { emitAll(alerts.store.settings) }
                .map { it.night.toMin }
                .onStart { emit(GraphConfig.DAY_START_MIN) }
                .distinctUntilChanged()
        // *My infusion sets* are this phone's person's: the set someone else wears says its own days
        val own = spec.map { it?.owner != false }.distinctUntilChanged()
        combine(GraphSettings.config(followerSettings.settings, pumpArrows), dayStart, own) { c, d, mine ->
            c.copy(dayStartMin = d, pump = if (mine) c.pump else c.pump.copy(sets = SetConfig()))
        }.distinctUntilChanged()
            .keptReading("graph settings") { GraphConfig() }
            .shareIn(scope, SharingStarted.WhileSubscribed(SHARE_STOP_MS), replay = 1)
    }

    /**
     * THE blocked-features checklist (docs/40): home's banner, Settings' rows and setup read this one instance. Each
     * feature's state comes from the module that has it, read only on the source that has it.
     */
    val featureChecks by lazy {
        AppFeatureChecks(
            app,
            scope,
            spec,
            sharing =
                AppFeatureChecks.Port(
                    { shareOwner.ownerEngine.nearbyStatus },
                    { shareOwner.ownerEngine.refreshNearby() },
                    {
                        // as the switch on Settings › Sharing: Pair nearby closes with it
                        data.settings.set(ShareOwnerModule.NearbySharing, false)
                        shareOwner.ownerEngine.closeNearbyPairing()
                    },
                ),
            following = AppFeatureChecks.Port({ follower.engine.nearbyStatus }, { follower.engine.refreshNearby() }),
            healthConnect =
                AppFeatureChecks.Port(
                    { integrations.healthConnect.status },
                    { integrations.healthConnect.recheck() },
                    { integrations.healthConnect.setOn(false) },
                ),
            homeNetwork =
                AppFeatureChecks.Port(
                    { integrations.nightscoutApi.lan },
                    { integrations.nightscoutApi.recheckLan() },
                    { integrations.nightscoutApi.setLan(false) },
                ),
        )
    }

    /** The Pump page (S3): what the pump hub says and the set she wears. */
    val pumpPage by lazy {
        PumpPageDeps(
            clock,
            monitor.pumpHub.state,
            data.treatments,
            graphConfig,
            // the new-time-zone prompt's state (the page says it without the notification)
            clockOff = flow { emitAll(alerts.setCare?.clockOff ?: flowOf(null)) },
        )
    }

    /** *My infusion sets*, this phone's own person's (the names of her custom sets). */
    val mySets: Flow<List<MySet>> by lazy { MySetsSetting.flow(data.settings).map { it.sets } }

    /** Settings › Infusion set (#315): the set's changes, her sets, the reminders. */
    val infusionSet by lazy {
        InfusionSetBridge(
            clock,
            monitor.pumpHub.state,
            data.treatments,
            graphConfig,
            treatments.sets,
            data.settings,
            wearer = spec.map { it?.owner != false }.distinctUntilChanged(),
            canLog = treatments.canAddFlow,
            pendingRefill = flow { emitAll(alerts.setCare?.pendingRefill ?: flowOf(null)) },
            answer = { yes, refill -> alerts.setCare?.answerRefill(yes, refill) },
            reminded = flow { emitAll(alerts.setCare?.reminded ?: flowOf(0L)) },
            // the set-and-sensor hint (docs/54 L3): her own sensor's end (past it too: still due), and the day she closed it for
            sensorEnd =
                monitor.hub.state
                    .map { s -> s.sensor.endsAt?.takeIf { s.spec?.owner == true } }
                    .distinctUntilChanged(),
            sameDayClosed = flow { emitAll(alerts.setCare?.sameDayClosed ?: flowOf(0L)) },
            closeDay = { alerts.setCare?.closeSameDay(it) },
        )
    }

    val home by lazy {
        HomeModule(
            data = data,
            clock = clock,
            scope = scope,
            glucose = monitor.hub.state,
            pump = monitor.pumpHub.state,
            graphConfig = graphConfig,
            storedHistory = monitor.storedHistory,
            olderHistory = monitor.olderHistory,
            readinessSource = alerts.readiness,
            alertControls = alerts.controls,
            resume = { scope.launch { startMonitoring(StartReason.Resume) } },
            nextSetupStep = combine(setup.card, locales) { card, _ -> card?.label(app) },
            refreshSetup = setup::refresh,
            widgetPlaced = {
                widgets.presence.refresh()
                widgets.presence.placed.value
            },
            widgetPinnable = { widgets.presence.canPin() },
            car = { car.port.state },
            treatmentLog = { treatments.log },
            sharing = { shareOwner.ownerEngine.state },
            nearbyFollowers = { shareOwner.ownerEngine.nearbyLinks.map { links -> links.mapTo(HashSet()) { it.follower } } },
            followPath = ::followPath,
            tapsBlocked = { BlockedTaps(pen = pens.tapsBlockedWhileOn(), sensor = sensor.tapLaunch.onButBlocked()) },
            featureChecks = featureChecks,
            penEntryOf = { pens.port.entry(it) },
            penPort = { pens.port.takeIf { pens.available() } },
            penQuestionsOf = { pens.homeQuestions },
            penReadOf = { pens.lastRead.map { r -> r?.let { PenRead(it.first, it.second) } } },
            clinicUploadSet = { integrations.clinicUploadSet },
            clinicBehind = { integrations.libreView.glucoseBehind },
            earlierWaits = { integrations.libreView.glucoseWaits },
            libreAppStopped = { integrations.libreView.libreAppStopped },
            changeUnfinished = { changeUnfinished },
            updateChecksOff = { updateSuggestion?.checksOff ?: emptyFlow() },
            clinicMarks = { integrations.libreView.entryMarks.map { m -> m?.let(::LibreViewMarks) } },
            untestedSensor =
                sensor.source.detail
                    .map { d -> (d as? SensorStatus.Direct)?.profile?.takeUnless { it.verified }?.label }
                    .distinctUntilChanged(),
            // nothing to restart for while Use root is off
            systemAccess =
                combine(monitor.root.access.state, RootSettings.allowed(data.settings)) { a, root -> if (root) a else SystemAccessState() },
            build = BuildConfig.VERSION_CODE.toLong(),
            phoneAppLink = {
                sensor.source.detail
                    .map { d ->
                        when ((d as? SensorStatus.Juggluco)?.status) {
                            is JugglucoStatus.Unreachable -> PhoneAppProblem.Unreachable
                            JugglucoStatus.Refused -> PhoneAppProblem.Refused
                            else -> null
                        }
                    }.distinctUntilChanged()
            },
            phoneAppInstalled = ::jugglucoInstalled,
            miniMedMobileUnread = {
                combine(
                    spec,
                    source.data.map { it.careLinkOnly },
                    integrations.miniMedSource.page.map { it.pkg != null },
                ) { s, only, here ->
                    s?.kind == SourceKind.MiniMed && s.person == Person.Yours && only && here
                }.distinctUntilChanged()
            },
            readMiniMedMobile = { readMiniMedNotification(true) },
            // the crash card: it stopped and works again (#312)
            crash = { SupportKeeper.crashNews(app) },
            // the guide tip waits a day after the first install (#303)
            installedAt = {
                runCatching { Instant.ofEpochMilli(app.packageManager.getPackageInfo(app.packageName, 0).firstInstallTime) }
                    .getOrNull()
            },
            // your own glucose whose history is kept elsewhere: what setup's *Bring your history back* names; CareLink's
            // and your site's only while their automatic fill can't bring the days by itself (#299: stopped, retrying,
            // signed out, refused)
            // a pump linked to your own glucose, Alert sources not answered (SPEC §2): home's one-time tip
            alertSourcesAsk = {
                if (!PUMP_OFFERED) {
                    flowOf(false)
                } else {
                    combine(
                        spec,
                        monitor.pumpHub.state.map { it.source != null },
                        // one Sukrara can't read rings too, and never links
                        pump.system.map { it?.unread == true },
                        alerts.store.settings.map { it.rings.isEmpty() },
                    ) { s, linked, unread, open -> s?.owner == true && (linked || unread) && open }.distinctUntilChanged()
                }
            },
            choosePump = {
                if (PUMP_OFFERED) {
                    flow {
                        ready.await()
                        emitAll(pumpTip)
                    }
                } else {
                    flowOf(null)
                }
            },
            historyPlace = {
                combine(spec, integrations.careLinkFill, integrations.nightscoutSource.view.map { it.fill }) { s, careLink, site ->
                    when {
                        s?.person != Person.Yours -> null
                        s.kind == SourceKind.MiniMed -> HistoryPlace.CareLink.takeIf { careLink.needsHand }
                        s.kind == SourceKind.LibreLinkUp -> HistoryPlace.LibreView
                        s.kind == SourceKind.Nightscout -> HistoryPlace.Nightscout.takeIf { site.needsHand }
                        else -> null
                    }
                }.distinctUntilChanged()
            },
            bringBackHistory = { place ->
                when (place) {
                    HistoryPlace.CareLink -> integrations.bringBackCareLink()
                    HistoryPlace.Nightscout -> integrations.nightscoutSource.pullHistory()
                    HistoryPlace.LibreView -> Unit
                }
            },
            miniMed = {
                combine(spec, integrations.miniMedSource.page) { s, p ->
                    // the notification's reason while it speaks for the source (your glucose, CareLink not carrying it;
                    // never with CareLink alone: then the source has no notification state)
                    p.takeIf { s?.kind == SourceKind.MiniMed && s.person == Person.Yours && it.health.notification != null }?.let {
                        MiniMedHome(it.channel, it.since, it.lastPost, it.message, it.messageKind, it.versionName, it.messageLang)
                    }
                }.distinctUntilChanged()
            },
            miniMedIntent = { action ->
                val pkg = integrations.miniMedPhone.installed()
                when (action) {
                    // restricted settings may block it: the checklist instead (null), where the steps past them are
                    HomeAction.MiniMedAccess -> {
                        integrations.miniMedPhone.access
                            .takeIf { it.restriction() == AccessRestriction.None }
                            ?.page()
                    }

                    HomeAction.OpenMiniMed -> {
                        pkg?.let { MiniMedApp.open(app, it) }
                    }

                    HomeAction.MiniMedNotifications -> {
                        pkg?.let(MiniMedApp::notifications)
                    }

                    else -> {
                        null
                    }
                }
            },
            source = { spec },
            sensorApp = { s -> sensorApp(s)?.first },
            sensorAppIntent = { a -> sensorApp(a)?.let(::launch) },
            maintenanceAhead = { integrations.libreLinkUpSource.maintenanceAhead },
            // MoveRules: your glucose from the Libre 3 app (LibreLinkUp), a family Sukrara has tested directly
            moveFamily = {
                combine(spec, integrations.libreLinkUpSource.testedFamily, integrations.libreLinkUpSource.libre3App) { s, tested, l3 ->
                    s?.officialAppUploads == true && tested && l3
                }
            },
            loopAppInstalled = { MoveRules.LOOP_APPS.any { appInstalled(it) } },
            // one of Sukrara's apps on a watch while sending to it is off
            garminOff = {
                integrations.aura.state
                    .map(AppGarmin::tip)
                    .distinctUntilChanged()
            },
            // one of Sukrara's apps on a watch reads another payload version
            garminUpdate = {
                integrations.aura.state
                    .map(AppGarmin::update)
                    .distinctUntilChanged()
            },
            // this phone's Sukrara is older than its followers' (docs/48)
            sharingUpdate = {
                shareOwner.ownerEngine.state
                    .map { s ->
                        (s as? OwnerShareState.Sharing)
                            ?.takeIf { it.updateNeeded }
                            ?.let { SharingUpdateTip(it.newerFollowers.map { f -> f.name }, it.newerInvitee) }
                    }.distinctUntilChanged()
            },
            sensorConflict = { sensorConflict },
            moveBack = { moveBack.progress },
            hiddenCountdowns = { alerts.sensorEnd.hidden },
            showCountdowns = { alerts.sensorEnd.showAgain() },
        )
    }

    /** *Your sensor is in two apps* (home, Settings › Sensor), with the other app named when known. */
    val sensorConflict: Flow<SensorConflict?> by lazy {
        sensor.source.detail
            .map { moveBack.conflict(it) }
            .distinctUntilChanged()
    }

    /** *Move to the Libre app* (#272) and *Keep it in Sukrara*: the way back's state and its ticks. */
    val moveBack: AppMoveBack by lazy {
        AppMoveBack(
            scope = scope,
            clock = clock,
            store = data.typedStore("move-back", MoveRecord.serializer(), MoveRecord(), whenCorrupt = MoveRecord()),
            spec = spec,
            glucose = monitor.hub.state,
            sensorNow = {
                (sensor.pairings.load() as? PairingLoad.Ok)?.pairing?.let { MovedSensor(it.serial, it.address) }
            },
            toLibreLinkUp = { setSourceKind(SourceKind.LibreLinkUp) },
            forget = { sensorSettings.forget() },
            lluConfigured =
                integrations.libreLinkUpSource.view
                    .map { it.configured }
                    .distinctUntilChanged(),
            lluNewest =
                integrations.libreLinkUpSource.view
                    .map { it.newest }
                    .distinctUntilChanged(),
            handBack = { integrations.libreView.handBack() },
            holdsLibreAppUpload = integrations.libreView.holdsLibreAppUpload,
            email = data.libreViewLogin.account.map { it.email.orEmpty() },
            linkState = sensor::linkState,
            log = {
                android.util.Log.i("Sukrara.move", it)
                data.diagLog.log("sensor", it)
            },
            packages = app.packageManager,
            detail = sensor.source.detail,
            keepHereNow = sensor.source::keepHere,
        ).also { it.start() }
    }

    /** Whether [pkg] is installed (the package must be in a manifest's `<queries>`). */
    private fun appInstalled(pkg: String): Boolean = runCatching { app.packageManager.getPackageInfo(pkg, 0) }.isSuccess

    val widgets by lazy {
        WidgetsModule(
            context = app,
            scope = scope,
            clock = clock,
            glucose = monitor.hub.state,
            treatments = cardTreatments,
            graphConfig = graphConfig,
            storedHistory = monitor.storedHistory,
            freshnessTicks = monitor.freshnessTicks,
            store = data.typedStore("widgets", WidgetPlacements.serializer(), WidgetPlacements(), whenCorrupt = WidgetPlacements()),
            lockLook = SurfaceSettings.lockLook(data.settings),
            olderHistory = monitor.olderHistory,
            pump = monitor.pumpHub.state,
            // `car` is built only as this is collected: the widgets don't need it to stand
            connected = flow { emitAll(car.port.state.map { it.connected }) },
        )
    }

    /** The glucose on the music's cover in Android Auto (docs/58): nothing runs until a car connects and the switch is on. */
    val car by lazy {
        CarModule(
            context = app,
            scope = scope,
            dispatchers = dispatchers,
            clock = clock,
            from =
                CarInflow(
                    // this phone's own: its car, also while a follower mirrors the wearer's settings
                    choices = CarSettings.choices(data.settings),
                    glucose = monitor.hub.state,
                    treatments = cardTreatments,
                    config = graphConfig,
                    stored = monitor.storedHistory,
                    older = monitor.olderHistory,
                    pump = monitor.pumpHub.state,
                    ticks = monitor.freshnessTicks,
                    facts = BuildVariant.carFacts(app),
                ),
            record = data.typedStore("car", CarRecord.serializer(), CarRecord(), whenCorrupt = CarRecord()),
            access = CarMusicAccess(app),
            log = { data.diagLog.log("car", it) },
        )
    }

    /**
     * Starts the monitoring service once the graph is loaded (app open, the home's Resume, the alert alarm; before the
     * first unlock once its device-protected part is). A graph that failed to load is logged and the start is skipped;
     * the next trigger tries again in a new process.
     */
    suspend fun startMonitoring(reason: StartReason) {
        runCatching { awaitMonitor() }.onFailure {
            android.util.Log.e("Sukrara.app", "graph not ready: ${it.javaClass.simpleName}")
            return
        }
        monitor.starter.start(reason)
    }

    /**
     * [ready] on an unlocked phone; before the first unlock, [monitorReady] (all that runs then). Android's unlock
     * decides, not [unlocked] (which opens only once the readings taken before it are moved): the boot broadcast right
     * after the first unlock took [monitorReady] while that move ran, so it started monitoring with the source as known
     * while locked, and a source only known after the unlock (a follow, an install with no answer) started nothing until
     * the app was opened or the 15-minute health check. [ready] waits for that move, then decides the source again.
     */
    suspend fun awaitMonitor() = if (userUnlocked()) ready.await() else monitorReady.await()

    /**
     * The wearer's sharing (relays, followers, treatments and settings to them): runs while the phone is the wearer
     * ([ready]'s `followRole`; creating or restoring the identity starts it too). The access-request notification
     * answers through it and never starts or stops it.
     */
    val shareOwner by lazy {
        val info = NotificationGroups.Group.INFO
        ShareOwnerModule(
            context = app,
            secure = data.secureStore,
            http = data.http,
            settings = data.settings,
            treatments = data.treatments,
            seen =
                object : SeenWraps {
                    override suspend fun seen(id: String) = data.wrapSeen(id)

                    override suspend fun mark(id: String, at: Long) = data.markWrapSeen(id, at)
                },
            hub = monitor.hub,
            clock = clock,
            dispatchers = dispatchers,
            scope = scope,
            requestNotifications =
                AndroidRequestNotifications(
                    context = app,
                    channel = Channels.REQUESTS,
                    group = info.key,
                    time = { ClockText.time(it) },
                    post = { NotificationGroups.post(app, NotificationIds.REQUESTS, Channels.REQUESTS, it) },
                    remove = { NotificationGroups.cancel(app, NotificationIds.REQUESTS, info) },
                    postLeft = { NotificationGroups.post(app, NotificationIds.FOLLOWER_LEFT, Channels.REQUESTS, it) },
                ),
            // what followers on *Settings from: Wearer* use (cold: the alert runtime is built when the engine reads it)
            mirrored = WearerSettingsSource(data.settings, flow { emitAll(alerts.store.settings) }),
            relays = launch.relays,
            // the live events' ss / se / sw (PROTOCOL-v2 "Sensor life"): followers see a warm-up and an end with no reading
            sensor = currentSensorInfo.map { it?.let { i -> SensorLife(i.startEpoch, i.endEpoch, i.warmupEndEpoch) } },
            // the source status (#265): followers say Juggluco's problem, not "their phone may be off"
            phoneApp =
                sensor.source.detail
                    .map { d ->
                        when ((d as? SensorStatus.Juggluco)?.status) {
                            is JugglucoStatus.Unreachable -> if (jugglucoInstalled()) "appUnreachable" else "appMissing"
                            JugglucoStatus.Refused -> "appRefused"
                            else -> null
                        }
                    }.distinctUntilChanged(),
            // the pump for followers (docs/54 P1): what this phone's hub reads, her usual and peak by her own settings
            pump = toldPump(),
            pumpParams = graphConfig.map { it.pumpParams() }.distinctUntilChanged(),
            mine = { outgoing.first()?.owner == true },
        )
    }

    /** What this phone's hub reads, the set she wears with her own type and days: a follower's phone has no list of hers. */
    private fun toldPump(): Flow<PumpState> =
        combine(
            monitor.pumpHub.state,
            graphConfig.map { it.pumpParams() }.distinctUntilChanged(),
            data.treatments
                .since(clock.now().minusSeconds(SetCare.RECENT_S))
                .map(PumpCard::siteEntries)
                .distinctUntilChanged(),
        ) { pump, params, sites -> PumpCard.told(pump, clock.now().epochSecond, params, sites) }

    val treatments: TreatmentsModule by lazy {
        TreatmentsModule(
            data.treatments,
            ShareTreatmentSync(shareOwner, follower.engine, spec, scope),
            clock,
            home.glucose,
            data.settings,
            scope,
            hints =
                AppAlertHints(
                    alerts.store.settings
                        .keptReading("quick alerts")
                        .stateIn(scope, SharingStarted.Eagerly, null),
                    home.glucose,
                    clock,
                    AboutToSound.shared.now,
                ) { kind ->
                    scope.launch { alerts.runtime.acknowledge(kind) }
                },
            // read when the dialog saves (the pens module is built on first use, after this one)
            penDuplicates = PenDuplicates { kind, at -> pens.duplicates.near(kind, at) },
            drafts =
                data.typedStore(
                    "treatment-draft",
                    TreatmentDraft.serializer(),
                    TreatmentDraft.EMPTY,
                    whenCorrupt = TreatmentDraft.EMPTY,
                ),
            draftNotice =
                AndroidDraftNotice(
                    app,
                    NotificationGroups.Group.INFO.let { info ->
                        DraftNotificationPorts(
                            channel = Channels.TREATMENT_DRAFT,
                            group = info.key,
                            post = { NotificationGroups.post(app, NotificationIds.TREATMENT_DRAFT, Channels.TREATMENT_DRAFT, it) },
                            cancel = { NotificationGroups.cancel(app, NotificationIds.TREATMENT_DRAFT, info) },
                        )
                    },
                ),
            // a pen held to the phone while the dialog is open (the wearer's phone with pens)
            pen = { pens.takeIf { it.available() }?.let(::DialogPenOf) },
            // THE kinds' order: the other insulin after a pen read
            newestPenRead = { pens.newestRead() },
            // the set: whether she has a pump and its maker, its days as the card counts them
            pump = monitor.pumpHub.state,
            pumpParams = graphConfig.map { it.pumpParams() }.distinctUntilChanged(),
            // the reservoir prompt's refill, unanswered: the quick actions dialog opens on *Set* at its time
            pendingRefill = { alerts.setCare?.pendingRefill?.first() },
            leftAt = { leftAt.first() },
        )
    }

    /** Add treatment's pen read over the pens module. */
    private class DialogPenOf(
        private val pens: PensModule,
    ) : DialogPen {
        override suspend fun readable() = pens.dialogReadable()

        override fun mightBePen(tag: Tag) = PenTag.isPen(tag)

        override suspend fun read(
            tag: Tag,
            view: View,
            reading: () -> Unit,
        ) = pens.readInDialog(tag, view, reading)

        override suspend fun undo() = pens.pens.undoLast().also { if (it) pens.notices.cancelRead() }

        override suspend fun tapHintDue() = pens.tapHintDue()

        override fun tapHintShown() = pens.tapHintShown()
    }

    /**
     * Insulin pens (NFC) on the wearer's phone: the ledger (in the database, written with its entries in one
     * transaction; damaged → empty: a known pen's next tap is a first scan that continues after its newest logged
     * entry) and its writes into the treatment log.
     */
    val pens: PensModule by lazy {
        val info = NotificationGroups.Group.INFO

        fun id(kind: PenNotificationPorts.Kind) =
            if (kind == PenNotificationPorts.Kind.Read) NotificationIds.PEN_RESULTS else NotificationIds.PEN_CHECK

        fun channel(kind: PenNotificationPorts.Kind) =
            if (kind ==
                PenNotificationPorts.Kind.Read
            ) {
                Channels.PEN_RESULTS
            } else {
                Channels.PEN_CHECK
            }
        PensModule(
            context = app,
            logChanges = data.treatmentChanges,
            // a lost one only shows *Next time, just tap your pen* again (at most 3 times)
            tapHints = data.typedStore("pen-hints", PenTapHint.serializer(), PenTapHint(), whenCorrupt = PenTapHint()),
            diag = { data.diagLog.log("pens", it) },
            log =
                object : PenLog {
                    override suspend fun ledger() = data.penLedger.ledger()

                    override suspend fun all() = data.penLedger.insulin()

                    override fun canWrite() = treatments.log.penMayWrite()

                    override suspend fun commit(
                        ledger: String,
                        records: List<TreatmentRecord>,
                    ) = treatments.log.storeFromPen(records) { data.penLedger.commit(ledger, it) }
                },
            settings = data.settings,
            clock = clock,
            roleSource = spec,
            scope = scope,
            ports =
                PenNotificationPorts(
                    readsChannel = Channels.PEN_RESULTS,
                    checkChannel = Channels.PEN_CHECK,
                    group = info.key,
                    post = { kind, build -> NotificationGroups.post(app, id(kind), channel(kind), build) },
                    cancel = { kind -> NotificationGroups.cancel(app, id(kind), info) },
                ),
        )
    }

    /**
     * The part that needs only device-protected storage, so it also runs before the first unlock after a restart: the
     * source and the hub. [App] starts it; the service and the receivers that run then wait for it ([awaitMonitor]).
     */
    val monitorReady: Deferred<Unit> =
        scope.async(dispatchers.io, CoroutineStart.LAZY) {
            // until the pump's answer and its signs are read (below, after the unlock) it may be one that corrects by itself
            monitor.hubImpl.setPumpUnheard(true)
            must("source") { source.heal() }
            // never left undecided: [spec] waits for it
            try {
                must("infer") { inferSource() }
            } finally {
                if (inferred.value == null) inferred.value = Inferred(null)
            }
            must("monitor", late = { startMonitoring(StartReason.App) }) { monitor.ready() }
        }

    /**
     * Before the first unlock after a restart: whether this phone monitors now, decided once per process (nothing can
     * change the source or the pairing while it's locked). Your own sensor read here does: the pairing, the alert settings
     * and state are device-protected (#160). A Sukrara stream doesn't (its sharing identity stays credential-encrypted),
     * nor Juggluco (it doesn't run before the unlock either): the locked-boot notice and its *No data* alarm stand in for
     * them.
     */
    val monitorsLocked: Deferred<Boolean> =
        scope.async(dispatchers.io, CoroutineStart.LAZY) {
            monitorReady.await()
            val s = spec.first()
            !unlocked.value && s?.readsSensor == true && sourceReadiness(s) == Readiness.Ready
        }

    /**
     * THE alerts module when alerts run in this process now: always once [unlocked]; before, on a phone that monitors
     * then ([monitorsLocked]). Null otherwise: the locked-boot notice and its *No data* alarm stand in.
     */
    suspend fun runningAlerts(): AlertsModule? = if (unlocked.value || monitorsLocked.await()) alerts else null

    /** [runningAlerts] without waiting (System UI's binder thread): null while that isn't decided yet, too. */
    val runningAlertsNow: AlertsModule?
        get() = if (unlocked.value || (monitorsLocked.isCompleted && monitorsLocked.getCompleted())) alerts else null

    /**
     * The phone was unlocked after a start before it: the readings taken before the unlock go into the history, the
     * waiting inputs open ([unlocked]) and [ready] loads the rest. Idempotent; off the main thread.
     */
    suspend fun onUnlocked() {
        if (!userUnlocked()) return
        // everything that waits for the unlock hangs on it
        must("unlock") { data.unlock() }
    }

    /**
     * Loads what the modules need from disk, once, off the main thread. [App] starts it; anything that reads state
     * first does `graph.ready.await()` (cheap once done). After a start before the first unlock it waits for the unlock.
     */
    val ready: Deferred<Unit> =
        scope.async(dispatchers.io, CoroutineStart.LAZY) {
            unlocked.first { it }
            // a step that fails is noted and the next one still runs: a damaged database must not keep the hub (and so the
            // service, the notification and the alerts) from starting. What readings, alerts or followers depend on
            // ([must]) is tried again in the background until it works, never left out until the next start (#315)
            step("data") { data.ready() }
            // readings a process that died before the unlock left in device-protected storage go into the history
            must("unlock") { data.unlock() }
            // a version change replaced the database with an empty one: Import history is offered again
            step("history") { if (data.databaseReplaced.value) setup.offerHistoryAgain() }
            // the pump stores: the sources attached when the app last ran replay, what came before the unlock is stored
            must("pump") { monitor.pumpHubImpl.open(data.pumpStore) }
            monitorReady.await()
            // the follow and the setup record are readable now: what an unanswered install reads is decided again
            must("infer") { inferSource() }
            step("alert sources") { scope.keep("alert sources", vital = true) { keepRings() } }
            step("pump unheard") { scope.keep("pump unheard", vital = true) { pumpUnheard.collect(monitor.hubImpl::setPumpUnheard) } }
            sourceLost()
            step("root") { monitor.readyUnlocked() }
            step("known names") { KnownNames(this@AppGraph).start() }
            step("support") { SupportKeeper(this@AppGraph).start() }
            must("widgets") { widgets.start() }
            step("car") { car.start() }
            must("sign-ins") { integrations.load(scope) }
            // a change of whose glucose that Android cut: the history of the person before goes before anything more is read
            step("person before") { sources.goOn() }
            step("integrations") {
                integrations.start(scope)
                pebbleNow.value = integrations.pebble
                wrist.come(integrations.pebble)
                // nothing left on the watch pages' list: its notification has nothing to open
                scope.keep("not logged from the watch") {
                    integrations.watchSettings
                        ?.notLogged
                        ?.map { it.isEmpty() }
                        ?.distinctUntilChanged()
                        ?.collect { if (it) NotLoggedNotice.cancel(app) }
                }
            }
            // the MiniMed source's pump feeds the pump hub while MiniMed is the source (docs/54 I2); leaving it detaches
            // it (its stored rows stay as history until a change of whose glucose)
            step("minimed pump") {
                // a 780G is a pump, and so is a Nightscout site's (docs/54 I1) and AAPS's on the phone (I3): the first time
                // a real pump speaks while nobody answered *Do you use an insulin pump?* (*No pump* is an answer), Sukrara takes
                // it as a yes once (the pump defaults: the treatments' mute lines off) and the question is done. What the
                // store replays at a start speaks for no pump, so only fresh data counts; Omnipod 5 is read once chosen
                scope.keep("minimed pump") {
                    val spoke =
                        monitor.pumpHub.state
                            .mapNotNull { s ->
                                s.source
                                    ?.takeIf { s.link(clock.now().epochSecond) == PumpLink.Fresh }
                                    ?.let { PumpSystem.ofPump(it.id) }
                                    ?.takeIf { it != PumpSystem.Sukrara && it != PumpSystem.Omnipod5 }
                            }.first()
                    if (pump.chosen.first().isEmpty()) {
                        pump.choose(spoke)
                        setup.setupStore.update(SetupMachine::completePump)
                    }
                }
                // each of these feeds the hub only while its pump is known to be the person's whose glucose shows (the hub's
                // own rule, PumpPerson): Omnipod 5's notifications (docs/54 I4) while the reader is on
                scope.keep("minimed pump") {
                    integrations.omnipod5On.collectLatest { on ->
                        if (on) {
                            monitor.pumpHub.attach(integrations.omnipod5.pump)
                        } else {
                            monitor.pumpHubImpl.detach(Omnipod5Pump.ID)
                        }
                    }
                }
                // a Medtrum EasyView account (docs/54 I5) while signed in: it follows someone, so the hub reads it only once the
                // person said it is the one shown; another account or person is another pump
                scope.keep("minimed pump") {
                    combine(
                        integrations.medtrumPump.pumps,
                        pump.medtrum,
                    ) { p, on -> p.takeIf { on } }.distinctUntilChanged().collectLatest { p ->
                        for (id in monitor.pumpHub.state.value
                            .let { it.attached + it.withheld }) {
                            if (PumpPerson.of(id) == PumpOf.Account && id != p?.info?.id) monitor.pumpHubImpl.detach(id)
                        }
                        if (p != null) monitor.pumpHub.attach(p)
                    }
                }
                scope.keep("minimed pump") {
                    // another person's MiniMed starts anew: nothing said of the one before is kept in between
                    val person = spec.map { it?.person }
                    combine(integrations.miniMedPumpOn, person, ::Pair).distinctUntilChanged().collectLatest { (on, _) ->
                        if (on) {
                            monitor.pumpHub.attach(integrations.miniMedPump)
                        } else {
                            monitor.pumpHubImpl.detach(integrations.miniMedPump.info.id)
                        }
                    }
                }
            }
            // sending to the watch turned off (the Garmin page, setup): the Garmin tip is closed for the apps found then,
            // as turning the update check off closes its tip; another app turning up on a watch shows it again
            step("garmin tip") {
                scope.keep("garmin tip") {
                    integrations.aura.on
                        .distinctUntilChanged()
                        .drop(1)
                        .filter { !it }
                        .collect {
                            val tip =
                                AppGarmin.tip(
                                    integrations.aura.state.value
                                        .copy(on = false),
                                ) ?: return@collect
                            home.bannerMemory.update { m -> m.dismissKeys(tip.keys, clock.now()) }
                        }
                }
            }
            // the listener stays bound while MiniMed Mobile + CareLink is the source (your glucose), and unbinds itself
            // otherwise; someone else's MiniMed, and yours picked as *MiniMed CareLink*, are CareLink alone
            step("minimed") {
                scope.keep("minimed") {
                    combine(spec, source.data.map { it.careLinkOnly }) { s, only ->
                        s?.takeIf { it.kind == SourceKind.MiniMed }?.person?.let { p -> p to (p == Person.Theirs || only) }
                    }.distinctUntilChanged()
                        .collect { pick ->
                            val alone = pick?.second == true
                            integrations.miniMedSource.setCareLinkOnly(alone)
                            integrations.miniMedSource.setSource(pick?.first == Person.Yours && !alone)
                        }
                }
                // someone else's MiniMed has something to read once a CareLink sign-in is saved (and nothing once it's gone)
                scope.keep("minimed") {
                    integrations.careLinkAccount.saved
                        .map { it != CareLinkAccount.Saved.None }
                        .distinctUntilChanged()
                        .drop(1)
                        .collect {
                            val s = spec.first()
                            if (s?.kind == SourceKind.MiniMed && s.person == Person.Theirs) startMonitoring(StartReason.App)
                        }
                }
            }
            // the name LibreLinkUp gives the person it reads: the hub shows it only while LibreLinkUp is the source
            step("source name") {
                scope.keep("source name") {
                    integrations.libreLinkUpSource.personName.collect { monitor.hubImpl.setName(SourceKind.LibreLinkUp, it) }
                }
            }
            step("pens") { pens.start() }
            // the sensor's end in the calendar (opt-in, the wearer's phone)
            step("calendar") { scope.keep("calendar") { sensorCalendar.keepInLine() } }
            // a Libre tap opens the new-sensor flow only on the wearer's phone reading the sensor itself (the row
            // shows only then: never on and hidden)
            step("sensor tap") {
                scope.keep("sensor tap") {
                    spec
                        .map { it?.owner == true && it.readsSensor }
                        .distinctUntilChanged()
                        .collect { allowed -> if (!allowed) sensor.tapLaunch.set(false) }
                }
            }
            // the alerts' source follows *Settings from* (the wearer's alerts, or rules run here)
            step("settingsFrom") { scope.keep("settingsFrom") { followerSettings.keepAlertSource() } }
            // alert settings an earlier version stored: whether the night was ever set is said once
            step("night") { scope.keep("night") { followerSettings.settleNight() } }
            // sharing runs while this phone reads your glucose first-hand (needs an identity: created / restored in
            // Settings › Sharing)
            step("share") { scope.keep("share", vital = true) { shareOwner.ownerEngine.followSource(outgoing, scope) } }
            must("follower", late = { startMonitoring(StartReason.App) }) { follower.engine.load() }
            step("follows") {
                followFoundBehind()
                // a `leave` a previous run couldn't send goes now (and its notification while it waits)
                followUntoldLeaves()
                // a follow that ended (declined, invite used, removed) arms no "no data" alarm for a stream that won't come
                scope.keep("follower") {
                    follower.engine.state.map { it.ended }.distinctUntilChanged().collect { ended ->
                        if (ended && spec.first()?.stream == true) resetMonitoring(fence = true)
                    }
                }
            }
        }

    /**
     * The source's one reading source, or null when nothing is set up to monitor (then the service doesn't run). The
     * sensor or Juggluco: a debug build's synthetic source when switched on, else the sensor source once a sensor is
     * paired (or Juggluco is the source). A Sukrara stream: the follower engine.
     */
    private suspend fun readingSource(spec: SourceSpec): ReadingSource? =
        when (spec.kind) {
            SourceKind.Sensor, SourceKind.PhoneApp -> BuildVariant.wearerSource(this) ?: sensorSource(spec)

            // its token is credential-encrypted: nothing to ask the site before the unlock
            SourceKind.Nightscout -> if (unlocked.value) integrations.nightscoutSource else null

            // its account is credential-encrypted: nothing to ask LibreLinkUp before the unlock
            SourceKind.LibreLinkUp -> if (unlocked.value) integrations.libreLinkUpSource else null

            // its account is credential-encrypted: nothing to ask Dexcom before the unlock
            SourceKind.DexcomShare -> if (unlocked.value) integrations.dexcomShareSource else null

            // not built: never offered, so never stored
            SourceKind.DexcomApp -> null

            // the follower engine's identity and state are credential-encrypted: nothing to follow before the unlock
            SourceKind.Sukrara -> if (unlocked.value) follower.engine.takeIf { it.isFollowing() } else null

            // MiniMed Mobile's notification and CareLink (your glucose), CareLink alone (someone else's): their state and
            // the sign-in are credential-encrypted, and MiniMed doesn't run before the unlock either
            SourceKind.MiniMed -> if (unlocked.value) integrations.miniMedSource else null
        }

    /**
     * Whether [readingSource] gives a source, without building one: no pairing decrypted, no made-up source built (the
     * starter asks on every start and health check). Nothing set up (no sensor paired, no Nightscout site, not
     * following) is [Readiness.Nothing]: this phone isn't monitoring then; Juggluco, Nightscout and a stream before the
     * first unlock only wait.
     */
    private suspend fun sourceReadiness(spec: SourceSpec): Readiness =
        when (spec.kind) {
            SourceKind.Sensor, SourceKind.PhoneApp -> {
                when {
                    BuildVariant.hasWearerSource(this) || readsSensor(spec) -> Readiness.Ready
                    spec.kind == SourceKind.PhoneApp -> Readiness.AfterUnlock
                    else -> Readiness.Nothing
                }
            }

            SourceKind.Nightscout -> {
                when {
                    !unlocked.value -> Readiness.AfterUnlock

                    nightscoutSourceConfig.data
                        .first()
                        .url
                        .isNotEmpty() -> Readiness.Ready

                    else -> Readiness.Nothing
                }
            }

            // someone picked after a sign-in (the Connect step); a refused password later is the source's own state
            SourceKind.LibreLinkUp -> {
                when {
                    !unlocked.value -> Readiness.AfterUnlock

                    libreLinkUpConfig.data
                        .first()
                        .patient
                        .isNotEmpty() -> Readiness.Ready

                    else -> Readiness.Nothing
                }
            }

            // signed in (the Connect step); a refused password later is the source's own state
            SourceKind.DexcomShare -> {
                when {
                    !unlocked.value -> Readiness.AfterUnlock
                    dexcomShareConfig.account.first().isNotEmpty() -> Readiness.Ready
                    else -> Readiness.Nothing
                }
            }

            SourceKind.DexcomApp -> {
                Readiness.Nothing
            }

            SourceKind.Sukrara -> {
                when {
                    !unlocked.value -> Readiness.AfterUnlock
                    follower.engine.isFollowing() -> Readiness.Ready
                    else -> Readiness.Nothing
                }
            }

            // the notification channel runs from the first unlock whether or not access is on yet: its state (Sukrara
            // can't read notifications) shows, and no data counts as for any source (docs/51 "Access revoked")
            // someone else's: once a CareLink sign-in is saved (signed out later is the source's own state)
            SourceKind.MiniMed -> {
                when {
                    !unlocked.value -> Readiness.AfterUnlock
                    spec.person == Person.Yours -> Readiness.Ready
                    integrations.careLinkAccount.saved.value != CareLinkAccount.Saved.None -> Readiness.Ready
                    else -> Readiness.Nothing
                }
            }
        }

    /** Whether the source talks to the sensor over Bluetooth: the sensor Sukrara reads (not Juggluco, not a stream). */
    private fun needsBluetooth(): Flow<Boolean> = spec.map { it?.readsSensor == true }

    /** What an alarm's page draws its card with (#368), as every card; its age moves on without a reading too. */
    fun alarmGlucose(): Flow<AlarmGlucose> =
        combine(
            monitor.hub.state,
            cardTreatments,
            graphConfig,
            // a setting that can't be read shows nothing over the lock screen
            data.settings.flow(SurfaceSettings.LockScreen).keptReading("alarm on the lock screen") { false },
            everyTick(),
        ) { glucose, treatments, config, onLockScreen, _ ->
            AlarmGlucose(glucose, treatments, config, clock.now(), onLockScreen)
        }

    private fun everyTick(): Flow<Unit> =
        flow {
            while (true) {
                emit(Unit)
                delay(CARD_TICK_MS)
            }
        }

    /**
     * THE treatments of every card outside the app (the glucose notification, the widgets, the lock screen, the car, an alarm's
     * page): as far back as home's ([PumpCard.LOG_S]), whatever hours a card's chart shows. A pump's parts count from entries
     * days old: with a day of them, a set logged the day before yesterday was gone from the widgets (#443).
     */
    private val cardTreatments: Flow<List<Treatment>> by lazy { treatmentsOf(Duration.ofSeconds(PumpCard.LOG_S), "card treatments") }

    /** THE treatments of the last [TREATMENTS_WINDOW], for the alert runtime: no rule looks further back. */
    private val recentTreatments: Flow<List<Treatment>> by lazy { treatmentsOf(TREATMENTS_WINDOW, "recent treatments") }

    /**
     * The treatments of the last [window] (and any later), the window moving forward every hour; one query for all who read
     * [name]. None before the unlock (they are credential-encrypted).
     */
    private fun treatmentsOf(
        window: Duration,
        name: String,
    ): Flow<List<Treatment>> =
        whenUnlocked(emptyList()) {
            flow {
                while (true) {
                    emit(clock.now() - window)
                    delay(Duration.ofHours(1).toMillis())
                }
            }.flatMapLatest { from ->
                // another person's insulin never counts as this one's, nor mutes their alert, while its delete isn't done (#402)
                leftAt.flatMapLatest { at ->
                    data.treatments.since(from).map { all -> if (at == null) all else all.filter { it.modifiedAt >= at } }
                }
            }
        }.keptReading(name) { emptyList() }
            .shareIn(scope, SharingStarted.WhileSubscribed(SHARE_STOP_MS), replay = 1)

    /**
     * Both copies of whose glucose and where from were damaged and nothing else says it ([inferSource]): this phone
     * monitored and doesn't any more. The notification says so at once, at every start of the process, whether or not the
     * app is opened; setup says it above its steps.
     */
    private suspend fun sourceLost() =
        step("lost source") { if (data.sourceLost && spec.first() == null) monitor.starter.start(StartReason.App) }

    /** A step of the start that readings, alerts or followers depend on ([orAgain]); [late] = what waited for it. */
    private suspend fun must(
        name: String,
        late: suspend () -> Unit = {},
        load: suspend () -> Unit,
    ) = orAgain(scope, "start: $name", load, vital = true, late = late)

    private suspend fun step(
        name: String,
        load: suspend () -> Unit,
    ) {
        try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // out of memory too: the steps after it are the alarms'
            android.util.Log.e("Sukrara.app", "$name not loaded: ${e.javaClass.simpleName}")
            Survived.report("start: $name", e)
        }
    }

    private suspend fun sensorSource(spec: SourceSpec): ReadingSource? =
        if (readsSensor(spec)) RunWhileAttached(sensor.source, sensor.source::start, sensor.source::stop) else null

    /**
     * The sensor module has something to read: Juggluco is the source (not before the first unlock: it doesn't run
     * then, nor does its secret open), or a sensor is paired (a damaged pairing too: its source shows "scan the sensor
     * again").
     */
    private suspend fun readsSensor(spec: SourceSpec): Boolean =
        if (spec.kind ==
            SourceKind.PhoneApp
        ) {
            unlocked.value
        } else {
            sensor.pairings.exists()
        }

    /** [spec] as read: the source, or null when there is none. */
    data class SpecLoad(val spec: SourceSpec?)

    private companion object {
        /** An alert event for the followers that couldn't go is no news after this. */
        val ALERT_NEWS: Duration = Duration.ofMinutes(5)
        val TREATMENTS_WINDOW: Duration = Duration.ofHours(25)

        /** An alarm's page moves its card's age on this often: well under the minute the card counts in. */
        const val CARD_TICK_MS = 10_000L

        /** A config nobody draws with stops being read after this (a screen rotation keeps it). */
        const val SHARE_STOP_MS = 5_000L

        /** A change of whose glucose lasts this long before home says so: a year of readings goes in a few seconds. */
        const val CHANGE_LASTS_MS = 20_000L

        /** How long the hub may take to read the stored readings again. */
        const val REREAD_MS = 10_000L

        /** How long the pump hub may take to put a pump off the card. */
        const val OFF_CARD_MS = 5_000L

        /** How long a pump may take to speak after a start before home asks which one is used. */
        const val PUMP_SPEAKS_MS = 20_000L

        /** Settings › Insulin pump and setup's *Do you use an insulin pump?* exist (since the MiniMed source's pump, docs/54 I2). */
        val PUMP_OFFERED: Boolean = true

        /** Juggluco's package: its launcher shows it is installed (what an unanswered install reads, [inferSource]). */
        const val JUGGLUCO_PACKAGE = "tk.glucodata"
    }
}
