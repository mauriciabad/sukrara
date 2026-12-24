// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.FollowerSettingsBridge
import app.mauri.sukrara.SourceRecord
import app.mauri.sukrara.SourceStore
import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.core.data.DataModule
import app.mauri.sukrara.core.data.Retention
import app.mauri.sukrara.core.data.dexcomshare.DexcomShare
import app.mauri.sukrara.core.data.libreview.LibreLinkUp
import app.mauri.sukrara.core.data.readings.HistoryFence
import app.mauri.sukrara.core.data.readings.TrendReadings
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.LinkUpdate
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.PumpArrows
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TrendUse
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.keptReading
import app.mauri.sukrara.core.model.pump.PumpSourcing
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareAccount
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareConfig
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareSource
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareState
import app.mauri.sukrara.integrations.librelinkup.LibreLinkUpSource
import app.mauri.sukrara.integrations.librelinkup.LluAccount
import app.mauri.sukrara.integrations.librelinkup.LluSourceConfig
import app.mauri.sukrara.integrations.librelinkup.LluSourceSettings
import app.mauri.sukrara.integrations.librelinkup.LluSourceState
import app.mauri.sukrara.integrations.nightscout.site.NightscoutAccount
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSource
import app.mauri.sukrara.integrations.nightscout.site.NsSourceConfig
import app.mauri.sukrara.integrations.nightscout.site.NsSourceSettings
import app.mauri.sukrara.integrations.nightscout.site.NsSourceState
import app.mauri.sukrara.monitor.alerts.AlertEventSink
import app.mauri.sukrara.monitor.alerts.AlertRecord
import app.mauri.sukrara.monitor.alerts.AlertRuntime
import app.mauri.sukrara.monitor.alerts.AlertStateStore
import app.mauri.sukrara.monitor.alerts.DueRing
import app.mauri.sukrara.monitor.alerts.NoDataWhy
import app.mauri.sukrara.monitor.alerts.SourceAsked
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
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/** What one start of the process is given ([main]). */
class Setup(
    val dir: File,
    val lock: KeyLock,
    val relays: RelayAccess = RelayAccess.Public,
    /** Tests: a LibreLinkUp of this machine instead of Abbott's (scheme, host). */
    val lluServer: Pair<String, String>? = null,
    val restart: (String) -> Unit,
)

/** Everything behind the windows, wired as Android's `AppGraph` wires it: the stores, the sources, the hub and the alerts. */
class Logic(
    start: Setup,
    private val send: (ToWindow) -> Unit,
    val moment: Moment = RealTime(),
) {
    private val clock: Clock = moment.clock
    private val dispatchers = DefaultDispatchers
    val scope = CoroutineScope(SupervisorJob() + dispatchers.default)
    val network = HostNetwork()
    private val storage = DesktopStorage(start.dir, start.restart)
    val wakes = Wakes.none(moment::elapsedMs)

    /** The settings the window gave. */
    val given = WindowSettings()
    val data = DataModule(storage, BUILD, dispatchers, clock, Retention(), DesktopSecretBox(File(start.dir, "keys"), start.lock)) { true }
    private val fence = data.typedStore("history", HistoryFence.serializer(), HistoryFence(), HistoryFence())

    val source =
        SourceStore(
            data.typedStore("source", SourceRecord.serializer(), SourceRecord(), SourceRecord()),
            data.typedStore("source-backup", SourceRecord.serializer(), SourceRecord(), SourceRecord()),
        )
    val spec: Flow<SourceSpec?> = source.data.map { it.spec }.distinctUntilChanged()
    private val sourceChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val settings: FollowerSettingsBridge by lazy {
        FollowerSettingsBridge(
            own = given,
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

    /** This PC's own alert settings. */
    val alertSettings: Flow<AlertSettings> get() = alertStore.settings

    private val pumpArrows: Flow<Boolean> =
        flow { emitAll(combine(spec, follower.engine.state) { s, f -> PumpArrows.of(s?.kind, (f as? FollowState.Following)?.source?.kind) }) }
            .distinctUntilChanged()

    /** THE hub's readings (one a process), without and with their trend: for the hub and for what the window gets. */
    val rawReadings: ReadingsRepository by lazy { data.hubReadings() }
    val trends: Flow<TrendUse> by lazy { TrendReadings.use(settings.settings, pumpArrows) }
    val readings: ReadingsRepository by lazy { TrendReadings(rawReadings, trends) }

    val hub: GlucoseHubImpl by lazy {
        GlucoseHubImpl(
            scope,
            dispatchers,
            clock,
            readings,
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
            notices = { n, _ -> log("follower", "notice ${n.name}") },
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
    private val lluState by lazy { data.typedStore("librelinkup-source", LluSourceState.serializer(), LluSourceState(), LluSourceState()) }
    val libreLinkUp: LibreLinkUpSource by lazy {
        LibreLinkUpSource(
            lluConfig,
            LluAccount(data.secureStore, start.lluServer?.let { (s, h) -> LibreLinkUp(data.http, s, h) { h } } ?: LibreLinkUp(data.http), clock),
            lluState,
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

    val presenter = WindowPresenter(send, ::because) { clock.now().epochSecond }
    private val recent: Flow<List<Treatment>> =
        flow { emitAll(data.treatments.since(clock.now() - Duration.ofDays(2))) }.keptReading("treatments") { emptyList() }

    val pumpArrowsNow: StateFlow<Boolean> by lazy { pumpArrows.stateIn(scope, SharingStarted.Eagerly, false) }

    /** Whose readings are here, by a number; null while those of the person before are being deleted. */
    val histories = MutableStateFlow<Int?>(0)
    private var history = 0

    /** The number the window knows the readings by ([Readings.history]); null before the first, and while they are being deleted. */
    var sentHistory: () -> Int? = { null }

    /** The loop that runs the rules by the time. */
    val loop = RulesLoop(clock, { alerts }, send) { log("alerts", it) }

    /** When the source last answered in this run (epoch s); null = not yet, or it can't tell. */
    val answeredAt: StateFlow<Long?> by lazy {
        val quietS = alertStore.settings.map { (it.rule(AlertKind.NO_DATA).threshold * 60).toLong() }
        spec.flatMapLatest { s ->
            when (s?.kind) {
                SourceKind.LibreLinkUp -> libreLinkUp.uploader.map { it?.answeredAt?.epochSecond }
                SourceKind.Sukrara -> combine(hub.state.map { it.link?.source }, quietS) { w, quiet -> w?.saidAt(quiet)?.epochSecond }
                else -> flowOf(null)
            }
        }.stateIn(scope, SharingStarted.Eagerly, null)
    }

    private val own: AlertRuntime by lazy { alertsOf(computer = true) }
    private var told: AlertRuntime? = null
    val alerts: AlertRuntime get() = told ?: own

    private fun alertsOf(
        computer: Boolean,
        treatments: Flow<List<Treatment>> = recent,
        events: AlertEventSink = AlertEventSink { },
    ) = AlertRuntime(
        alertStore,
        treatments,
        presenter,
        loop,
        events,
        hub::setAlerts,
        clock,
        log = { log("alerts", it) },
        logEvent = { log("alerts", it) },
        elapsed = { moment.elapsedMs() / 1000 },
        locked = { true },
        highCheckPresenter = presenter,
        asked = if (computer) SourceAsked(moment::slept, flow { emitAll(answeredAt) }) else null,
    )

    /** `--test`: the rules of [computer] or a phone over what is saved, with the doses and the ear a timeline has. */
    fun startAgain(
        computer: Boolean,
        treatments: Flow<List<Treatment>>,
        events: AlertEventSink,
    ) {
        told = alertsOf(computer, treatments, events)
    }

    /** Why no data comes, for its alert. */
    private fun because(now: Long): Because? {
        val s = hub.state.value
        s.source.maintenance?.let { return Because("maintenance", until = it.until?.epochSecond) }
        s.link?.update?.let { return Because("update", who = if (it == LinkUpdate.ThisApp) "this" else "wearer") }
        val link = s.link ?: return null
        return when (val why = NoDataWhy.of(link, Instant.ofEpochSecond(now))) {
            null -> null
            NoDataWhy.Maintenance -> Because("maintenance", until = link.source?.until?.epochSecond)
            else -> Because("wearer", side = why.name.removePrefix("Wearer").replaceFirstChar(Char::lowercase))
        }
    }

    init {
        data.fence = { fence.data.first().at }
        // a connection from before a sleep or another network looks open and never answers: the first call after it would time out
        network.watch { data.http.connectionPool.evictAll() }
    }

    fun rang(so: RangSo) = presenter.rang(so)

    /** The person clicked or swiped what [slot] shows away. */
    suspend fun seen(
        slot: String,
        id: String,
    ) {
        when {
            slot == DueRing.SENSOR_ENDED -> {
                alerts.sensorEndedSeen()
            }

            slot == WindowPresenter.HIGH_CHECK -> {
                alerts.highCheckSeen()
            }

            PumpAlertKind.fromWire(slot) != null -> {
                alerts.pumpSeen(slot)
            }

            else -> {
                val kind = presenter.kindIn(slot) ?: return
                alerts.dismissed(kind, id)
                alerts.acknowledge(kind, swipe = true)
            }
        }
    }

    fun log(area: String, line: String) = data.diagLog.log(area, line)

    /**
     * Opens what is on the disk, and starts the rules; [step] names each piece of it as it begins. Nothing here waits for a network, an
     * account or a reading. Then [follow].
     */
    suspend fun start(step: (String) -> Unit) {
        step("files")
        storage.step = { step("files") }
        data.ready()
        data.unlock()
        storage.step = {}
        step("files")
        pumpHub.open(data.pumpStore)
        source.heal()
        // `sources` says who is signed in, before `ready`
        libreLinkUp.account.load()
        follower.engine.load()
        step("readings")
        hub.start()
        pumpHub.start()
        hub.awaitInputs()
        hub.setService(ServiceState.Running)
        step("alerts")
        alerts.observe(
            scope,
            hub.state,
            settings.alertMirror,
            follower.engine.alerts.mapNotNull { AlertEvent.decode(AlertCodec.encode(it)) },
            pumpAlarms = follower.engine.pumpAlarms,
        )
        loop.look(force = true)
    }

    /** The source, as it is now and as it changes. */
    fun follow() {
        scope.keep("source", vital = true) {
            combine(spec, sourceChanges.onStart { emit(Unit) }) { s, _ -> s }.collectLatest { s -> s?.let { read(it) }?.let { attach(it) } }
        }
    }

    /** `--test`: the stores only; the messages are the world. */
    suspend fun startTest() {
        data.ready()
        data.unlock()
        follower.engine.load()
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

    /** Another source than the one read now, whose history [choose] would delete unless it is the same person's. */
    suspend fun changes(next: SourceSpec) = source.data.first().spec.let { it != null && it != next }

    /** Whose glucose and where from; another person's history goes first, asked about by the window that calls this. */
    suspend fun choose(
        next: SourceSpec,
        same: Boolean,
    ) {
        if (!same && changes(next)) anotherPerson()
        source.update { it.with(next, samePerson = same) }
        sourceChanges.emit(Unit)
    }

    private suspend fun anotherPerson() {
        histories.value = null
        try {
            data.readings.deleteAll()
            data.treatments.deleteAll()
            data.pumpStore.deleteAll()
            alerts.reset()
            hub.resetMonitoring()
        } finally {
            histories.value = ++history
        }
    }

    /** LibreLinkUp's account as it is now: what it gives puts it back, whatever a sign-in did meanwhile. */
    suspend fun libreLinkUpAsIs(): suspend () -> Unit {
        val secret = data.secureStore.read(LluAccount.NAME)
        val patient = source.data.first().libreLinkUpPatient
        val state = lluState.data.first()
        return {
            if (secret == null) data.secureStore.delete(LluAccount.NAME) else data.secureStore.write(LluAccount.NAME, secret)
            libreLinkUp.account.load()
            libreLinkUp.keepPerson()
            lluState.update { state }
            source.update { it.copy(libreLinkUpPatient = patient) }
            libreLinkUp.kick()
        }
    }

    companion object {
        const val BUILD = "0.1.0"

        /** The sources the window can choose now; the others come with their sign-ins (part 2). */
        val KINDS = setOf(SourceKind.Sukrara, SourceKind.LibreLinkUp)
    }
}
