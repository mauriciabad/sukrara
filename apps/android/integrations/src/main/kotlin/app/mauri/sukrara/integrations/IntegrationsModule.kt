// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.SystemClock
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.mauri.sukrara.core.data.carelink.CareLink
import app.mauri.sukrara.core.data.dexcomshare.DexcomShare
import app.mauri.sukrara.core.data.history.FillStatus
import app.mauri.sukrara.core.data.libreview.LibreLinkUp
import app.mauri.sukrara.core.data.libreview.LibreViewLogin
import app.mauri.sukrara.core.data.libreview.LibreViewStatus
import app.mauri.sukrara.core.data.libreview.email
import app.mauri.sukrara.core.data.medtrum.EasyView
import app.mauri.sukrara.core.data.secure.SecretName
import app.mauri.sukrara.core.model.AlertControls
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.MaintenanceWindow
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.WristPost
import app.mauri.sukrara.core.model.flow.FlowSend
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.minimed.MiniMedPath
import app.mauri.sukrara.core.model.orAgain
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.storage.HistoryImportStore
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.model.storage.UploadHold
import app.mauri.sukrara.core.model.storage.outgoing
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.designsystem.source.WhosePumpState
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.integrations.broadcasts.BcState
import app.mauri.sukrara.integrations.broadcasts.Broadcaster
import app.mauri.sukrara.integrations.broadcasts.BroadcastsViewModel
import app.mauri.sukrara.integrations.broadcasts.LiveReading
import app.mauri.sukrara.integrations.broadcasts.PlatformApps
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareAccount
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareConfig
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareSource
import app.mauri.sukrara.integrations.dexcomshare.DexcomShareState
import app.mauri.sukrara.integrations.export.ExportPeriod
import app.mauri.sukrara.integrations.export.ExportViewModel
import app.mauri.sukrara.integrations.export.Exporter
import app.mauri.sukrara.integrations.garmin.ConnectIq
import app.mauri.sukrara.integrations.garmin.ConnectIqPort
import app.mauri.sukrara.integrations.garmin.GarminLink
import app.mauri.sukrara.integrations.garmin.GarminViewModel
import app.mauri.sukrara.integrations.garmin.GarminWatches
import app.mauri.sukrara.integrations.garmin.WatchEntries
import app.mauri.sukrara.integrations.garmin.WatchKey
import app.mauri.sukrara.integrations.garmin.WatchPayloadSource
import app.mauri.sukrara.integrations.garmin.WatchSettingsStore
import app.mauri.sukrara.integrations.healthconnect.HcState
import app.mauri.sukrara.integrations.healthconnect.HcStatus
import app.mauri.sukrara.integrations.healthconnect.HealthConnectSync
import app.mauri.sukrara.integrations.healthconnect.HealthConnectViewModel
import app.mauri.sukrara.integrations.healthconnect.PlatformHealth
import app.mauri.sukrara.integrations.history.CareLinkAccess
import app.mauri.sukrara.integrations.history.CareLinkCsv
import app.mauri.sukrara.integrations.history.CareLinkImportProgress
import app.mauri.sukrara.integrations.history.CareLinkOnline
import app.mauri.sukrara.integrations.history.CareLinkStop
import app.mauri.sukrara.integrations.history.HistoryImporter
import app.mauri.sukrara.integrations.history.ImportState
import app.mauri.sukrara.integrations.history.ImportViewModel
import app.mauri.sukrara.integrations.history.InMemoryLastImport
import app.mauri.sukrara.integrations.history.InMemoryProgress
import app.mauri.sukrara.integrations.history.LastImport
import app.mauri.sukrara.integrations.history.OnlineProgress
import app.mauri.sukrara.integrations.history.TandemSource
import app.mauri.sukrara.integrations.history.filledSet
import app.mauri.sukrara.integrations.librelinkup.LibreLinkUpSource
import app.mauri.sukrara.integrations.librelinkup.LluAccount
import app.mauri.sukrara.integrations.librelinkup.LluSourceConfig
import app.mauri.sukrara.integrations.librelinkup.LluSourceState
import app.mauri.sukrara.integrations.libreview.LibreViewClient
import app.mauri.sukrara.integrations.libreview.LibreViewUploader
import app.mauri.sukrara.integrations.libreview.LibreViewViewModel
import app.mauri.sukrara.integrations.libreview.LvReadings
import app.mauri.sukrara.integrations.libreview.LvState
import app.mauri.sukrara.integrations.libreview.LvUnsent
import app.mauri.sukrara.integrations.localserver.LanPin
import app.mauri.sukrara.integrations.localserver.LanWatcher
import app.mauri.sukrara.integrations.localserver.NightscoutApiServer
import app.mauri.sukrara.integrations.localserver.NightscoutApiViewModel
import app.mauri.sukrara.integrations.localserver.NsApiState
import app.mauri.sukrara.integrations.localserver.XdripServer
import app.mauri.sukrara.integrations.localserver.XdripViewModel
import app.mauri.sukrara.integrations.medtrum.EasyViewPump
import app.mauri.sukrara.integrations.medtrum.EasyViewState
import app.mauri.sukrara.integrations.medtrum.EasyViewViewModel
import app.mauri.sukrara.integrations.medtrum.InMemoryEasyViewState
import app.mauri.sukrara.integrations.minimed.AndroidMiniMedPhone
import app.mauri.sukrara.integrations.minimed.CareLinkAccount
import app.mauri.sukrara.integrations.minimed.CareLinkChannel
import app.mauri.sukrara.integrations.minimed.CareLinkConfig
import app.mauri.sukrara.integrations.minimed.CareLinkFeed
import app.mauri.sukrara.integrations.minimed.CareLinkState
import app.mauri.sukrara.integrations.minimed.CareLinkTreatments
import app.mauri.sukrara.integrations.minimed.MiniMedApp
import app.mauri.sukrara.integrations.minimed.MiniMedPumpSource
import app.mauri.sukrara.integrations.minimed.MiniMedSource
import app.mauri.sukrara.integrations.minimed.MiniMedSourceState
import app.mauri.sukrara.integrations.net.OkHttpCalls
import app.mauri.sukrara.integrations.nightscout.NightscoutUploader
import app.mauri.sukrara.integrations.nightscout.NightscoutViewModel
import app.mauri.sukrara.integrations.nightscout.NsState
import app.mauri.sukrara.integrations.nightscout.site.AndroidNetworkState
import app.mauri.sukrara.integrations.nightscout.site.NightscoutAccount
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSite
import app.mauri.sukrara.integrations.nightscout.site.NightscoutSource
import app.mauri.sukrara.integrations.nightscout.site.NsSourceConfig
import app.mauri.sukrara.integrations.nightscout.site.NsSourceState
import app.mauri.sukrara.integrations.omnipod.AndroidOmnipod5Phone
import app.mauri.sukrara.integrations.omnipod.Omnipod5App
import app.mauri.sukrara.integrations.omnipod.Omnipod5Memory
import app.mauri.sukrara.integrations.omnipod.Omnipod5Settings
import app.mauri.sukrara.integrations.omnipod.Omnipod5Source
import app.mauri.sukrara.integrations.omnipod.Omnipod5ViewModel
import app.mauri.sukrara.integrations.pebble.OtherWatches
import app.mauri.sukrara.integrations.pebble.PebbleKit
import app.mauri.sukrara.integrations.pebble.PebbleLink
import app.mauri.sukrara.integrations.pebble.PebbleMemory
import app.mauri.sukrara.integrations.pebble.PebblePhoneApps
import app.mauri.sukrara.integrations.pebble.PebblePlugin
import app.mauri.sukrara.integrations.pebble.PebbleSettings
import app.mauri.sukrara.integrations.pebble.PebbleViewModel
import app.mauri.sukrara.integrations.pebble.stayAwake
import app.mauri.sukrara.integrations.tidepool.TidepoolUploader
import app.mauri.sukrara.integrations.tidepool.TidepoolViewModel
import app.mauri.sukrara.integrations.tidepool.TpState
import app.mauri.sukrara.integrations.upload.UploadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.time.Instant

/** Which outputs are on, for the settings start page's Share with apps summary. */
data class AppsSummary(
    val nightscoutUpload: Boolean,
    val xdripServer: Boolean,
    val libreView: Boolean,
    val nightscoutApi: Boolean = false,
    val tidepool: Boolean = false,
    /** How many apps get glucose broadcasts. */
    val broadcastApps: Int = 0,
    val healthConnect: Boolean = false,
)

/**
 * The integrations area (uploads, local servers, export): built from its inputs, no I/O in the constructor. [load]
 * reads what the pages need; [start] runs the Nightscout loop and the xDrip+ server for as long as the process lives
 * (each follows its own switch, both off by default).
 */
class IntegrationsModule(
    private val context: Context,
    private val settings: SettingsRepository,
    private val secure: SecureStore,
    nightscoutState: StateStore<NsState>,
    libreViewState: StateStore<LvState>,
    /** Libre 3 history LibreView hasn't got yet, kept through a restart. */
    libreViewUnsent: StateStore<LvUnsent>,
    tidepoolState: StateStore<TpState>,
    broadcastState: StateStore<BcState>,
    healthState: StateStore<HcState>,
    /** The Wi-Fi the Nightscout API's home-network option was turned on in. */
    nightscoutLan: StateStore<LanPin>,
    /** The Nightscout source's ledger and this install's name on its site. */
    nightscoutSourceState: StateStore<NsSourceState>,
    /** The Nightscout source's site and treatments switch (kept with whose glucose and where from). */
    nightscoutSourceConfig: NsSourceConfig,
    /** The LibreLinkUp source's person's name and the sensor it said. */
    libreLinkUpState: StateStore<LluSourceState>,
    /** Whom the LibreLinkUp source reads (kept with whose glucose and where from). */
    libreLinkUpConfig: LluSourceConfig,
    /** Whose Dexcom Share readings this phone holds, and what its refusals and locks left. */
    dexcomShareState: StateStore<DexcomShareState>,
    /** The Dexcom Share account read (kept with whose glucose and where from). */
    dexcomShareConfig: DexcomShareConfig,
    /** The MiniMed source's checks of MiniMed's versions, its newest post and the pump's grid. */
    miniMedState: StateStore<MiniMedSourceState>,
    /** What the MiniMed source's CareLink channel keeps: whose glucose, the sensor, the pump's entries. */
    careLinkState: StateStore<CareLinkState>,
    /** Where Import history's online CareLink import is (its windows done), so *Continue* asks only for the rest. */
    careLinkImport: StateStore<CareLinkImportProgress> = InMemoryProgress(),
    /** Import history's last import (typed state file `history-import-last`). */
    lastImport: StateStore<LastImport> = InMemoryLastImport(),
    /** Whether the CareLink channel reads (MiniMed the source), its country and whose glucose (the app's source file). */
    careLinkConfig: CareLinkConfig,
    /**
     * CareLink is about to read another person than the one whose readings this phone holds: their readings and the
     * treatments logged here go, monitoring starts over (two people's glucose never mix).
     */
    anotherCareLinkPerson: suspend () -> Unit = {},
    /**
     * LibreLinkUp is about to read another person than the one whose readings this phone holds: their readings and
     * the treatments logged here go, monitoring starts over (two people's glucose never mix).
     */
    anotherLluPerson: suspend () -> Unit,
    /** The person's side of each source's sensor life: its wear length, the manual start (the app's source file). */
    sensorLife: (SourceKind) -> Flow<LifeSettings>,
    appVersion: String,
    readings: ReadingsRepository,
    /**
     * The same history without the trend worked out (the export writes the sensor's own rate: working out years of
     * trends would only slow it down).
     */
    storedReadings: ReadingsRepository = readings,
    treatments: TreatmentsRepository,
    /** THE import path (Import history), deduplicated. */
    historyImport: HistoryImportStore,
    sensor: Flow<CurrentSensor?>,
    /** Libre 3 readings by life count (the sensor link), for LibreView. */
    libreReadings: Flow<LvReadings>,
    /** The Libre 3 driver's live readings (only a real Libre 3 pairing emits), for the broadcasts. */
    libreLive: Flow<LiveReading>,
    /** THE LibreView account (one per app, signed in once; the sensor uses it too): the upload's and the import's. */
    private val libreViewLogin: LibreViewLogin,
    /**
     * Whose glucose and where from, for what leaves this phone: null (nobody's) also while a change of whose glucose isn't finished
     * (#402). Every sender below goes by it.
     */
    role: Flow<SourceSpec?>,
    jugglucoIsSource: Flow<Boolean>,
    http: OkHttpClient,
    private val clock: Clock,
    private val dispatchers: DispatcherProvider,
    log: (String) -> Unit,
    /** Holds back the uploads of a pen entry while its session is open (`:pen`); none without pens. */
    uploadHold: UploadHold = UploadHold.NONE,
    /** THE glucose state (the hub): what Sukrara Aura shows, as the card and the glucose notification do. */
    glucose: Flow<GlucoseState> = emptyFlow(),
    /** How the face is reached: Garmin Connect, or a debug build's Connect IQ simulator. */
    connectIq: ConnectIqPort = ConnectIq(context, log),
    /** A debug build's fake LibreLinkUp (scheme to host:port, every region), null = Abbott's hosts (release: always). */
    libreLinkUpServer: Pair<String, String>? = null,
    /** A debug build's fake Dexcom Share (`tools/dexcom-share-fake`; each region at `/<region>` of it), null = Dexcom's hosts (release: always). */
    dexcomShareServer: () -> String? = { null },
    /** A debug build's MiniMed Mobile stand-in (tools/minimed-fake), read without Medtronic's pin; null = MiniMed's only. */
    miniMedPackage: String? = null,
    /** A debug build's fake CareLink (scheme to host:port, tools/carelink-probe/fake.py), null = Medtronic's hosts (release: always). */
    careLinkServer: Pair<String, String>? = null,
    /** THE wake-ups: every internet source's calls on time on a sleeping phone. */
    wakes: Wakes,
    /** The highest low alert's limit now (mg/dL), null = none is on: near it a sleeping phone asks more often. */
    lowLimit: () -> Int? = { null },
    /** A debug build's fake Tandem Source (scheme to host:port, the `TANDEM` command), null = Tandem's hosts (release: always). */
    tandemServer: Pair<String, String>? = null,
    /** The Medtrum pump source's mapping memory (typed state file `medtrum-pump`). */
    easyViewState: StateStore<EasyViewState> = InMemoryEasyViewState(),
    /** A debug build's fake EasyView (scheme to host:port), null = Medtrum's hosts (release: always). */
    easyViewServer: Pair<String, String>? = null,
    /** The Omnipod 5 source's memory (typed state file `omnipod5`): the status, the modes running, the alarms of a day. */
    omnipod5State: StateStore<Omnipod5Memory> = Omnipod5Settings.inMemory(),
    /** A debug build's Omnipod 5 stand-in (Sukrara's own package, the `OMNIPOD` command), null = Omnipod 5 only (release: always). */
    omnipod5Fake: String? = null,
    /** Omnipod 5 was removed and installed again: what was said of whose pump it is doesn't hold (docs/44 "Whose pump"). */
    omnipod5Again: suspend () -> Unit = {},
    /** Import history's pump rows to the pump hub's imported history (`PumpHubImpl.imported`). */
    importedPump: suspend (PumpSourceInfo, PumpUpdate) -> Unit = { _, _ -> },
    /** Omnipod 5 is the pump chosen (schema `source.pump`), and the glucose doesn't come with another one: its notifications are read. */
    val omnipod5On: Flow<Boolean> = flowOf(false),
    /** Whose pump the one in use is, and the person's answer (`PumpPerson`): the pumps' own pages ask. */
    private val whosePump: Flow<WhosePumpState?> = flowOf(null),
    private val answerPump: suspend (pump: String, same: Boolean) -> Unit = { _, _ -> },
    /** A pump source reads another person's pump: its rows go and it starts again (`PumpHubImpl.restart`). */
    restartPump: suspend (String) -> Unit = {},
    /** A pump source's rows go on under another id (the person's Nightscout site moved, `PumpHubImpl.moved`); false = not now. */
    movePump: suspend (from: String, to: String) -> Boolean = { _, _ -> true },
    /** A debug build's choice: CareLink's sign-in in the WebView even where an Auth Tab could open (release: never). */
    val careLinkWebView: Boolean = false,
    /** A debug build's `LIBREVIEW_WEB` fake page instead of LibreView's site in Import history (release: always null). */
    val libreViewWeb: String? = null,
    /** A LibreView maintenance window of the LibreLinkUp account's region begins in an hour: the app's heads-up. */
    maintenanceAhead: (MaintenanceWindow) -> Unit = {},
    /** The phone's own treatment entry, for entries from Sukrara on the watch (the treatments module's). */
    private val watchEntries: WatchEntries = WatchEntries.None,
    /** The alert runtime's actions, for mutes from Sukrara on the watch. */
    alertControls: AlertControls? = null,
    /** Each watch's own display settings for Sukrara on the watch (`apps.garmin.watch`). */
    garminWatches: StateStore<GarminWatches>? = null,
    /** This build has Share with apps › Pebble (`PebbleOffer.on`). */
    pebbleOffered: Boolean = false,
    /** Which of Sukrara's Pebble apps spoke, and the rings no watch has yet. */
    pebbleMemory: StateStore<PebbleMemory>? = null,
    /** Gives an alert's notification to the watch when Sukrara's app there didn't say it. */
    pebblePost: WristPost = WristPost { false },
    phoneLocked: () -> Boolean = { true },
    /** The pump hub's state: Sukrara on the watch shows its active insulin and state (docs/54 P3). */
    pump: Flow<app.mauri.sukrara.core.model.pump.PumpState> = emptyFlow(),
    /** false = a change of whose glucose isn't finished: the stores still hold the person's before (#402). */
    settled: Flow<Boolean> = flowOf(true),
    /** When whose glucose this phone shows last changed (epoch ms), 0 = never: what a watch kept from before is told by it. */
    private val cameAt: suspend () -> Long = { 0 },
    /** false = the phone's storage refuses what comes now (full, failing). */
    stores: suspend () -> Boolean = { true },
    needsSetReport: suspend (Long) -> Boolean = { false },
    detectedSet: suspend (signal: Long, filled: Long, set: MySet) -> Unit = { _, _, _ -> },
) {
    /** Your glucose read first-hand here: what uploads and outputs may send (docs/44 keying). */
    val wearer: Flow<Boolean> = role.map { it?.owner == true }

    /** A source is chosen (setup answered). */
    private val setUp: Flow<Boolean> = role.map { it != null }

    /** The stores as every sender below reads them: empty while not [settled]. */
    private val outReadings = readings.outgoing(settled)
    private val outTreatments = treatments.outgoing(settled)

    /** A CSV opened with Sukrara (MainActivity, [OpenedFile]), until Import history takes it. */
    val openedFile = MutableStateFlow<Uri?>(null)

    val exporter =
        Exporter(
            storedReadings.outgoing(settled),
            outTreatments,
            sensor,
            clock,
            settings.flow(GraphSettings.GlucoseUnitSetting).map(GlucoseUnit::of),
        )

    private val network = AndroidNetworkState(context)

    /** The Nightscout source's token or API secret, and *Connect*. */
    val nightscoutAccount = NightscoutAccount(secure, http, clock, dispatchers.io, network::online)

    /** The Nightscout source's site while it is the source: the upload never writes to it. */
    private val sourceSite: Flow<String?> =
        combine(role, nightscoutSourceConfig.data) { r, c ->
            if (r?.kind == SourceKind.Nightscout && c.url.isNotEmpty()) NightscoutSite.parse(c.url).root else null
        }.distinctUntilChanged()

    val nightscout =
        NightscoutUploader(
            settings,
            secure,
            nightscoutState,
            outReadings,
            outTreatments,
            sensor,
            role,
            ::battery,
            http,
            clock,
            dispatchers.io,
            log,
            uploadHold,
            sourceSite,
        )

    /** Glucose and treatments from a Nightscout site, when it is the source (docs/44 step 1). */
    val nightscoutSource =
        NightscoutSource(
            nightscoutSourceConfig,
            nightscoutAccount,
            nightscoutSourceState,
            treatments,
            { nightscout.device() },
            network,
            http,
            clock,
            dispatchers.io,
            sensorLife(SourceKind.Nightscout),
            log,
            // your own site: its missing days come back by themselves (#299)
            own = wearer,
            slots = historyImport::slotsPerHour,
            wakes = wakes,
            lowLimit = lowLimit,
            movePump = movePump,
            settled = { settled.first() },
            stores = stores,
        )

    /** The LibreLinkUp source's account (apart from THE LibreView account) and *Connect*. */
    val libreLinkUpAccount =
        LluAccount(
            secure,
            libreLinkUpServer?.let { (scheme, host) -> LibreLinkUp(http, scheme, host) { host } } ?: LibreLinkUp(http),
            clock,
        )

    /** Glucose from LibreLinkUp, when it is the source (docs/44 step 2). */
    val libreLinkUpSource =
        LibreLinkUpSource(
            libreLinkUpConfig,
            libreLinkUpAccount,
            libreLinkUpState,
            network,
            clock,
            dispatchers.io,
            sensorLife(SourceKind.LibreLinkUp),
            log,
            anotherLluPerson,
            // Abbott's status page (LibreView's maintenance windows); a debug build's fake LibreLinkUp serves its own
            LibreViewStatus(
                http,
                libreLinkUpServer?.let { (scheme, host) ->
                    "$scheme://$host/api/v2/summary.json"
                } ?: LibreViewStatus.URL,
            ),
            maintenanceAhead,
            wakes,
            lowLimit,
        )

    /** The Dexcom Share source's account (the secure store only) and Dexcom's client (https, its three hosts only). */
    val dexcomShareAccount = DexcomShareAccount(secure, DexcomShare(http, dexcomShareServer), clock, log)

    /** Glucose from Dexcom Share, when it is the source (docs/56). */
    val dexcomShareSource =
        DexcomShareSource(
            dexcomShareConfig,
            dexcomShareAccount,
            dexcomShareState,
            network,
            clock,
            dispatchers.io,
            sensorLife(SourceKind.DexcomShare),
            log,
            wakes,
            lowLimit,
        )

    /** MiniMed Mobile on this phone and Sukrara's notification access (the MiniMed source's channel, docs/51). */
    val miniMedPhone = AndroidMiniMedPhone(context)

    /** The MiniMed source's CareLink sign-in (the secure store only) and Medtronic's client (https, its hosts only). */
    val careLinkAccount = CareLinkAccount(secure, CareLink(http, careLinkServer), clock)

    /** Tandem Source's sign-in and pump log for Import history (docs/54 I6): nothing kept between downloads. */
    private val tandem = TandemSource(http, appVersion, tandemServer)

    /** The MiniMed source's CareLink channel (docs/51 "CareLink on Android"): reads while MiniMed is the source and signed in. */
    val careLinkChannel: CareLinkChannel =
        CareLinkChannel(
            careLinkAccount,
            careLinkConfig,
            careLinkState,
            network,
            clock,
            dispatchers.io,
            anotherPerson = anotherCareLinkPerson,
            log = log,
            wakes = wakes,
        )

    /**
     * The MiniMed source's pump for the pump hub (docs/54 I2): CareLink's pump data and the pump's alerts from MiniMed
     * Mobile's notifications (#288), while [miniMedPumpOn]. MiniMed Mobile on this phone is this phone's person's pump:
     * beside someone else's CareLink nothing of it is taken (its alerts of the last day stay stored).
     */
    val miniMedPump: PumpSource by lazy {
        val mine = role.map { it?.person == Person.Yours }.distinctUntilChanged()
        MiniMedPumpSource(
            careLinkChannel,
            mine.flatMapLatest { if (it) miniMedSource.pumpAlarms else flowOf(emptyList()) },
            mine.flatMapLatest { if (it) miniMedSource.pumpIob else emptyFlow() },
        )
    }

    /** MiniMed is the source (CareLink may read): its pump feeds the hub. */
    val miniMedPumpOn: Flow<Boolean> = careLinkConfig.data.map { it != null }.distinctUntilChanged()

    /**
     * The Medtrum EasyView pump source (docs/54 I5): its follower account (the secure store) and, while signed in
     * ([EasyViewPump.pumps]), its pump for the hub. The account follows someone: the hub reads it only once the person said
     * it is the one whose glucose shows ([app.mauri.sukrara.core.model.pump.PumpPerson]).
     */
    val medtrumPump =
        EasyViewPump(
            secure,
            easyViewServer?.let { (scheme, host) -> EasyView(http, scheme, host) } ?: EasyView(http),
            easyViewState,
            clock,
            dispatchers.io,
            left = restartPump,
            wakes = wakes,
            online = network::online,
        )

    /**
     * The Omnipod 5 reader (docs/54 I4, #292): while it is the pump chosen ([omnipod5On]),
     * Omnipod 5's posts on this phone feed the hub while your glucose shows, wherever it comes from (it is this phone's
     * person's pump: never on someone else's card).
     */
    val omnipod5 =
        Omnipod5Source(
            AndroidOmnipod5Phone(context, miniMedPhone.access),
            omnipod5State,
            omnipod5On,
            clock,
            log,
            again = omnipod5Again,
        ).also { Omnipod5App.fake = omnipod5Fake }

    /** Glucose from a MiniMed pump, when it is the source (docs/51): MiniMed Mobile's notification and CareLink. */
    val miniMedSource: MiniMedSource =
        MiniMedSource(
            miniMedPhone,
            miniMedState,
            clock,
            sensorLife(SourceKind.MiniMed),
            careLink = CareLinkFeed.of(careLinkChannel),
            log = log,
            onNews = careLinkChannel::news,
            onChanged = careLinkChannel::changed,
            wakes = wakes,
            elapsed = SystemClock::elapsedRealtime,
        ).also {
            MiniMedApp.extra = miniMedPackage
        }

    /** The pump's manual boluses and meals from CareLink, read-only in the log (D4; *Boluses and meals from the pump*). */
    private val careLinkTreatments =
        CareLinkTreatments(
            careLinkChannel.treatments,
            careLinkChannel.pumpEntries,
            careLinkConfig.data.map { it?.treatments },
            treatments,
            clock,
            log,
            gone = careLinkChannel.gone,
            answers = careLinkChannel.answers,
        )

    val libreView =
        LibreViewUploader(
            settings,
            secure,
            libreViewState,
            libreViewUnsent,
            outTreatments,
            libreReadings,
            sensor,
            libreViewLogin,
            role,
            // a debug build's fake LibreLinkUp serves LibreView's app API too (tools/librelinkup-probe/fake.py)
            libreLinkUpServer?.let { (scheme, host) -> LibreViewClient.fake(OkHttpCalls(http), scheme, host) }
                ?: LibreViewClient(OkHttpCalls(http)),
            clock,
            dispatchers.io,
            log,
            uploadHold,
            outReadings.latest(),
            libreLinkUpSource.uploader,
        )

    val xdrip = XdripServer(settings, outReadings, sensor, jugglucoIsSource, clock, dispatchers.io)

    val tidepool =
        TidepoolUploader(
            settings,
            secure,
            tidepoolState,
            outReadings,
            outTreatments,
            role,
            http,
            appVersion,
            clock,
            dispatchers.io,
            log,
            hold = uploadHold,
        )

    private val lanWatcher = LanWatcher(context)

    val nightscoutApi =
        NightscoutApiServer(
            settings,
            secure,
            outReadings,
            outTreatments,
            role,
            clock,
            dispatchers.io,
            nightscoutLan,
            lanWatcher.wifi,
            lanWatcher::localNetworkAllowed,
        )

    private val installedApps = PlatformApps(context)

    /** The Pebble apps Sukrara knows on this phone, by package and certificate. */
    val pebblePhoneApps = PebblePhoneApps(context)

    /** Each watch's own values for Sukrara on the watch (the watch as a place, SPEC §11); null in tests: none. */
    val watchSettings: WatchSettingsStore? =
        garminWatches?.let { WatchSettingsStore(it) }

    /** The app's settings Sukrara on a watch follows where it has no value of its own (the watch's settings page). */
    val watchAppConfig: Flow<app.mauri.sukrara.graph.GraphConfig> = GraphSettings.config(settings)

    /** The pump every watch shows: none until it is settled whose it is. */
    private val watchPump =
        settled.flatMapLatest { open ->
            val none =
                app.mauri.sukrara.core.model.pump
                    .PumpState()
            if (open) pump.onStart { emit(none) } else flowOf(none)
        }

    /** Held by each write of a watch while it is worked on ([WatchKey.turn]). */
    private val watchTurn = Mutex()

    /** What one make of watch signs its writes with, a new one for each person whose glucose this phone shows. */
    private fun watchKey(name: String) = WatchKey(secure, clock, name, cameAt, watchTurn)

    /**
     * Sukrara on Garmin watches (the face, the app, the data field): pushed through Garmin Connect, fetched and written on loopback
     * (docs/43, docs/47). The watch app signs what it writes with a [WatchKey], once this phone gives it one.
     */
    val aura =
        GarminLink(
            settings,
            glucose,
            outTreatments,
            outReadings,
            connectIq,
            clock,
            dispatchers.io,
            log,
            sensor = sensor,
            entries = watchEntries,
            // no key yet, as in every version so far: a Garmin watch logs and mutes once Connect IQ has the watch app that says what
            // waited for the key (#429). Opened in a commit of its own then: watchKey(SecretName.WATCH_KEY)
            key = null,
            alerts = alertControls,
            watchDisplays = watchSettings?.displays ?: flowOf(emptyMap()),
            memory = watchSettings,
            pump = watchPump,
            words = {
                app.mauri.sukrara.graph.CardWords
                    .of(context.resources)
            },
        )

    // a value, not a function: only an initializer sees what the constructor alone has
    private val pebblePayloads = { hasApp: Flow<Boolean> ->
        WatchPayloadSource(
            settings,
            glucose,
            outTreatments,
            outReadings,
            clock,
            dispatchers.io,
            sensor,
            watchEntries,
            flowOf(emptyMap()),
            watchPump,
            words = {
                app.mauri.sukrara.graph.CardWords
                    .of(context.resources)
            },
            hasApp,
        )
    }

    /** Sukrara on a Pebble (the face, the app), through the Pebble app on this phone (docs/68). */
    val pebble =
        PebbleLink(
            settings,
            payloadSource = pebblePayloads,
            PebbleKit(context, pebblePhoneApps, dispatchers.io),
            clock,
            dispatchers.io,
            log,
            entries = watchEntries,
            key = watchKey(SecretName.PEBBLE_WATCH),
            alerts = alertControls,
            memory = pebbleMemory,
            locked = phoneLocked,
            otherWatch = { OtherWatches.on(context) },
            post = pebblePost,
            awake = { stayAwake(context) },
        )

    /**
     * Share with apps has its Pebble page: in a build that offers it ([PebbleOffer]), and wherever it was turned on, so that who
     * goes from a development build to a published one can still turn it off.
     */
    val pebbleShown: Flow<Boolean> = settings.flow(PebbleSettings.On).map { it || pebbleOffered }.distinctUntilChanged()

    /** The glucose for other makers' faces on a Pebble: what Sukrara's plugin in the Pebble app reads (docs/68). */
    val pebblePlugin =
        PebblePlugin(settings, payloads = { pebblePayloads(flowOf(false)).payloads() }, secure, clock, dispatchers.io)

    val broadcasts = Broadcaster(settings, broadcastState, libreLive, sensor, role, installedApps, clock, dispatchers.io, log)

    private val health = PlatformHealth(context)

    val healthConnect = HealthConnectSync(settings, healthState, outReadings, role, health, clock, dispatchers.io, log)

    /**
     * Import history: the last 90 days from Tidepool (its signed-in account), LibreView's file, CareLink's export or a
     * Sukrara export. CareLink's boluses and meals follow *Boluses and meals from the pump* (on while MiniMed isn't the
     * source: nothing else says otherwise).
     */
    val history =
        HistoryImporter(
            historyImport,
            { block -> tidepool.withAccount(block) },
            clock,
            dispatchers.io,
            log,
            pumpEntries = { careLinkConfig.data.first()?.treatments ?: true },
            careLink = CareLinkOnline(careLinkAccount, network, clock, dispatchers.io, log, { delay(it) }),
            progress = careLinkImport,
            appVersion = appVersion,
            last = lastImport,
            pump = importedPump,
            tandem = tandem,
            leftOut = {
                careLinkState.data
                    .first()
                    .clocks.doubtUntilS
                    .takeIf { it > 0 }
                    ?.let(Instant::ofEpochSecond)
            },
            // the channel's offsets are UTC − pump-local (what it adds to a stamp); the import's are pump-local − UTC
            liveClocks = {
                careLinkState.data
                    .first()
                    .clocks.anchors
                    .map { CareLinkCsv.LiveClock(-it.offsetS, it.lastS) }
            },
            livePins = {
                careLinkState.data
                    .first()
                    .clocks.pins
            },
        )

    /**
     * Import history's CareLink row: online while MiniMed is the source and its CareLink is the person's own, signed in
     * (and CareLink hasn't refused the report API in this app version), else *Sign in again* first or the file's steps.
     */
    val careLinkAccess: Flow<CareLinkAccess> =
        combine(careLinkConfig.data.map { it != null }, careLinkAccount.saved, careLinkImport.data) { miniMed, saved, p ->
            CareLinkAccess.of(miniMed, saved, p.refusedIn.isNotEmpty() && p.refusedIn == appVersion)
        }.distinctUntilChanged()

    /** An open online CareLink import: how far it got (the row's *Continue*); null = none. */
    private val careLinkLeft: Flow<OnlineProgress?> =
        careLinkImport.data.map { p -> p.takeIf { it.unfinished }?.progress() }.distinctUntilChanged()

    private var appScope: CoroutineScope? = null

    /**
     * *Bring back 90 days from CareLink* (the CareLink page, home's tip, Import history): starts the online import when
     * the row would (MiniMed's own CareLink signed in); otherwise Import history's CareLink row says what is needed.
     */
    fun bringBackCareLink() {
        appScope?.launch { if (careLinkAccess.first() is CareLinkAccess.Online) history.launchCareLink() }
    }

    /** CareLink's newest reading (epoch s): a new one is a read that worked (the session alive, its 24 h stored). */
    private val careLinkNewest: Flow<Long> = careLinkState.data.map { it.newestS }.distinctUntilChanged()

    /** Your own CareLink signed in for the report API (the automatic fill's account), else null. */
    private val careLinkOwn: Flow<String?> =
        combine(wearer, careLinkAccess) { w, a -> (a as? CareLinkAccess.Online)?.username?.takeIf { w } }.distinctUntilChanged()

    private val setDetection =
        SetDetection(clock, settings, wearer, pump, careLinkOwn, careLinkState, easyViewState, cameAt, check = { state ->
            if (!network.online() || history.state.value is ImportState.Running || !needsSetReport(state.refill.at)) {
                null
            } else {
                // A separate report session borrows the same single-flight sign-in, never the history import's progress.
                val online = CareLinkOnline(careLinkAccount, network, clock, dispatchers.io, log, { delay(it) })
                try {
                    online.filledSet(state.refill.at, clock.now().epochSecond, state.clocks)
                } catch (_: CareLinkStop) {
                    null
                }
            }
        }, log = detectedSet)

    /** The automatic fill's state: the CareLink page's row, home's tip (only when it can't fill by itself). */
    val careLinkFill: Flow<FillStatus> = history.fillStatus(careLinkOwn.map { it != null })

    /**
     * The automatic fill (#299): after each CareLink read that worked in this run (the first one at setup, after a
     * reinstall or a gap), a short wait so its readings are stored (the pump clock's anchor), then the days missing
     * from the last 90 come back by themselves ([HistoryImporter.fillCareLink]: due, missing, never twice).
     */
    private fun fillCareLinkHistory(scope: CoroutineScope) {
        scope.keep("carelink history") {
            combine(careLinkOwn, careLinkNewest.drop(1)) { account, _ -> account }
                .collectLatest { account ->
                    if (account == null) return@collectLatest
                    delay(FILL_AFTER_READ_MS)
                    history.fillCareLink(account)
                }
        }
    }

    /**
     * Another person's glucose from now on: an import under way ends before the history goes, and the sign-ins that stay
     * (LibreLinkUp's, CareLink's) read nothing until the person says whose they are, and Dexcom Share's, one person's by
     * nature, goes, [except] the source that reads the
     * new person already; what wasn't logged from their watch goes too. Call it before the delete.
     */
    suspend fun leavePerson(except: SourceKind? = null) {
        setDetection.settle()
        history.leavePerson()
        if (except != SourceKind.MiniMed) careLinkChannel.leavePerson()
        miniMedSource.leavePerson()
        careLinkTreatments.settle()
        if (except != SourceKind.LibreLinkUp) libreLinkUpSource.forgetPick()
        dexcomShareSource.leavePerson(stays = except == SourceKind.DexcomShare)
        if (except != SourceKind.Nightscout) nightscoutSource.leavePerson()
        libreView.leavePerson()
        leaveWatches()
    }

    /**
     * What a watch sent too late for the person before goes: a tap would log it as the new one's. Call it once the new one is written
     * (what a watch sends from then on needs a key of theirs, [watchKey]) and before the log is deleted: a write under way is waited
     * for, so it goes with the log it went into.
     */
    suspend fun leaveWatches() {
        watchTurn.withLock { watchSettings?.forget(null) }
    }

    /**
     * An import ended (done, stopped or failed) having added something, or your site's history read-back brought
     * readings: home's stored days are read again.
     */
    val historyAdded: Flow<Unit> =
        merge(
            history.state
                .map { s ->
                    when (s) {
                        is ImportState.Done -> s.tally.added
                        is ImportState.Stopped -> s.tally.added
                        is ImportState.Failed -> s.tally.added
                        else -> 0
                    }
                }.distinctUntilChanged()
                .filter { it > 0 }
                .map { },
            nightscoutSource.historyRead,
        )

    val summary: Flow<AppsSummary> =
        combine(
            nightscout.page,
            xdrip.on,
            libreView.page,
            combine(nightscoutApi.state, tidepool.status) { api, tp -> api to tp },
            combine(broadcasts.settingsFlow, healthConnect.status) { b, h -> b.apps.size to h },
        ) { ns, x, lv, (api, tp), (bc, hc) ->
            AppsSummary(
                ns.status != UploadStatus.Off,
                x,
                lv.status != UploadStatus.Off && lv.status != UploadStatus.Setup,
                api is NsApiState.Listening,
                tp != UploadStatus.Off && tp != UploadStatus.Setup && tp != UploadStatus.AuthFailed,
                bc,
                hc is HcStatus.Written || hc == HcStatus.Waiting,
            )
        }

    /**
     * Whether the wearer's data goes to their clinic (LibreView or Tidepool signed in and on), for the *Share your data
     * with your clinic* banner; null on a follower's phone (it never shows there).
     */
    val clinicUploadSet: Flow<Boolean?> =
        combine(
            wearer,
            combine(libreView.settingsFlow, libreView.signedInKnown) { s, signed -> signed?.let { s.on && it } },
            combine(tidepool.settingsFlow, tidepool.signedInKnown) { s, signed -> signed?.let { s.on && it } },
        ) { w, lv, tp -> clinicSet(w, lv, tp) }.distinctUntilChanged()

    /** Where Sukrara sends for the clinic now, for the map of how the glucose arrives (`FlowState.clinic`). */
    val clinicSends: Flow<List<FlowSend>> = combine(libreView.page, tidepool.page, ::clinicSends).distinctUntilChanged()

    /**
     * Reads what is signed in, each on its own: one that fails is read again in [scope] and never keeps the others (and the
     * sources' [start]) waiting.
     */
    suspend fun load(scope: CoroutineScope) {
        val signIns =
            listOf<Pair<String, suspend () -> Unit>>(
                "carelink" to { careLinkAccount.load() },
                "nightscout source" to { nightscoutAccount.load() },
                "librelinkup" to { libreLinkUpAccount.load() },
                "dexcom share" to { dexcomShareAccount.load() },
                "easyview" to { medtrumPump.load() },
                "nightscout" to { nightscout.load() },
                "libreview" to { libreView.load() },
                "tidepool" to { tidepool.load() },
                // a shared export never lingers in the cache
                "exports" to { ExportViewModel.exportDir(context) },
            )
        for ((name, load) in signIns) orAgain(scope, "sign-in: $name", load)
    }

    /**
     * Runs everything for [scope]'s life, each in a scope of its own: whatever of one fails, that one starts over, whole.
     * The glucose sources are [keep]'s vital work (readings depend on them).
     */
    fun start(scope: CoroutineScope) {
        appScope = scope

        fun run(
            name: String,
            vital: Boolean = false,
            start: (CoroutineScope) -> Unit,
        ) = scope.keep(name, vital = vital) {
            start(this)
            awaitCancellation()
        }
        run("minimed source", vital = true) { miniMedSource.start(it) }
        run("carelink", vital = true) { careLinkChannel.start(it) }
        run("carelink entries") { careLinkTreatments.start(it) }
        run("set detection") { setDetection.start(it) }
        run("omnipod 5") { omnipod5.start(it) }
        run("nightscout") { nightscout.start(it) }
        run("libreview") { libreView.start(it) }
        run("tidepool") { tidepool.start(it) }
        run("xdrip server") { xdrip.start(it) }
        run("nightscout api") { nightscoutApi.start(it) }
        run("broadcasts") { broadcasts.start(it) }
        run("health connect") { healthConnect.start(it) }
        run("history import") { history.start(it) }
        run("carelink history") { fillCareLinkHistory(it) }
        run("garmin") { aura.start(it) }
        run("pebble") { pebble.start(it) }
        run("pebble plugin") { pebblePlugin.start(it) }
    }

    // MARK: view models (the app's navigation entries create them)

    val appsViewModels: ViewModelProvider.Factory
        get() = viewModelFactory { initializer { AppsViewModel(this@IntegrationsModule, context, dispatchers.io) } }

    val easyViewViewModels: ViewModelProvider.Factory
        get() = viewModelFactory { initializer { EasyViewViewModel(medtrumPump, whosePump, answerPump) { clock.now() } } }

    val omnipod5ViewModels: ViewModelProvider.Factory
        get() =
            viewModelFactory {
                initializer {
                    Omnipod5ViewModel(omnipod5, miniMedPhone.access, context, whosePump, answerPump) { clock.now() }
                }
            }

    val tidepoolViewModels: ViewModelProvider.Factory
        get() = viewModelFactory { initializer { TidepoolViewModel(tidepool) { clock.now() } } }

    val nightscoutApiViewModels: ViewModelProvider.Factory
        get() = viewModelFactory { initializer { NightscoutApiViewModel(nightscoutApi, lanWatcher::localNetworkAllowed) } }

    val broadcastsViewModels: ViewModelProvider.Factory
        get() = viewModelFactory { initializer { BroadcastsViewModel(broadcasts, installedApps, wearer, dispatchers.io) } }

    val pebbleViewModels: ViewModelProvider.Factory
        get() =
            viewModelFactory {
                initializer { PebbleViewModel(pebble, pebblePlugin, settings, context, dispatchers.io, watchSettings, watchEntries) }
            }

    val garminViewModels: ViewModelProvider.Factory
        get() = viewModelFactory { initializer { GarminViewModel(aura, xdrip, context, dispatchers.io, watchSettings, watchEntries) } }

    val xdripViewModels: ViewModelProvider.Factory
        get() = viewModelFactory { initializer { XdripViewModel(xdrip, context, dispatchers.io) } }

    val healthConnectViewModels: ViewModelProvider.Factory
        get() = viewModelFactory { initializer { HealthConnectViewModel(healthConnect, health) } }

    /** [start]: the period the page opens on (setup's *Export CSV first* opens on everything). */
    fun exportViewModels(
        follower: Boolean,
        start: ExportPeriod = ExportPeriod.DEFAULT,
    ): ViewModelProvider.Factory = viewModelFactory { initializer { ExportViewModel(exporter, follower, dispatchers.io, start) } }

    val importViewModels: ViewModelProvider.Factory
        get() =
            viewModelFactory {
                initializer {
                    ImportViewModel(
                        history,
                        wearer,
                        tidepool.page.map { it.signedIn to it.email },
                        libreViewLogin.account.map { it.email },
                        dispatchers.io,
                        careLinkAccess,
                        careLinkLeft,
                        libreViewWeb,
                        setUp,
                        openedFile,
                        tandem,
                    )
                }
            }

    fun nightscoutViewModels(wearer: Boolean): ViewModelProvider.Factory =
        viewModelFactory { initializer { NightscoutViewModel(nightscout, wearer) { clock.now() } } }

    fun libreViewViewModels(wearer: Boolean): ViewModelProvider.Factory =
        viewModelFactory { initializer { LibreViewViewModel(libreView, wearer) { clock.now() } } }

    /** The phone's battery (percent, charging) from the sticky broadcast, null when unknown. */
    private fun battery(): Pair<Int, Boolean>? {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        return level * 100 / scale to (i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
    }
}

/**
 * The clinic banner's rule: set up when either upload is on and signed in; unknown (null) until both secure stores
 * were read, so someone signed in never sees a "not set up" banner flash; null on a follower's phone.
 */
internal fun clinicSet(
    wearer: Boolean,
    libreView: Boolean?,
    tidepool: Boolean?,
): Boolean? =
    when {
        !wearer -> null
        libreView == true || tidepool == true -> true
        libreView == null || tidepool == null -> null
        else -> false
    }

/** After a CareLink read, how long the automatic fill waits for its readings to be stored (the pump clock's anchor). */
private const val FILL_AFTER_READ_MS = 20_000L
