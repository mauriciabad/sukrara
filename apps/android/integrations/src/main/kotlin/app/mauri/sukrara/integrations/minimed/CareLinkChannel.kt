// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkAuth
import app.mauri.sukrara.core.data.carelink.CareLinkCall
import app.mauri.sukrara.core.data.carelink.CareLinkClocks
import app.mauri.sukrara.core.data.carelink.CareLinkFound
import app.mauri.sukrara.core.data.carelink.CareLinkParse
import app.mauri.sukrara.core.data.carelink.CareLinkPatient
import app.mauri.sukrara.core.data.carelink.CareLinkPick
import app.mauri.sukrara.core.data.carelink.CareLinkPoll
import app.mauri.sukrara.core.data.carelink.CareLinkPump
import app.mauri.sukrara.core.data.carelink.CareLinkPumpMap
import app.mauri.sukrara.core.data.carelink.CareLinkPumpMemory
import app.mauri.sukrara.core.data.carelink.CareLinkRedirect
import app.mauri.sukrara.core.data.carelink.CareLinkRegion
import app.mauri.sukrara.core.data.carelink.CareLinkRole
import app.mauri.sukrara.core.data.carelink.CareLinkSensor
import app.mauri.sukrara.core.data.carelink.CareLinkSensorState
import app.mauri.sukrara.core.data.carelink.CareLinkSignIn
import app.mauri.sukrara.core.data.carelink.CareLinkTokenAnswer
import app.mauri.sukrara.core.data.carelink.CareLinkTreatment
import app.mauri.sukrara.core.model.CallOutcome
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.PumpSpan
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.integrations.nightscout.site.NetworkState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/** Where the CareLink channel's settings live (the app's `source.json`: schema `source.careLinkCountry` / `careLinkPatient`). */
interface CareLinkConfig {
    /** MiniMed is the source and CareLink may read (null = off). */
    val data: Flow<CareLinkSettings?>

    suspend fun setPatient(patient: String)

    /** The account was signed out, or another one signed in over it: whom it reads may be someone else. */
    suspend fun anotherAccount() = Unit

    /** The *Region* row: the country discovery is asked with. */
    suspend fun setCountry(country: String) = Unit

    /** *Boluses and meals from the pump*. */
    suspend fun setTreatments(on: Boolean) = Unit
}

/**
 * The CareLink channel's settings: the [country] discovery is asked with ("" = the phone's region), whose glucose a
 * care partner account reads ([patient], "" = the account's own, or not picked yet) and whether the pump's boluses and
 * meals go in the log ([treatments], schema `source.careLinkTreatments`).
 */
data class CareLinkSettings(
    val country: String = "",
    val patient: String = "",
    val treatments: Boolean = true,
)

/**
 * One person's live CareLink observations. A rise or a loading banner is a reason to check a report.
 * Ordinary delivery suspensions, including a low, say nothing about a change. The two feeds run on
 * different clocks: live answers every few minutes, the report upload about once a day (docs/52).
 */
@Serializable
data class CareLinkRefill(
    val units: Double? = null,
    val last: Long = 0,
    val at: Long = 0,
    /** Her only set at detection. Empty until evaluated, null once dismissed or done. */
    val type: String? = null,
    val attempts: Int = 0,
) {
    fun observe(pump: CareLinkPump?, now: Long): CareLinkRefill {
        if (pump == null || pump.t <= last || pump.t > now) return this
        val next = copy(last = pump.t, units = pump.reservoir ?: units)
        val loading = pump.banners.any { it.type == "LOAD_RESERVOIR" }
        if (!loading && !PumpSets.jumped(units, pump.reservoir)) return next
        if (now - pump.t > FRESH_S || pump.t - at <= PumpSets.WITH_REFILL_S) return next
        return next.copy(at = pump.t, type = "", attempts = 0)
    }

    /** At most one try per slot. Missing several uploads never causes a burst on reconnection. */
    fun slot(now: Long): Int? {
        val age = now - at
        if (age !in 0..MAX_AGE_S) return null
        return DELAYS.indexOfLast { age >= it }.takeIf { it >= attempts }
    }

    companion object {
        const val FRESH_S = 15 * 60L
        const val MAX_AGE_S = 30 * 3600L
        private val DELAYS = listOf(FRESH_S, 6 * 3600L, 15 * 3600L, 25 * 3600L)
    }
}

/**
 * What the channel keeps (typed state file `carelink-source`; the Mac's `CareLinkState`): whose glucose its readings and
 * the pump's entries are ([held], `<account>/<patient or account>`: another person's are deleted first, never mixed),
 * their name, the people a care partner account follows, the sensor CareLink last said, the pump's manual boluses and
 * meals (read-only, D4; the last [KEEP_PUMP_DAYS] days, by id), what the pump hub's mapping remembers ([pumpMemory]), and the newest
 * answer's facts (newest reading, last upload, blank). A lost file only reads the 24 hours again.
 */
@Serializable
data class CareLinkState(
    val held: String = "",
    val name: String = "",
    val patients: List<CareLinkPatient> = emptyList(),
    val sensor: CareLinkSensor? = null,
    val pumpMemory: CareLinkPumpMemory = CareLinkPumpMemory(),
    val refill: CareLinkRefill = CareLinkRefill(),
    val fromPump: Map<String, CareLinkTreatment> = emptyMap(),
    /** Where earlier answers placed each stamp, and their offsets (docs/51 "Clocks": travel, a clock set by hand). */
    val clocks: CareLinkClocks = CareLinkClocks(),
    /** The newest CareLink reading's anchored time (epoch s, 0 = none). */
    val newestS: Long = 0,
    /** The conduit's last upload (epoch s, 0 = not known). */
    val lastUploadS: Long = 0,
    /** The last answer was the blank one: MiniMed Mobile hasn't uploaded since [lastUploadS]. */
    val blank: Boolean = false,
    /** How many readings the run's first answer brought (the last 24 hours: setup's *Reading received*). */
    val received: Int = 0,
    /**
     * Nothing is read until the person says whose account this is ([CareLinkChannel.confirm]): whose glucose the phone shows
     * changed under this sign-in, or a sign-in found another person. Stored: an app that ends meanwhile still waits.
     */
    val confirm: Boolean = false,
) {
    /** The pump's entries, oldest first. */
    val pumpEntries: List<CareLinkTreatment> get() = fromPump.values.sortedWith(compareBy({ it.t }, { it.kind.name }, { it.id }))

    companion object {
        const val KEEP_PUMP_DAYS = 7L

        /** The id the readings and logs are kept under: the account and whose glucose it reads (its own: the account). */
        fun whose(
            account: String,
            patient: String?,
        ) = "$account/${patient?.takeIf { it.isNotEmpty() } ?: account}"
    }
}

/** The first half of a sign-in: Medtronic's page to open, or why not. */
sealed interface CareLinkBegin {
    data class Page(
        val url: String,
        /** The redirect URI's scheme the browser comes back to (never declared in the manifest). */
        val scheme: String,
    ) : CareLinkBegin

    data object Offline : CareLinkBegin

    data object Unreachable : CareLinkBegin

    /** CareLink doesn't serve the country picked. */
    data object UnsupportedCountry : CareLinkBegin

    /** CareLink refuses this client, or its answers changed: Medtronic changed it. */
    data object Stopped : CareLinkBegin
}

/** The answer of a sign-in (or of *Try again* after no one shared). */
sealed interface CareLinkConnectResult {
    /**
     * Signed in: the account's [username] and [role], the people a care partner follows, whom to read ([picked] "" = the
     * account's own; null = several: pick one). [another]: another person's glucose than the one this phone holds, read
     * only once the person says so ([CareLinkChannel.confirm]).
     */
    data class Connected(
        val username: String,
        val role: CareLinkRole,
        val patients: List<CareLinkPatient>,
        val picked: String?,
        val another: Boolean = false,
    ) : CareLinkConnectResult

    /** The person closed the page or cancelled on it: nothing saved. */
    data object Cancelled : CareLinkConnectResult

    /** CareLink didn't accept the sign-in (the page refused, a code too old): nothing saved. */
    data object Refused : CareLinkConnectResult

    data object Offline : CareLinkConnectResult

    data object Unreachable : CareLinkConnectResult

    data object RateLimited : CareLinkConnectResult

    /** CareLink refuses this client: Medtronic changed it. */
    data object Stopped : CareLinkConnectResult

    /** A care partner account no one shares with yet (she accepts it in MiniMed Mobile). */
    data object NoOne : CareLinkConnectResult
}

/** What the pages show of the CareLink channel (Settings › Source › MiniMed › CareLink, setup's *Add CareLink*). */
data class CareLinkView(
    /** The signed-in account's username ("" = none). */
    val username: String = "",
    val role: CareLinkRole? = null,
    /** CareLink signed Sukrara out, or the item can't be read: *Sign in again* (the username stays for it). */
    val signInAgain: Boolean = false,
    /** The country discovery is asked with ("" = the phone's region). */
    val country: String = "",
    /** The people a care partner account follows (the last links answer). */
    val patients: List<CareLinkPatient> = emptyList(),
    /** Whose glucose a care partner reads ("" = the account's own, or none picked). */
    val patient: String = "",
    /** Their name as CareLink says it ("" = the account's own glucose, or not known). */
    val name: String = "",
    /** The channel's state; null = not signed in. */
    val health: OnlineHealth? = null,
    val newest: Instant? = null,
    /** The last answer was the blank one: nothing new since [lastUpload]. */
    val blank: Boolean = false,
    val lastUpload: Instant? = null,
    val sensor: CareLinkSensor? = null,
    /**
     * Not read until [CareLinkChannel.confirm]: a sign-in found another person than the one this phone holds, or whose
     * glucose the phone shows changed under this sign-in.
     */
    val waiting: Boolean = false,
    /** Whose readings this phone holds (`<account>/<patient or account>`, "" = none). */
    val held: String = "",
    /** How many readings the run's first answer brought (the last 24 hours). */
    val received: Int = 0,
) {
    /** Reading [patient] (a care partner's pick) would read another person than the one this phone holds: asked first. */
    fun another(patient: String): Boolean =
        held.isNotEmpty() && held != CareLinkState.whose(username, patient.takeIf { role == CareLinkRole.CarePartner })

    val signedIn: Boolean get() = username.isNotEmpty() && !signInAgain

    /** A care partner account following several people and none picked yet. */
    val choose: Boolean get() = role == CareLinkRole.CarePartner && patient.isEmpty() && patients.size > 1

    /** Since when nothing new came: the last upload while the answer is blank, else the newest reading. */
    val quietSince: Instant? get() = if (blank) lastUpload ?: newest else newest
}

/**
 * The MiniMed source's CareLink channel on Android (docs/51 "CareLink on Android", contracts/sources/carelink; the Mac's
 * `CareLinkSource`): the readings of the last 24 hours with the pump's times anchored, the pump's arrow on the newest,
 * manual boluses and meals as read-only treatments (D4: never automatic doses), the sensor's time left, CareLink's grid
 * ([phase]) for the notification's slots. The sign-in is Medtronic's page in the system browser ([begin] / [finish]:
 * Auth0 with PKCE and the CareLink Connect app's public client): Sukrara never sees the password. The tokens live only in
 * the secure store ([CareLinkAccount]: single-flight refresh, the rotated token written before use).
 *
 * Runs while [config] says so and an account is signed in ([start]), on the timing of poll.json ([CareLinkPoll]: every
 * 5 min, the pump's doses and states come only from here; [CareLinkTimer] keeps it on a sleeping phone and asks right
 * after MiniMed Mobile's notification says something new). Its readings wait in a buffer for the MiniMed source ([readings]), the
 * pump's state and series for the pump hub ([pumpUpdates], [CareLinkPumpMap]); https to Medtronic's hosts only (from
 * discovery), redirects never followed; nothing is ever uploaded to CareLink.
 */
class CareLinkChannel(
    val account: CareLinkAccount,
    private val config: CareLinkConfig,
    private val store: StateStore<CareLinkState>,
    private val network: NetworkState,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    /** Another person is about to be read than the one whose readings this phone holds: deletes theirs first (the app's). */
    private val anotherPerson: suspend () -> Unit = {},
    private val log: (String) -> Unit = {},
    /** Wakes a sleeping phone for the next call ([CareLinkTimer]). */
    wakes: Wakes = Wakes.none { clock.now().toEpochMilli() },
) {
    private data class Live(
        val outcome: CallOutcome? = null,
        val online: Boolean = true,
        val running: Boolean = false,
    )

    private val live = MutableStateFlow(Live())
    private val timer = CareLinkTimer(clock, wakes)
    private val out = Channel<List<Reading>>(BUFFERED_BATCHES, BufferOverflow.DROP_OLDEST)
    private val treatmentsOut = Channel<List<CareLinkTreatment>>(BUFFERED_BATCHES, BufferOverflow.DROP_OLDEST)
    private val goneOut = Channel<List<String>>(BUFFERED_BATCHES, BufferOverflow.DROP_OLDEST)
    private val answersOut = Channel<CareLinkAnswer>(Channel.CONFLATED)

    /**
     * The answers' pump updates the hub hasn't taken yet, as one ([coalesce]): never dropped, since the mapping says a
     * mode's or alarm's end once, and a lost one would leave it open for good.
     */
    private val pumpPending = AtomicReference<PumpUpdate?>(null)
    private val pumpKick = Channel<Unit>(Channel.CONFLATED)

    /**
     * Held while a round looks whose glucose it reads and hands on what it brought, and while the person is left
     * ([leavePerson]): an answer is handed on before the person changes, and goes with the rest, or never.
     */
    private val handing = Mutex()
    private val waiting = store.data.map { it.confirm }.distinctUntilChanged()
    private val phaseFlow = MutableStateFlow<Int?>(null)
    private val aheadFlow = MutableStateFlow(false)
    private val oldFlow = MutableStateFlow(false)

    /** The sign-in under way: its PKCE verifier and state, the country, region and endpoints. */
    private class Pending(
        val country: String,
        val region: CareLinkRegion,
        val signIn: CareLinkSignIn,
        val verifier: String,
        val state: String,
    )

    @Volatile private var pending: Pending? = null
    private val signInLock = Mutex()

    @Volatile private var linksCheckedS = 0L

    /** The pump's words in the last answer, for the diagnostic line when they change ([words]). */
    @Volatile private var said: String? = null

    /** The answer's readings, oldest first, for the MiniMed source (the hub ranks them under the notification's). */
    val readings: Flow<List<Reading>> = out.receiveAsFlow()

    /** The pump's manual boluses and meals each answer brought (read-only, D4), for the treatments store. */
    val treatments: Flow<List<CareLinkTreatment>> = treatmentsOut.receiveAsFlow()

    /** The pump entries an answer no longer lists ([CareLinkParse.reconcile]), for the treatments store to remove. */
    val gone: Flow<List<String>> = goneOut.receiveAsFlow()

    /** What the newest answer covers in full, when it brought something new: imported copies of its entries go. */
    val answers: Flow<CareLinkAnswer> = answersOut.receiveAsFlow()

    /**
     * Each answer's pump state and series for the pump hub ([CareLinkPumpMap]: one consumer, the MiniMed pump source);
     * answers it hasn't taken yet come as one update ([coalesce]).
     */
    val pumpUpdates: Flow<PumpUpdate> =
        flow {
            for (kick in pumpKick) pumpPending.getAndSet(null)?.let { emit(it) }
        }

    /** CareLink's 5-min grid on the phone's clock (seconds into a slot), null = not known: the notification's slots. */
    val phase: StateFlow<Int?> = phaseFlow.asStateFlow()

    /** CareLink's last upload was later than this phone's clock: the clock is behind (set back, #355). */
    val ahead: StateFlow<Boolean> = aheadFlow.asStateFlow()

    /**
     * [ahead], and the newest of the answer's [readings] is from long before that upload: what CareLink read an hour ago
     * looks taken now. Not when they reach up to it (a phone a few minutes slow): a new low is among them. Said before they
     * are handed on.
     */
    val old: StateFlow<Boolean> = oldFlow.asStateFlow()

    /** What the pages show. */
    val view: Flow<CareLinkView> =
        combine(account.saved, config.data, store.data, live, combine(waiting, ticker(), ::Pair)) { saved, s, st, l, (w, now) ->
            val readable = saved as? CareLinkAccount.Saved.Readable
            val signInAgain = saved == CareLinkAccount.Saved.Unreadable || readable?.signedOut == true
            CareLinkView(
                username = readable?.username.orEmpty(),
                role = readable?.role,
                signInAgain = signInAgain,
                country = s?.country.orEmpty(),
                patients = st.patients,
                patient = s?.patient.orEmpty(),
                name = st.name,
                // the sign-in is fine, and nothing is read until the person says whose account it is
                health =
                    health(saved, st, l, now).let { if (w && it == OnlineHealth.Connecting) OnlineHealth.ActionNeeded else it },
                newest = st.newestS.takeIf { it > 0 }?.let(Instant::ofEpochSecond),
                blank = st.blank,
                lastUpload = st.lastUploadS.takeIf { it > 0 }?.let(Instant::ofEpochSecond),
                sensor = st.sensor,
                waiting = w,
                held = st.held,
                received = st.received,
            )
        }.distinctUntilChanged()

    /** The pump's entries CareLink brought in the last days (read-only, D4), by id: a stopped bolus's programmed dose. */
    val pumpEntries: Flow<Map<String, CareLinkTreatment>> = store.data.map { it.fromPump }.distinctUntilChanged()

    /** The channel's state for the source's health ([app.mauri.sukrara.core.model.minimed.MiniMedHealth.combine]): null = not signed in. */
    val health: Flow<OnlineHealth?> = view.map { it.health }.distinctUntilChanged()

    private fun health(
        saved: CareLinkAccount.Saved,
        st: CareLinkState,
        l: Live,
        now: Instant,
    ): OnlineHealth? {
        if (saved == CareLinkAccount.Saved.None) return null
        if (saved == CareLinkAccount.Saved.Unreadable || (saved as? CareLinkAccount.Saved.Readable)?.signedOut == true) {
            return OnlineHealth.SignedOut
        }
        if (!l.running) return OnlineHealth.Connecting
        return OnlineHealth.of(
            l.outcome,
            l.online,
            st.newestS.takeIf { it > 0 }?.let { Duration.between(Instant.ofEpochSecond(it), now).coerceAtLeast(Duration.ZERO) },
            warmingUp = !st.blank && st.sensor?.state == CareLinkSensorState.Warming,
        )
    }

    /** Ask now (*Try again*, the network back), unless CareLink asked to wait. */
    fun retry() = timer.ask()

    /** MiniMed Mobile's notification showed a new reading at [atS] (epoch s): asked as soon as CareLink has it. */
    fun news(atS: Long) = timer.news(atS)

    /** The notification's picture or message changed, or a pump alert came or went: CareLink says what it means. */
    fun changed(atS: Long) = timer.changed(atS)

    /** Runs for the app's life: reads while MiniMed is the source and an account is signed in. */
    fun start(scope: CoroutineScope) {
        scope.keep("carelink") { network.back.collect { retry() } }
        scope.keep("carelink") {
            phaseFlow.value =
                store.data
                    .first()
                    .newestS
                    .takeIf { it > 0 }
                    ?.let { Math.floorMod(it, CareLinkPoll.CADENCE_S).toInt() }
            combine(config.data, account.saved, waiting) { s, saved, w -> Triple(s, saved, w) }
                .distinctUntilChanged()
                .collectLatest { (s, saved, w) ->
                    val on = s != null && saved is CareLinkAccount.Saved.Readable && !saved.signedOut && !w
                    live.value = Live(null, network.online(), running = on)
                    if (on) {
                        try {
                            run()
                        } finally {
                            timer.stop()
                        }
                    }
                }
        }
    }

    private suspend fun run() {
        var failures = 0
        var margin = CareLinkPoll.MARGIN_S
        var first = true
        // a setting changed or the person picked again inside a 429's wait: it still stands
        timer.held()
        while (true) {
            timer.asking()
            val before = store.data.first().newestS
            val c =
                try {
                    withContext(io) { cycle(first) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("carelink: ${e.javaClass.simpleName}")
                    Cycle(CareLinkPoll.Outcome.Server)
                }
            val outcome = c.outcome ?: return
            first = first && outcome != CareLinkPoll.Outcome.Ok
            failures = if (outcome == CareLinkPoll.Outcome.Ok) 0 else failures + 1
            if (outcome != CareLinkPoll.Outcome.Ok) log("carelink: ${outcome.id}")
            live.value = live.value.copy(outcome = callOutcome(outcome), online = network.online())
            val now = clock.now().epochSecond
            val newest =
                store.data
                    .first()
                    .newestS
                    .takeIf { it > 0 }
            val next =
                CareLinkPoll.after(
                    outcome,
                    now,
                    newest,
                    fresh = newest != null && newest > before,
                    marginS = margin,
                    failures = failures,
                    retryAfterS = c.retryAfterS,
                )
            margin = next.marginS
            // null: only the person acts (signed out: Sign in again)
            timer.asked(outcome, next.atS, c.heardS)
            timer.await { live.value = live.value.copy(online = network.online()) }
        }
    }

    private fun callOutcome(o: CareLinkPoll.Outcome): CallOutcome =
        when (o) {
            CareLinkPoll.Outcome.Ok -> CallOutcome.Ok
            CareLinkPoll.Outcome.Network -> CallOutcome.Network
            CareLinkPoll.Outcome.Server -> CallOutcome.Server
            CareLinkPoll.Outcome.RateLimited -> CallOutcome.RateLimited
            CareLinkPoll.Outcome.Retired -> CallOutcome.Retired
            CareLinkPoll.Outcome.SignedOut -> CallOutcome.Refused
            CareLinkPoll.Outcome.NotShared -> CallOutcome.NotShared
        }

    private class Cycle(
        /** null = nothing to read (off, or no one picked). */
        val outcome: CareLinkPoll.Outcome?,
        val retryAfterS: Long? = null,
        /** The pump's last status in the answer (epoch s). */
        val heardS: Long? = null,
    )

    private fun outcomeOf(c: CareLinkCall): CareLinkPoll.Outcome =
        when (c) {
            CareLinkCall.Ok -> CareLinkPoll.Outcome.Ok
            CareLinkCall.Refresh, CareLinkCall.SignedOut -> CareLinkPoll.Outcome.SignedOut
            CareLinkCall.Retired, CareLinkCall.Changed -> CareLinkPoll.Outcome.Retired
            CareLinkCall.RateLimited -> CareLinkPoll.Outcome.RateLimited
            CareLinkCall.Server -> CareLinkPoll.Outcome.Server
            CareLinkCall.Network -> CareLinkPoll.Outcome.Network
        }

    /** One round: a working token, a care partner's links now and then, then display/message. */
    private suspend fun cycle(first: Boolean): Cycle {
        val s = config.data.first() ?: return Cycle(null)
        val a =
            when (val x = account.session()) {
                is CareLinkSession.Ready -> x.account
                CareLinkSession.SignedOut -> return Cycle(CareLinkPoll.Outcome.SignedOut)
                is CareLinkSession.RateLimited -> return Cycle(CareLinkPoll.Outcome.RateLimited, x.retryAfterS)
                CareLinkSession.Retired -> return Cycle(CareLinkPoll.Outcome.Retired)
                CareLinkSession.Failed -> return Cycle(CareLinkPoll.Outcome.Network)
            }
        var patient: String? = null
        if (a.carePartner) {
            val now = clock.now().epochSecond
            if (now - linksCheckedS >= LINKS_EVERY_S || s.patient.isEmpty()) {
                val (patients, r) = links(a)
                patients ?: return Cycle(outcomeOf(r.call), r.retryAfterS)
                if (s.patient.isEmpty() || patients.none { it.username == s.patient }) return Cycle(CareLinkPoll.Outcome.NotShared)
            }
            patient = s.patient
        }
        val whose = CareLinkState.whose(a.username, patient)
        val held = store.data.first().held
        if (held != whose) {
            // the readings this phone holds are another person's: deleted before this one's arrive (never mixed)
            if (held.isNotEmpty()) anotherPerson()
            // nor what the consumers haven't taken yet, and never over a person left meanwhile ([leavePerson])
            handing.withLock {
                if (store.data.first().confirm) return Cycle(null)
                dropWaiting()
                store.update { CareLinkState(held = whose, patients = it.patients) }
            }
        }
        val body = CareLinkParse.displayBody(if (a.carePartner) CareLinkRole.CarePartner else CareLinkRole.Patient, a.username, patient)
        val r = account.call(a) { access -> account.api.post(a.region.cumulus + "/display/message", body, access) }
        if (r.call != CareLinkCall.Ok) return Cycle(outcomeOf(r.call), r.retryAfterS)
        return handing.withLock { handOn(r.body, whose, patient, s.patient, first) }
    }

    /** With [handing]: what the answer [body] for [whose] brought, to the consumers and the state. */
    private suspend fun handOn(
        body: String,
        whose: String,
        patient: String?,
        picked: String,
        first: Boolean,
    ): Cycle {
        val st = store.data.first()
        // another person while this call ran: the earlier person's answer is dropped, never stored as theirs
        if (st.confirm || st.held != whose ||
            config.data
                .first()
                ?.patient
                .orEmpty() != picked
        ) {
            return Cycle(null)
        }
        val d = CareLinkParse.display(body, st.sensor, st.clocks) ?: return Cycle(CareLinkPoll.Outcome.Ok)
        val now = clock.now()
        aheadFlow.value = Instant.ofEpochSecond(d.lastUploadS).isAfter(now.plus(AHEAD))
        // the whole 24 h at the run's first answer, else what's new (a backfill after the blank is newer than the newest);
        // a newest an older build placed in the future (a pump clock ahead of the phone's) holds nothing back
        val from = if (first || st.newestS == 0L) Long.MIN_VALUE else minOf(st.newestS, d.lastUploadS) - OVERLAP_S
        val batch = d.readings.filter { it.t.epochSecond > from && !it.t.isAfter(now.plus(AHEAD)) }
        oldFlow.value = aheadFlow.value && batch.none { it.t.epochSecond >= d.lastUploadS - NEW_S }
        if (batch.isNotEmpty()) out.trySend(batch)
        val keepFrom = now.epochSecond - KEEP_PUMP_S
        // the pump's entries mirror the answer where it speaks: a stamp CareLink rewrote never leaves a copy
        val pumpEntries = CareLinkParse.reconcile(st.fromPump, d, keepFrom)
        // the pump's data for the hub; her boluses' details point at the treatments the log keeps
        val (pump, pumpMemory) = CareLinkPumpMap.update(d, st.pumpMemory)
        val pumpUpdate =
            pump?.let { u ->
                val kept = pumpEntries.kept.values.filter { it.kind == CareLinkTreatment.Kind.Rapid }
                val boluses =
                    u.boluses.map { b ->
                        val tid = b.treatment ?: return@map b
                        if (tid in pumpEntries.kept) return@map b
                        kept.firstOrNull { abs(it.t - b.t) <= CareLinkParse.SAME_ENTRY_S }?.let { b.copy(treatment = it.id) } ?: b
                    }
                u.copy(boluses = boluses)
            }
        if (pumpEntries.fresh.isNotEmpty()) treatmentsOut.trySend(pumpEntries.fresh)
        if (pumpEntries.gone.isNotEmpty()) goneOut.trySend(pumpEntries.gone)
        if (first || pumpEntries.fresh.isNotEmpty()) CareLinkAnswer.of(d, pumpEntries.kept.values)?.let { answersOut.trySend(it) }
        val newest = d.readings.maxOfOrNull { it.t.epochSecond }
        newest?.let { phaseFlow.value = Math.floorMod(it, CareLinkPoll.CADENCE_S).toInt() }
        store.update { x ->
            x.copy(
                name =
                    patient?.let { p ->
                        x.patients
                            .firstOrNull { it.username == p }
                            ?.name
                            ?.ifEmpty { null }
                    } ?: x.name,
                sensor = d.sensor ?: x.sensor,
                pumpMemory = pumpMemory,
                refill = x.refill.observe(d.pump?.takeUnless { d.blank }, now.epochSecond),
                fromPump = pumpEntries.kept,
                clocks = d.clocks,
                newestS = maxOf(minOf(x.newestS, d.lastUploadS + CareLinkParse.AHEAD_S), newest ?: 0L),
                lastUploadS = d.lastUploadS,
                blank = d.blank,
                received = if (from == Long.MIN_VALUE) batch.size else x.received,
            )
        }
        pumpUpdate?.let { u ->
            pumpPending.getAndUpdate { it?.let { older -> coalesce(older, u) } ?: u }
            pumpKick.trySend(Unit)
        }
        d.pump?.let { p ->
            val words =
                (
                    listOfNotNull(
                        p.shield,
                        if (p.suspended ==
                            true
                        ) {
                            "suspended"
                        } else {
                            null
                        },
                    ) + p.banners.map { it.type }
                ).joinToString(" ")
            if (words != said) log("carelink pump: $words")
            said = words
        }
        return Cycle(CareLinkPoll.Outcome.Ok, heardS = d.pump?.t)
    }

    /** A care partner's links read again: the active patients, or the call's outcome when it failed. */
    private suspend fun links(a: CareLinkAccount.Stored): Pair<List<CareLinkPatient>?, CareLinkAccount.Called> {
        val r = account.call(a) { access -> account.api.get(a.region.careLink + "/links/patients", access) }
        if (r.call != CareLinkCall.Ok) return null to r
        val patients = CareLinkParse.patients(r.body) ?: return null to r.copy(call = CareLinkCall.Changed)
        linksCheckedS = clock.now().epochSecond
        store.update { it.copy(patients = patients) }
        return patients to r
    }

    // MARK: the sign-in

    /** Discovery and the sign-in page for [country] (an ISO code): the page to open in the browser. */
    suspend fun begin(country: String): CareLinkBegin =
        withContext(io) {
            signInLock.withLock {
                pending = null
                val c = country.uppercase()
                val disc = account.api.get(CareLinkParse.discoverUrl(CareLinkParse.isUS(c))) ?: return@withLock failedBegin()
                if (disc.code != 200) return@withLock beginOf(disc.code)
                val region =
                    when (val f = CareLinkParse.parse(disc.body)?.let { CareLinkParse.discover(it, c) } ?: CareLinkFound.Changed) {
                        is CareLinkFound.Ok -> f.value
                        CareLinkFound.UnsupportedCountry -> return@withLock CareLinkBegin.UnsupportedCountry
                        CareLinkFound.Changed, CareLinkFound.BadHost -> return@withLock CareLinkBegin.Stopped
                    }
                val sso = account.api.get(region.sso) ?: return@withLock failedBegin()
                if (sso.code != 200) return@withLock beginOf(sso.code)
                val signIn =
                    when (val f = CareLinkParse.parse(sso.body)?.let(CareLinkParse::sso) ?: CareLinkFound.Changed) {
                        is CareLinkFound.Ok -> f.value
                        else -> return@withLock CareLinkBegin.Stopped
                    }
                val p = Pending(c, region, signIn, CareLinkAuth.random(48), CareLinkAuth.random(16))
                val page = account.api.page(CareLinkAuth.authorizeUrl(signIn, p.verifier, p.state)) ?: return@withLock CareLinkBegin.Stopped
                pending = p
                CareLinkBegin.Page(page, signIn.redirect.substringBefore(':'))
            }
        }

    private fun failedBegin() = if (network.online()) CareLinkBegin.Unreachable else CareLinkBegin.Offline

    private fun beginOf(code: Int) = if (code == 404 || code == 410) CareLinkBegin.Stopped else CareLinkBegin.Unreachable

    /**
     * The browser came back with [callback] (null = closed): the code swapped for tokens, saved only when CareLink accepts
     * them and says whose account it is; a care partner's patients read. The session it replaces ends at CareLink too.
     */
    suspend fun finish(callback: String?): CareLinkConnectResult =
        withContext(io) {
            signInLock.withLock {
                val p = pending ?: return@withLock CareLinkConnectResult.Cancelled
                if (callback == null) {
                    pending = null
                    return@withLock CareLinkConnectResult.Cancelled
                }
                when (val r = CareLinkAuth.redirect(callback, p.signIn.redirect, p.state)) {
                    is CareLinkRedirect.Ok -> {
                        pending = null
                        val before = waiting.first()
                        try {
                            swap(r.code, p)
                        } catch (e: Exception) {
                            // a sign-in that broke off never leaves the channel paused
                            wait(before)
                            throw e
                        }
                    }

                    is CareLinkRedirect.Refused -> {
                        pending = null
                        if (r.error == "access_denied") CareLinkConnectResult.Cancelled else CareLinkConnectResult.Refused
                    }

                    CareLinkRedirect.NotOurs -> {
                        CareLinkConnectResult.Cancelled
                    }

                    CareLinkRedirect.StateMismatch, CareLinkRedirect.NoCode -> {
                        pending = null
                        CareLinkConnectResult.Refused
                    }
                }
            }
        }

    private suspend fun swap(
        code: String,
        p: Pending,
    ): CareLinkConnectResult {
        val a = account.api.form(p.signIn.token, CareLinkAuth.tokenForm(p.signIn, code, p.verifier)) ?: return failedConnect()
        val tokens =
            when (val t = CareLinkParse.token(a.code, a.body, clock.now().epochSecond, retryAfterS = a.retryAfterS)) {
                is CareLinkTokenAnswer.Ok -> t.tokens
                CareLinkTokenAnswer.SignedOut -> return CareLinkConnectResult.Refused
                is CareLinkTokenAnswer.RateLimited -> return CareLinkConnectResult.RateLimited
                CareLinkTokenAnswer.Server -> return CareLinkConnectResult.Unreachable
                CareLinkTokenAnswer.Changed -> return CareLinkConnectResult.Stopped
            }
        val me = account.api.get(p.region.careLink + "/users/me", tokens.access) ?: return failedConnect()
        val who = CareLinkParse.me(me.code, me.body)
        val role = who.role
        if (who.call != CareLinkCall.Ok || role == null) return resultOf(who.call)
        // nothing is read until it's clear whose glucose this sign-in brings ([held]: another person waits for the OK)
        wait(true)
        withContext(NonCancellable) {
            if (account.current()?.username.let { it != null && it != who.username }) config.anotherAccount()
            // the session it replaces ends at CareLink too
            account.current()?.takeIf { !it.signedOut }?.let(account::revoke)
            account.save(
                CareLinkAccount.Stored(
                    country = p.country,
                    region = p.region,
                    signIn = p.signIn,
                    username = who.username,
                    role = role.id,
                    access = tokens.access,
                    refresh = tokens.refresh,
                    expiresAt = tokens.expiresAtS,
                ),
            )
        }
        timer.release()
        linksCheckedS = 0L
        val saved = config.data.first()?.patient
        val result =
            if (role == CareLinkRole.CarePartner) {
                connected(who.username, saved)
            } else {
                CareLinkConnectResult.Connected(who.username, role, emptyList(), "")
            }
        return held(result, signedIn = true)
    }

    private suspend fun wait(on: Boolean) = store.update { if (it.confirm == on) it else it.copy(confirm = on) }

    /**
     * The history this phone held is deleted (a change of whose glucose, someone else's from now on): the sign-in stays,
     * and nothing is read with it until the person says whose account it is ([confirm], or a new sign-in): it was the
     * other person's. What was read and not handed on yet goes too. Call it before the delete.
     */
    suspend fun leavePerson() {
        val account = account.current()?.takeIf { !it.signedOut }
        handing.withLock {
            store.update { CareLinkState(patients = it.patients, confirm = account != null) }
            dropWaiting()
        }
    }

    /** With [handing]: what was handed on and not taken yet goes. */
    private fun dropWaiting() {
        pumpPending.set(null)
        while (out.tryReceive().isSuccess) Unit
        while (treatmentsOut.tryReceive().isSuccess) Unit
        while (goneOut.tryReceive().isSuccess) Unit
        while (answersOut.tryReceive().isSuccess) Unit
    }

    /**
     * A sign-in that reads another person than the one this phone holds waits for the person's OK ([confirm]); so does
     * *Try again* with an account kept through a change of whose glucose (a new sign-in is the answer itself).
     */
    private suspend fun held(
        r: CareLinkConnectResult,
        signedIn: Boolean = false,
    ): CareLinkConnectResult {
        val asked = !signedIn && waiting.first()
        if (r !is CareLinkConnectResult.Connected || r.picked == null) {
            wait(asked)
            retry()
            return r
        }
        val held = store.data.first().held
        val whose = CareLinkState.whose(r.username, r.picked.takeIf { r.role == CareLinkRole.CarePartner })
        val another = asked || (held.isNotEmpty() && held != whose)
        if (!another) {
            config.setPatient(if (r.role == CareLinkRole.CarePartner) r.picked else "")
            wait(false)
            retry()
            return r
        }
        wait(true)
        return r.copy(another = true)
    }

    /** The person said yes to reading another person's glucose ([CareLinkConnectResult.Connected.another]), or picked one. */
    suspend fun confirm(patient: String) {
        val a = account.current() ?: return wait(false)
        val name =
            if (a.carePartner) {
                store.data
                    .first()
                    .patients
                    .firstOrNull { it.username == patient }
                    ?.name
                    .orEmpty()
            } else {
                ""
            }
        // whom to read first, then the go: never a call for the one before
        config.setPatient(if (a.carePartner) patient else "")
        store.update { it.copy(name = name, confirm = false) }
        retry()
    }

    /** *Try again* after no one shared: whom the care partner account follows now, the saved pick kept while shared. */
    suspend fun recheck(): CareLinkConnectResult =
        withContext(io) {
            val a =
                when (val s = account.session()) {
                    is CareLinkSession.Ready -> s.account
                    CareLinkSession.SignedOut -> return@withContext CareLinkConnectResult.Refused
                    is CareLinkSession.RateLimited -> return@withContext CareLinkConnectResult.RateLimited
                    CareLinkSession.Retired -> return@withContext CareLinkConnectResult.Stopped
                    CareLinkSession.Failed -> return@withContext failedConnect()
                }
            val r =
                if (a.carePartner) {
                    connected(a.username, config.data.first()?.patient)
                } else {
                    CareLinkConnectResult.Connected(a.username, CareLinkRole.Patient, emptyList(), "")
                }
            held(r)
        }

    /** A care partner's links: whom to read (the saved one while linked, the only one, several = choose). */
    private suspend fun connected(
        username: String,
        saved: String?,
    ): CareLinkConnectResult {
        val a = account.current() ?: return CareLinkConnectResult.Refused
        val (patients, r) = links(a)
        patients ?: return resultOf(r.call)
        if (patients.isEmpty()) return CareLinkConnectResult.NoOne
        var pick = CareLinkParse.pick(patients, saved)
        if (pick.why == CareLinkPick.Why.Gone) pick = CareLinkParse.pick(patients, null)
        return CareLinkConnectResult.Connected(username, CareLinkRole.CarePartner, patients, pick.pick)
    }

    private fun failedConnect() = if (network.online()) CareLinkConnectResult.Unreachable else CareLinkConnectResult.Offline

    private fun resultOf(c: CareLinkCall): CareLinkConnectResult =
        when (c) {
            CareLinkCall.Ok, CareLinkCall.Changed, CareLinkCall.Retired -> CareLinkConnectResult.Stopped
            CareLinkCall.Refresh, CareLinkCall.SignedOut -> CareLinkConnectResult.Refused
            CareLinkCall.RateLimited -> CareLinkConnectResult.RateLimited
            CareLinkCall.Server -> CareLinkConnectResult.Unreachable
            CareLinkCall.Network -> failedConnect()
        }

    /** Signs out: the session ended at CareLink (revoked), the item deleted; the readings and the pump's entries stay. */
    suspend fun signOut() =
        withContext(io + NonCancellable) {
            pending = null
            wait(false)
            account.current()?.takeIf { !it.signedOut }?.let(account::revoke)
            account.forget()
            config.anotherAccount()
            linksCheckedS = 0L
            store.update { it.copy(patients = emptyList()) }
            live.value = Live(online = network.online())
        }

    private fun ticker(): Flow<Instant> =
        kotlinx.coroutines.flow.flow {
            while (true) {
                emit(clock.now())
                kotlinx.coroutines.delay(TICK_MS)
            }
        }

    companion object {
        private const val TICK_MS = 30_000L
        private const val BUFFERED_BATCHES = 64

        /** How often a care partner's links are read again. */
        const val LINKS_EVERY_S = 1800L

        /** Each answer after the first keeps a little before the newest reading known. */
        private const val OVERLAP_S = 1800L
        private const val KEEP_PUMP_S = CareLinkState.KEEP_PUMP_DAYS * 86_400

        /** A reading stamped a little ahead (the phone's clock behind) still counts; the hub drops what is too far. */
        private val AHEAD: Duration = Duration.ofMinutes(5)

        /** A reading this close to CareLink's last upload is new: two of its readings. */
        private const val NEW_S = 600L
    }
}

/**
 * Two answers' pump updates the hub hasn't taken, as one that leaves the hub as taking both in turn would
 * ([PumpFeed.merge]): [newer]'s status and keys win, its covers clears the span rows of [older] it lacks, and the
 * covers is both spans when they meet (else the newer's: the older span's rows the hub has and it lacks then stay).
 */
internal fun coalesce(
    older: PumpUpdate,
    newer: PumpUpdate,
): PumpUpdate {
    val merged = PumpFeed(CareLinkPumpMap.INFO).merge(older).merge(newer).toUpdate()
    val a = older.covers
    val b = newer.covers
    val covers =
        when {
            a == null -> b
            b == null -> a
            a.from <= b.to && b.from <= a.to -> PumpSpan(minOf(a.from, b.from), maxOf(a.to, b.to))
            else -> b
        }
    return merged.copy(covers = covers)
}
