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
import app.mauri.sukrara.integrations.nightscout.site.NsSourceState.Companion.after
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
    /** false = a change of whose glucose isn't finished: the log is another person's still, so treatments wait both ways (#402). */
    private val settled: suspend () -> Boolean = { true },
    /** false = the phone's storage refuses what comes now (full, failing): a page of old history is asked for again later (#404). */
    private val stores: suspend () -> Boolean = { true },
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

    /** *Stop* was tapped on the read-back under way. */
    private val stop = MutableStateFlow(false)

    /**
     * How many readings the next page of a read-back asks for (at most [PAGE]): half as many after one that didn't come (cut short,
     * failed), twice as many after one that did. So one always fits between two live reads in the end, however slow the site, and
     * the read-back gets to its first reading.
     */
    @Volatile private var pageSize = PAGE

    /**
     * A history read-back under way ([begin]): a page at a time in the wait between two live reads ([goOn]), and glucose never waits
     * for one (#404). Its place outlives the app in [FillMemory.wholeTo].
     */
    private class ReadBack(
        val root: String,
        val ownDevice: String?,
        /** Everything the site has, else only missing days. */
        val whole: Boolean,
        val from: Instant,
        val until: Instant,
        /** When it began. */
        val at: Instant,
        /** The last live read's (its sign-in is fresh). */
        var client: NsClient,
    ) {
        /** Everything from here on is stored (epoch ms): the next page is what comes before. */
        var upper = until.toEpochMilli()

        /** Readings stored. */
        var read = 0
    }

    @Volatile private var readBack: ReadBack? = null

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
        stop.value = false
        store.update { it.copy(fill = HistoryFill.ask(HistoryFill.memoryFor(it.fill, it.site), now)) }
        kick()
    }

    /** *Stop* on a running read-back: it ends at once, without the page under way, and sticks ([FillMemory.off]). */
    fun stopPull() {
        stop.value = true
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
            // heard whatever the read-back does now: a page on its way, or none while the site fails
            launch(io) { stop.filter { it }.collect { readBack?.let { b -> beside { end(b, CallOutcome.Ok, stopped = true) } } } }
            try {
                timer.running { run(this@channelFlow) }
            } finally {
                readBack = null
                live.update { it.copy(running = false, pulling = null) }
                statusFlow.value = SourceStatus.NotStarted
                pumpInfo.value = null
            }
            // none waits in between: a live reading is never behind a queue of old pages. An empty one only says that the hub is done
            // with the one before ([page])
        }.buffer(Channel.RENDEZVOUS).filter { (root, page) -> page.isNotEmpty() && reads(root) }.map { (_, page) -> page }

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
            if (outcome.outcome == CallOutcome.Ok) {
                failures = 0
                previous = outcome.previous ?: previous
            } else {
                failures++
            }
            retryAfter = outcome.retryAfterS
            refused = outcome.outcome == CallOutcome.Refused
            live.update {
                it.copy(outcome = outcome.outcome ?: it.outcome, online = network.online(), newest = outcome.newest ?: it.newest)
            }
            // it asks for fewer calls: the history waits as after a page it refused so
            if (outcome.outcome == CallOutcome.RateLimited) readBack?.let { b -> beside { end(b, CallOutcome.RateLimited) } }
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
            coroutineScope {
                // the history comes back in the same wait, never while the site fails; what ends the wait (the read is due, the alarm on
                // a sleeping phone, a kick) cancels the page under way
                val back = launch(io) { if (outcome.outcome == CallOutcome.Ok) beside { goOn(out) } }
                // the health moves on by itself between calls (live → late → no new readings): published on the way
                timer.await(wait, asleepS) { publish() }
                back.cancel()
            }
        }
    }

    private fun publish() {
        val l = live.updateAndGet { it.copy(online = network.online()) }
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
        readBack?.let(::drop)
    }

    /**
     * The person's site at [from] answers at [to] from the next change of the address on: this log goes on there, everything it
     * has is read back once, and its first read settles what is known of each entry ([NsSourceState.arrive]). The [pump]'s
     * rows follow when the person said it is the same person's. One write, before the address changes: cut short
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

    /** One call: the new entries (a backfill when due), then the treatments and the pump; the history comes back after it. */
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
            live.update { it.copy(newest = null) }
            knownSensor = store.data.first().sensorLife
        }
        carryPump(st)
        val client = NsClient(NsConfig(site.site, auth, NsApi.V1, st.device), http) { clock.now().toEpochMilli() }
        val now = clock.now()
        val known = live.value.newest
        val from = (known?.minus(OVERLAP) ?: now.minus(BACKFILL)).coerceAtLeast(now.minus(BACKFILL))
        val ownDevice = uploadDevice()
        val read = readSince(client, site.root, from, ownDevice, out)
        if (read.outcome != CallOutcome.Ok) return Cycle(read.outcome, retryAfterS = read.retryAfterS)
        checkSensor(client, now)
        val window = if (s.treatments || pumpDue(site.root, now)) readWindow(client, now) else null
        if (!reads(site.root)) return Cycle(null)
        if (s.treatments && window != null) storeTreatments(client, st, now, window)
        readPump(client, site.root, now, window)
        beside { begin(client, site.root, ownDevice, now) }
        return Cycle(CallOutcome.Ok, read.newest ?: known, read.previous, latest = read.latest)
    }

    /** What reading the new entries did: its outcome, the newest readings. */
    private class NewRead(
        val outcome: CallOutcome,
        val retryAfterS: Long? = null,
        val latest: List<Reading> = emptyList(),
    ) {
        val newest: Instant? get() = latest.lastOrNull()?.t
        val previous: Instant? get() = latest.getOrNull(latest.size - 2)?.t
    }

    /** The site's entries since [from], newest first, a page at a time, each page to [out]. */
    private suspend fun readSince(
        client: NsClient,
        root: String,
        from: Instant,
        ownDevice: String?,
        out: ProducerScope<Pair<String, List<Reading>>>,
    ): NewRead {
        var latest = emptyList<Reading>()
        var upper: Long? = null
        while (true) {
            currentCoroutineContext().ensureActive()
            val p = readPage(from, upper, PAGE, ownDevice) { client.read(it) }
            if (p.outcome != CallOutcome.Ok) return NewRead(p.outcome, p.retryAfterS)
            // another site meanwhile: this one's readings may be another person's
            if (!reads(root)) return NewRead(CallOutcome.Ok)
            if (p.readings.isNotEmpty()) {
                out.send(root to p.readings)
                if (latest.isEmpty()) latest = p.readings.takeLast(LATEST)
            }
            upper = p.next ?: return NewRead(CallOutcome.Ok, latest = latest)
        }
    }

    /** One page of entries, oldest first. [next]: the page after it reads what is before this (epoch ms), null = no more. */
    private class Page(
        val outcome: CallOutcome,
        val retryAfterS: Long? = null,
        val readings: List<Reading> = emptyList(),
        val next: Long? = null,
    )

    /** The newest [count] of the site's entries in [from, [upper]) (epoch ms, null: up to now), asked with [read]. */
    private suspend fun readPage(
        from: Instant,
        upper: Long?,
        count: Int,
        ownDevice: String?,
        read: suspend (path: String) -> NsClient.Read,
    ): Page {
        val path =
            buildString {
                append("/api/v1/entries/sgv.json?count=$count&find[date][\$gte]=${from.toEpochMilli()}")
                upper?.let { append("&find[date][\$lt]=$it") }
            }
        val r = read(path)
        val o = outcomeOf(r.code)
        if (o != CallOutcome.Ok) return Page(o, r.retryAfterS)
        val raw = runCatching { Json.parseToJsonElement(r.body) as JsonArray }.getOrNull().orEmpty()
        val isFull = raw.size >= count
        val oldestOfAll = raw.mapNotNull { it.dateMs() }.minOrNull()
        val readings =
            try {
                NsEntries.parse(r.body, ownDevice)
            } catch (e: Exception) {
                // not one of them has a number: the site failing, unless it is an older page that leads further back
                if (upper == null || !isFull || oldestOfAll == null) return Page(CallOutcome.Server)
                emptyList()
            }
        // a full page with no glucose left (this install's own uploads, a sensor's error codes) still leads further back
        val oldest = if (isFull) readings.firstOrNull()?.t?.toEpochMilli() ?: oldestOfAll else null
        // no step back: never a loop
        return Page(o, readings = readings, next = oldest?.takeIf { upper == null || it < upper })
    }

    private fun JsonElement.dateMs(): Long? = ((this as? JsonObject)?.get("date") as? JsonPrimitive)?.longOrNull

    /** [part] of the history read-back: it never fails the glucose's call; one that fails here (a full phone) ends it for now. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun beside(part: suspend () -> Unit) {
        try {
            part()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("nightscout source: bringing back: ${e.javaClass.simpleName}")
            readBack?.let(::drop)
        }
    }

    /**
     * After a live read that worked, the history read-back (#299, [HistoryFill.plan]) when none is under way and one is due:
     * everything the site has, once (your own site at its first connection, or the person's *Bring back your history* on any
     * site, #302), going on where it got to after the app ended, a failure or a stop ([FillMemory.wholeTo], kept as each page is
     * stored); then, for your own site, the missing days of the last [PERIOD] (due, older than the live window, never a settled
     * day; never older ones by itself). [goOn] reads it.
     */
    private suspend fun begin(
        client: NsClient,
        root: String,
        ownDevice: String?,
        now: Instant,
    ) {
        readBack?.let {
            if (it.root == root) {
                it.client = client
                return
            }
            drop(it)
        }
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
        stop.value = false
        readBack = ReadBack(root, ownDevice, whole, from, until, now, client)
        live.update { it.copy(pulling = until) }
    }

    /** The read-back's pages, newest first, [pagePause] before each, for as long as the wait between two live reads lasts. */
    private suspend fun goOn(out: ProducerScope<Pair<String, List<Reading>>>) {
        while (readBack != null) {
            delay(pagePause.toMillis())
            if (stop.value) return
            page(readBack ?: return, out)
        }
    }

    /** [b]'s next page. One cut short isn't a failure, and [b]'s place stays before it. */
    private suspend fun page(
        b: ReadBack,
        out: ProducerScope<Pair<String, List<Reading>>>,
    ) {
        if (b.from.toEpochMilli() >= b.upper) return end(b, CallOutcome.Ok)
        val count = pageSize
        pageSize = maxOf(count / 2, 1)
        val p = readPage(b.from, b.upper, count, b.ownDevice) { b.client.readAside(it) }
        // stopped or another site meanwhile, or its person left: these may be another person's
        if (readBack !== b || !reads(b.root)) return drop(b)
        if (p.outcome != CallOutcome.Ok) return end(b, p.outcome)
        pageSize = minOf(count * 2, PAGE)
        if (p.readings.isNotEmpty()) {
            out.send(b.root to p.readings)
            // the hub takes the next once it is done with this one: stored, or refused by the disk (its place stays before it)
            out.send(b.root to emptyList())
            if (!stores()) return end(b, CallOutcome.Server)
            b.read += p.readings.size
        }
        b.upper = p.next ?: return end(b, CallOutcome.Ok)
        val reached = Instant.ofEpochMilli(b.upper)
        live.update { if (readBack === b) it.copy(pulling = reached) else it }
        if (b.whole) remember(b) { HistoryFill.reached(it, reached) }
    }

    /** What is remembered of the read-backs changes with [b]'s, unless the person or the site did meanwhile. */
    private suspend fun remember(
        b: ReadBack,
        change: (FillMemory) -> FillMemory,
    ) = store.update { if (readBack === b && it.site == b.root) it.copy(fill = change(it.fill)) else it }

    /** [b] is over, and nothing more is remembered of it. */
    private fun drop(b: ReadBack) {
        if (readBack !== b) return
        readBack = null
        live.update { it.copy(pulling = null) }
    }

    /**
     * [b] ended: at its last page, [stopped] by the person (it sticks), or with a page that failed or that the disk refused, which
     * counts for the back-off and leaves the live reads alone. Only the days of the last [PERIOD] settle (a read-back of years
     * never lists them).
     */
    private suspend fun end(
        b: ReadBack,
        outcome: CallOutcome,
        stopped: Boolean = false,
    ) {
        when {
            stopped -> {
                remember(b) { it.copy(off = true) }
            }

            outcome == CallOutcome.Ok -> {
                val zone = clock.zone
                val until = b.until
                val settleFrom = maxOf(b.from, b.at - PERIOD - Duration.ofDays(1))
                val asked =
                    generateSequence(settleFrom.atZone(zone).toLocalDate()) { it.plusDays(1) }
                        .takeWhile { it <= until.minusSeconds(1).atZone(zone).toLocalDate() }
                        .toList()
                val held = slots(settleFrom - Duration.ofHours(1), until + Duration.ofDays(1))
                remember(b) {
                    val settled = HistoryFill.settle(it, asked, b.at, zone, held, PERIOD_DAYS).copy(failures = 0)
                    if (b.whole) HistoryFill.wholeDone(settled) else settled
                }
            }

            else -> {
                val at = clock.now().epochSecond
                remember(b) { it.copy(failures = it.failures + 1, triedAt = at) }
                log("nightscout source: bringing back stopped: $outcome")
            }
        }
        drop(b)
        if (b.read > 0) historyReadFlow.tryEmit(Unit)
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

    /**
     * The log as the site's treatments are compared with it: the last month's, and the last entries whatever the clock says or said
     * when they were stored. What is remembered of an entry goes when it is no longer among these. Imported history and a left
     * link's never go up.
     */
    private suspend fun entries(now: Instant): Map<String, TreatmentRecord> =
        treatments
            .recent(now.minus(LEDGER_KEEP), newest = NEWEST_ENTRIES)
            .filterNot { it.fromLink || it.imported }
            .associateBy { it.treatment.id }

    /** What a round leaves to do on the site. */
    private class Sending(
        val push: List<Treatment>,
        val remove: List<String>,
        /** Deleted on the site, and now here: no longer an entry it has. */
        val gone: List<String>,
        val readOnly: Boolean,
    )

    /**
     * The site's treatments of the last 24 hours ([docs]) against this phone's log. The log and what is remembered of the site are
     * two stores, and Android can end the app between any two steps: each goes only by what an earlier one has stored.
     */
    private suspend fun syncTreatments(
        client: NsClient,
        st: NsSourceState,
        now: Instant,
        docs: List<JsonObject>,
    ) {
        val day = now.minus(SYNC_WINDOW)..now.plus(AHEAD)
        // a full read only: a capped answer could make an entry look deleted there
        if (docs.size >= TREATMENTS_MAX) return
        // what the day doesn't show isn't deleted for that: its time may be another day's now. No answer: nothing is known
        val site = docs.toMutableList()
        for (id in store.data.first().unseen(docs, entries(now).values.map { it.treatment }, day)) {
            site += client.treatmentsById(id).first ?: return
        }
        val sending = storing.withLock { settle(st.site, now, day, site) } ?: return
        val sent = HashMap<String, Long>()
        val removed = ArrayList(sending.gone)
        val refused = !sending.readOnly && send(client, st.device, sending, sent, removed)
        if (sent.isEmpty() && removed.isEmpty() && !refused) return
        store.update {
            if (it.site != st.site) return@update it
            it.copy(ledger = it.ledger.copy(pushed = it.ledger.pushed - removed.toSet() + sent), readOnly = it.readOnly || refused)
        }
    }

    /**
     * What [site], the documents read at [root], changes here, stored in this order: the entries that are back, all that is
     * remembered (from then on [root] has been read), the site's changes. null = another site, or nobody's, by now: these may be
     * another person's.
     */
    private suspend fun settle(
        root: String,
        now: Instant,
        day: ClosedRange<Instant>,
        site: List<JsonObject>,
    ): Sending? {
        val before = store.data.first()
        if (!reads(root) || before.site != root) return null
        val records = entries(now)
        // the entries may be another person's still: none goes to this site, and none of the site's is stored to go with them
        if (!settled()) return null
        val log = records.mapValuesTo(LinkedHashMap()) { it.value.treatment }
        val at = clock.now()
        val sites = records.values.filter { it.fromSite }.mapTo(HashSet()) { it.treatment.id }
        var state = before.knowing(log.values, sites)
        if (state.moved || state.unsettled.isNotEmpty()) {
            val (arrived, back) = state.arrive(site, log.values, day)
            state = arrived
            for (t in back) {
                log[t.id] = t.copy(deleted = false, modifiedAt = t.after(at))
                treatments.upsertIfNewer(records.getValue(t.id).copy(treatment = log.getValue(t.id)))
            }
        }
        val all = state.plan(site, log.values, day)
        val here = alreadyHere(all.upsert.filter { it.id !in log }, day.start, day.endInclusive)
        val plan = all.copy(upsert = all.upsert.filter { it.id !in here })
        val (applied, changed) = state.applied(plan, log, at)
        changed.forEach { log[it.id] = it }
        state = applied.saw(site, log, day)
        store.update {
            it.copy(
                moved = state.moved,
                unsettled = state.unsettled,
                kept = state.kept,
                ledger = state.ledger,
                documents = state.documents,
                deletions = state.deletions,
                past = state.past,
            )
        }
        val gone = ArrayList<String>()
        for (t in changed) {
            val had = records[t.id] ?: TreatmentRecord(t)
            // a version of the site's is no longer the watch's to take back, nor the pump's
            val via = if (t.deleted) had.via else TreatmentRecord.FROM_NIGHTSCOUT.takeIf { !state.isOwn(t.id) }
            // refused: the person changed it in this moment, and theirs stays
            if (treatments.upsertIfNewer(had.copy(treatment = t, via = via)) && t.deleted) gone += t.id
        }
        return Sending(plan.push.map(log::getValue), plan.remove, gone, state.readOnly)
    }

    /** What goes to the site: what it took is in [sent] and [removed]. true = the token can only read. */
    private fun send(
        client: NsClient,
        device: String,
        sending: Sending,
        sent: MutableMap<String, Long>,
        removed: MutableList<String>,
    ): Boolean {
        for (t in sending.push) {
            when (val o = client.upsertTreatment(NsDocs.treatment(t, device, clock.zone))) {
                is Outcome.Ok -> sent[t.id] = t.modifiedAt.toEpochMilli()
                is Outcome.AuthFailed -> return true
                else -> log("nightscout source: treatment not sent (${o.javaClass.simpleName})")
            }
        }
        for (id in sending.remove) {
            when (client.deleteTreatment(id)) {
                is Outcome.Ok -> removed += id
                is Outcome.AuthFailed -> return true
                else -> Unit
            }
        }
        return false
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
                delay(TICK_MS)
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
        private val LEDGER_KEEP: Duration = Duration.ofDays(31)

        /** How often the site's sensor events are asked for (a new sensor shows within this). */
        private val SENSOR_EVERY: Duration = Duration.ofMinutes(30)
        private const val PAGE = 1000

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
