// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.data.history.FillMemory
import app.mauri.sukrara.core.data.history.FillPlan
import app.mauri.sukrara.core.data.history.FillStatus
import app.mauri.sukrara.core.data.history.HistoryFill
import app.mauri.sukrara.core.model.CallOutcome
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpSourcing
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.ImportEntry
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.model.wake.SleepPoll
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.integrations.nightscout.NightscoutUploader
import app.mauri.sukrara.integrations.nightscout.NsApi
import app.mauri.sukrara.integrations.nightscout.NsAuth
import app.mauri.sukrara.integrations.nightscout.NsClient
import app.mauri.sukrara.integrations.nightscout.NsConfig
import app.mauri.sukrara.integrations.nightscout.NsDocs
import app.mauri.sukrara.integrations.nightscout.Outcome
import app.mauri.sukrara.integrations.nightscout.site.NsTreatmentSync.text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant

/** The source's site and its treatments switch (schema `source.nightscoutUrl`, `source.nightscoutTreatments`). */
data class NsSourceSettings(
    val url: String = "",
    val treatments: Boolean = true,
)

/** Where the source's settings live (the app's `source.json`, next to whose glucose and where from). */
interface NsSourceConfig {
    val data: Flow<NsSourceSettings>

    suspend fun set(settings: NsSourceSettings)
}

/** Whether this phone has a network now, and the moments one comes back (the source asks again then). */
interface NetworkState {
    fun online(): Boolean

    val back: Flow<Unit>

    companion object {
        /** Always online, no news (tests, previews). */
        val Always =
            object : NetworkState {
                override fun online() = true

                override val back: Flow<Unit> = kotlinx.coroutines.flow.emptyFlow()
            }
    }
}

/**
 * The person's site answers at [to] now ([NightscoutSource.moves]): kept until the pump's rows of the addresses before
 * ([from]; empty = nobody said whose the site is, so none follow) are under it too (#324).
 */
@Serializable
data class SiteMove(
    val from: List<String>,
    val to: String,
)

/** What the source remembers (typed state file `nightscout-source`): this install's name there and the treatment ledger. */
@Serializable
data class NsSourceState(
    /** The site the ledger is about (its root); another site starts a new one. */
    val site: String = "",
    /** This install's name on the site (`Sukrara-<6 hex>`): its treatments go up with it. */
    val device: String = "",
    val ledger: NsSyncLedger = NsSyncLedger(),
    /** The site refused a treatment write: the token can only read, Sukrara's treatments stay on the phone. */
    val readOnly: Boolean = false,
    /**
     * The automatic fill's memory (#299): the site it is about, settled days, the person's *Stop*, its back-off, and how
     * far the read-back of everything (the first one, or the person's *Bring back your history*) has got.
     */
    val fill: FillMemory = FillMemory(),
    /** The sensor the site last said started (its *Sensor Start* / *Sensor Change*); empty = none known. */
    val sensorId: String = "",
    val sensorStartS: Long = 0,
    /** When the sensor events were last asked for (epoch s). */
    val sensorCheckedS: Long = 0,
    /** The person's site moved here ([NightscoutSource.moves]): its first read deletes nothing on this phone. */
    val moved: Boolean = false,
    /** A move not finished yet, null = none. */
    val move: SiteMove? = null,
    /** Entries of the address before that the site doesn't have: they stay here, neither sent nor deleted. */
    val kept: Set<String> = emptySet(),
) {
    val sensorLife: NsSensor? get() =
        if (sensorId.isNotEmpty() &&
            sensorStartS > 0
        ) {
            NsSensor(sensorId, Instant.ofEpochSecond(sensorStartS))
        } else {
            null
        }

    /** Logged on this phone, not taken from a site. */
    fun isOwn(id: String): Boolean = id !in ledger.pulled && id !in kept

    /**
     * This phone's entries the site should have as they are and [site] doesn't show: deleted there, or given a time outside the
     * read. The source asks for each by its identifier, so that only a deleted one is deleted here.
     */
    fun unseen(
        site: List<JsonObject>,
        log: Collection<Treatment>,
        day: ClosedRange<Instant>,
    ): List<String> {
        val there = site.mapNotNullTo(HashSet()) { it.text("identifier") }
        return log
            .filter { t ->
                t.at in day && !t.deleted && t.id !in there && isOwn(t.id) &&
                    (ledger.pushed[t.id] ?: Long.MIN_VALUE) >= t.modifiedAt.toEpochMilli()
            }.map { it.id }
            .sorted()
    }
}

/** How treatments go with the site now. */
enum class NsTreatments { Off, BothWays, ReadOnly }

/** What Settings › Source, setup's Connect step and home show of the source. */
data class NsSourceView(
    val root: String = "",
    val host: String = "",
    /** A site and a saved token or secret. */
    val configured: Boolean = false,
    /** The saved token or secret exists but can't be read: enter it again. */
    val credentialUnreadable: Boolean = false,
    val health: OnlineHealth = OnlineHealth.Connecting,
    /** The newest reading the site had (null = none yet). */
    val newest: Instant? = null,
    val treatments: NsTreatments = NsTreatments.BothWays,
    /** A history read-back is running (the person's or the automatic fill's): the oldest reading it got back to so far. */
    val pulling: Instant? = null,
    /** The automatic fill (#299): what *Bring back your history* says, and whether home's tip may show. */
    val fill: FillStatus = FillStatus.None,
    /** The site's sensor's warm-up end (its *Sensor Start*), said while [health] is [OnlineHealth.WarmingUp]. */
    val readyAt: Instant? = null,
)

/** The answer of *Connect*. */
sealed interface NsConnectResult {
    /** Saved; [newest] = the site's newest reading (null: it has none yet). */
    data class Connected(val newest: Instant?) : NsConnectResult

    data object BadAddress : NsConnectResult

    data object NeedsHttps : NsConnectResult

    data object Refused : NsConnectResult

    data object NotNightscout : NsConnectResult

    data object Unreachable : NsConnectResult

    data object Offline : NsConnectResult
}

/**
 * Glucose and treatments from a Nightscout site (docs/44 step 1, contracts/sources/nightscout): the site's entries as
 * readings (`nightscout`), backfilled 24 h at the first call and after a gap, then asked again right after the next
 * reading should be there ([NsPoll]); treatments both ways ([NsTreatmentSync]) while the switch is on. Its health
 * ([OnlineHealth]) is what the person sees; the hub gets it as [SourceStatus]. Runs only while the hub collects
 * [readings]. The token or API secret lives only in the secure store (`source.nightscoutSecret`); https only, redirects
 * never followed ([NsClient]).
 */
class NightscoutSource(
    private val config: NsSourceConfig,
    private val account: NightscoutAccount,
    private val store: StateStore<NsSourceState>,
    private val treatments: TreatmentsRepository,
    /** This install's upload device on a site (the Nightscout upload's), never read back as glucose. */
    private val uploadDevice: suspend () -> String?,
    private val network: NetworkState,
    private val http: OkHttpClient,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    /** The person's side of the sensor's life: the wear length, the manual start, whose glucose ([NsSensorLife.effective]). */
    private val life: Flow<LifeSettings> = flowOf(LifeSettings()),
    private val log: (String) -> Unit = {},
    /** Your glucose (the site is yours): only then do missing days come back by themselves (#299). */
    private val own: Flow<Boolean> = flowOf(false),
    /** The 5-minute stretches stored per epoch hour of [from, to), any source (THE import path's measure). */
    private val slots: suspend (Instant, Instant) -> Map<Long, Int> = { _, _ -> emptyMap() },
    /** Between two pages of a read-back ([PAGE_PAUSE]; tests: none). */
    private val pagePause: Duration = PAGE_PAUSE,
    /** Wakes a sleeping phone for the next call ([SleepPoll] says when). */
    wakes: Wakes = Wakes.none { clock.now().toEpochMilli() },
    /** The highest low alert's limit now (mg/dL), null = none is on: near it a sleeping phone asks more often. */
    private val lowLimit: () -> Int? = { null },
    /** What is stored of a pump source id goes on under another; false = not now (a full phone), asked again. */
    private val movePump: suspend (from: String, to: String) -> Boolean = { _, _ -> true },
) : ReadingSource,
    PumpSourcing {
    private val statusFlow = MutableStateFlow<SourceStatus>(SourceStatus.NotStarted)
    override val status: StateFlow<SourceStatus> = statusFlow.asStateFlow()

    /**
     * The sensor's life from the site's newest *Sensor Start* / *Sensor Change* ([NsSensorLife], the default warm-up and
     * wear): warming, active or ended, as the sensor reminders, the card and the no-data rule read it; none on the
     * site = an active sensor whose end isn't known.
     */
    private val sensorFlow = MutableStateFlow<SensorState>(SensorState.Active(endsAt = null))
    override val sensor: StateFlow<SensorState> = sensorFlow.asStateFlow()

    /**
     * The sensor's life (Sensor end in calendar, followers' sensor life, Settings › Sensor): the site's *Sensor Start* or
     * the manual start, with the wear length ([NsSensorLife.effective]); null = none known.
     */
    val sensorLife: Flow<NsSensor?> =
        combine(store.data, life) { st, lf -> effective(st.sensorLife, lf, clock.now()) }.distinctUntilChanged()

    /** The sensor the site itself last said (its *Sensor Start*), null = none. */
    @Volatile private var knownSensor: NsSensor? = null

    @Volatile private var lifeNow = LifeSettings()

    private fun effective(
        said: NsSensor?,
        lf: LifeSettings = lifeNow,
        now: Instant = clock.now(),
    ) = NsSensorLife.effective(SourceKind.Nightscout, said, lf, now)

    /**
     * The site's pump (docs/54 I1, [NsPump]): the source found from its `devicestatus` and treatments, null = none. Its
     * description changes with the uploader told apart; the updates replay the newest to a hub that attaches late, each
     * with its site's pump id: another site's last one is never given as this one's.
     */
    private val pumpInfo = MutableStateFlow<PumpSourceInfo?>(null)
    private val pumpUpdates = MutableSharedFlow<Pair<String, PumpUpdate>>(replay = 1, extraBufferCapacity = 8)

    override val pumps: Flow<PumpSource?> =
        pumpInfo.map { info ->
            info?.let {
                object : PumpSource {
                    override val info = it
                    override val updates: Flow<PumpUpdate> = pumpUpdates.filter { (id, _) -> id == it.id }.map { (_, u) -> u }
                }
            }
        }

    /** What the pump read remembers between calls (in memory: the hub keeps the history). */
    private class PumpMemory(
        val root: String,
        /** The newest `devicestatus` per device. */
        val statuses: MutableMap<String, JsonObject> = HashMap(),
        /** The newest `devicestatus` time read (epoch s), 0 = none yet. */
        var statusSince: Long = 0,
        var profile: JsonObject? = null,
        /** Each part's and long mode's newest treatment (the window doesn't reach a set changed days ago). */
        var newest: List<JsonObject> = emptyList(),
        /** When the profile and the newest events were last asked for (epoch s). */
        var checkedS: Long = 0,
    )

    @Volatile private var pumpMemory: PumpMemory? = null

    private val live = MutableStateFlow(Live())

    private data class Live(
        val outcome: CallOutcome? = null,
        val online: Boolean = true,
        val newest: Instant? = null,
        val running: Boolean = false,
        /** A history read-back is running: from when. */
        val pulling: Instant? = null,
    )

    /** *Stop* on a running read-back: it ends after the page it is on. */
    @Volatile private var stopAsked = false

    private val historyReadFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** A history read-back ended having brought readings (stored by now): home reads its older days again. */
    val historyRead: Flow<Unit> = historyReadFlow

    private val timer = wakes.timer()

    /** The site the last call read (another one starts from nothing). */
    @Volatile private var lastRoot: String? = null

    /** What the pages show: the settings, the saved credential, the last call and the treatments' state. */
    val view: Flow<NsSourceView> =
        combine(config.data, combine(store.data, life, own, ::Triple), live, account.saved, ticker()) { s, (st, lf, yours), l, saved, now ->
            val site = NightscoutSite.parse(s.url)
            val sensor = effective(st.sensorLife, lf, now)
            val configured = s.url.isNotEmpty() && saved != NightscoutAccount.Saved.None
            NsSourceView(
                root = site.root,
                host = site.host,
                configured = configured,
                credentialUnreadable = saved == NightscoutAccount.Saved.Unreadable,
                health = health(l, now, sensor),
                newest = l.newest,
                readyAt = sensor?.warmupEnd,
                treatments =
                    when {
                        !s.treatments -> NsTreatments.Off
                        st.readOnly -> NsTreatments.ReadOnly
                        else -> NsTreatments.BothWays
                    },
                pulling = l.pulling,
                fill = FillStatus.of(yours && configured && saved != NightscoutAccount.Saved.Unreadable, l.pulling != null, st.fill),
            )
        }.distinctUntilChanged()

    /** Ask the site now (a treatment logged, a token saved, *Try again*). */
    fun kick() = timer.kick()

    /**
     * *Bring back your history* (the person's ask: the row, home's tip): the next call reads back everything the site has
     * (#302), a page at a time ([PAGE_PAUSE] between pages), or goes on where a stopped one got to ([HistoryFill.ask]);
     * a stop of theirs is lifted and the back-off forgotten, so missing days come back by themselves again after it.
     */
    suspend fun pullHistory() {
        val now = clock.now()
        store.update { it.copy(fill = HistoryFill.ask(HistoryFill.memoryFor(it.fill, it.site), now)) }
        kick()
    }

    /** *Stop* on a running read-back: it ends after its current page and sticks ([FillMemory.off]). */
    fun stopPull() {
        stopAsked = true
    }

    override fun onBluetoothOn() = Unit

    override fun onBluetoothOff() = Unit

    /** Each page with the site it is of: one the hub takes after the site changed isn't the next one's. */
    override val readings: Flow<List<Reading>> =
        channelFlow<Pair<String, List<Reading>>> {
            live.value = Live(running = true, online = network.online())
            knownSensor = store.data.first().sensorLife
            lifeNow = life.first()
            statusFlow.value = SourceStatus.Connecting
            // a wear length or a start set on the Sensor page applies at once
            launch {
                life.collect {
                    lifeNow = it
                    publish()
                }
            }
            launch { network.back.collect { kick() } }
            // a treatment logged here goes up within seconds, not at the next reading
            launch { treatments.since(clock.now().minus(SYNC_WINDOW)).drop(1).collect { kick() } }
            launch { config.data.drop(1).collect { kick() } }
            try {
                timer.running { run(this@channelFlow) }
            } finally {
                live.value = live.value.copy(running = false)
                statusFlow.value = SourceStatus.NotStarted
                pumpInfo.value = null
            }
        }.filter { (root, _) -> reads(root) }.map { (_, page) -> page }

    private suspend fun run(out: ProducerScope<Pair<String, List<Reading>>>) {
        var failures = 0
        var previous: Instant? = null
        var retryAfter: Long? = null
        var refused = false
        val startedS = clock.now().epochSecond
        val asleep = SiteSleep()
        while (true) {
            val outcome =
                try {
                    withContext(io) { cycle(out) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("nightscout source: ${e.javaClass.simpleName}")
                    Cycle(CallOutcome.Server)
                }
            val l = live.value
            if (outcome.outcome == CallOutcome.Ok) {
                failures = 0
                previous = outcome.previous ?: previous
            } else {
                failures++
            }
            retryAfter = outcome.retryAfterS
            refused = outcome.outcome == CallOutcome.Refused
            live.value = l.copy(outcome = outcome.outcome ?: l.outcome, online = network.online(), newest = outcome.newest ?: l.newest)
            publish()
            val now = clock.now().epochSecond
            val wait =
                if (outcome.outcome == null) {
                    NsPoll.REFUSED_S // not set up: until the settings or the token change (a kick)
                } else {
                    NsPoll.waitS(now, live.value.newest?.epochSecond, previous?.epochSecond, failures, retryAfter, refused)
                }
            val newest = live.value.newest?.epochSecond
            val asleepS =
                asleep.waitS(
                    wait,
                    now,
                    newest,
                    previous?.epochSecond,
                    startedS,
                    failures,
                    low = SleepPoll.near(outcome.latest, lowLimit()),
                )
            // the health moves on by itself between calls (live → late → no new readings): published on the way
            timer.await(wait, asleepS) { publish() }
        }
    }

    private fun publish() {
        val l = live.value.copy(online = network.online())
        live.value = l
        val sensor = effective(knownSensor)
        sensorFlow.value = sensor?.said(l.newest, clock.now()) ?: SensorState.Active(endsAt = null)
        val h = health(l, clock.now(), sensor)
        val since = l.newest ?: clock.now()
        statusFlow.value =
            when {
                // warming up: the newest reading is the old sensor's, so not live (and no problem: the card says it)
                h == OnlineHealth.Connecting || h == OnlineHealth.WarmingUp -> SourceStatus.Connecting

                h.fine && l.newest != null -> SourceStatus.Live(l.newest)

                h.fine -> SourceStatus.Connecting

                else -> SourceStatus.Interrupted(since, h.problem)
            }
    }

    /** The health at [now], the site's sensor ([life]) warming up or not (contracts/sources/health.json). */
    private fun health(
        l: Live,
        now: Instant,
        life: NsSensor?,
    ): OnlineHealth =
        OnlineHealth.of(
            l.outcome,
            l.online,
            l.newest?.let { Duration.between(it, now).coerceAtLeast(Duration.ZERO) },
            warmingUp = life?.state(l.newest, now) is SensorState.WarmingUp,
        )

    private class Cycle(
        /** null = not set up (no site or no credential). */
        val outcome: CallOutcome?,
        val newest: Instant? = null,
        val previous: Instant? = null,
        val retryAfterS: Long? = null,
        /** The newest readings in the answer. */
        val latest: List<Reading> = emptyList(),
    )

    /** Held while a round stores the site's treatments, one by one ([syncTreatments]), and while the person is left. */
    private val storing = Mutex()

    /** [root] is still the site to read: the site changed while a call was under way otherwise. */
    private suspend fun reads(root: String): Boolean = NightscoutSite.parse(config.data.first().url).root == root

    /**
     * The person's history is deleted: what this phone remembers of the site (how far back it was read, what was sent, its
     * sensor) goes with it, so the same site read again brings everything back.
     */
    suspend fun leavePerson() {
        // the treatments being stored first: the delete after this takes them too, and no more are
        storing.withLock { store.update { NsSourceState(device = it.device) } }
        knownSensor = null
        pumpMemory = null
        pumpInfo.value = null
        lastRoot = null
    }

    /**
     * The person's site at [from] answers at [to] from the next change of the address on: what came from it stays the site's,
     * what was logged here goes up to it again (by its identifier: no copies), and everything it has is read back once. The
     * [pump]'s rows follow when the person said it is the same person's. One write, before the address changes: cut short
     * between the two, the site before is still read, and nothing is lost or left behind.
     */
    suspend fun moves(
        from: String,
        to: String,
        pump: Boolean,
    ) {
        store.update { st ->
            // moved again before the pump's rows had followed: they follow to the newest address
            val before =
                st.move
                    ?.takeIf { it.to == from }
                    ?.from
                    .orEmpty()
            st.copy(move = SiteMove(if (pump) (before + from).distinct() - to else emptyList(), to))
        }
    }

    /** The site connected next is another person's: whatever was said of it before, nothing goes on there. */
    suspend fun movesNowhere() = store.update { it.copy(move = null) }

    /**
     * The pump's rows follow the site that moved here ([SiteMove]). Tried at every read until they have: a full phone, or
     * the app ending on the way, never leaves them behind under an address nobody reads. It never fails the read.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun carryPump(st: NsSourceState) {
        val move = st.move?.takeIf { it.to == st.site } ?: return
        try {
            if (move.from.all { movePump(NsPump.sourceId(it), NsPump.sourceId(move.to)) }) {
                store.update { if (it.move == move) it.copy(move = null) else it }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("nightscout source: pump rows not moved: ${e.javaClass.simpleName}")
        }
    }

    /**
     * [syncTreatments], never failing the call: a phone that can't store them (full, #323)
     * gets them at a later one, while the glucose and the pump go on at their pace.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun storeTreatments(
        client: NsClient,
        st: NsSourceState,
        now: Instant,
        site: List<JsonObject>,
    ) {
        try {
            syncTreatments(client, st, now, site)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("nightscout source: treatments not stored: ${e.javaClass.simpleName}")
        }
    }

    /** One call: the new entries (a backfill when due), then the treatments. */
    private suspend fun cycle(out: ProducerScope<Pair<String, List<Reading>>>): Cycle {
        val s = config.data.first()
        val site = NightscoutSite.parse(s.url)
        if (s.url.isEmpty() || site.problem != null) return Cycle(null)
        val auth =
            try {
                account.auth(site.root)
            } catch (e: SecretUnreadableException) {
                null
            } ?: return Cycle(CallOutcome.Refused)
        val st = state(site.root)
        if (site.root != lastRoot) {
            // another site: what the last one had says nothing about this one
            lastRoot = site.root
            live.value = live.value.copy(newest = null)
            knownSensor = store.data.first().sensorLife
        }
        carryPump(st)
        val client = NsClient(NsConfig(site.site, auth, NsApi.V1, st.device), http) { clock.now().toEpochMilli() }
        val now = clock.now()
        val known = live.value.newest
        val from = (known?.minus(OVERLAP) ?: now.minus(BACKFILL)).coerceAtLeast(now.minus(BACKFILL))
        val ownDevice = uploadDevice()
        val read = readRange(client, site.root, from, null, ownDevice, out)
        if (read.outcome != CallOutcome.Ok) return Cycle(read.outcome, retryAfterS = read.retryAfterS)
        // the history read-back after the live read: glucose never waits on it, and it never fails the call
        bringBack(client, site.root, ownDevice, out, now)
        checkSensor(client, now)
        val window = if (s.treatments || pumpDue(site.root, now)) readWindow(client, now) else null
        if (!reads(site.root)) return Cycle(null)
        if (s.treatments && window != null) storeTreatments(client, st, now, window)
        readPump(client, site.root, now, window)
        return Cycle(CallOutcome.Ok, read.newest ?: known, read.previous, latest = read.latest)
    }

    /** What reading a range did: its outcome, the newest two readings (newest first pages), whether *Stop* ended it. */
    private data class RangeRead(
        val outcome: CallOutcome,
        val retryAfterS: Long? = null,
        val latest: List<Reading> = emptyList(),
        val stopped: Boolean = false,
        /** Another site is read now: what this one answered was dropped. */
        val gone: Boolean = false,
        /** Readings handed on. */
        val read: Int = 0,
    ) {
        val newest: Instant? get() = latest.lastOrNull()?.t
        val previous: Instant? get() = latest.getOrNull(latest.size - 2)?.t
    }

    /**
     * The site's entries in [from, [until]) (null: up to now), newest first, a page at a time, each page to [out]. A
     * read-back ([stoppable]) waits [PAGE_PAUSE] between pages (years of a site are hundreds of them) and says how far
     * back it got ([reached]).
     */
    private suspend fun readRange(
        client: NsClient,
        root: String,
        from: Instant,
        until: Instant?,
        ownDevice: String?,
        out: ProducerScope<Pair<String, List<Reading>>>,
        stoppable: Boolean = false,
        reached: suspend (Instant) -> Unit = {},
    ): RangeRead {
        var latest = emptyList<Reading>()
        var upper: Long? = until?.toEpochMilli()
        var read = 0
        var pages = 0
        while (true) {
            // the source switched off, the app ending: a read-back of years ends at the page it is on
            currentCoroutineContext().ensureActive()
            if (stoppable && stopAsked) return RangeRead(CallOutcome.Ok, stopped = true, read = read)
            if (stoppable && pages++ > 0) {
                kotlinx.coroutines.delay(pagePause.toMillis())
                if (stopAsked) return RangeRead(CallOutcome.Ok, stopped = true, read = read)
            }
            val path =
                buildString {
                    append("/api/v1/entries/sgv.json?count=$PAGE&find[date][\$gte]=${from.toEpochMilli()}")
                    upper?.let { append("&find[date][\$lt]=$it") }
                }
            val r = client.read(path)
            val o = outcomeOf(r.code)
            if (o != CallOutcome.Ok) return RangeRead(o, r.retryAfterS, read = read)
            val page =
                try {
                    NsEntries.parse(r.body, ownDevice)
                } catch (e: Exception) {
                    return RangeRead(CallOutcome.Server, read = read)
                }
            val raw = runCatching { Json.parseToJsonElement(r.body) as JsonArray }.getOrNull()
            // another site meanwhile: this one's readings may be another person's
            if (!reads(root)) return RangeRead(CallOutcome.Ok, gone = true, read = read)
            if (page.isNotEmpty()) {
                out.send(root to page)
                read += page.size
                if (latest.isEmpty()) latest = page.takeLast(LATEST)
            }
            if ((raw?.size ?: 0) < PAGE) break
            // a full page of this install's own uploads (left out) still leads further back
            val oldest =
                page.firstOrNull()?.t
                    ?: raw
                        ?.mapNotNull { ((it as? JsonObject)?.get("date") as? JsonPrimitive)?.longOrNull }
                        ?.minOrNull()
                        ?.let(Instant::ofEpochMilli)
                    ?: break
            if (upper != null && oldest.toEpochMilli() >= upper) break // no step back: never a loop
            upper = oldest.toEpochMilli()
            reached(oldest)
        }
        return RangeRead(CallOutcome.Ok, latest = latest, read = read)
    }

    /**
     * The history read-back (#299, [HistoryFill.plan]): everything the site has, once (your own site at its first
     * connection, or the person's *Bring back your history* on any site, #302), going on where it got to after the app
     * ended, a failure or a stop ([FillMemory.wholeTo], kept a page behind what was handed on); then, for your own site,
     * the missing days of the last [PERIOD] (due, older than the live window, never a settled day; never older ones by
     * itself). Only the days of the last [PERIOD] settle when it ends; *Stop* sticks; a failure counts for the back-off
     * and leaves the live read alone.
     */
    private suspend fun bringBack(
        client: NsClient,
        root: String,
        ownDevice: String?,
        out: ProducerScope<Pair<String, List<Reading>>>,
        now: Instant,
    ) {
        val st = store.data.first()
        val memory = HistoryFill.memoryFor(st.fill, st.site)
        if (memory != st.fill) store.update { it.copy(fill = memory) }
        val zone = clock.zone
        val liveFrom = now - BACKFILL
        val plan = HistoryFill.plan(memory, own.first(), now)
        val range: Pair<Instant, Instant> =
            when (plan) {
                FillPlan.None -> {
                    return
                }

                is FillPlan.Whole -> {
                    val until = minOf(plan.until, liveFrom)
                    store.update { it.copy(fill = HistoryFill.reached(it.fill, until).copy(triedAt = now.epochSecond)) }
                    Instant.ofEpochSecond(EVERYTHING_S) to until
                }

                FillPlan.Missing -> {
                    val days = HistoryFill.missing(now, zone, slots(now - PERIOD - Duration.ofDays(1), now), memory.settled, PERIOD_DAYS)
                    if (days.isEmpty()) return
                    store.update { it.copy(fill = it.fill.copy(triedAt = now.epochSecond)) }
                    days.first().atStartOfDay(zone).toInstant() to
                        minOf(
                            days
                                .last()
                                .plusDays(1)
                                .atStartOfDay(zone)
                                .toInstant(),
                            liveFrom,
                        )
                }
            }
        val whole = plan is FillPlan.Whole
        val (from, until) = range
        val span = if (whole) "everything before ${until.atZone(zone).toLocalDate()}" else "${Duration.between(from, until).toHours()} h"
        log("nightscout source: bringing back $span${if (memory.wholeTo > 0 || !whole) "" else " (first)"}")
        stopAsked = false
        live.value = live.value.copy(pulling = until)
        // where the read-back of everything goes on after the app ends: a page behind what was handed on (the hub stores
        // in order, the newest page may still be on its way)
        var behind: Instant? = null
        val r =
            try {
                if (from < until) {
                    readRange(client, root, from, until, ownDevice, out, stoppable = true) { t ->
                        live.value = live.value.copy(pulling = t)
                        if (whole) {
                            behind?.let { b -> store.update { it.copy(fill = HistoryFill.reached(it.fill, b)) } }
                            behind = t
                        }
                    }
                } else {
                    RangeRead(CallOutcome.Ok)
                }
            } finally {
                live.value = live.value.copy(pulling = null)
            }
        if (r.gone) return
        // only the last PERIOD's days settle (a read-back of years never lists them)
        val settleFrom = maxOf(from, now - PERIOD - Duration.ofDays(1))
        val asked =
            generateSequence(settleFrom.atZone(zone).toLocalDate()) { it.plusDays(1) }
                .takeWhile { it <= until.minusSeconds(1).atZone(zone).toLocalDate() }
                .toList()
        val held = slots(settleFrom - Duration.ofHours(1), until + Duration.ofDays(1))
        store.update {
            val f = it.fill
            it.copy(
                fill =
                    when {
                        r.stopped -> {
                            f.copy(off = true)
                        }

                        r.outcome == CallOutcome.Ok -> {
                            val settled = HistoryFill.settle(f, asked, now, zone, held, PERIOD_DAYS).copy(failures = 0)
                            if (whole) HistoryFill.wholeDone(settled) else settled
                        }

                        else -> {
                            f.copy(failures = f.failures + 1, triedAt = now.epochSecond)
                        }
                    },
            )
        }
        if (r.outcome != CallOutcome.Ok) log("nightscout source: bringing back stopped: ${r.outcome}")
        if (r.read > 0) {
            // the hub stores what was handed on in its order: a moment, then home reads its older days again
            kotlinx.coroutines.delay(STORE_SETTLE_MS)
            historyReadFlow.tryEmit(Unit)
        }
    }

    /**
     * The site's newest *Sensor Start* / *Sensor Change* (at the first call, then every [SENSOR_EVERY]), whatever
     * *Treatments both ways* says: the sensor's life comes from it ([NsSensorLife]).
     */
    private suspend fun checkSensor(
        client: NsClient,
        now: Instant,
    ) {
        if (now.epochSecond - store.data.first().sensorCheckedS < SENSOR_EVERY.seconds) return
        val docs = ArrayList<JsonObject>()
        for (event in listOf("Sensor+Start", "Sensor+Change")) {
            val r = client.read("/api/v1/treatments.json?count=1&find[eventType]=$event")
            if (outcomeOf(r.code) != CallOutcome.Ok) return
            runCatching { (Json.parseToJsonElement(r.body) as JsonArray).mapNotNullTo(docs) { it as? JsonObject } }
        }
        val found = NsSensorLife.of(docs, now)
        knownSensor = found ?: knownSensor
        store.update { st ->
            val keep = found ?: st.sensorLife
            st.copy(sensorId = keep?.id.orEmpty(), sensorStartS = keep?.start?.epochSecond ?: 0, sensorCheckedS = now.epochSecond)
        }
    }

    /**
     * The source's state for [root]: a new site (or a first call) gets a fresh ledger and this install's name; the person's
     * own that moved here ([moves]) goes on with its own.
     */
    private suspend fun state(root: String): NsSourceState {
        val st = store.data.first()
        if (st.site == root && st.device.isNotEmpty()) return st
        if (st.move?.to == root) {
            val device = st.device.ifEmpty { uploadDevice() ?: NightscoutUploader.newDevice() }
            store.update {
                it.copy(
                    site = root,
                    device = device,
                    ledger = it.ledger.copy(pushed = emptyMap()),
                    readOnly = false,
                    fill = FillMemory(),
                    sensorCheckedS = 0,
                    moved = true,
                )
            }
            return store.data.first()
        }
        val fresh =
            NsSourceState(
                site = root,
                device = uploadDevice() ?: NightscoutUploader.newDevice(),
                fill = HistoryFill.memoryFor(st.fill, root),
            )
        store.update { fresh }
        return fresh
    }

    /** The site's treatments of the last [SYNC_WINDOW] (at most [TREATMENTS_MAX]); null = the read failed. */
    private fun readWindow(
        client: NsClient,
        now: Instant,
    ): List<JsonObject>? {
        val from = now.minus(SYNC_WINDOW)
        val r = client.read("/api/v1/treatments.json?count=$TREATMENTS_MAX&find[created_at][\$gte]=${enc(NsDocs.isoUtc(from))}")
        if (outcomeOf(r.code) != CallOutcome.Ok) return null
        return runCatching { (Json.parseToJsonElement(r.body) as JsonArray).mapNotNull { it as? JsonObject } }.getOrNull()
    }

    /** Whether the pump read runs this call: a pump known on this site, or the check every [PUMP_CHECK]. */
    private fun pumpDue(
        root: String,
        now: Instant,
    ): Boolean {
        val m = pumpMemory?.takeIf { it.root == root } ?: return true
        return pumpInfo.value != null || now.epochSecond - m.checkedS >= PUMP_CHECK.seconds
    }

    /**
     * The site's pump (docs/54 I1): its `devicestatus` since the last one read (the last [SYNC_WINDOW] at first, at most
     * [STATUS_MAX]), every [PUMP_CHECK] its profile and each part's and long mode's newest treatment, and the treatments'
     * [window], mapped by [NsPump] into one update for the pump hub. Nothing is asked while no pump was found except
     * the check every [PUMP_CHECK]; a failure keeps what the hub has.
     */
    private fun readPump(
        client: NsClient,
        root: String,
        now: Instant,
        window: List<JsonObject>?,
    ) {
        if (!pumpDue(root, now)) return
        val m = pumpMemory?.takeIf { it.root == root } ?: PumpMemory(root).also { pumpMemory = it }
        val t = now.epochSecond
        val since = if (m.statusSince > 0) maxOf(m.statusSince, t - SYNC_WINDOW.seconds) else t - SYNC_WINDOW.seconds
        val count = if (m.statusSince > 0) STATUS_NEXT else STATUS_MAX
        val r =
            client.read(
                "/api/v1/devicestatus.json?count=$count&find[created_at][\$gte]=${enc(NsDocs.isoUtc(Instant.ofEpochSecond(since)))}",
            )
        if (outcomeOf(r.code) != CallOutcome.Ok) return
        val fresh = runCatching { (Json.parseToJsonElement(r.body) as JsonArray).mapNotNull { it as? JsonObject } }.getOrNull() ?: return
        if (t - m.checkedS >= PUMP_CHECK.seconds) {
            m.checkedS = t
            client.read("/api/v1/profile/current").takeIf { outcomeOf(it.code) == CallOutcome.Ok }?.let { p ->
                runCatching { Json.parseToJsonElement(p.body) as? JsonObject }.getOrNull()?.let { m.profile = it }
            }
            val newest = ArrayList<JsonObject>()
            for ((event, n) in PUMP_EVENTS) {
                val e = client.read("/api/v1/treatments.json?count=$n&find[eventType]=${enc(event)}")
                if (outcomeOf(e.code) != CallOutcome.Ok) continue
                runCatching { (Json.parseToJsonElement(e.body) as JsonArray).mapNotNullTo(newest) { it as? JsonObject } }
            }
            m.newest = newest
        }
        // every document of this read (for the active-insulin series), the newest per device kept for the next
        val known = m.statuses.values.toList()
        for (d in fresh) {
            val dt = NsPump.time(d) ?: continue
            val dev = (d["device"] as? JsonPrimitive)?.contentOrNull ?: "?"
            if ((m.statuses[dev]?.let(NsPump::time) ?: Long.MIN_VALUE) <= dt) m.statuses[dev] = d
            m.statusSince = maxOf(m.statusSince, dt)
        }
        // the window read in full (not capped): the update covers what it holds, so what the site deleted goes
        val windowFrom = window?.takeIf { it.size < TREATMENTS_MAX }?.let { now.minus(SYNC_WINDOW).epochSecond }
        val read = NsPump.read(known + fresh, window.orEmpty() + m.newest, m.profile, t, windowFrom)
        if (read == null) {
            pumpInfo.value = null
            return
        }
        val info = read.info.copy(id = NsPump.sourceId(root))
        if (pumpInfo.value != info) {
            log("nightscout source: pump from ${read.uploader.id}")
            pumpInfo.value = info
        }
        pumpUpdates.tryEmit(info.id to read.update)
    }

    /**
     * The site's entries in [fresh] (new here) that this phone has from another way already, by their ids: brought back by
     * Import history, from the pump, or kept from a Sukrara link. One entry each, by THE import path's rule
     * ([HistoryImport.pairs]: one to one, so two equal doses stay two).
     */
    private suspend fun alreadyHere(
        fresh: List<SyncEntry>,
        from: Instant,
        to: Instant,
    ): Set<String> {
        if (fresh.isEmpty()) return emptySet()
        val reach = Duration.ofSeconds(HistoryImport.SAME_TREATMENT_S + 1)
        val others = treatments.records(from - reach, to + reach).filter { it.imported || it.fromPump || it.fromLink }
        if (others.isEmpty()) return emptySet()
        val entries =
            fresh.map { e ->
                ImportEntry(
                    TreatmentRecord(Treatment(e.id, e.kind, e.amount, e.at, e.note, modifiedAt = e.at, origin = TreatmentOrigin.Phone)),
                )
            }
        return HistoryImport.pairs(others, entries).keys.mapTo(HashSet()) { it.treatment.id }
    }

    private suspend fun syncTreatments(
        client: NsClient,
        st: NsSourceState,
        now: Instant,
        docs: List<JsonObject>,
    ) {
        val from = now.minus(SYNC_WINDOW)
        val to = now.plus(AHEAD)
        // a full read only: a capped answer could make an entry look deleted there
        if (docs.size >= TREATMENTS_MAX) return
        // imported history never goes up: the site may have it already, and a second copy would count twice
        val local =
            treatments.changedSince(from.minus(LOCAL_SLACK)).filterNot { it.fromLink || it.imported }.map { it.treatment }.filter {
                it.id !in st.kept
            }
        // what the day doesn't show isn't deleted for that: its time may be another day's now. No answer: nothing is known
        val site = docs.toMutableList()
        for (id in st.unseen(docs, local, from..to)) {
            site += client.treatmentsById(id).first ?: return
        }
        val full = NsTreatmentSync.plan(from, to, site, local, st.ledger, st.device)
        // a site that moved without its earlier entries: they aren't deleted there, it never had them
        val kept = if (st.moved) full.delete.toSet() else emptySet()
        val plan = full.copy(delete = full.delete - kept)
        if (st.moved) {
            store.update { it.copy(moved = false, kept = it.kept + kept, ledger = it.ledger.copy(pulled = it.ledger.pulled - kept)) }
        }
        if (plan.empty) return
        var ledger = st.ledger.copy(pulled = st.ledger.pulled - kept)
        var readOnly = st.readOnly
        val stamp = clock.now()
        val own = local.filter { it.id !in st.ledger.pulled }.mapTo(HashSet()) { it.id }
        val here = alreadyHere(plan.upsert.filter { e -> e.id !in own && local.none { it.id == e.id } }, from, to)
        storing.withLock {
            // another site, or nobody's, by now: these may be another person's
            if (!reads(st.site)) return
            for (e in plan.upsert) {
                if (e.id in here) continue
                val pulled = e.id !in own
                val stored =
                    Treatment(e.id, e.kind, e.amount, e.at, e.note, modifiedAt = stamp, deleted = false, origin = TreatmentOrigin.Phone)
                treatments.upsertIfNewer(TreatmentRecord(stored, via = if (pulled) TreatmentRecord.FROM_NIGHTSCOUT else null))
                ledger =
                    if (pulled) {
                        ledger.copy(pulled = ledger.pulled + e.id)
                    } else {
                        ledger.copy(pushed = ledger.pushed + (e.id to stamp.toEpochMilli()))
                    }
            }
            for (id in plan.delete) {
                val rec = treatments.get(id) ?: continue
                treatments.upsertIfNewer(rec.copy(treatment = rec.treatment.copy(deleted = true, modifiedAt = stamp)))
                ledger = ledger.copy(pushed = ledger.pushed - id)
            }
        }
        if (!readOnly) {
            val zone = clock.zone
            for (id in plan.push) {
                val t = local.firstOrNull { it.id == id } ?: continue
                when (val o = client.upsertTreatment(NsDocs.treatment(t, st.device, zone))) {
                    is Outcome.Ok -> ledger = ledger.copy(pushed = ledger.pushed + (id to t.modifiedAt.toEpochMilli()))
                    is Outcome.AuthFailed -> readOnly = true
                    else -> log("nightscout source: treatment not sent (${o.javaClass.simpleName})")
                }
                if (readOnly) break
            }
            for (id in plan.remove) {
                if (readOnly) break
                when (client.deleteTreatment(id)) {
                    is Outcome.Ok -> ledger = ledger.copy(pushed = ledger.pushed - id)
                    is Outcome.AuthFailed -> readOnly = true
                    else -> Unit
                }
            }
        }
        // the ledger keeps what can still be in a window read
        val keep = treatments.changedSince(now.minus(LEDGER_KEEP)).mapTo(HashSet()) { it.treatment.id }
        ledger = NsSyncLedger(ledger.pulled.filterTo(HashSet()) { it in keep }, ledger.pushed.filterKeys { it in keep })
        store.update { if (it.site == st.site) it.copy(ledger = ledger, readOnly = readOnly) else it }
    }

    /** Settings › Source's *Treatments both ways* turned back on, or a new token: writes are tried again. */
    suspend fun retryWrites() {
        store.update { it.copy(readOnly = false) }
        kick()
    }

    private fun ticker(): Flow<Instant> =
        kotlinx.coroutines.flow.flow {
            while (true) {
                emit(clock.now())
                kotlinx.coroutines.delay(TICK_MS)
            }
        }

    companion object {
        /** Read back at the first call and after a gap: the live window. */
        val BACKFILL: Duration = Duration.ofHours(24)

        /** What the automatic fill looks after and settles (the last 90 days); the person's read-back reaches everything. */
        val PERIOD: Duration = HistoryImport.RECENT

        /** The newest readings a call remembers: 15 minutes of a reading a minute. */
        private const val LATEST = 16

        /** Where a read-back of everything starts (epoch s): before the site's first reading. */
        const val EVERYTHING_S = 1L

        /** Between two pages of a read-back (a page is 1000 readings, about 3.5 days): polite to a small site. */
        val PAGE_PAUSE: Duration = Duration.ofSeconds(1)
        private val PERIOD_DAYS = PERIOD.toDays().toInt()

        /** Each call reads a little before the newest reading known (an uploader that fills its own gaps late). */
        private val OVERLAP: Duration = Duration.ofMinutes(30)

        /** The treatments window both ways. */
        val SYNC_WINDOW: Duration = Duration.ofHours(24)
        private val AHEAD: Duration = Duration.ofMinutes(10)
        private val LOCAL_SLACK: Duration = Duration.ofDays(7)
        private val LEDGER_KEEP: Duration = Duration.ofDays(31)

        /** How often the site's sensor events are asked for (a new sensor shows within this). */
        private val SENSOR_EVERY: Duration = Duration.ofMinutes(30)
        private const val PAGE = 1000

        /** After a read-back, before home reads its older days again (the hub stores the pages in order). */
        private const val STORE_SETTLE_MS = 3_000L
        private const val TREATMENTS_MAX = 2000

        /** The pump's first `devicestatus` read (a day of a loop's 5-min uploads, a second device's too) and the next ones. */
        private const val STATUS_MAX = 600
        private const val STATUS_NEXT = 60

        /** How often the profile and the parts' and long modes' newest treatments are asked for (and a pump looked for). */
        private val PUMP_CHECK: Duration = Duration.ofMinutes(30)

        /**
         * The treatments whose newest may lie before the window, with how many to ask for: the parts (a set changed days
         * ago), and the modes that last (AAPS's running mode, overrides, Trio's open-ended ones, a profile switch).
         */
        private val PUMP_EVENTS =
            listOf(
                "Site Change" to 1,
                "Insulin Change" to 1,
                "Pump Battery Change" to 1,
                "OpenAPS Offline" to 10,
                "Temporary Override" to 3,
                "Exercise" to 3,
                "Profile Switch" to 3,
            )
        private const val TICK_MS = 30_000L

        /** A call's answer as the source's health reads it (contracts/sources/health.json `outcome`). */
        fun outcomeOf(code: Int): CallOutcome =
            when {
                code == 0 -> CallOutcome.Network
                code in 200..299 -> CallOutcome.Ok
                code == 401 || code == 403 -> CallOutcome.Refused
                code == 404 -> CallOutcome.NotFound
                code == 429 -> CallOutcome.RateLimited
                else -> CallOutcome.Server
            }

        private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    }
}
