// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import android.content.Context
import android.content.res.Resources
import app.mauri.sukrara.SourceRecord
import app.mauri.sukrara.SourceStore
import app.mauri.sukrara.FollowerSettingsBridge
import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.data.DataModule
import app.mauri.sukrara.core.data.Retention
import app.mauri.sukrara.core.data.libreview.LibreLinkUp
import app.mauri.sukrara.core.data.readings.HistoryFence
import app.mauri.sukrara.core.data.readings.TrendReadings
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.PumpArrows
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.keptReading
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.designsystem.alerts.AlertWords
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.RoundedFont
import app.mauri.sukrara.graph.stats.toPoint
import app.mauri.sukrara.integrations.librelinkup.LibreLinkUpSource
import app.mauri.sukrara.integrations.librelinkup.LluAccount
import app.mauri.sukrara.integrations.librelinkup.LluSourceConfig
import app.mauri.sukrara.integrations.librelinkup.LluSourceSettings
import app.mauri.sukrara.integrations.librelinkup.LluSourceState
import app.mauri.sukrara.monitor.alerts.AlertCopy
import app.mauri.sukrara.monitor.alerts.AlertEventSink
import app.mauri.sukrara.monitor.alerts.AlertRecord
import app.mauri.sukrara.monitor.alerts.AlertRuntime
import app.mauri.sukrara.monitor.alerts.AlertStateStore
import app.mauri.sukrara.monitor.alerts.NoDataWhy
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import app.mauri.sukrara.monitor.hub.PumpHubImpl
import app.mauri.sukrara.protocol.event.AlertCodec
import app.mauri.sukrara.protocol.follow.LeaveOutbox
import app.mauri.sukrara.share.FollowerModule
import app.mauri.sukrara.share.follower.FollowState
import app.mauri.sukrara.share.follower.PumpAttach
import app.mauri.sukrara.share.follower.WearerSettingsCache
import app.mauri.sukrara.share.transport.RelayAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import java.io.File
import app.mauri.sukrara.integrations.nightscout.site.NightscoutAccount
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSource
import app.mauri.sukrara.integrations.nightscout.site.NsSourceConfig
import app.mauri.sukrara.integrations.nightscout.site.NsSourceSettings
import app.mauri.sukrara.integrations.nightscout.site.NsSourceState
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareAccount
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareConfig
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareSource
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareState
import app.mauri.sukrara.core.data.dexcomshare.DexcomShare
import app.mauri.sukrara.core.model.pump.PumpSourcing
import kotlinx.coroutines.coroutineScope
import java.util.Locale

/** What one start of the process is given ([main]). */
class Start(
    val dir: File,
    /** Android's words, fonts and drawings, as the installer lays them out. */
    val res: File,
    val language: Locale,
    val lock: KeyLock,
    val relays: RelayAccess = RelayAccess.Public,
    /** Tests: a LibreLinkUp of this machine instead of Abbott's (scheme, host). */
    val lluServer: Pair<String, String>? = null,
    val restart: (String) -> Unit,
)

/** Everything behind the windows, wired as Android's `AppGraph` wires it: the stores, the sources, the hub and the alerts. */
class Logic(start: Start, private val pipe: Pipe, private val clock: Clock = SystemClock) {
    private val dispatchers = DefaultDispatchers
    val scope = CoroutineScope(SupervisorJob() + dispatchers.default)
    val network = HostNetwork()
    private val storage = DesktopStorage(start.dir, start.restart)
    val wakes = Wakes.none(storage::elapsedMs)
    val data = DataModule(storage, VERSION, dispatchers, clock, Retention(), DesktopSecretBox(File(start.dir, "keys"), start.lock)) { true }
    private val fence = data.typedStore("history", HistoryFence.serializer(), HistoryFence(), HistoryFence())

    private val context =
        Context(Resources(listOf("core/graph", "core/designsystem", "monitor").map { File(start.res, it) }, File(start.res, "assets"), start.language))
    val cardWords = CardWords.of(context.resources)
    private val words = AlertWords.of(context, AlertWords.Ids + AlertCopy.Ids, strict = true)

    val source =
        SourceStore(
            data.typedStore("source", SourceRecord.serializer(), SourceRecord(), SourceRecord()),
            data.typedStore("source-backup", SourceRecord.serializer(), SourceRecord(), SourceRecord()),
        )
    val spec: Flow<SourceSpec?> = source.data.map { it.spec }.distinctUntilChanged()
    private val sourceChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val settings: FollowerSettingsBridge by lazy {
        FollowerSettingsBridge(
            own = data.settings,
            alerts =
                object : FollowerSettingsBridge.AlertsAccess {
                    override val settings get() = alertStore.settings

                    override suspend fun update(transform: (AlertSettings) -> AlertSettings) = alertStore.updateSettings(transform)
                },
            role = spec,
            unlocked = data.unlocked,
            wearer = flow { emitAll(follower.engine.wearerSettings) },
            wearerName = flow { emitAll(hub.state) }.map { it.link?.wearerName }.distinctUntilChanged(),
        )
    }
    private val alertStore: AlertStateStore by lazy {
        AlertStateStore(settings.settings, data.typedStore("alert_state", AlertRecord.serializer(), AlertRecord(), AlertRecord()))
    }

    private val pumpArrows: Flow<Boolean> =
        flow { emitAll(combine(spec, follower.engine.state) { s, f -> PumpArrows.of(s?.kind, (f as? FollowState.Following)?.source?.kind) }) }
            .distinctUntilChanged()

    val hub: GlucoseHubImpl by lazy {
        GlucoseHubImpl(
            scope,
            dispatchers,
            clock,
            TrendReadings(data.hubReadings(), TrendReadings.use(settings.settings, pumpArrows)),
            data.typedStore("monitor-record", MonitorRecord.serializer(), MonitorRecord(), MonitorRecord(startedAtEpochMs = clock.now().toEpochMilli())),
            spec,
        )
    }
    val pumpHub: PumpHubImpl by lazy {
        PumpHubImpl(scope, dispatchers, clock, combine(spec, source.data) { s, r -> s?.let { r.pumpGlucose(it, null) } }, log = { log("pump", it) })
    }

    val follower: FollowerModule by lazy {
        FollowerModule(
            network = network,
            nearby = null,
            secure = data.secureStore,
            http = data.http,
            readings = data.readings,
            treatments = data.treatments,
            wearerSettings = data.typedStore("wearer_settings", WearerSettingsCache.serializer(), WearerSettingsCache(), WearerSettingsCache()),
            hub = hub,
            clock = clock,
            dispatchers = dispatchers,
            notices = { n, who -> pipe.send("notice", "kind" to n.name, "who" to who?.name) },
            relayAccess = start.relays,
            leaveOutbox = data.typedStore("follower_leaves", LeaveOutbox.serializer(), LeaveOutbox(), LeaveOutbox()),
            scope = scope,
            pumpHub = PumpAttach(pumpHub::attach),
            forgetPump = { data.pumpStore.deleteAll() },
            wakes = wakes,
        )
    }

    private val lluConfig =
        object : LluSourceConfig {
            override val data = source.data.map { LluSourceSettings(it.libreLinkUpPatient) }.distinctUntilChanged()
            override val person: Flow<Person?> = source.data.map { it.spec?.person }.distinctUntilChanged()

            override suspend fun set(settings: LluSourceSettings) = source.update { it.copy(libreLinkUpPatient = settings.patient) }
        }
    val libreLinkUp: LibreLinkUpSource by lazy {
        LibreLinkUpSource(
            lluConfig,
            LluAccount(data.secureStore, start.lluServer?.let { (s, h) -> LibreLinkUp(data.http, s, h) { h } } ?: LibreLinkUp(data.http), clock),
            data.typedStore("librelinkup-source", LluSourceState.serializer(), LluSourceState(), LluSourceState()),
            network,
            clock,
            dispatchers.io,
            combine(spec, source.data) { s, r -> r.lifeOf(SourceKind.LibreLinkUp, s) },
            log = { log("librelinkup", it) },
            anotherPerson = { anotherPerson() },
            wakes = wakes,
        )
    }

    private val nightscoutConfig =
        object : NsSourceConfig {
            override val data = source.data.map { NsSourceSettings(it.nightscoutUrl, it.nightscoutTreatments) }.distinctUntilChanged()

            override suspend fun set(settings: NsSourceSettings) =
                source.update { it.copy(nightscoutUrl = settings.url, nightscoutTreatments = settings.treatments) }
        }
    val nightscout: NightscoutSource by lazy {
        NightscoutSource(
            nightscoutConfig,
            NightscoutAccount(data.secureStore, data.http, clock, dispatchers.io, network::online),
            data.typedStore("nightscout-source", NsSourceState.serializer(), NsSourceState(), NsSourceState()),
            data.treatments,
            { null },
            network,
            data.http,
            clock,
            dispatchers.io,
            combine(spec, source.data) { s, r -> r.lifeOf(SourceKind.Nightscout, s) },
            { log("nightscout", it) },
            own = spec.map { it?.owner == true },
            slots = data.historyImport::slotsPerHour,
            wakes = wakes,
        )
    }
    private val dexcomConfig =
        object : DexcomShareConfig {
            override val account = source.data.map { it.dexcomShareAccount }.distinctUntilChanged()

            override suspend fun set(account: String, samePerson: Boolean) = source.update { it.copy(dexcomShareAccount = account) }
        }
    val dexcom: DexcomShareSource by lazy {
        DexcomShareSource(
            dexcomConfig,
            DexcomShareAccount(data.secureStore, DexcomShare(data.http), clock) { log("dexcom", it) },
            data.typedStore("dexcomshare-source", DexcomShareState.serializer(), DexcomShareState(), DexcomShareState()),
            network,
            clock,
            dispatchers.io,
            combine(spec, source.data) { s, r -> r.lifeOf(SourceKind.DexcomShare, s) },
            { log("dexcom", it) },
            wakes,
        )
    }

    val config: StateFlow<GraphConfig> =
        flow { emitAll(GraphSettings.config(settings.settings, pumpArrows)) }
            .keptReading("graph settings") { GraphConfig() }
            .stateIn(scope, SharingStarted.Eagerly, GraphConfig())
    private val presenter: ToastPresenter =
        ToastPresenter(
            pipe,
            words,
            { id, args -> context.resources.getString(context.resources.getIdentifier(id, "string", ""), *args.toTypedArray()) },
            unit = { config.value.unit },
            why = { if (hub.state.value.source.maintenance != null) NoDataWhy.Maintenance else null },
            staleS = { hub.state.value.latest?.toPoint()?.staleS },
        )
    val treatments: TreatmentsRepository get() = data.treatments
    private val recent: Flow<List<Treatment>> = flow { emitAll(data.treatments.since(clock.now() - java.time.Duration.ofDays(2))) }.keptReading("treatments") { emptyList() }

    private val alarm: HostAlarm = HostAlarm(scope, clock, planned = { pipe.send("plan", "at" to it) }) { alerts.tick() }
    val alerts: AlertRuntime by lazy {
        AlertRuntime(
            alertStore,
            recent,
            presenter,
            alarm,
            AlertEventSink { },
            hub::setAlerts,
            clock,
            log = { log("alerts", it) },
            logEvent = { log("alerts", it) },
            elapsed = { storage.elapsedMs() / 1000 },
            locked = { true },
        )
    }

    init {
        RoundedFont.init(context)
        data.fence = { fence.data.first().at }
    }

    fun rang(slot: String, ok: Boolean) = presenter.rang(slot, ok)

    fun log(area: String, line: String) = data.diagLog.log(area, line)

    /** Opens the stores and starts everything; readings come from the source as it is now and as it changes. */
    suspend fun start() {
        data.ready()
        data.unlock()
        pumpHub.open(data.pumpStore)
        source.heal()
        follower.engine.load()
        hub.start()
        pumpHub.start()
        hub.awaitInputs()
        hub.setService(ServiceState.Running)
        alerts.observe(
            scope,
            hub.state,
            settings.alertMirror,
            follower.engine.alerts.mapNotNull { AlertEvent.decode(AlertCodec.encode(it)) },
            pumpAlarms = follower.engine.pumpAlarms,
        )
        scope.keep("source", vital = true) {
            combine(spec, sourceChanges.onStart { emit(Unit) }) { s, _ -> s }.collectLatest { s -> s?.let { read(it) }?.let { attach(it) } }
        }
    }

    private suspend fun attach(s: ReadingSource) =
        coroutineScope {
            (s as? PumpSourcing)?.let { p -> keep("source pump") { p.pumps.collectLatest { it?.let { pump -> pumpHub.attach(pump) } } } }
            hub.attach(s)
        }

    private suspend fun read(s: SourceSpec): ReadingSource? =
        when (s.kind) {
            SourceKind.Sukrara -> follower.engine.takeIf { it.isFollowing() }
            SourceKind.LibreLinkUp -> libreLinkUp
            SourceKind.Nightscout -> nightscout
            SourceKind.DexcomShare -> dexcom
            else -> null
        }

    /** Whose glucose and where from; another person's history goes first, asked about by the window that calls this. */
    suspend fun choose(next: SourceSpec) {
        if (source.data.first().spec?.person?.let { it != next.person } == true) anotherPerson()
        source.update { it.with(next) }
        sourceChanges.emit(Unit)
    }

    private suspend fun anotherPerson() {
        data.readings.deleteAll()
        data.treatments.deleteAll()
        data.pumpStore.deleteAll()
        alerts.reset()
        hub.resetMonitoring()
    }

    /** The invite the person is looking at, between *Look* and *Follow*. */
    var invite: app.mauri.sukrara.protocol.invite.Invite? = null

    /** The newest two days of treatments, as the card draws them. */
    val shownTreatments: List<Treatment> get() = treatmentsNow.value
    private val treatmentsNow: StateFlow<List<Treatment>> = recent.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val unit: GlucoseUnit get() = config.value.unit

    companion object {
        const val VERSION = "0.1.0"
    }
}
