// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.FollowerSettingsBridge
import app.mauri.sukrara.PumpSigns
import app.mauri.sukrara.PumpUnheard
import app.mauri.sukrara.SourceRecord
import app.mauri.sukrara.SourceStore
import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.core.data.DataModule
import app.mauri.sukrara.core.data.Retention
import app.mauri.sukrara.core.data.libreview.LibreLinkUp
import app.mauri.sukrara.core.data.readings.HistoryFence
import app.mauri.sukrara.core.data.readings.TrendReadings
import app.mauri.sukrara.core.data.secure.KeystoreSecureStore
import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.LinkUpdate
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.PumpArrows
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.StorageTrouble
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TrendUse
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.keptReading
import app.mauri.sukrara.core.model.pump.PumpSourcing
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.feature.treatments.SetCare
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareSource
import app.mauri.sukrara.integrations.librelinkup.LibreLinkUpSource
import app.mauri.sukrara.integrations.librelinkup.LluAccount
import app.mauri.sukrara.integrations.librelinkup.LluSourceConfig
import app.mauri.sukrara.integrations.librelinkup.LluSourceSettings
import app.mauri.sukrara.integrations.librelinkup.LluSourceState
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSource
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
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.LeaveOutbox
import app.mauri.sukrara.sensor.juggluco.JugglucoSecret
import app.mauri.sukrara.sensor.juggluco.lan.HomeNetwork
import app.mauri.sukrara.sensor.juggluco.lan.LanJuggluco
import app.mauri.sukrara.sensor.juggluco.lan.LanMemory
import app.mauri.sukrara.sensor.juggluco.lan.LanRecord
import app.mauri.sukrara.sensor.juggluco.lan.LanTypedSecret
import app.mauri.sukrara.settings.SettingsSpec
import app.mauri.sukrara.share.FollowerModule
import app.mauri.sukrara.share.follower.FollowState
import app.mauri.sukrara.share.follower.PumpAttach
import app.mauri.sukrara.share.follower.WearerSettingsCache
import app.mauri.sukrara.share.transport.RelayAccess
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.transformLatest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.onEach
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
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
import kotlinx.coroutines.flow.stateIn

/** What one start of the process is given ([main]). */
class Setup(
    val dir: File,
    val lock: KeyLock,
    val relays: RelayAccess = RelayAccess.Public,
    /** Tests: a LibreLinkUp of this machine instead of Abbott's (scheme, host). */
    val lluServer: Pair<String, String>? = null,
    /** The same for CareLink, instead of Medtronic's. */
    val careLinkServer: Pair<String, String>? = null,
    /** The same for EasyView, instead of Medtrum's. */
    val easyViewServer: Pair<String, String>? = null,
    /** Tests: where every Nightscout site is asked, on this machine. */
    val nightscoutServer: String? = null,
    /** Tests: a Dexcom Share of this machine instead of Dexcom's. */
    val dexcomServer: String? = null,
    /** Where the phones with Juggluco are; tests: made-up ones on this machine. */
    val home: HomeNetwork,
    val restart: (String) -> Unit,
)

/** Everything behind the windows, wired as Android's `AppGraph` wires it: the stores, the sources, the hub and the alerts. */
class Logic(
    private val start: Setup,
    private val send: (ToWindow) -> Unit,
    val moment: Moment = RealTime(),
) {
    private val clock: Clock = moment.clock
    private val dispatchers = DefaultDispatchers
    val scope = CoroutineScope(SupervisorJob() + dispatchers.default)
    val network = HostNetwork()
    private val storage = DesktopStorage(start.dir, start.restart)
    val wakes = wakesOn(scope, moment::elapsedMs)

    /** The settings the window gave. */
    val given = WindowSettings()
    val data = DataModule(storage, BUILD, dispatchers, clock, Retention(), DesktopSecretBox(File(start.dir, "keys"), start.lock)) { true }

    /** Whose history is here, and the others that are kept. */
    val people =
        HistoryIndex().let { none ->
            val index = data.typedStore("histories", HistoryIndex.serializer(), none, none)
            Histories(
                index,
                data.typedStore("histories-backup", HistoryIndex.serializer(), none, none),
                storage,
                moment.clock,
                index::saveNow,
            )
        }

    val source =
        OneWriter(
            SourceStore(
                data.typedStore("source", SourceRecord.serializer(), SourceRecord(), SourceRecord()),
                data.typedStore("source-backup", SourceRecord.serializer(), SourceRecord(), SourceRecord()),
            ),
        )
    val spec: Flow<SourceSpec?> = source.data.map { it.spec }.distinctUntilChanged()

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
        AlertStateStore(settings.settings, data.typedStore(ALERT_STATE, AlertRecord.serializer(), AlertRecord(), AlertRecord()))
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
        PumpHubImpl(scope, dispatchers, clock, pumpWhose.glucose, log = { log("pump", it) })
    }

    /** Whose pump EasyView's account reads, and what the pump hub may show of it. */
    val pumpWhose: PumpWhose by lazy { PumpWhose(source, here, ::isRead, ::nameOf, { easyView.view }, flow { emitAll(easyView.reads) }) { pumpHub } }
    val easyView: EasyViewAccount by lazy {
        EasyViewAccount(
            data,
            start.easyViewServer,
            network,
            clock,
            dispatchers.io,
            moment::elapsedMs,
            pumpHub,
            given.flow(GraphSettings.Pump.System).map { it.isEmpty() || it == PumpSystem.Medtrum.id }.distinctUntilChanged(),
            flow { emitAll(pumpWhose.others) },
        ) { log("easyview", it) }
    }

    /** The phone nearby: the window's radio, by Android's rules. */
    val radio = WindowRadio(scope, send, moment::elapsedMs, { log("nearby", it) })

    val follower: FollowerModule by lazy {
        FollowerModule(
            network = network,
            nearby = radio,
            secure = data.secureStore,
            http = data.http,
            readings = TheirReadings(data.readings),
            treatments = TheirTreatments(data.treatments) { theirs.value },
            wearerSettings = data.typedStore("wearer_settings", WearerSettingsCache.serializer(), WearerSettingsCache(), WearerSettingsCache()),
            hub = hub,
            clock = clock,
            dispatchers = dispatchers,
            notices = { n, _ -> log("follower", "notice ${n.name}") },
            relayAccess = start.relays,
            leaveOutbox = data.typedStore("follower_leaves", LeaveOutbox.serializer(), LeaveOutbox(), LeaveOutbox()),
            scope = scope,
            pumpHub = PumpAttach { if (theirs.value) pumpHub.attach(it) else awaitCancellation() },
            wakes = wakes,
        )
    }

    /** The followed Sukrara is what is read: what it sends is stored. */
    private val theirs = MutableStateFlow(false)

    /** The rules know that too: the wearer's alerts count from here on, and none that came a moment before is lost. */
    private val heard = MutableStateFlow(false)
    private val nobodyChosen: suspend () -> Unit = { source.update { it.with(null) } }
    val following: Following by lazy {
        Following(
            { follower },
            data,
            people,
            { source.data.first().spec },
            scope,
            become = { same ->
                asked {
                    val fence = if (same == true) lastRead() else null
                    people.update { it.fenced(fence).copy(said = SaidOf(SourceKind.Sukrara.id, same)) }
                    source.update { r -> r.with(SourceSpec.TheirSukrara, samePerson = same == true).let { if (same == true) it else it.anotherShown() } }
                }
                tell()
            },
            chosen = { asked { source.update { it.with(SourceSpec.TheirSukrara) } } },
            giveBack = { before ->
                asked {
                    val spec = SourceSpec.of(Person.of(before?.person), SourceKind.of(before?.kind))
                    if (before != null) people.update { it.copy(said = SaidOf(back = before.history)) }
                    if (spec == null) nobodyChosen() else source.update { it.with(spec).anotherShown() }
                }
                if (source.data.first().spec == null) endMonitoring()
            },
            nothingChosen = {
                nobodyChosen()
                endMonitoring()
            },
        )
    }

    /** *Pair nearby*: the phones that offer to be followed. */
    val pairing by lazy { PairNearby({ follower.engine }, following.free) }

    /** Nobody's glucose is watched any more: what is up goes, and a reading still on its way arms nothing. */
    suspend fun endMonitoring() {
        alerts.reset()
        hub.resetMonitoring(fence = true)
    }

    /** What this PC is called for those it follows. */
    val me by lazy { data.typedStore("me", Me.serializer(), Me(""), Me("")) }

    suspend fun called(name: String, avatar: JsonObject?): Profile {
        val me = Following.profile(name, avatar)
        this.me.update { Me(me.name, me.avatar?.json) }
        return me
    }

    private val lluConfig =
        object : LluSourceConfig {
            override val data = source.data.map { LluSourceSettings(it.libreLinkUpPatient) }.distinctUntilChanged()
            override val person: Flow<Person?> = flowOf(Person.Theirs)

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
            // it would delete the one before's: theirs is here already, or the source is about to be started again over it ([follow])
            anotherPerson = { here.first { it != null && it == whomOf(SourceKind.LibreLinkUp, source.data.first()) } },
            // nobody is picked among several, not the account's own either: the person says whom (docs/67 "The sources")
            picks = false,
            wakes = wakes,
        )
    }

    /** Nightscout: its site, and what the window asks of it. */
    val sites: Sites by lazy { Sites(this, start.nightscoutServer) }
    val nightscout: NightscoutSource get() = sites.source

    /** Dexcom Share: its account, and what the window asks of it. */
    val dexcomAccount: DexcomAccount by lazy { DexcomAccount(this, start.dexcomServer) }
    val dexcom: DexcomShareSource get() = dexcomAccount.source

    /** Secrets beside the ones in use, with keys of their own. */
    private fun secretsIn(name: String) =
        KeystoreSecureStore(File(storage.files, "secure/$name"), DesktopSecretBox(File(start.dir, "keys/$name"), start.lock), data.corruption, clock, dispatchers.io)

    /** Juggluco on this network ([OnThisNetwork]). */
    val juggluco: LanJuggluco by lazy {
        fun kept(name: String) = data.typedStore(name, LanRecord.serializer(), LanRecord(), LanRecord())
        val wear = checkNotNull(SourceRecord.wearSpec(SourceKind.PhoneApp))
        val setting = SettingsSpec.SETTINGS.first { it.android == "state:${SourceKind.PhoneApp.wear}" }.id
        LanJuggluco(
            LanMemory(kept("juggluco-lan"), kept("juggluco-lan-backup")),
            JugglucoSecret(data.secureStore),
            start.home,
            data.readings,
            { phonesOf(people.now().current.people) },
            LanTypedSecret(secretsIn("typed")),
            network,
            clock,
            moment::elapsedMs,
            dispatchers.io,
            given.number(setting).map { wear.coerce(it ?: wear.default).toInt() },
            wakes,
            log = { log("juggluco", it) },
        )
    }

    /** The pump an account of its own reads (*Is this Ana's pump?*, contracts/sources/flow.json); null = none. It is answered with `pumpIs`. */
    val accountPump: Flow<JsonObject?> by lazy { pumpWhose.says(flow { emitAll(hub.state) }.map { it.name }.distinctUntilChanged()) }

    /**
     * The pump on the card, and whether one is used, or may be, that nothing is heard of ([Pump.unheard], Android's rule: [PumpUnheard]):
     * both of one moment, for a pump that leaves the card takes the reason not to say *Take insulin* with it.
     */
    val pump: Flow<ToWindow> by lazy {
        val month = flow { emitAll(data.treatments.since(clock.now() - Duration.ofSeconds(SetCare.RECENT_S))) }.keptReading("treatments") { emptyList() }
        val said = combine(given.flow(GraphSettings.Pump.System), MySetsSetting.flow(given), ::Pair)
        combine(said, easyView.view.map { it.signedIn }.distinctUntilChanged(), spec, pumpHub.state, month) { (chosen, mine), account, s, read, log ->
            val signs =
                PumpSigns(
                    miniMed = s?.kind == SourceKind.MiniMed,
                    medtrum = account,
                    heard = read.status != null || read.withheld.isNotEmpty(),
                    sets = mine.sets.isNotEmpty() || PumpCard.siteEntries(log).any { !it.deleted },
                )
            pumpOf(read, PumpUnheard.of(PumpSystem.inUse(chosen, s?.kind, read.source?.id), signs.takeIf { it.counts(chosen, s) }, s, read, log))
        }
    }

    /** The dates of the sensor that is read, as its source says them; null = none known. */
    val sensorDates: Flow<SensorDates?> by lazy {
        spec.map { it?.kind }.distinctUntilChanged().flatMapLatest { kind ->
            when (kind) {
                SourceKind.Sukrara -> {
                    follower.engine.sensorLife.map { l -> l?.let { SensorDates(null, it.start, it.end, it.warmupEnd) } }
                }

                SourceKind.LibreLinkUp -> {
                    combine(libreLinkUp.sensorLife, libreLinkUp.testedFamily) { l, libre3 -> l?.let { SensorDates(it, SourceId.Libre3.takeIf { libre3 }) } }
                }

                SourceKind.Nightscout -> {
                    nightscout.sensorLife.map { l -> l?.let { SensorDates(it) } }
                }

                SourceKind.DexcomShare -> {
                    dexcom.sensorLife.map { l -> l?.let { SensorDates(it) } }
                }

                SourceKind.PhoneApp -> {
                    juggluco.sensorLife.map { l -> l?.let { SensorDates(it.serial.ifEmpty { null }, it.startEpoch, it.endEpoch, it.warmupEndEpoch) } }
                }

                SourceKind.MiniMed -> {
                    miniMed.sensorLife.map { l -> l?.let { SensorDates(it) } }
                }

                else -> {
                    flowOf(null)
                }
            }
        }
    }

    /** The lines of the sources that make their own ([States.sourcesOf]). */
    val setUps: Flow<List<SourceSetUp>> by lazy { combine(sites.setUp, dexcomAccount.setUp) { site, dexcom -> listOf(site, dexcom) } }

    /** The treatments: the followed person's log, or this PC's own. */
    val logbook: Logbook by lazy { Logbook(this) }

    /** Held while a history opens, from the look at whose it is on: what is stored or said of the one before comes before that, or not at all. */
    private val still = Mutex()

    /**
     * Runs [block] over the history that is here, which stays until it is done. [about]: the one it is meant for, as the window numbers
     * them (null = not said); another one by now, or one that is just changing: `changed`.
     */
    suspend fun overThis(
        about: Int?,
        block: suspend () -> String?,
    ): String? {
        withTimeoutOrNull(SENT_MS) { changing.first { it == 0 } } ?: return "changed"
        return still.withLock { if (changing.value > 0 || about != null && !isHere(about)) "changed" else block() }
    }

    /** MiniMed, through CareLink: its account, whom it reads, and their glucose, boluses, meals and pump. */
    val miniMed: MiniMed by lazy { MiniMed(this, start.careLinkServer) }

    /** [change] is what MiniMed reads from now on: [another] person's, [same] as in [choose], said of [whose] (null = nobody known yet). */
    suspend fun readMiniMed(
        another: Boolean,
        same: Boolean?,
        whose: String? = null,
        change: suspend () -> Unit,
    ) {
        if (source.data.first().spec?.kind != SourceKind.MiniMed) return change()
        asked {
            if (another) people.update { it.changed().copy(said = SaidOf(SourceKind.MiniMed.id, same, of = whose?.let { w -> Whom(SourceKind.MiniMed, w).key })) }
            change()
        }
    }

    /** Runs [change], what the person said of whose the history here is, while that one is still here ([holds]); false = another is by now. */
    suspend fun whileItHolds(
        holds: () -> Boolean,
        change: suspend () -> Unit,
    ): Boolean = still.withLock { holds().also { if (it) change() } }

    val presenter =
        WindowPresenter(send, ::because, { clock.now().epochSecond }) { ring, heard, how ->
            scope.launch { if (heard) alerts.heardLate(ring, how) else alerts.lostTurn(ring, how) }
        }
    private val recent: Flow<List<Treatment>> =
        flow { emitAll(data.treatments.since(clock.now() - Duration.ofDays(2))) }.keptReading("treatments") { emptyList() }

    val pumpArrowsNow: StateFlow<Boolean> by lazy { pumpArrows.stateIn(scope, SharingStarted.Eagerly, false) }

    /** Whose readings are here, by a number; null while another person's take their place. */
    val histories = MutableStateFlow<Int?>(0)
    private var history = 0

    /** Which of [histories] the window has the first line of. */
    val sentOf = MutableStateFlow<Int?>(null)

    /** Whether a number of the window's ([Readings.history]) is of whose history is here; null = it has taken none yet. */
    var isHere: (Int?) -> Boolean = { it == null }

    /** Sends the window every state that changed, `sources` first and `link` last; [sources] = only that one, and before it a pump that shows no more. */
    var tells: suspend (sources: Boolean) -> Unit = {}

    /** While whose glucose it is changes, no state goes out by itself: what is half done would show one person's as another's. */
    val changing = MutableStateFlow(0)

    private suspend fun tell() = tells(false)

    /** The loop that runs the rules by the time. */
    val loop = RulesLoop(clock, { alerts }, send) { log("alerts", it) }

    /** What isn't saved, once it has lasted: a file that another program holds for a moment is nobody's worry. */
    val unsaved: StateFlow<StorageTrouble?> by lazy {
        data.storage.trouble
            .transformLatest { t ->
                if (t != null) delay(LASTS_MS)
                emit(t)
            }.stateIn(scope, SharingStarted.Eagerly, null)
    }

    /** When the source last answered in this run (epoch s); null = not yet, or it can't tell. */
    val answeredAt: StateFlow<Long?> by lazy {
        val quietS = alertStore.settings.map { (it.rule(AlertKind.NO_DATA).threshold * 60).toLong() }
        spec.flatMapLatest { s ->
            when (s?.kind) {
                SourceKind.LibreLinkUp -> libreLinkUp.uploader.map { it?.answeredAt?.epochSecond }
                SourceKind.PhoneApp -> juggluco.answeredAt
                SourceKind.MiniMed -> miniMed.answeredAt
                SourceKind.Nightscout -> sites.calls.answeredAt
                SourceKind.DexcomShare -> dexcomAccount.calls.answeredAt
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
        // what failed and goes on: its part and its kind, never a value
        Survived.note = { what, e -> log("survived", "$what: ${e.javaClass.simpleName}") }
        data.fence = { HistoryFence(people.now().current.fenceS).at }
        // a connection from before a sleep or another network looks open and never answers: the first call after it would time out
        network.watch { data.http.connectionPool.evictAll() }
    }

    fun rang(so: RangSo) = presenter.rang(so)

    /** What this PC kept silent rings now, once, if it still holds. */
    fun audible() {
        presenter.audible()
        scope.launch { alerts.process(AlertInput.Tick) }
    }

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
        people.open()
        storage.step = { step("files") }
        data.ready()
        data.unlock()
        storage.step = {}
        step("files")
        pumpHub.open(data.pumpStore)
        source.heal()
        // `sources` says who is signed in, before `ready`
        libreLinkUp.account.load()
        miniMed.load()
        easyView.open()
        juggluco.load()
        sites.load()
        dexcomAccount.load()
        follower.engine.load()
        // before anything of theirs is shown, rings or goes anywhere; what can't be done now goes on behind
        if (people.now().current.leaving != null) {
            step("files")
            val rest = scope.keep("leaving a follow") { following.goOnLeaving() }
            withTimeoutOrNull(LEAVES_MS) { rest.join() }
        }
        step("readings")
        hub.start()
        pumpHub.start()
        hub.awaitInputs()
        hub.setName(SourceKind.LibreLinkUp, libreLinkUp.personName.first())
        hub.setService(ServiceState.Running)
        step("alerts")
        alerts.observe(
            scope,
            hub.state,
            settings.alertMirror,
            follower.engine.alerts.onEach { heard.first { it } }.mapNotNull { AlertEvent.decode(AlertCodec.encode(it)) },
            pumpAlarms = follower.engine.pumpAlarms,
        )
        loop.look(force = true)
    }

    /** The source, as it is now and as it changes: the history of whom it reads opens before a reading of theirs can come. */
    fun follow() {
        following.start()
        pairing.start(scope)
        scope.keep("leaves") { follower.leaves?.resume() }
        miniMed.start()
        easyView.start(scope)
        // the name LibreLinkUp gives the person it reads: the hub shows it only while LibreLinkUp is the source
        scope.keep("source name") { libreLinkUp.personName.collect { hub.setName(SourceKind.LibreLinkUp, it) } }
        // a follow that ended (she stopped sharing) arms no "no data" for a stream that won't come
        scope.keep("follower") {
            following.ended.collect { ended ->
                if (ended && source.data.first().spec?.kind == SourceKind.Sukrara) endMonitoring()
            }
        }
        scope.keep("source", vital = true) {
            combine(reading, asks) { _, n -> n }.collectLatest { n ->
                // as they are now: the two flows may bring what was asked before what it changed
                val (spec, whom) = readsNow(source.data.first(), following.whom.value)
                theirs.value = false
                heard.value = false
                here.value = null
                if (spec?.kind != SourceKind.MiniMed) miniMed.leave()
                withContext(NonCancellable) { still.withLock { settle(spec, whom) } }
                // what another site or account answered says nothing of this one
                sites.calls.reads(whom?.key)
                dexcomAccount.calls.reads(whom?.key)
                settled.value = n
                // more is asked already: it begins again right away
                if (asking.value != n) return@collectLatest
                // while the follow waits its own coroutine runs the link
                if (spec?.kind == SourceKind.Sukrara && whom == null) return@collectLatest
                // what is set up to read counts for no data; with nobody to read, as after signing out, nothing may ring (MonitorStarter)
                if (whom == null) spec?.let { hub.expectNothing() } else spec?.let(hub::expectReadings)
                here.value = whom
                spec?.let { s ->
                    // the hub drops what comes of another source than the one it knows of
                    hub.state.first { it.spec == s }
                    // nobody to read: the sensor that was theirs ends for nobody here
                    val from = read(s) ?: return@let hub.setSensor(SensorState.None)
                    attach(from, s.kind, whom)
                }
            }
        }
    }

    /** Whom source [kind] reads by what is kept in [r]; null = nobody yet. */
    private fun whomOf(
        kind: SourceKind?,
        r: SourceRecord,
    ): Whom? =
        when (kind) {
            SourceKind.LibreLinkUp -> r.libreLinkUpPatient
            SourceKind.Nightscout -> r.nightscoutUrl
            SourceKind.DexcomShare -> r.dexcomShareAccount
            SourceKind.PhoneApp -> juggluco.who.value
            SourceKind.MiniMed -> miniMed.who.value.orEmpty()
            else -> ""
        }.ifEmpty { null }?.let { Whom(kind!!, it) }

    private val reading: Flow<Pair<SourceSpec?, Whom?>> by lazy {
        combine(source.data, following.whom, juggluco.who, miniMed.who) { r, link, _, _ -> readsNow(r, link) }
            .distinctUntilChanged { a, b -> a.first == b.first && a.second?.key == b.second?.key }
    }

    private fun readsNow(
        r: SourceRecord,
        link: Whom?,
    ): Pair<SourceSpec?, Whom?> = r.spec to if (r.spec?.kind == SourceKind.Sukrara) link else whomOf(r.spec?.kind, r)

    /** The history before is being closed. */
    @Volatile private var closing: Job? = null

    /** Whose history is here for the source that reads now; null = none does. */
    private val here = MutableStateFlow<Whom?>(null)

    /** Counts what is asked of the source, what of it is there for the loop ([follow]), and what of it that has done. */
    private val asking = MutableStateFlow(0)
    private val asks = MutableStateFlow(0)
    private val settled = MutableStateFlow(0)

    /** Runs [change], and waits until the source that reads by it does, over the history of whom it reads. */
    suspend fun asked(change: suspend () -> Unit) {
        changing.update { it + 1 }
        val n = asking.updateAndGet { it + 1 }
        try {
            try {
                change()
            } finally {
                asks.update { maxOf(it, n) }
            }
            withTimeout(ASKED_MS) { settled.first { it >= n } }
            // the window has the first line of a new history before the answer
            withTimeoutOrNull(SENT_MS) { sentOf.first { it == histories.value } }
        } finally {
            changing.update { it - 1 }
        }
    }

    /** After a sign-in, which may read somebody at once: their history is the one here. */
    suspend fun settled() = asked {}

    /** What is stored [since] then, with the sensor's own rate and no trend, some [STORED] of them: years at once wouldn't fit in here. */
    suspend fun stored(since: Long): StoredReadings {
        val end = moment.clock.now() + Duration.ofMinutes(10)
        var at = rawReadings.span().first?.let { maxOf(Instant.ofEpochSecond(since), Instant.ofEpochSecond(it.epochSecond)) } ?: end
        val rows = ArrayList<JsonArray>()
        while (at < end && rows.size < STORED) {
            val to = minOf(end, at + Duration.ofDays(1))
            rawReadings.range(at, to).mapTo(rows) { r ->
                JsonArray(listOf(JsonPrimitive(r.t.epochSecond), JsonPrimitive(r.mgdl), JsonPrimitive(r.sensorRate), JsonNull))
            }
            at = to
        }
        return StoredReadings(rows, at.epochSecond.takeIf { at < end })
    }

    /** The last reading here: the next source of the same person never replaces what is up to it (`HistoryFence`). */
    private suspend fun lastRead(): Long? = readings.latest().first()?.t?.epochSecond

    /** The history of [whom] is the one here; nothing reads meanwhile. */
    private suspend fun settle(
        spec: SourceSpec?,
        whom: Whom?,
    ) {
        if (spec == null) {
            val i = people.now()
            i.said?.back?.takeIf { id -> id != i.now && i.all.any { it.id == id } }?.let { open(i.copy(now = it, said = null)) }
            return
        }
        // the keys of who is followed can't be read now
        if (whom?.id?.isEmpty() == true) return
        val named = whom?.copy(name = nameOf(whom) ?: whom.name)
        val same = people.now().saidOf(spec.kind, whom)?.same
        when (val next = people.next(spec.kind, named)) {
            Settle.Stay -> Unit
            is Settle.Open -> open(next.to)
        }
        if (whom != null) {
            // what was said of a pump beside them counts again, and nothing that was said beside anybody else
            val record = source.data.first().shown
            people.update { it.shows(whom, same, record) }
            val id = people.now().person
            // somebody else may have been chosen meanwhile
            source.update { if (it.shown == id || !isRead(whom, it)) it else it.copy(shown = id) }
        }
        if (whom?.kind == SourceKind.Sukrara && people.now().follow?.done == false) {
            val mixed = data.holdsReceived()
            people.update { it.copy(follow = it.follow?.copy(mixed = mixed)) }
        }
        // whose readings are here now, in its own words: what it would delete for another is kept apart already
        if (whom?.kind == SourceKind.LibreLinkUp) {
            lluState.update { if (it.held == whom.id) it else it.copy(held = whom.id) }
            // before the states go out: never one person's glucose under another's name
            hub.setName(SourceKind.LibreLinkUp, nameOf(whom))
        }
    }

    /** [w], whose history is here, is still who [r] says is read. */
    private fun isRead(
        w: Whom,
        r: SourceRecord,
    ): Boolean = r.spec?.kind == w.kind && (w.kind == SourceKind.Sukrara || whomOf(w.kind, r)?.key == w.key)

    private suspend fun nameOf(w: Whom): String? =
        when (w.kind) {
            SourceKind.LibreLinkUp -> lluState.data.first().let { s -> s.people.firstOrNull { it.id == w.id }?.name ?: s.name }
            SourceKind.Nightscout -> w.id.substringAfter("://")
            SourceKind.MiniMed -> miniMed.nameOf(w.id)
            else -> null
        }?.ifEmpty { null }

    /**
     * The history that [to] says is opened in the place of this one. What is known here of the one before goes first from every
     * store and rule; a change that can't be ended once it is on the disk ends the process, whose next start opens the new one. [still] is held.
     */
    private suspend fun open(to: HistoryIndex) {
        miniMed.leave()
        val before = people.now().now
        val empty = readings.span().count == 0 && data.treatments.recent(Instant.EPOCH, 1).isEmpty() && data.pumpStore.attached().isEmpty()
        changing.update { it + 1 }
        histories.value = null
        var changed = false
        try {
            pumpHub.another {
                closing = data.anotherHistory {
                    people.open(to)
                    changed = true
                }
            }
            source.update { it.anotherShown() }
            alerts.reset()
            sites.calls.forget()
            dexcomAccount.calls.forget()
            hub.resetMonitoring()
            shown()
            if (empty) {
                scope.keep("an empty history") {
                    closing?.join()
                    sites.forget(before)
                    people.deleteOnceItCan(before)
                }
            }
        } catch (e: Exception) {
            if (changed) start.restart("the history of another person didn't open: ${e.javaClass.simpleName}")
            throw e
        } finally {
            tells(true)
            histories.value = ++history
            // the first line of the new history goes before what shows of it
            withTimeoutOrNull(SENT_MS) { sentOf.first { it == histories.value } }
            changing.update { it - 1 }
        }
        tell()
        log("histories", "another person's history is open")
    }

    /** Until the hub shows nothing but what is in the history that is open now. */
    private suspend fun shown() {
        val now = clock.now()
        val here = readings.range(now - Duration.ofDays(3), now + Duration.ofDays(1)).map { it.t to it.mgdl }
        val all = here.toHashSet()
        val newest = here.lastOrNull()?.takeIf { it.first > now - GlucoseHubImpl.WINDOW + Duration.ofHours(1) }
        withTimeout(SHOWN_MS) {
            hub.state.first { s ->
                val shows = (s.recent + listOfNotNull(s.latest)).map { it.t to it.mgdl }
                shows.all { it in all } && (newest == null || newest in shows)
            }
        }
    }

    /** `--test`: the stores only; the messages are the world. */
    suspend fun startTest() {
        people.open()
        data.ready()
        data.unlock()
        follower.engine.load()
    }

    /** Reads [s] of [whom], whose history is here: what comes of anybody else (whom it reads has just changed) isn't stored. */
    private suspend fun attach(
        s: ReadingSource,
        kind: SourceKind,
        whom: Whom?,
    ) = coroutineScope {
            if (kind == SourceKind.Sukrara) {
                theirs.value = true
                launch {
                    hub.state.first { it.spec == SourceSpec.TheirSukrara }
                    alerts.refreshUi()
                    heard.value = true
                }
            }
            when (kind) {
                SourceKind.Nightscout -> sites.calls
                SourceKind.DexcomShare -> dexcomAccount.calls
                else -> null
            }?.let { launch(start = CoroutineStart.UNDISPATCHED) { it.whileReading() } }
            (s as? PumpSourcing)?.let { p -> keep("source pump") { p.pumps.collectLatest { it?.let { pump -> pumpHub.attach(pump) } } } }
            hub.attach(
                object : ReadingSource by s {
                    override val readings = if (kind == SourceKind.Sukrara) s.readings else s.readings.filter { whomOf(kind, source.data.first())?.id == whom?.id }
                },
            )
        }

    private suspend fun read(s: SourceSpec): ReadingSource? =
        when (s.kind) {
            SourceKind.Sukrara -> follower.engine
            SourceKind.LibreLinkUp -> libreLinkUp
            // without a site or an account there is nothing to wait for
            SourceKind.Nightscout -> nightscout.takeIf { here.value != null }
            SourceKind.DexcomShare -> dexcom.takeIf { here.value != null }
            SourceKind.PhoneApp -> juggluco
            SourceKind.MiniMed -> miniMed.reads(here.value)
            else -> null
        }

    /**
     * Whose glucose and where from. [same]: the person said that they are the one whose history is here (null = nobody was asked: they
     * go where they were, or beside it). Nothing is deleted.
     */
    suspend fun choose(
        next: SourceSpec,
        same: Boolean?,
    ) = asked {
        val before = source.data.first()
        val fence = if (same == true && before.spec?.kind != next.kind) lastRead() else null
        people.update { it.changed().fenced(fence).copy(said = SaidOf(next.kind.id, same, of = whomOf(next.kind, before)?.key)) }
        // said of another's pump, it would put their insulin beside this glucose
        source.update { r -> r.with(next, samePerson = same == true).let { if (same == true || before.spec == next) it else it.anotherShown() } }
    }

    /** LibreLinkUp reads [patient] from now on; [same] as in [choose]. */
    suspend fun readPatient(
        patient: String,
        same: Boolean?,
    ) {
        if (source.data.first().spec?.kind != SourceKind.LibreLinkUp) return libreLinkUp.choose(patient)
        asked {
            if (source.data.first().libreLinkUpPatient != patient) {
                val whom = Whom(SourceKind.LibreLinkUp, patient)
                people.update { it.changed().copy(said = SaidOf(whom.kind.id, same, of = whom.key)) }
            }
            libreLinkUp.choose(patient)
        }
    }

    /** Those of [people] that Juggluco on this network is read for, by its own keys. */
    private fun phonesOf(people: Set<String>): Set<String> {
        val phones = Whom(SourceKind.PhoneApp, "").key
        return people.filter { it.startsWith(phones) }.map { it.removePrefix(phones) }.toSet()
    }

    /** [change] is what is read of Juggluco on this network from now on: [another] person's, [same] as in [choose]. */
    suspend fun readPhone(
        another: Boolean,
        same: Boolean?,
        change: suspend () -> Unit,
    ) {
        if (source.data.first().spec?.kind != SourceKind.PhoneApp) {
            change()
            val whom = juggluco.who.value.takeIf { same == true && it.isNotEmpty() } ?: return
            // the history that is here is theirs too, whenever the phone is chosen
            val key = Whom(SourceKind.PhoneApp, whom).key
            people.update { i -> i.copy(all = i.all.map { it.copy(people = if (it.id == i.now) it.people + key else it.people - key) }) }
            return
        }
        asked {
            people.update { i -> i.changed().let { if (another) it.copy(said = SaidOf(SourceKind.PhoneApp.id, same)) else it } }
            change()
        }
    }

    /** Deletes a history that isn't the one here, for good; [waits]: as soon as it can go. */
    suspend fun deleteKept(
        id: String,
        waits: Boolean = false,
    ): Boolean {
        val gone = people.now().others.firstOrNull { it.id == id } ?: return false
        closing?.join()
        sites.forget(id)
        if (!(if (waits) people.deleteOnceItCan(id) else people.delete(id))) return false
        people.update { it.changed() }
        // the next account's person is no longer compared with them
        lluState.update { s -> if (Whom(SourceKind.LibreLinkUp, s.held).key in gone.people) s.copy(held = "") else s }
        juggluco.forget(phonesOf(gone.people))
        miniMed.forgetBut(people.now().all.flatMap { it.people }.toSet())
        return true
    }

    /** The secret [name] as it is now: what it gives puts it back, whatever was written meanwhile. */
    suspend fun secretAsIs(name: String): suspend () -> Unit {
        val file = File(storage.files, "secure/$name.bin")
        // one that can't be read is left as it is, for signing in is the only way out of it; what a sign-in put in its place goes
        val lost = runCatching { file.readBytes() }.getOrNull()
        val (secret, readable) =
            try {
                data.secureStore.read(name) to true
            } catch (e: SecretUnreadableException) {
                null to false
            }
        return {
            when {
                secret != null -> data.secureStore.write(name, secret)
                // held by another program as it was looked at: nobody can tell whether it is another now, and a good account never goes for that
                readable || !file.exists() || lost != null && !file.readBytes().contentEquals(lost) -> data.secureStore.delete(name)
            }
        }
    }

    /** LibreLinkUp's account as it is now: what it gives puts it back, whatever a sign-in did meanwhile. */
    suspend fun libreLinkUpAsIs(): suspend () -> Unit {
        val secret = secretAsIs(LluAccount.NAME)
        val patient = source.data.first().libreLinkUpPatient
        val state = lluState.data.first()
        val histories = historiesAsIs(SourceKind.LibreLinkUp)
        return {
            secret()
            libreLinkUp.account.load()
            libreLinkUp.keepPerson()
            lluState.update { state }
            val before: suspend () -> Unit = { source.update { it.copy(libreLinkUpPatient = patient) } }
            if (!histories(before)) before()
            libreLinkUp.kick()
        }
    }

    /**
     * The histories as they are now. What it gives puts them back, with the account that `before` puts back, after a sign-in of [kind] that
     * had read somebody already; false = it hadn't, and nothing was done. **What the person logged by hand is never deleted by it**: what
     * they logged while nobody was read goes on in the history that is here then.
     */
    suspend fun historiesAsIs(kind: SourceKind): suspend (before: suspend () -> Unit) -> Boolean {
        val index = people.now()
        // of nobody known, and yet somebody's: they are no sign-in's to take away
        val holds = index.current.people.isEmpty() && readings.span().count > 0
        return { before ->
            val here = people.now().current
            val was = index.all.firstOrNull { it.id == here.id }
            val read = source.data.first().spec?.kind == kind && (here.id != index.now || here.people != was?.people)
            if (read) {
                // the one that was here, with nobody read into it yet
                val nobodys = was != null && was.people.isEmpty()
                var logged = emptyList<TreatmentRecord>()
                // what was here before is here again, and what began with them goes
                asked {
                    // none is on its way any more: another history is refused what was meant for this one
                    logged = still.withLock { data.treatments.changedSince(Instant.EPOCH) }.filter { !it.fromPump && !it.treatment.deleted }
                    people.update { i ->
                        // what is about to go is nobody's from here on: the same person signed in again begins anew
                        val gone = if (nobodys || was == null && logged.isEmpty()) i.with(i.current.copy(people = emptySet())) else i
                        gone.copy(said = SaidOf(back = if (here.id == index.now) SaidOf.NEW else index.now))
                    }
                    before()
                }
                val left = if (nobodys) logsHere(logged) else logged.isEmpty()
                if (left && (was == null || nobodys && !holds)) scope.keep("a history nobody read") { deleteKept(here.id, waits = true) }
            }
            read
        }
    }

    /** [entries] of another history are in the one that is here now too; false = they aren't. */
    private suspend fun logsHere(entries: List<TreatmentRecord>): Boolean {
        if (entries.isEmpty()) return true
        val why =
            overThis(null) {
                entries.forEach { data.treatments.replace(it) }
                null
            }
        return why == null
    }

    companion object {
        /** The file of what the alerts remember. */
        const val ALERT_STATE = "alert_state"

        private const val ASKED_MS = 20_000L
        private const val SENT_MS = 5_000L
        private const val LASTS_MS = 5_000L

        /** The most that a start waits for the rest of a leave; the window hears nothing meanwhile. */
        private const val LEAVES_MS = 7_000L

        /** Readings in one answer: a month of the ones that come each minute. */
        private const val STORED = 50_000
        private const val SHOWN_MS = 10_000L
        const val BUILD = "0.1.0"

        /** The sources the window can choose now; the others come with their sign-ins (part 2). */
        val KINDS =
            setOf(SourceKind.Sukrara, SourceKind.LibreLinkUp, SourceKind.Nightscout, SourceKind.DexcomShare, SourceKind.PhoneApp, SourceKind.MiniMed)
    }
}
