// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomshare

import app.mauri.sukrara.core.data.dexcomshare.DexcomOutcome
import app.mauri.sukrara.core.data.dexcomshare.DexcomPoll
import app.mauri.sukrara.core.data.dexcomshare.DexcomRegion
import app.mauri.sukrara.core.data.dexcomshare.DexcomRound
import app.mauri.sukrara.core.data.dexcomshare.DexcomShare
import app.mauri.sukrara.core.data.dexcomshare.DexcomTries
import app.mauri.sukrara.core.model.CallOutcome
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.wake.SleepPoll
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.integrations.nightscout.site.NetworkState
import app.mauri.sukrara.integrations.nightscout.site.NsSensor
import app.mauri.sukrara.integrations.nightscout.site.NsSensorLife
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant

/** Where the source's account identity lives (the app's `source.json`, schema `source.dexcomShareAccount`). */
interface DexcomShareConfig {
    /** `<region>:<account id>`, "" = not signed in. */
    val account: Flow<String>

    /** [samePerson]: the person said that the new account is the same person's. */
    suspend fun set(
        account: String,
        samePerson: Boolean,
    )
}

/** What the source remembers (typed state file `dexcomshare-source`). */
@Serializable
data class DexcomShareState(
    /**
     * The account whose readings this phone holds, "" = none: another one asks whose it is first. A sign-out keeps it; a
     * change of whose glucose (which deletes the history) clears it.
     */
    val held: String = "",
    /** Refusals since the last sign-in Dexcom took, the person's and the source's own: what the form warns of. */
    val refusals: Int = 0,
    /** The source's own sign-ins, and a lock the person met for the same account; kept, so a restart gives no new tries. */
    val tries: DexcomTries = DexcomTries(),
    /** Dexcom asked to wait, null = it didn't; kept too. */
    val asked: DexcomAsked? = null,
)

/** Asked at [atS] to wait [waitS] seconds. */
@Serializable
data class DexcomAsked(
    val atS: Long,
    val waitS: Long,
) {
    /** Seconds left of it; a clock set back never makes it longer than it was. */
    fun leftS(nowS: Long): Long = (atS + waitS - nowS).coerceIn(0, waitS)
}

/** What Settings › Source and setup's Connect step show of the source. */
data class DexcomShareView(
    val region: DexcomRegion? = null,
    /** The saved account's name, "" = none. */
    val name: String = "",
    /** An account is saved with a password Dexcom took. */
    val signedIn: Boolean = false,
    /** The password was refused for good, or the account can't be read any more. */
    val signInAgain: Boolean = false,
    val health: OnlineHealth = OnlineHealth.Connecting,
    val newest: Instant? = null,
    /** The sensor as the person set it (Share says nothing of it), null = not set. */
    val sensor: NsSensor? = null,
    /** Refusals since the last sign-in Dexcom took. */
    val refusals: Int = 0,
    /** The account Dexcom said is locked and until when it is left alone, null = none; another one may be tried. */
    val locked: Pair<DexcomLock, Instant>? = null,
)

/** The answer of the Connect step's *Sign in* and *Try again*. */
sealed interface DexcomConnectResult {
    /** Signed in, and the account is read from now on. */
    data object Connected : DexcomConnectResult

    /** Dexcom took the account, and Share has no glucose: it waits ([DexcomShareSource.accept], [DexcomShareSource.recheck]). */
    data object NoGlucose : DexcomConnectResult

    /** Another account than the one whose readings this phone holds: it waits until somebody says whose it is. */
    data object Whose : DexcomConnectResult

    data object Refused : DexcomConnectResult

    data object Locked : DexcomConnectResult

    data object RateLimited : DexcomConnectResult

    data object Unreachable : DexcomConnectResult

    data object Offline : DexcomConnectResult

    /** The service is gone: Dexcom changed it. */
    data object Stopped : DexcomConnectResult
}

/**
 * Glucose from Dexcom Share (docs/56, contracts/sources/dexcomshare): what the wearer's Dexcom app shares, read with
 * their own account, each reading when it should be there ([DexcomPoll]). Its health is what the person sees; the hub gets
 * it as [SourceStatus]. Runs only while the hub collects [readings]. Share says nothing of the sensor: its start and
 * length are the person's ([LifeSettings]).
 */
class DexcomShareSource(
    private val config: DexcomShareConfig,
    val account: DexcomShareAccount,
    private val store: StateStore<DexcomShareState>,
    private val network: NetworkState,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    private val life: Flow<LifeSettings> = flowOf(LifeSettings()),
    private val log: (String) -> Unit = {},
    /** Wakes a sleeping phone for the next call ([SleepPoll] says when). */
    wakes: Wakes = Wakes.none { clock.now().toEpochMilli() },
    /** The highest low alert's limit now (mg/dL), null = none is on: near it a sleeping phone asks more often. */
    private val lowLimit: () -> Int? = { null },
) : ReadingSource {
    private val statusFlow = MutableStateFlow<SourceStatus>(SourceStatus.NotStarted)
    override val status: StateFlow<SourceStatus> = statusFlow.asStateFlow()

    private val sensorFlow = MutableStateFlow<SensorState>(SensorState.Active(endsAt = null))
    override val sensor: StateFlow<SensorState> = sensorFlow.asStateFlow()

    /** The sensor as the person set it (Sensor end in calendar, Settings › Sensor), null = not set. */
    val sensorLife: Flow<NsSensor?> = life.map { effective(it, clock.now()) }.distinctUntilChanged()

    private fun effective(
        lf: LifeSettings,
        now: Instant,
    ) = NsSensorLife.effective(SourceKind.DexcomShare, null as NsSensor?, lf, now)

    private data class Live(
        val outcome: CallOutcome? = null,
        val online: Boolean = true,
        val newest: Instant? = null,
    )

    private val live = MutableStateFlow(Live())
    private val timer = wakes.timer()

    /** An account Dexcom took that isn't read yet. */
    @Volatile private var candidate: DexcomShareAccount.Candidate? = null

    /** What the calls of [Reads.identity] have brought since the source started. */
    private class Reads(val identity: String) {
        var newestS: Long? = null
        var fullS: Long? = null
        var timing = DexcomPoll.Timing()

        /** The readings handed on (time to value): a call's answer repeats the last hour. */
        val sent = HashMap<Long, Int>()

        /** The odd answers since the last good one, and when a new session was last asked for because of them. */
        var odd = 0
        var renewedS: Long? = null
    }

    @Volatile private var reads = Reads("")

    /** The glucose is near a low ([SleepPoll.near]). */
    @Volatile private var near = false

    /** No call before this (epoch s), whatever kicks the loop: a try during a lock makes it longer. A new sign-in ends it. */
    @Volatile private var holdUntilS = 0L

    val view: Flow<DexcomShareView> =
        combine(
            combine(config.account, account.saved, account.lock, ::Triple),
            store.data,
            life,
            live,
            ticker(),
        ) { (identity, saved, lock), st, lf, l, _ ->
            // the ticker only asks again: its own time can be 30 s old, and a lock said after it would look like a later one
            val now = clock.now()
            val readable = saved as? DexcomShareAccount.Saved.Readable
            val sensor = effective(lf, now)
            DexcomShareView(
                region = readable?.region,
                name = readable?.name.orEmpty(),
                signedIn = readable != null && !readable.signedOut,
                signInAgain =
                    readable?.signedOut == true || saved == DexcomShareAccount.Saved.Unreadable ||
                        (saved == DexcomShareAccount.Saved.None && identity.isNotEmpty()),
                health = health(l, now, sensor),
                newest = l.newest,
                sensor = sensor,
                refusals = st.refusals,
                locked = lock?.let { k -> k.until(now)?.let { k to it } },
            )
        }.distinctUntilChanged()

    /** Ask now (*Try again*, the network back). */
    fun kick() = timer.kick()

    /**
     * *Sign in*: one try with what the person typed, after a round under way. Nothing of the account read until now changes
     * before Dexcom took this one; then it is read, unless Share has no glucose or the account may be another person's.
     */
    suspend fun connect(
        region: DexcomRegion,
        name: String,
        password: String,
    ): DexcomConnectResult =
        withContext(io) {
            candidate = null
            val lock = account.lock.value
            if (lock?.isOf(region, name) == true && lock.until(clock.now()) != null) return@withContext DexcomConnectResult.Locked
            val (round, taken) = account.tryOut(region, name, password, DexcomShare.ask(clock.now().epochSecond, null, null))
            if (taken == null) return@withContext failed(round, region, name)
            store.update { it.copy(refusals = 0) }
            candidate = taken
            answered(taken)
        }

    /** *Try again* while Share had no glucose for the account that waits: no new sign-in. */
    suspend fun recheck(): DexcomConnectResult =
        withContext(io) {
            val c = candidate ?: return@withContext DexcomConnectResult.Unreachable
            val again = account.again(c, DexcomShare.ask(clock.now().epochSecond, null, null))
            // another one took its place, or it was left, meanwhile
            if (candidate !== c) return@withContext DexcomConnectResult.Unreachable
            if (again.round.outcome != DexcomOutcome.Ok) return@withContext failed(again.round, c.region, c.name)
            candidate = again
            answered(again)
        }

    private suspend fun answered(c: DexcomShareAccount.Candidate): DexcomConnectResult {
        // the same account signed in again: nothing to ask, whatever Share has
        if (config.account.first() == c.identity) return accept()
        if (c.round.readings.isEmpty()) return DexcomConnectResult.NoGlucose
        return ifKnown(c)
    }

    private suspend fun ifKnown(c: DexcomShareAccount.Candidate): DexcomConnectResult {
        val held = store.data.first().held
        return if (held.isNotEmpty() && held != c.identity) DexcomConnectResult.Whose else accept()
    }

    /** *Use it anyway*: the account that waits is read though Share has no glucose yet. */
    suspend fun useAnyway(): DexcomConnectResult = candidate?.let { ifKnown(it) } ?: DexcomConnectResult.Unreachable

    /** The account that waits is the source's from now on; [samePerson] as [DexcomShareConfig.set]. */
    suspend fun accept(samePerson: Boolean = false): DexcomConnectResult {
        val c = candidate ?: return DexcomConnectResult.Unreachable
        candidate = null
        val same = config.account.first() == c.identity
        account.keep(c)
        // what the account before was waiting for is over
        store.update { it.copy(tries = DexcomTries(), asked = null) }
        holdUntilS = 0L
        // the account whose readings this phone holds, signed in again after a sign-out: its person's
        if (!same) config.set(c.identity, samePerson || store.data.first().held == c.identity)
        live.value = Live(online = network.online(), newest = live.value.newest.takeIf { same })
        kick()
        return DexcomConnectResult.Connected
    }

    /** *Cancel*, *Change account*: the account that waited is dropped, the one read stays. */
    fun discard() {
        candidate = null
    }

    private suspend fun failed(
        r: DexcomRound,
        region: DexcomRegion,
        name: String,
    ): DexcomConnectResult =
        when (r.outcome) {
            DexcomOutcome.Refused -> {
                store.update { it.copy(refusals = it.refusals + 1) }
                DexcomConnectResult.Refused
            }

            DexcomOutcome.Locked -> {
                account.locked(region, name)
                // the account read now is the same one: its own next sign-in waits too
                if (account.isSaved(region, name)) {
                    store.update { it.copy(tries = it.tries.after(DexcomOutcome.Locked, clock.now().epochSecond)) }
                }
                DexcomConnectResult.Locked
            }

            DexcomOutcome.RateLimited -> {
                DexcomConnectResult.RateLimited
            }

            DexcomOutcome.Retired -> {
                DexcomConnectResult.Stopped
            }

            else -> {
                if (network.online()) DexcomConnectResult.Unreachable else DexcomConnectResult.Offline
            }
        }

    /** *Sign out*: the readings stay, and whose they are is kept, so the next account can't mix with them. */
    suspend fun signOut() {
        candidate = null
        account.forget()
        config.set("", samePerson = false)
        holdUntilS = 0L
        store.update { DexcomShareState(held = it.held, refusals = it.refusals) }
        live.value = Live(online = network.online())
        statusFlow.value = SourceStatus.NotStarted
        kick()
    }

    /**
     * Another person's glucose from now on, the history goes. The account was the one before's, so it goes too, unless it
     * [stays]: the new person's already. The one that waits for an answer stays.
     */
    suspend fun leavePerson(stays: Boolean) {
        if (!stays) account.forget()
        holdUntilS = 0L
        store.update { if (stays) it.copy(held = "") else DexcomShareState(refusals = it.refusals) }
        live.value = Live(online = network.online())
        // said now, not at the loop's next turn: the account taken after this has to be seen as a start
        if (!stays) statusFlow.value = SourceStatus.NotStarted
        reads = Reads("")
    }

    override fun onBluetoothOn() = Unit

    override fun onBluetoothOff() = Unit

    /** Each batch with the account it is of: one the hub takes after the account changed is dropped. */
    override val readings: Flow<List<Reading>> =
        channelFlow<Pair<String, List<Reading>>> {
            live.value = Live(online = network.online())
            reads = Reads("")
            // without an account nothing is expected: it starts with the sign-in, which arms *No data* (the hub)
            statusFlow.value = if (config.account.first().isEmpty()) SourceStatus.NotStarted else SourceStatus.Connecting
            launch { network.back.collect { kick() } }
            launch {
                config.account
                    .distinctUntilChanged()
                    .drop(1)
                    .collect { kick() }
            }
            launch { life.distinctUntilChanged().collect { publish() } }
            try {
                timer.running { run(this@channelFlow) }
            } finally {
                statusFlow.value = SourceStatus.NotStarted
            }
        }.filter { (identity, _) -> config.account.first() == identity }.map { (_, batch) -> batch }

    private suspend fun run(out: ProducerScope<Pair<String, List<Reading>>>) {
        var last: DexcomOutcome? = null
        var times = 0
        val startedS = clock.now().epochSecond
        while (true) {
            val hold = hold()
            if (hold != null) {
                val (health, waitS) = hold
                live.update { it.copy(outcome = health) }
                publish()
                holdUntilS = clock.now().epochSecond + waitS
                timer.await(waitS, waitS, held = ::held) { publish() }
                continue
            }
            val c =
                try {
                    withContext(io) { cycle(out) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("dexcom share: ${e.javaClass.simpleName}")
                    Cycle(DexcomOutcome.Server)
                }
            times = if (c.outcome == last) times + 1 else 1
            last = c.outcome
            val waitS = settle(c, times)
            live.update { it.copy(outcome = c.health, online = network.online(), newest = c.newest ?: it.newest) }
            publish()
            val nowS = clock.now().epochSecond
            val quietS = nowS - maxOf(live.value.newest?.epochSecond ?: 0, startedS)
            val failures = if (c.outcome == null || c.outcome == DexcomOutcome.Ok) 0 else times
            val asleepS = SleepPoll.waitS(waitS, quietS, failures, near, stepS = DexcomPoll.CADENCE_S)
            timer.await(waitS, asleepS, held = ::held) { publish() }
        }
    }

    private fun held() = clock.now().epochSecond < holdUntilS

    /**
     * Why nothing may be asked now, and the seconds left: Dexcom asked to wait, or the next call needs a sign-in whose time
     * hasn't come (an earlier run's, or a lock met in the form). null = nothing to wait for, or only the person can go on
     * ([cycle] says so then).
     */
    private suspend fun hold(): Pair<CallOutcome, Long>? {
        if (config.account.first().isEmpty()) return null
        val nowS = clock.now().epochSecond
        val st = store.data.first()
        // a session that still works needs no sign-in
        val signsIn = (account.saved.value as? DexcomShareAccount.Saved.Readable)?.session != true
        val waitS = maxOf(st.asked?.leftS(nowS) ?: 0, if (signsIn) st.tries.waitS(nowS) ?: 0 else 0)
        if (waitS == 0L) return null
        return (if (signsIn && st.tries.refusals > 0) CallOutcome.Refused else CallOutcome.RateLimited) to waitS
    }

    /**
     * Seconds to the next call after [c], the [times]th in a row to end so, with what a refusal or a lock leaves behind
     * ([DexcomTries]: they count on through whatever comes between).
     */
    private suspend fun settle(
        c: Cycle,
        times: Int,
    ): Long? {
        val nowS = clock.now().epochSecond
        val before = store.data.first()
        val tries = c.round?.let { before.tries.after(it, nowS) } ?: before.tries
        val waitS =
            when (c.outcome) {
                DexcomOutcome.Refused, DexcomOutcome.Locked -> tries.waitS(nowS)
                else -> DexcomPoll.afterS(c.outcome, times, nowS, reads.newestS, reads.timing, c.retryAfterS)
            }
        // before it is counted: cut short between the two, a restart still has nothing to try with
        if (c.outcome == DexcomOutcome.Refused && waitS == null) account.signedOut(reads.identity)
        if (c.outcome == DexcomOutcome.Locked) account.savedLocked()
        val took = c.round?.signedIn == true
        if (took) account.unlocked()
        val next = { s: DexcomShareState ->
            s.copy(
                tries = c.round?.let { s.tries.after(it, nowS) } ?: s.tries,
                refusals = (if (took) 0 else s.refusals) + if (c.outcome == DexcomOutcome.Refused) 1 else 0,
                asked =
                    when (c.outcome) {
                        DexcomOutcome.RateLimited -> DexcomAsked(nowS, waitS ?: 0)
                        DexcomOutcome.Ok -> null
                        else -> s.asked
                    },
            )
        }
        if (next(before) != before) store.update(next)
        if (c.outcome in LONG) log("dexcom share: ${c.outcome}, again in ${waitS?.let { it / 60 } ?: "-"} min")
        holdUntilS = if (c.outcome in LONG && waitS != null) nowS + waitS else 0L
        return waitS
    }

    private class Cycle(
        /** null = not set up, or the account changed while its answer was on the way. */
        val outcome: DexcomOutcome?,
        val newest: Instant? = null,
        val retryAfterS: Long? = null,
        val health: CallOutcome? = outcome?.health,
        /** null = nothing was asked of the account. */
        val round: DexcomRound? = null,
    )

    private suspend fun cycle(out: ProducerScope<Pair<String, List<Reading>>>): Cycle {
        val identity = config.account.first()
        if (identity.isEmpty()) return Cycle(null)
        if (reads.identity != identity) {
            // another account: what the last one had says nothing of this one
            reads = Reads(identity)
            live.update { it.copy(newest = null) }
        }
        val mine = reads
        val askedS = clock.now().epochSecond
        val ask = DexcomShare.ask(askedS, mine.newestS, mine.fullS)
        // the person met a lock in the form while the session still reads: were it to end now, no sign-in follows
        val maySignIn =
            store.data
                .first()
                .tries
                .waitS(askedS) == 0L
        val renew = maySignIn && DexcomPoll.renews(mine.odd, askedS, mine.renewedS)
        if (renew) {
            mine.renewedS = askedS
            log("dexcom share: odd answers, a new session")
        }
        val result =
            try {
                account.round(ask, maySignIn, renew)
            } catch (e: SecretUnreadableException) {
                // locked away for now: later; damaged: sign in again
                if (e.transient) return Cycle(DexcomOutcome.Network)
                null
            } ?: return Cycle(null, health = CallOutcome.Refused)
        // another account was signed in, or this one left, while the call ran: its answer is dropped, never stored
        if (result.left || result.identity != identity || config.account.first() != identity) return Cycle(null)
        val r = result.round
        mine.odd =
            when {
                r.odd -> mine.odd + 1
                r.outcome == DexcomOutcome.Ok -> 0
                else -> mine.odd
            }
        if (r.outcome != DexcomOutcome.Ok) return Cycle(r.outcome, retryAfterS = r.retryAfterS, round = r)
        // with this phone's clock behind, they say what time it is: none is left out as one from the future (#396)
        clock.heard(r.readings.map { it.t })
        val now = clock.now()
        val nowS = now.epochSecond
        if (ask.minutes == DexcomShare.MINUTES_MAX) mine.fullS = nowS
        val there = r.readings.filter { !it.t.isAfter(now.plus(AHEAD)) }
        val batch = there.filter { mine.sent[it.t.epochSecond] != it.mgdl }
        if (batch.isNotEmpty()) {
            store.update { if (it.held == identity) it else it.copy(held = identity) }
            out.send(identity to batch)
            batch.forEach { mine.sent[it.t.epochSecond] = it.mgdl }
            mine.sent.keys.removeAll { it < nowS - KEEP_S }
        }
        val found = there.lastOrNull()?.t?.epochSecond
        val before = mine.newestS
        mine.timing = DexcomPoll.learned(mine.timing, nowS, before, found)
        if (found != null && (before == null || found > before)) {
            mine.newestS = found
            if (before != null) log("dexcom share: a reading ${nowS - found} s old, margin ${mine.timing.marginS} s")
        }
        near = SleepPoll.near(there, lowLimit())
        return Cycle(DexcomOutcome.Ok, mine.newestS?.let(Instant::ofEpochSecond), round = r)
    }

    /**
     * One look after the other, each at what is so as its turn comes: one that began before an answer (the sensor's life has one beside
     * the calls) would take it back.
     */
    private val looking = Mutex()

    private suspend fun publish() = looking.withLock { look() }

    private suspend fun look() {
        val l = live.updateAndGet { it.copy(online = network.online()) }
        val now = clock.now()
        val sensor = effective(life.first(), now)
        sensorFlow.value = sensor?.said(l.newest, now) ?: SensorState.Active(endsAt = null)
        val h = health(l, now, sensor)
        statusFlow.value =
            when {
                // signed out, or not signed in yet: nothing is read and nothing expected
                config.account.first().isEmpty() -> SourceStatus.NotStarted

                // warming up: the newest reading is the old sensor's, so not live (and no problem: the card says it)
                h == OnlineHealth.Connecting || h == OnlineHealth.WarmingUp -> SourceStatus.Connecting

                h.fine -> l.newest?.let { SourceStatus.Live(it) } ?: SourceStatus.Connecting

                else -> SourceStatus.Interrupted(l.newest ?: now, h.problem)
            }
    }

    private fun health(
        l: Live,
        now: Instant,
        sensor: NsSensor?,
    ): OnlineHealth =
        OnlineHealth.of(
            l.outcome,
            l.online,
            l.newest?.let { Duration.between(it, now).coerceAtLeast(Duration.ZERO) },
            warmingUp = sensor?.state(l.newest, now) is SensorState.WarmingUp,
        )

    private fun ticker(): Flow<Instant> =
        flow {
            while (true) {
                emit(clock.now())
                delay(TICK_MS)
            }
        }

    companion object {
        /** What a restart must not forget: a new try costs the person's own Dexcom app. */
        private val LONG = setOf(DexcomOutcome.Refused, DexcomOutcome.Locked, DexcomOutcome.RateLimited)

        /** A reading stamped a little ahead (the phone's clock behind) still counts. */
        private val AHEAD: Duration = Duration.ofMinutes(5)

        /** The most a call answers with, and some. */
        private const val KEEP_S = 90_000L
        private const val TICK_MS = 30_000L
    }
}
