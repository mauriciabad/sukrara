// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.AlertRequirement
import app.mauri.sukrara.core.model.BlockedFeature
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.FeatureChecksSource
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.HiddenCountdowns
import app.mauri.sukrara.core.model.LinkPath
import app.mauri.sukrara.core.model.MaintenanceWindow
import app.mauri.sukrara.core.model.ModuleState
import app.mauri.sukrara.core.model.PenAnswer
import app.mauri.sukrara.core.model.PenEntryInfo
import app.mauri.sukrara.core.model.PenQuestionInfo
import app.mauri.sukrara.core.model.PensPort
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingHistory
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.StorageTrouble
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpListRows
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.feature.home.banners.AskedFollowTip
import app.mauri.sukrara.feature.home.banners.BannerKind
import app.mauri.sukrara.feature.home.banners.BannerMemory
import app.mauri.sukrara.feature.home.banners.BlockedTaps
import app.mauri.sukrara.feature.home.banners.CrashNews
import app.mauri.sukrara.feature.home.banners.GarminTip
import app.mauri.sukrara.feature.home.banners.GarminUpdateTip
import app.mauri.sukrara.feature.home.banners.HistoryPlace
import app.mauri.sukrara.feature.home.banners.HomeBanners
import app.mauri.sukrara.feature.home.banners.HomeEnvironment
import app.mauri.sukrara.feature.home.banners.MainMetric
import app.mauri.sukrara.feature.home.banners.PumpTip
import app.mauri.sukrara.feature.home.banners.SharingUpdateTip
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucoseMetrics
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.Report
import app.mauri.sukrara.graph.stats.toPoint
import app.mauri.sukrara.protocol.event.Avatar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * What the home screen needs from the app. `AppGraph` (`:app`) implements it from the modules it composes; home only
 * reads state and asks through these ports (it never depends on `:monitor`).
 */
interface HomeDeps {
    val clock: Clock

    /** THE glucose state (`GlucoseHub.state`). */
    val glucose: StateFlow<GlucoseState>
    val treatments: TreatmentsRepository

    /** The person's graph settings (`GraphSettings.config`): the card's ranges, time shown, rings… */
    val graphConfig: Flow<GraphConfig>

    /**
     * The stored readings of the last 31 days before the live window (oldest first, re-read hourly): home joins them
     * with [glucose]'s recent readings to scroll and zoom back and to count the multi-day slots.
     */
    val storedHistory: Flow<List<Reading>> get() = flowOf(emptyList())

    /**
     * The stored days before [storedHistory] up to 90 days back, as points (re-read with it): a metric beside
     * the value set over more than 31 days and the 90-day report count them.
     */
    val olderHistory: Flow<List<GlucosePoint>> get() = flowOf(emptyList())

    /** The alert checklist; null = not known on this build yet (no warning is claimed either way). */
    val readiness: StateFlow<AlertReadiness?>

    /** Setup progress, backup, widget… (the app re-reads them on resume). */
    val environment: StateFlow<HomeEnvironment>

    /** Damaged stored files not acknowledged yet (`DataModule.corruption`). */
    val dataProblems: StateFlow<List<DataProblem>>

    /** The person has seen [problem] (and maybe copied the report). */
    fun acknowledge(problem: DataProblem)

    /** Banner dismissals (typed state "home-banners"). */
    val bannerMemory: StateStore<BannerMemory>

    /** Starts monitoring again after Android stopped it (a user action, so the service may start). */
    fun resumeMonitoring()

    /** Mutes, unmutes, ends a quiet or reminds as usual (the alert runtime, this phone only). */
    fun alert(action: HomeAlertAction)

    /** Opens the system screen that fixes [requirement]. */
    fun fix(requirement: AlertRequirement)

    /** *Hide warning* / its Undo for a silenced alert channel ([app.mauri.sukrara.core.model.QuietWarning]). */
    fun hideQuietWarning(hide: Boolean) {}

    /** *Show countdown* (#226): the sensor countdowns a swipe hid come back for this sensor. */
    fun showCountdown() {}

    /** The features Android blocks (the banner after the taps one) and their ways out (docs/40). */
    val featureChecks: FeatureChecksSource get() = FeatureChecksSource.None

    /**
     * Deletes treatment [id] through the treatment log (a tombstone version, synced to the other devices); returns the
     * deleted version for Undo, or null when it isn't stored or this phone may not change it (a follower and the
     * wearer's entry).
     */
    suspend fun deleteTreatment(id: String): Treatment?

    /**
     * Sets entry [id]'s note to [note] (the pen sheet's note, #207: a pen entry carries a note like any entry) through
     * the treatment log: a newer version, synced and sent to LibreView / Tidepool like any edit; the pen keys stay.
     * Returns the version it replaced, or null when it isn't stored or this phone may not change it.
     */
    suspend fun editNote(
        id: String,
        note: String,
    ): Treatment? = null

    /**
     * Brings [previous] (what [deleteTreatment] returned) back as the newest version, through the treatment log; false when
     * it stayed as it was (this phone may no longer change it).
     */
    suspend fun undoTreatment(previous: Treatment): Boolean

    /** Whether this phone may delete treatment [id] (a follower only the entries it added). */
    suspend fun mayChangeTreatment(id: String): Boolean

    /**
     * The delivery of each of [ids] this phone wrote and nothing has taken yet (a writer's entries: [TreatmentDelivery.Pending]
     * or [TreatmentDelivery.Failed]); the others aren't in the map.
     */
    suspend fun deliveries(ids: Collection<String>): Map<String, TreatmentDelivery> = emptyMap()

    /** *Retry* on an entry nothing took: sent again now (`TreatmentLog.retry`). */
    suspend fun retryTreatment(id: String) = Unit

    /** How the wearer appears to followers, while this phone shares (null = no identity, or not the wearer). */
    val profile: Flow<HomeProfile?> get() = flowOf(null)

    /** What the clinic upload has of the entries (the list's cloud marks); null = its entries upload is off. */
    val uploadMarks: Flow<UploadMarks?> get() = flowOf(null)

    /**
     * The family name of the sensor this phone reads directly while Sukrara's support for it is untested (never
     * confirmed on a real sensor); null otherwise. Home asks the wearer for feedback while it is set.
     */
    val untestedSensor: Flow<String?> get() = flowOf(null)

    /** THE pump hub's state (`PumpHub.state`): the panel's active-insulin shape; nothing attached = no pump. */
    val pump: Flow<PumpState> get() = flowOf(PumpState())

    /** Which of [ids] came from an insulin pen (their rows say *from the pen* and open the pen entry sheet). */
    suspend fun penEntries(ids: Collection<String>): Set<String> = emptySet()

    /** Which of [ids] were taken from the Nightscout source's site (read-only here: *From Nightscout*). */
    suspend fun siteEntries(ids: Collection<String>): Set<String> = emptySet()

    /** Which of [ids] the MiniMed pump gave (read from CareLink: read-only, *From your pump*). */
    suspend fun pumpEntries(ids: Collection<String>): Set<String> = emptySet()

    /** Pen entry [id] with its doses (any role: it is read from the synced log), or null when it isn't one. */
    suspend fun penEntry(id: String): PenEntryInfo? = null

    /** This phone corrects pen doses (the wearer's with pens); false = the sheet is read only. */
    fun pensEditable(): Boolean = false

    /** The sheet's *Save* ([PensPort.correct]): the entry as it was, or null when it changed since. */
    suspend fun correctPen(
        shown: PenEntryInfo,
        primed: List<Boolean>,
    ): PenEntryInfo? = null

    /** The snackbar's *Undo* ([PensPort.restore]). */
    suspend fun restorePen(was: PenEntryInfo): Boolean = false

    /** The open pen questions while this phone reads pens (the wearer's), oldest first: home's question card. */
    val penQuestions: Flow<List<PenQuestionInfo>> get() = flowOf(emptyList())

    /** An answer from the question card or its sheet ([PensPort.answer]); false = it changed since, nothing logged. */
    suspend fun answerPen(
        question: PenQuestionInfo,
        answer: PenAnswer,
    ): Boolean = false

    /** Pen reading is On with a pen known: its newest read (the hints); null = no pen hints. */
    val penRead: Flow<PenRead?> get() = flowOf(null)
}

/** The newest read of the person's pens (the pen hints): which pen and when (epoch s). */
data class PenRead(
    val serial: String,
    val at: Long,
)

/** The pen entry sheet open on home: the entry, the row it came from, and what this phone may change of it. */
data class PenSheet(
    val entry: PenEntryInfo,
    val treatment: Treatment,
    /** Doses can be set to *Priming* / *Injected* (the wearer's phone with pens). */
    val editable: Boolean,
    /** *Delete* (home's own delete with its *Undo*): not on a follower for the wearer's entries. */
    val deletable: Boolean,
)

/** What home's snackbar says after a pen entry correction; [undo] = the entry as it was (the *Undo*). */
data class PenNotice(
    val kind: Kind,
    val undo: PenEntryInfo? = null,
    /** A note change's *Undo*: the version before it. */
    val noteUndo: Treatment? = null,
) {
    /** [NotDeleted], [NotSaved], [NotUndone]: the phone couldn't store it (no room) or no longer may, so nothing changed. */
    enum class Kind { Changed, Removed, ChangedSince, UndoFailed, NoteChanged, NotDeleted, NotSaved, NotUndone }
}

/**
 * The wearer's own row on home: picture, name (blank = not set yet), how many follow and how many of them have a device
 * connected over Bluetooth now ([nearby]).
 */
data class HomeProfile(val name: String, val avatar: Avatar?, val followers: Int, val nearby: Int = 0)

/** Everything the home screen draws, from one source. */
data class HomeUiState(
    val glucose: GlucoseState,
    val now: Instant,
    val look: GlucoseLook,
    /** Why there is no value, or null when the card shows one. */
    val reason: NoDataReason?,
    /** The app on this phone that starts the source's new sensor (the ended sensor's pill opens it), null = none. */
    val sensorApp: SensorApp? = null,
    val banner: BannerKind?,
    val firstProblem: AlertRequirement?,
    /** The whole alert checklist (its failed steps); null until it is known. */
    val readiness: AlertReadiness? = null,
    val nextSetupStep: String?,
    val dataProblems: List<DataProblem>,
    /**
     * The listed entries (home: the last 24 h; the Treatments page: 31 days), newest first (deleted ones are gone; the
     * undo brings them back).
     */
    val treatments: List<Treatment>,
    /** Every reading home can scroll to (31 days), oldest first: the stored days joined with the live window. */
    val history: List<Reading> = glucose.recent,
    /** The stored days before [history] (up to 90): a metric or the report over more than 31 days counts them. */
    val older: List<GlucosePoint> = emptyList(),
    /** The treatments the chart can scroll to (31 days), newest first. */
    val chartTreatments: List<Treatment> = treatments,
    /** A just-deleted treatment the snackbar offers to bring back. */
    val undo: Treatment?,
    /** The graph settings the card draws with. */
    val config: GraphConfig = GraphConfig(),
    /** Ids of [treatments] this phone may not delete (a follower and the wearer's entries): no Delete button. */
    val readOnly: Set<String> = emptySet(),
    /** Ids of [treatments] that came from an insulin pen (*8.5u rapid insulin · from the pen*; a tap opens its sheet). */
    val fromPen: Set<String> = emptySet(),
    /** Ids of [treatments] taken from the Nightscout source's site: read-only, *From Nightscout* (docs/44). */
    val fromSite: Set<String> = emptySet(),
    /**
     * Ids of [treatments] her pump gave (CareLink's entries, and every treatment the pump hub's bolus details name):
     * read-only, *From your pump* with the lock; a tap opens their details.
     */
    val fromPump: Set<String> = emptySet(),
    /** The pump hub's bolus details by the treatment they are (delivered of programmed, the extended part). */
    val pumpBoluses: Map<String, PumpBolusDetail> = emptyMap(),
    /** What the pump adds to the list: its unconfirmed boluses and its automatic runs (docs/50 "Treatments"). */
    val pumpRows: PumpListRows = PumpListRows(),
    /** This phone's entries on their way to the wearer: *Sending…*, or *Not sent* with *Retry* ([TreatmentDelivery.Failed]). */
    val delivery: Map<String, TreatmentDelivery> = emptyMap(),
    /** The wearer's profile while sharing (the top bar shows it, with Share). */
    val profile: HomeProfile? = null,
    /** A follower's phone: how the wearer's readings come now (the header's mark); null = not known or not following. */
    val followPath: LinkPath? = null,
    /** The clinic upload's cloud mark per listed entry id (empty while its entries upload is off). */
    val marks: Map<String, UploadMark> = emptyMap(),
    /** The just-deleted entry was in the clinic upload: the snackbar says it is removed there too. */
    val undoInClinic: Boolean = false,
    /** The wearer's sensor family whose support is untested: the feedback card under the card (wearer only). */
    val untestedSensor: String? = null,
    /** The restart card's System UI module runs an older build (else it isn't loaded yet). */
    val systemUiUpdated: Boolean = false,
    /** The launcher can place the widget from the app (the widget banner's *Add* button), else the hand-made way. */
    val widgetPinnable: Boolean = true,
    /** What the taps-blocked banner names: pen taps, sensor taps or both. */
    val blockedTaps: BlockedTaps = BlockedTaps(),
    /** The blocked feature the banner names ([BannerKind.FeatureBlocked]). */
    val blockedFeature: BlockedFeature? = null,
    /** The crash home's card is about ([BannerKind.StoppedOnce]). */
    val crash: CrashNews? = null,
    /** What keeps Sukrara from saving now (the not-saving banner's words). */
    val unsaved: StorageTrouble? = null,
    /** Since when LibreView lacks the glucose ([BannerKind.ClinicUploadBehind]). */
    val clinicBehind: Instant? = null,
    /** The sign-in after which the Libre app stopped uploading ([BannerKind.LibreAppStopped]). */
    val libreAppStopped: Instant? = null,
    /** Whom this phone asked to follow, and how it stands ([BannerKind.AskedFollow]). */
    val askedFollow: AskedFollowTip? = null,
    /** The watch and the apps the Garmin tip names ([BannerKind.GarminOff]). */
    val garminTip: GarminTip? = null,
    /** Where home's history tip brings your history back from ([BannerKind.BringBackHistory]). */
    val historyPlace: HistoryPlace? = null,
    /** The pump an earlier version read ([BannerKind.ChoosePump]). */
    val choosePump: PumpTip? = null,
    /** The app on a watch to update, or Sukrara ([BannerKind.GarminUpdate]). */
    val garminUpdate: GarminUpdateTip? = null,
    /** This phone's Sukrara is older than its followers' ([BannerKind.SharingUpdate]). */
    val sharingUpdate: SharingUpdateTip? = null,
    /**
     * The next LibreView maintenance window of LibreLinkUp's region while it begins within
     * [MAINTENANCE_AHEAD] (contracts/sources/librelinkup/status.json `warnHome_s`): home's quiet line under the card.
     */
    val maintenanceAhead: MaintenanceWindow? = null,
    /** The sensor countdowns a swipe hid (#226): *Show countdown* under the card while the one it would show is hidden. */
    val hiddenCountdowns: HiddenCountdowns = HiddenCountdowns(),
) {
    val mutedUntil: Instant? get() = glucose.alerts.mutedUntil?.takeIf { it > now }
}

class HomeViewModel(
    private val deps: HomeDeps,
    /** How far back [HomeUiState.treatments] lists: home's last 24 h, or the Treatments page's [HISTORY_WINDOW]. */
    private val listWindow: Duration = TREATMENTS_WINDOW,
    /** Where the glucose report is counted: off the main thread (tests run it on theirs). */
    private val compute: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val undo = MutableStateFlow<Treatment?>(null)
    private val undoInClinic = MutableStateFlow(false)
    private val uploadMarks: StateFlow<UploadMarks?> = deps.uploadMarks.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Ticks on each minute so ages ("3 min ago"), freshness steps and countdowns move without a new reading. */
    private val minutes: Flow<Instant> =
        flow {
            while (true) {
                val now = deps.clock.now()
                emit(now)
                delay(MINUTE_MS - now.toEpochMilli() % MINUTE_MS)
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val recentTreatments: Flow<Recent> =
        minutes
            .map { it.truncatedTo(ChronoUnit.HOURS) }
            .distinctUntilChanged()
            .flatMapLatest { hour -> deps.treatments.between(hour - CHART_WINDOW, hour + Duration.ofHours(1) + FUTURE_SLACK) }
            .mapLatest { list ->
                // only the listed (last day's) entries have a Delete button to decide
                val listed = list.filter { it.at >= deps.clock.now() - listWindow - Duration.ofHours(1) }
                Recent(
                    list,
                    listed.filterNot { deps.mayChangeTreatment(it.id) }.mapTo(HashSet()) { it.id },
                    deps.penEntries(listed.filter { it.isInsulin }.map { it.id }),
                    deps.deliveries(listed.map { it.id }),
                    deps.siteEntries(listed.map { it.id }),
                    deps.pumpEntries(
                        listed.filter { it.kind == TreatmentKind.RapidInsulin || it.kind == TreatmentKind.Carbs }.map { it.id },
                    ),
                )
            }

    val state: StateFlow<HomeUiState> =
        combine(
            combine(deps.glucose, deps.storedHistory, deps.olderHistory) { g, stored, older ->
                Live(g, ReadingHistory.join(stored, g.recent), older)
            },
            minutes,
            deps.readiness,
            combine(combine(deps.environment, deps.untestedSensor, ::Pair), deps.profile, uploadMarks, ::Triple),
            combine(
                deps.bannerMemory.data,
                recentTreatments,
                combine(undo, undoInClinic, deps.pump, ::Triple),
                deps.dataProblems,
                deps.graphConfig,
                ::Extras,
            ),
        ) { (glucose, history, older), tick, readiness, (envUntested, profile, marks), (memory, recent, undone, problems, config) ->
            val (env, untested) = envUntested
            val (pendingUndo, inClinic, pumpState) = undone
            val now = maxOf(tick, deps.clock.now())
            val chart = recent.treatments.sortedByDescending { it.at }
            val listed = chart.filter { it.at >= now - listWindow && it.at <= now + FUTURE_SLACK }
            val look = homeLook(glucose, now, config.unit)
            HomeUiState(
                glucose = glucose,
                now = now,
                look = look,
                reason =
                    NoDataReason.of(
                        glucose,
                        look,
                        now,
                        env.phoneApp,
                        env.moveOffered,
                        env.conflict,
                        env.moveBack,
                        env.miniMed,
                        env.sensorApp,
                    ),
                sensorApp = env.sensorApp,
                hiddenCountdowns = env.hiddenCountdowns.takeIf { glucose.spec?.owner == true } ?: HiddenCountdowns(),
                maintenanceAhead =
                    env.maintenanceAhead?.takeIf {
                        it.start.isAfter(now) && Duration.between(now, it.start) <= MAINTENANCE_AHEAD &&
                            glucose.spec?.kind == SourceKind.LibreLinkUp
                    },
                banner =
                    HomeBanners.pick(
                        readiness,
                        env,
                        glucose.service is ServiceState.Stopped,
                        problems.size,
                        memory,
                        now,
                        alerting = glucose.alerts.firingKinds.isNotEmpty(),
                        metricShort = env.historyPlace != null && MainMetric.short(history, config, now, older),
                    ),
                firstProblem = readiness?.firstProblem,
                readiness = readiness,
                nextSetupStep = env.nextSetupStep,
                systemUiUpdated = env.systemUiRestart == ModuleState.Update,
                widgetPinnable = env.widgetPinnable,
                blockedTaps = env.tapsBlocked,
                blockedFeature = env.blockedShown(memory),
                crash = env.crash,
                unsaved = env.unsaved,
                clinicBehind = env.clinicBehind,
                libreAppStopped = env.libreAppStopped,
                askedFollow = env.askedFollow,
                garminTip = env.garminShown(memory),
                historyPlace = env.historyPlace,
                choosePump = env.choosePump,
                garminUpdate = env.garminUpdate,
                sharingUpdate = env.sharingUpdate,
                dataProblems = problems,
                treatments = listed,
                history = history,
                older = older,
                chartTreatments = chart,
                undo = pendingUndo,
                config = config,
                readOnly = recent.readOnly,
                fromPen = recent.fromPen,
                fromSite = recent.fromSite,
                fromPump = recent.fromPump + PumpRowsOf.named(pumpState, listed),
                pumpBoluses = PumpRowsOf.details(pumpState),
                pumpRows = PumpRowsOf.rows(pumpState, listed, now - listWindow, now + FUTURE_SLACK, deps.clock.zone),
                delivery = recent.delivery,
                profile = profile?.takeIf { glucose.spec?.owner != false },
                marks = marks?.let { m -> listed.mapNotNull { t -> m.mark(t, now)?.let { t.id to it } }.toMap() }.orEmpty(),
                undoInClinic = pendingUndo != null && inClinic,
                untestedSensor = untested?.takeIf { glucose.spec?.owner == true },
                followPath = env.followPath?.takeIf { glucose.spec?.stream == true },
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial())

    private val reportDays = MutableStateFlow(Report.OPENS)

    /** The report card's period (*1d* … *90d*): a view control, home opens on [Report.OPENS] days again. */
    fun reportDays(days: Int) {
        if (days in Report.DAYS) reportDays.value = days
    }

    /**
     * The report's numbers last counted, with their period: off the main thread (90 days of 1-minute readings are about
     * 130,000) once per 5-minute step, period, range change or re-read of the stored days (90 days: home's history with
     * the [HomeUiState.older] days before it). Null only before the first count: home coming back keeps the last numbers
     * until they are counted again (the card never empties and grows back).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val counted: StateFlow<Pair<Int, GlucoseMetrics>?> =
        combine(reportDays, deps.storedHistory, state) { days, stored, s ->
            ReportInput(days, s.now.epochSecond, s.config.bands, s.older, stored, s.history)
        }.distinctUntilChanged { a, b ->
            a.days == b.days && Report.end(a.nowS) == Report.end(b.nowS) && a.bands == b.bands &&
                a.older === b.older && a.stored === b.stored && a.history.firstOrNull()?.t == b.history.firstOrNull()?.t
        }.mapLatest { withContext(compute) { it.days to it.count() } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The glucose report card: the chosen period at once, the numbers [counted] for it (or the last ones, faded). */
    val report: StateFlow<HomeReport> =
        combine(reportDays, counted) { days, c -> HomeReport(days, c?.second, c?.first ?: days) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeReport())

    /** What the report counts: home's history with the older stored days before it, over the period chosen. */
    private data class ReportInput(
        val days: Int,
        val nowS: Long,
        val bands: Bands,
        val older: List<GlucosePoint>,
        val stored: List<Reading>,
        val history: List<Reading>,
    ) {
        fun count(): GlucoseMetrics {
            // only the period's readings become points (a 1-day report over 31 days maps a day)
            val from = Instant.ofEpochSecond(Report.end(nowS) - days * 86_400L)
            var lo = 0
            var hi = history.size
            while (lo < hi) {
                val m = (lo + hi) ushr 1
                if (history[m].t.isBefore(from)) lo = m + 1 else hi = m
            }
            val recent = history.subList(lo, history.size).map { it.toPoint() }
            // the stored days before home's history, when the period reaches them (90 days)
            val start = history.firstOrNull()?.t?.epochSecond ?: Long.MAX_VALUE
            val before = if (lo > 0) emptyList() else older.filter { it.t >= from.epochSecond && it.t < start }
            return Report.metrics(before + recent, nowS, days, bands)
        }
    }

    private fun initial(): HomeUiState {
        val now = deps.clock.now()
        val glucose = deps.glucose.value
        // the settings arrive with the first state: until then the defaults (as [HomeUiState.config])
        val look = homeLook(glucose, now, GraphConfig().unit)
        return HomeUiState(
            glucose = glucose,
            now = now,
            look = look,
            reason = NoDataReason.of(glucose, look, now),
            banner = null,
            firstProblem = null,
            nextSetupStep = null,
            dataProblems = emptyList(),
            treatments = emptyList(),
            undo = null,
        )
    }

    fun dismiss(kind: BannerKind) {
        if (kind.safety) return
        if (kind == BannerKind.RestartSystemUi) {
            val key = deps.environment.value.restartKey ?: return
            viewModelScope.launch { deps.bannerMemory.update { it.dismissKey(key, deps.clock.now()) } }
            return
        }
        // each kind of crash on its own, for good: another one is news again
        if (kind == BannerKind.StoppedOnce) {
            val key = deps.environment.value.crashKey ?: return
            viewModelScope.launch { deps.bannerMemory.update { it.dismissKeys(listOf(key), deps.clock.now()) } }
            return
        }
        if (kind == BannerKind.LibreAppStopped) {
            val key = deps.environment.value.stoppedKey ?: return
            viewModelScope.launch { deps.bannerMemory.update { it.dismissKey(key, deps.clock.now()) } }
            return
        }
        if (kind == BannerKind.AskedFollow) {
            val key = deps.environment.value.askedKey ?: return
            viewModelScope.launch { deps.bannerMemory.update { it.dismissKey(key, deps.clock.now()) } }
            return
        }
        if (kind == BannerKind.ClinicUploadBehind) {
            val key = deps.environment.value.behindKey ?: return
            viewModelScope.launch { deps.bannerMemory.update { it.dismissKey(key, deps.clock.now()) } }
            return
        }
        // every app the tip names: another one turning up on a watch shows it again
        if (kind == BannerKind.GarminOff) {
            val keys =
                deps.environment.value.garminOff
                    ?.keys ?: return
            viewModelScope.launch { deps.bannerMemory.update { it.dismissKeys(keys, deps.clock.now()) } }
            return
        }
        // only a feature without a switch is closed, that one alone
        if (kind == BannerKind.FeatureBlocked) {
            val feature = state.value.blockedFeature?.takeUnless { it.canTurnOff } ?: return
            viewModelScope.launch { deps.bannerMemory.update { it.dismissKey(HomeEnvironment.blockedKey(feature), deps.clock.now()) } }
            return
        }
        viewModelScope.launch { deps.bannerMemory.update { it.dismiss(kind, deps.clock.now()) } }
    }

    /** Undo on the "Tip closed" snackbar. */
    fun restore(kind: BannerKind) {
        viewModelScope.launch { deps.bannerMemory.update { it.restore(kind) } }
    }

    fun alert(action: HomeAlertAction) = deps.alert(action)

    fun acknowledge(problem: DataProblem) = deps.acknowledge(problem)

    fun fix(requirement: AlertRequirement) = deps.fix(requirement)

    fun hideQuietWarning(hide: Boolean) = deps.hideQuietWarning(hide)

    fun showCountdown() = deps.showCountdown()

    /** The blocked features' checklist (*Allow* asks through it). */
    val featureChecks: FeatureChecksSource get() = deps.featureChecks

    /** The pump hub's state for the panel's active-insulin shape (its own clock: the panel's `now` reads it). */
    val pump: StateFlow<PumpState> = deps.pump.stateIn(viewModelScope, SharingStarted.Eagerly, PumpState())

    /** *Turn off* on a blocked feature's banner: its own switch goes off; the banner goes with it. */
    fun turnOff(feature: BlockedFeature) = deps.featureChecks.turnOff(feature)

    /**
     * Deletes [treatment] through the treatment log and offers Undo on the snackbar (none when the log refused). The
     * offer lasts as long as the snackbar shows (Android lengthens it for TalkBack and *Time to take action*): only
     * [undoDelete] or [undoShown] ends it, never a timer of its own.
     */
    fun delete(treatment: Treatment) {
        // read before the delete: the upload retracts it from the clinic right after
        val inClinic = uploadMarks.value?.removesOnDelete(treatment) == true
        viewModelScope.launch {
            val deleted = stored(PenNotice(PenNotice.Kind.NotDeleted)) { deps.deleteTreatment(treatment.id) } ?: return@launch
            undoInClinic.value = inClinic
            undo.value = deleted
        }
    }

    /** Brings the just-deleted treatment back as a newer version (the treatment log's undo). */
    fun undoDelete() {
        val treatment = undo.value ?: return
        undo.value = null
        bringBack(treatment)
    }

    /** [previous] back as the newest version; not stored, the snackbar says so and still offers it. */
    private fun bringBack(previous: Treatment) {
        viewModelScope.launch {
            val refused = PenNotice(PenNotice.Kind.NotUndone, noteUndo = previous)
            if (stored(refused) { deps.undoTreatment(previous) } == false) _penNotice.value = refused
        }
    }

    /** What [write] gives; null and [refused] on the snackbar when the phone couldn't store it (#324: never in silence). */
    @Suppress("TooGenericExceptionCaught") // whatever kept it out, it isn't stored
    private suspend fun <T> stored(
        refused: PenNotice,
        write: suspend () -> T,
    ): T? =
        try {
            write()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Survived.report("treatment change", e)
            _penNotice.value = refused
            null
        }

    /** *Retry* on an entry nothing took ([TreatmentDelivery.Failed]): it is sent again now. */
    fun retry(treatment: Treatment) {
        viewModelScope.launch { deps.retryTreatment(treatment.id) }
    }

    /** The snackbar went away without Undo (timed out or dismissed): the offer ends. */
    fun undoShown() {
        undo.value = null
    }

    private val _penSheet = MutableStateFlow<PenSheet?>(null)

    /** The pen entry sheet a pen row opened (null = closed). */
    val penSheet: StateFlow<PenSheet?> = _penSheet

    private val _penNotice = MutableStateFlow<PenNotice?>(null)

    /** The pen sheet's last result, for the snackbar (null once shown). */
    val penNotice: StateFlow<PenNotice?> = _penNotice

    /** The open pen questions (the card under the glucose card). */
    val penQuestions: StateFlow<List<PenQuestionInfo>> =
        deps.penQuestions.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The newest pen read while reading is On (the hints). */
    val penRead: StateFlow<PenRead?> = deps.penRead.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The question card's answer; a question that changed since says so on the snackbar (nothing was logged). */
    fun answerPen(
        q: PenQuestionInfo,
        a: PenAnswer,
    ) {
        viewModelScope.launch {
            val done = runCatching { deps.answerPen(q, a) }.getOrDefault(false)
            if (!done) _penNotice.value = PenNotice(PenNotice.Kind.ChangedSince)
        }
    }

    /** A pen row was tapped: its sheet opens with the entry as stored now (an entry deleted meanwhile opens nothing). */
    fun openPen(treatment: Treatment) {
        viewModelScope.launch {
            val entry = deps.penEntry(treatment.id) ?: return@launch
            val readOnly = treatment.id in state.value.readOnly
            _penSheet.value = PenSheet(entry, treatment, editable = !readOnly && deps.pensEditable(), deletable = !readOnly)
        }
    }

    fun closePen() {
        _penSheet.value = null
    }

    /** *Save*: each dose priming or injected (every dose priming removes the entry); *Undo* follows on the snackbar. */
    fun correctPen(primed: List<Boolean>) {
        val sheet = _penSheet.value?.takeIf { it.editable } ?: return
        _penSheet.value = null
        viewModelScope.launch {
            val was = deps.correctPen(sheet.entry, primed)
            _penNotice.value =
                when {
                    was == null -> PenNotice(PenNotice.Kind.ChangedSince)
                    primed.all { it } -> PenNotice(PenNotice.Kind.Removed, was)
                    else -> PenNotice(PenNotice.Kind.Changed, was)
                }
        }
    }

    /** The snackbar's *Undo* after a correction: the entry back as it was, while nothing changed it since. */
    fun undoPen(was: PenEntryInfo) {
        viewModelScope.launch { if (!deps.restorePen(was)) _penNotice.value = PenNotice(PenNotice.Kind.UndoFailed) }
    }

    /** The sheet's *Save* with a changed note: the entry's note through the log (*Entry changed*, with *Undo*). */
    fun notePen(note: String) {
        val sheet = _penSheet.value?.takeIf { it.editable } ?: return
        viewModelScope.launch {
            stored(PenNotice(PenNotice.Kind.NotSaved)) {
                val was = deps.editNote(sheet.treatment.id, note)
                _penNotice.value =
                    if (was == null) PenNotice(PenNotice.Kind.ChangedSince) else PenNotice(PenNotice.Kind.NoteChanged, noteUndo = was)
            }
        }
    }

    /** The snackbar's *Undo* after a note change: the version before it comes back. */
    fun undoNote(was: Treatment) {
        bringBack(was)
    }

    /** *Delete* on the sheet: home's own delete (its snackbar offers *Undo*). */
    fun deletePen() {
        val sheet = _penSheet.value?.takeIf { it.deletable } ?: return
        _penSheet.value = null
        delete(sheet.treatment)
    }

    fun penNoticeShown(notice: PenNotice) {
        _penNotice.compareAndSet(notice, null)
    }

    private data class Live(
        val glucose: GlucoseState,
        val history: List<Reading>,
        val older: List<GlucosePoint>,
    )

    private data class Recent(
        val treatments: List<Treatment>,
        val readOnly: Set<String>,
        val fromPen: Set<String>,
        val delivery: Map<String, TreatmentDelivery>,
        val fromSite: Set<String>,
        val fromPump: Set<String>,
    )

    private data class Extras(
        val memory: BannerMemory,
        val treatments: Recent,
        val undo: Triple<Treatment?, Boolean, PumpState>,
        val problems: List<DataProblem>,
        val config: GraphConfig,
    )

    private val Treatment.isInsulin get() = kind == TreatmentKind.RapidInsulin || kind == TreatmentKind.LongInsulin

    companion object {
        private val TREATMENTS_WINDOW: Duration = Duration.ofHours(24)

        /** How far back the chart scrolls (the stored history's 31 days). */
        private val CHART_WINDOW: Duration = Duration.ofDays(31)

        /** The Treatments page (#207): the chart's 31 days, the entries and readings home already holds. */
        val HISTORY_WINDOW: Duration = CHART_WINDOW

        /** Entries logged a little ahead (a dose about to be taken) still show. */
        private val FUTURE_SLACK: Duration = Duration.ofHours(1)
        private const val MINUTE_MS = 60_000L

        /** Home says a LibreView maintenance window from this long before it begins (status.json `warnHome_s`). */
        private val MAINTENANCE_AHEAD: Duration = Duration.ofHours(12)

        fun factory(
            deps: HomeDeps,
            listWindow: Duration = TREATMENTS_WINDOW,
        ) = viewModelFactory { initializer { HomeViewModel(deps, listWindow) } }
    }
}
