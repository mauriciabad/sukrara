// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.SourceRecord
import app.mauri.sukrara.core.data.carelink.CareLink
import app.mauri.sukrara.core.data.carelink.CareLinkParse
import app.mauri.sukrara.core.data.carelink.CareLinkPatient
import app.mauri.sukrara.core.data.carelink.CareLinkPoll
import app.mauri.sukrara.core.data.carelink.CareLinkPumpMap
import app.mauri.sukrara.core.data.carelink.CareLinkPumpMemory
import app.mauri.sukrara.core.data.carelink.CareLinkRole
import app.mauri.sukrara.core.data.carelink.CareLinkSeen
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.integrations.minimed.CareLinkAccount
import app.mauri.sukrara.integrations.minimed.CareLinkBegin
import app.mauri.sukrara.integrations.minimed.CareLinkChannel
import app.mauri.sukrara.integrations.minimed.CareLinkConfig
import app.mauri.sukrara.integrations.minimed.CareLinkConnectResult
import app.mauri.sukrara.integrations.minimed.CareLinkFeed
import app.mauri.sukrara.integrations.minimed.CareLinkSettings
import app.mauri.sukrara.integrations.minimed.CareLinkSource
import app.mauri.sukrara.integrations.minimed.CareLinkSourceState
import app.mauri.sukrara.integrations.minimed.CareLinkState
import app.mauri.sukrara.integrations.minimed.CareLinkTreatments
import app.mauri.sukrara.integrations.minimed.MiniMedPumpSource
import app.mauri.sukrara.integrations.nightscout.site.NsSensor
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs

/**
 * What is kept of CareLink: whose glucose it reads or read last ([held], [CareLinkState.whose]), whom the account follows, and what the
 * channel remembers of each person it read here, as the Mac keeps it. One person's is never taken for another's, nor lost by reading one.
 */
@Serializable
data class CareLinkKept(
    val held: String = "",
    val patients: List<CareLinkPatient> = emptyList(),
    /** By [CareLinkState.whose]; [CareLinkState.patients] is empty there. */
    val of: Map<String, CareLinkState> = emptyMap(),
)

/**
 * MiniMed through CareLink (docs/67 "The sources", "Medtronic's own page"): Android's [CareLinkChannel], [CareLinkSource],
 * [CareLinkTreatments] and [MiniMedPumpSource] behind the window's questions.
 *
 * - Whoever is read has a [Reader] of their own, from the moment their history is here until another's is to be: nothing of one person
 *   is ever on its way to another's readings, treatments or pump.
 * - A sign-in has a [Desk] of its own: whoever is read goes on until the new account is taken, and another person's waits there.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MiniMed(
    private val logic: Logic,
    /** Tests: a CareLink of this machine instead of Medtronic's (scheme, host). */
    private val server: Pair<String, String>?,
) {
    private val data = logic.data
    private val clock = logic.moment.clock
    private val io = DefaultDispatchers.io
    private val state: StateStore<CareLinkKept> =
        data.typedStore("carelink-source", CareLinkKept.serializer(), CareLinkKept(), CareLinkKept())
    private val http = client { addInterceptor { chain -> heard(chain) } }

    /** The account's file. */
    private val secure: SecureStore =
        object : SecureStore by data.secureStore {
            override suspend fun write(
                name: String,
                bytes: ByteArray,
            ) {
                noteReplaced()
                data.secureStore.write(name, bytes)
            }

            override suspend fun delete(name: String) {
                noteReplaced()
                data.secureStore.delete(name)
            }
        }
    private val account = CareLinkAccount(secure, CareLink(http, server), clock)

    /** In the context of what puts an account in another's place: the one that was there as its turn came, with the token it had by then. */
    private class Replaced : AbstractCoroutineContextElement(Replaced) {
        @Volatile var account: CareLinkAccount.Stored? = null

        companion object Key : CoroutineContext.Key<Replaced>
    }

    /** In the turn of the account's own writes: a token that was being renewed has been written. */
    private suspend fun noteReplaced() {
        currentCoroutineContext()[Replaced]?.let { it.account = account.current() }
    }

    /** One change of the account at a time. */
    private val turn = Mutex()

    private val now = MutableStateFlow<Reader?>(null)
    private val whom = MutableStateFlow<String?>(null)

    /** Whom it reads: the account and the person ([CareLinkState.whose]); null = nobody yet. It changes only once all of a change is on the disk. */
    val who: StateFlow<String?> get() = whom

    /** Somebody a sign-in ([desk]) or *Try again* found, who isn't read until the person says so. Only in memory: a new start has forgotten them. */
    private class Waiting(
        val id: String,
        val name: String,
        val desk: Desk? = null,
    )

    private val waiting = MutableStateFlow<Waiting?>(null)

    /** What is wrong with what this PC keeps of the account. */
    private val trouble = MutableStateFlow<String?>(null)

    /** When CareLink last answered about the glucose of whoever is read, in this run (epoch s). */
    val answeredAt: Flow<Long?> = now.flatMapLatest { it?.answered ?: flowOf(null) }

    /** CareLink asked to wait: until then by the clock (epoch s), and by the one that never jumps. */
    private val until = MutableStateFlow<Long?>(null)

    @Volatile private var heldMs = 0L

    private val held get() = heldMs > logic.moment.elapsedMs()

    /** The PC's clock less the one that never jumps. */
    @Volatile private var skew = skewNow()

    private fun skewNow() = clock.now().toEpochMilli() - logic.moment.elapsedMs()

    private fun log(line: String) = logic.log("carelink", line)

    private fun client(more: OkHttpClient.Builder.() -> Unit = {}): OkHttpClient =
        data.http.newBuilder().dispatcher(Dispatcher()).apply(more).build()

    @Volatile private var ending = false

    /**
     * The process ends: nothing more is asked, and a token that was being renewed is on the disk once this returns. One that is lost signs
     * the person out: CareLink takes the one before only once.
     */
    suspend fun ends() {
        ending = true
        // it waits for the renewal that is on its way; one of its own isn't asked for any more
        runCatching { account.session() }
    }

    /** What an answer of CareLink's says beside what is in it: that it came, or how long to wait. */
    private fun heard(chain: Interceptor.Chain): Response {
        if (ending) throw IOException("the process ends")
        val reader = now.value
        val answer = chain.proceed(chain.request())
        val at = clock.now().epochSecond
        if (answer.code == TOO_MANY) {
            val asks = answer.header("Retry-After")?.trim()?.toLongOrNull()
            val next = CareLinkPoll.after(CareLinkPoll.Outcome.RateLimited, at, null, false, CareLinkPoll.MARGIN_S, 1, asks).atS ?: at
            heldMs = logic.moment.elapsedMs() + (next - at) * 1_000
            until.value = next
        } else if (answer.isSuccessful && chain.request().url.encodedPath.endsWith(DISPLAY) && isTheirs(answer)) {
            reader?.answered?.value = at
        }
        return answer
    }

    /** It is about somebody's glucose, as the channel reads it: not an empty answer, nor a page that says something else. */
    private fun isTheirs(answer: Response): Boolean =
        runCatching { CareLinkParse.display(answer.peekBody(Long.MAX_VALUE).string()) }.getOrNull() != null

    // region whom it reads

    private val wear =
        checkNotNull(SourceRecord.wearSpec(SourceKind.MiniMed)).let { spec ->
            val id = SettingsSpec.SETTINGS.first { it.android == "state:${SourceKind.MiniMed.wear}" }.id
            logic.given.number(id).map { spec.coerce(it ?: spec.default).toInt() }
        }

    /** What [whom]'s channel keeps. It can't turn to anybody else, whatever account is signed in by then, nor write once they are left. */
    private inner class Theirs(private val whom: String?) : StateStore<CareLinkState> {
        @Volatile var over = false

        private fun of(s: CareLinkKept) = (whom?.let { s.of[it] } ?: CareLinkState()).copy(patients = s.patients)

        override val data: Flow<CareLinkState> = state.data.map(::of).distinctUntilChanged()

        override suspend fun update(transform: (CareLinkState) -> CareLinkState) =
            state.update { was ->
                val next = transform(of(was))
                check(!over && (next.held.isEmpty() || next.held == whom)) { "somebody else's" }
                val kept = was.copy(patients = next.patients)
                if (next.held.isEmpty()) kept else kept.copy(of = was.of + (next.held to next.copy(patients = emptyList())))
            }
    }

    private val config =
        object : CareLinkConfig {
            override val data: Flow<CareLinkSettings?> =
                logic.source.data
                    .map { r -> CareLinkSettings(r.careLinkCountry, r.careLinkPatient).takeIf { r.spec?.kind == SourceKind.MiniMed } }
                    .distinctUntilChanged()

            // whom to read is found by a channel apart ([Desk])
            override suspend fun setPatient(patient: String) = Unit
        }

    /** Everything that reads [whom] (null = nobody yet, so only how it goes is said). [last]: their newest reading from CareLink here (epoch s, 0 = none). */
    private inner class Reader(
        val whom: String?,
        last: Long,
    ) {
        private val parent = logic.scope.coroutineContext[Job]
        private val own = CoroutineScope(logic.scope.coroutineContext + SupervisorJob(parent))

        /** The calls: one that renews the token goes on to its end, also when nobody waits for it. */
        private val calls = CoroutineScope(logic.scope.coroutineContext + SupervisorJob(parent))
        private val theirs = Theirs(whom)
        val channel = CareLinkChannel(account, config, theirs, logic.network, clock, io, log = { log(it) }, wakes = logic.wakes)
        val over get() = theirs.over

        /** When CareLink last answered about their glucose (epoch s). */
        val answered = MutableStateFlow<Long?>(null)

        val health: Flow<OnlineHealth?> =
            combine(channel.health, until) { h, _ -> if (h == OnlineHealth.Connecting && held) OnlineHealth.RateLimited else h }.distinctUntilChanged()

        val glucose =
            CareLinkSource(
                CareLinkFeed(
                    health,
                    // with the PC's clock behind CareLink's, what is an hour old would look new, and a low in it ring
                    channel.readings.filter { !channel.old.value },
                    channel.phase,
                    channel.view.map { it.sensor }.distinctUntilChanged(),
                    channel.ahead,
                    channel.old,
                ),
                InMemory(CareLinkSourceState(last)),
                clock,
                combine(logic.spec, logic.source.data, wear) { s, r, w -> r.lifeOf(SourceKind.MiniMed, s).copy(wearMin = w) },
                { log(it) },
            )

        /** By how many minutes the PC's clock is behind CareLink's; null = it isn't. */
        val behind: StateFlow<Long?> =
            combine(channel.ahead, theirs.data.map { it.lastUploadS }.distinctUntilChanged()) { ahead, upload ->
                ((upload - clock.now().epochSecond) / 60).takeIf { ahead && it > 0 }
            }.stateIn(own, SharingStarted.Eagerly, null)

        private val status: StateFlow<SourceStatus> =
            combine(glucose.status, account.saved, trouble) { s, saved, wrong ->
                // nobody is signed in: no reading is missed
                if (saved == CareLinkAccount.Saved.None && wrong == null) SourceStatus.NotStarted else s
            }.stateIn(own, SharingStarted.Eagerly, if (signedIn()) SourceStatus.Connecting else SourceStatus.NotStarted)

        val source: ReadingSource =
            object : ReadingSource by glucose {
                override val status get() = this@Reader.status
            }

        fun start() {
            glucose.start(own)
            own.keep("minimed name") { state.data.map { nameIn(it, whom) }.distinctUntilChanged().collect { logic.hub.setName(SourceKind.MiniMed, it) } }
            if (whom != null) {
                CareLinkTreatments(
                    channel.treatments, channel.pumpEntries, flowOf(true), data.treatments, clock, { log(it) }, channel.gone, channel.answers,
                ).start(own)
                own.keep("minimed pump") { logic.pumpHub.attach(MiniMedPumpSource(channel)) }
            }
            calls.launch {
                // a wait CareLink asked for stands, also when another source was read in between
                while (held) delay(heldMs - logic.moment.elapsedMs())
                channel.start(calls)
            }
        }

        /** Nothing of theirs is stored any more once this returns. */
        suspend fun leave() {
            theirs.over = true
            calls.cancel()
            // what is on its way is of no use now; but never a token, for one that is renewed and not heard ends the session
            http.dispatcher.runningCalls().filter { it.request().header("Authorization") != null }.forEach { it.cancel() }
            own.coroutineContext[Job]?.cancelAndJoin()
        }
    }

    /** The source as it reads [w], whose history is here (null = nobody yet). The same person's goes on as it is. */
    suspend fun reads(w: Whom?): ReadingSource {
        now.value?.let { if (it.whom == w?.id && !it.over) return it.source }
        leave()
        if (w != null) {
            val open = stillOpen()
            state.update { s ->
                val theirs = s.of[w.id] ?: CareLinkState(held = w.id)
                val memory = open?.copy(battery = theirs.pumpMemory.battery) ?: theirs.pumpMemory
                s.copy(held = w.id, of = s.of + (w.id to theirs.copy(pumpMemory = memory)))
            }
        }
        val last = if (w == null) null else data.readings.spanOf(setOf(SourceId.CareLink)).last
        val next = Reader(w?.id, last?.epochSecond ?: 0)
        logic.hub.setName(SourceKind.MiniMed, nameIn(state.data.first(), w?.id))
        now.value = next
        next.start()
        return next.source
    }

    /**
     * What the pump's rows in the history that is here leave open, as its mapping remembers it; null = they can't be read. It says the end
     * only of what it knows of: a pause it had forgotten would last for good, and *Take insulin* show on top of the pump's own corrections.
     * What is on the disk of the pump counts, whichever account read it last and wherever the process was as it ended.
     */
    private suspend fun stillOpen(): CareLinkPumpMemory? =
        try {
            val rows = data.pumpStore.replay(CareLinkPumpMap.INFO.id, clock.now().epochSecond)
            CareLinkPumpMemory(
                modes =
                    rows?.modes.orEmpty().filter { it.end == null }
                        .associate { it.kind.id to CareLinkSeen(it.start, it.name, it.target, it.expectedEnd, it.by.id) },
                alarms = rows?.alarms.orEmpty().filter { it.cleared == null }.associate { it.kind.id to CareLinkSeen(it.t) },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("the pump's rows: ${e.javaClass.simpleName}")
            null
        }

    /** Whoever is read isn't from here on: another source is chosen, or another history is about to open. */
    suspend fun leave() {
        val was = now.value ?: return
        was.leave()
        now.compareAndSet(was, null)
        logic.hub.setName(SourceKind.MiniMed, null)
    }

    private suspend fun look() {
        val s = account.saved.value
        whom.value =
            when {
                // who it was is known from what is here of them
                s == CareLinkAccount.Saved.Unreadable || trouble.value != null -> state.data.first().held.ifEmpty { null }

                s !is CareLinkAccount.Saved.Readable -> null

                s.role == CareLinkRole.Patient -> CareLinkState.whose(s.username, null)

                else -> logic.source.data.first().careLinkPatient.ifEmpty { null }?.let { CareLinkState.whose(s.username, it) }
            }
    }

    /** Reads who is signed in; no network. */
    suspend fun load() {
        val wrong =
            try {
                account.load()
                if (account.saved.value == CareLinkAccount.Saved.Unreadable) troubled() else null
            } catch (e: IOException) {
                UNREADABLE
            }
        trouble.value = wrong
        look()
    }

    private suspend fun troubled(): String? =
        try {
            account.read()
            null
        } catch (e: SecretUnreadableException) {
            if (e.transient) UNREADABLE else LOST
        }

    private fun signedIn() = account.saved.value != CareLinkAccount.Saved.None || trouble.value != null

    fun start() {
        logic.scope.keep("carelink account") {
            while (true) {
                delay(AGAIN_MS)
                if (trouble.value == UNREADABLE) turn.withLock { load() }
            }
        }
    }

    /** The PC's clock was set: what waits by it begins anew, and so do the readings, of which the old clock left some out. */
    suspend fun clockSet() =
        turn.withLock {
            val before = skew
            skew = skewNow()
            if (abs(skew - before) < CLOCK_MS) return@withLock
            if (held) until.value = clock.now().epochSecond + (heldMs - logic.moment.elapsedMs()) / 1_000
            if (now.value != null) logic.readMiniMed(another = false, same = null) { leave() }
        }

    /** Nothing is kept of whom no history is of any more ([there]: whose there are, by [Whom.key]), and nobody is compared with them. */
    suspend fun forgetBut(there: Set<String>) =
        state.update { s ->
            fun stays(whose: String) = Whom(SourceKind.MiniMed, whose).key in there
            s.copy(held = s.held.takeIf(::stays).orEmpty(), of = s.of.filterKeys(::stays))
        }

    /** [id]'s name as CareLink gives it to whoever follows them; null = it gives none. */
    suspend fun nameOf(id: String): String? = nameIn(state.data.first(), id)

    private fun nameIn(
        s: CareLinkKept,
        whom: String?,
    ) = whom?.takeIf { follows(it) }?.let { w -> s.patients.firstOrNull { it.username == person(w) }?.name?.ifEmpty { null } }

    // endregion
    // region signing in

    /**
     * A channel that reads nothing: it signs in, with the new account in memory only until it is taken, or ([here]) looks whom the account
     * that is here follows. [read]: whom this PC reads; [saved]: the person picked among the account's.
     */
    private inner class Desk(
        read: String,
        saved: String,
        here: Boolean = false,
    ) {
        private val http = client()
        val account = if (here) this@MiniMed.account else CareLinkAccount(OneSecret(), CareLink(http, server), clock)
        private val state = InMemory(CareLinkState(held = read))
        val channel =
            CareLinkChannel(
                account,
                object : CareLinkConfig {
                    override val data = flowOf(CareLinkSettings(patient = saved))

                    override suspend fun setPatient(patient: String) = Unit
                },
                state,
                logic.network,
                clock,
                io,
                log = { log(it) },
            )

        suspend fun people(): List<CareLinkPatient> = state.data.first().patients

        /** [call], which ends at once when the person takes it back. */
        suspend fun <T> stopping(call: suspend CareLinkChannel.() -> T): T =
            coroutineScope {
                val stop =
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            awaitCancellation()
                        } finally {
                            http.dispatcher.cancelAll()
                        }
                    }
                try {
                    channel.call()
                } finally {
                    stop.cancel()
                }
            }
    }

    @Volatile private var desk: Desk? = null

    /** Counts the accounts that were taken. */
    @Volatile private var taken = 0

    /** What takes the last sign-in back; it is there until the person does something else with the account, and a minute at most. */
    private class Undo(
        val late: Job,
        /** There is no way back any more: the session it replaced ends at CareLink. */
        val done: () -> Unit,
        val back: suspend () -> Unit,
    )

    @Volatile private var undo: Undo? = null

    private fun settle() {
        val u = undo ?: return
        undo = null
        u.late.cancel()
        u.done()
    }

    /** The account as it is now: what it gives puts it back, whatever the sign-in that begins now did meanwhile. */
    fun asIs(): suspend () -> Unit {
        settle()
        val waited = waiting.value
        return {
            desk = null
            turn.withLock {
                if (waiting.value !== waited) drop()
                undo?.let {
                    undo = null
                    it.late.cancel()
                    it.back()
                }
            }
        }
    }

    /** Nobody waits any more; the session they were found with ends. */
    private suspend fun drop() {
        val w = waiting.value ?: return
        waiting.value = null
        w.desk?.account?.current()?.let(::end)
    }

    /** Ends the session of [a] at CareLink, behind what the person does. */
    private fun end(a: CareLinkAccount.Stored) {
        if (!a.signedOut) logic.scope.launch(io) { account.revoke(a) }
    }

    /** Null = done, else why not. */
    suspend fun answer(
        m: Question,
        says: (JsonObject?) -> Unit,
    ): String? =
        when (m) {
            is SignInPage -> page(m.region, says)
            is SignIn -> signIn(m.redirectedTo)
            is Retry -> retry()
            is Patient -> turn.withLock { patient(m.id, m.same) }
            is SignOut -> turn.withLock { signOut() }
            else -> "unknown"
        }

    /** The address of Medtronic's page, and what the one it ends at begins with. What it is checked by stays here ([desk]). */
    private suspend fun page(
        region: String?,
        says: (JsonObject?) -> Unit,
    ): String? {
        desk = null
        val r = logic.source.data.first()
        val country = region?.trim()?.ifEmpty { null } ?: r.careLinkCountry.ifEmpty { null } ?: return "noRegion"
        val d = Desk(read(), r.careLinkPatient)
        return when (val b = d.stopping { begin(country) }) {
            is CareLinkBegin.Page -> {
                desk = d
                val ends = b.url.toHttpUrlOrNull()?.queryParameter("redirect_uri") ?: "${b.scheme}:"
                says(Wire.encodeToJsonElement(PageToSignIn.serializer(), PageToSignIn(b.url, ends)).jsonObject)
                null
            }

            CareLinkBegin.Offline -> "offline"
            CareLinkBegin.Unreachable -> "unreachable"
            CareLinkBegin.UnsupportedCountry -> "noRegion"
            CareLinkBegin.Stopped -> "stopped"
        }
    }

    /** Whom this PC reads or read last; empty = nobody. */
    private suspend fun read() = whom.value ?: state.data.first().held

    /** With the address the page ended at. */
    private suspend fun signIn(redirectedTo: String?): String? {
        // no page of this run: its code can't be used
        val d = desk?.takeIf { redirectedTo != null } ?: return "refused"
        desk = null
        val before = taken
        // CareLink's answer is waited for also when the person takes it back: a login has one session, and this may be the only one now
        val asks = logic.scope.async { d.channel.finish(redirectedTo) }
        val r =
            try {
                asks.await()
            } catch (e: CancellationException) {
                logic.scope.launch { takenBack(d, asks, before) }
                throw e
            }
        // what it changes on the disk is done to its end; taken back meanwhile, it is put back then
        val so = withContext(NonCancellable) { turn.withLock { signedIn(d, r) } }
        currentCoroutineContext().ensureActive()
        return so
    }

    private suspend fun signedIn(
        d: Desk,
        r: CareLinkConnectResult,
    ): String? {
        val new = d.account.current() ?: return why(r)
        val old = account.current()
        val same = old?.let { sameLogin(it, new) } == true
        val saved = logic.source.data.first().careLinkPatient
        val found = (r as? CareLinkConnectResult.Connected)?.takeIf { it.another }?.let { Waiting(it.picked.orEmpty().ifEmpty { it.username }, nameOf(it), d) }
        drop()
        when {
            // CareLink ended the session before of the same login: the new one takes its place, whoever is to be read
            found != null && same -> {
                take(new, saved, d.people(), back = true)
                waiting.value = Waiting(found.id, found.name)
            }

            found != null -> waiting.value = found

            r is CareLinkConnectResult.Connected -> take(new, r.picked.orEmpty(), d.people(), back = true)

            r == CareLinkConnectResult.NoOne -> take(new, "", emptyList(), back = true)

            same -> {
                take(new, saved, state.data.first().patients, back = true)
                // who the account follows isn't known, and nobody needs it to go on
                if (whom.value != null) return null
            }

            else -> end(new)
        }
        return why(r)
    }

    private fun nameOf(r: CareLinkConnectResult.Connected) =
        r.patients.firstOrNull { it.username == r.picked }?.name.orEmpty().ifEmpty { r.picked.orEmpty().ifEmpty { r.username } }

    private fun sameLogin(
        a: CareLinkAccount.Stored,
        b: CareLinkAccount.Stored,
    ) = a.username == b.username && a.region == b.region

    /** The person took back a sign-in that CareLink was answering. */
    private suspend fun takenBack(
        d: Desk,
        asks: Deferred<CareLinkConnectResult>,
        before: Int,
    ) {
        runCatching { asks.await() }
        val new = d.account.current() ?: return
        turn.withLock {
            val old = account.current()
            if (old != null && !old.signedOut && taken == before && sameLogin(old, new)) {
                take(new, logic.source.data.first().careLinkPatient, state.data.first().patients, back = false)
            } else {
                end(new)
            }
        }
    }

    /**
     * [new] is the account from here on, and reads [patient] (of a care partner's; empty = nobody yet). [another]: another person's, as [same]
     * says ([Logic.choose]). [back]: it may still be taken back.
     */
    private suspend fun take(
        new: CareLinkAccount.Stored,
        patient: String,
        people: List<CareLinkPatient>,
        back: Boolean,
        another: Boolean = false,
        same: Boolean? = null,
    ) {
        settle()
        taken++
        val was = logic.source.data.first()
        val kept = state.data.first()
        val histories = logic.historiesAsIs(SourceKind.MiniMed)
        val replaced = Replaced()
        val whose = if (new.carePartner && patient.isEmpty()) null else CareLinkState.whose(new.username, patient)
        logic.readMiniMed(another, same, whose) { become(new, new.country, patient, replaced) { it.copy(patients = people) } }
        val old = replaced.account
        when {
            old != null && !old.signedOut && sameLogin(old, new) -> end(old)

            !back -> old?.let(::end)

            else -> {
                val ends: () -> Unit = { old?.let { end(it) } }
                val late =
                    logic.scope.launch {
                        delay(UNDO_MS)
                        undo = null
                        ends()
                    }
                undo =
                    Undo(late, ends) {
                        val last = Replaced()
                        val before: suspend () -> Unit = {
                            // what was remembered of each person meanwhile stands: it goes with what is on the disk of them
                            become(old, was.careLinkCountry, was.careLinkPatient, last) { it.copy(held = kept.held, patients = kept.patients) }
                        }
                        if (!histories(before)) logic.readMiniMed(another = false, same = null, change = before)
                        end(last.account ?: new)
                    }
            }
        }
    }

    /** What is on the disk of the account, in an order that never has one account with a person of another's. */
    private suspend fun become(
        a: CareLinkAccount.Stored?,
        country: String,
        patient: String,
        replaced: Replaced = Replaced(),
        knows: (CareLinkKept) -> CareLinkKept,
    ) {
        leave()
        logic.source.update { it.copy(careLinkPatient = "") }
        withContext(replaced) { if (a == null) account.forget() else account.save(a) }
        state.update(knows)
        logic.source.update { it.copy(careLinkCountry = country, careLinkPatient = patient) }
        trouble.value = null
        heldMs = 0
        until.value = null
        look()
    }

    // endregion
    // region the account that is here

    /** [id]: one of those the account follows, or who waits; null = who waits is forgotten. */
    private suspend fun patient(
        id: String?,
        same: Boolean?,
    ): String? {
        val w = waiting.value
        if (id == null) return drop().let { null }
        if (w != null && w.id == id && w.desk != null) {
            val new = w.desk.account.current() ?: return "unknown"
            waiting.value = null
            take(new, id.takeIf { new.carePartner }.orEmpty(), w.desk.people(), back = false, another = true, same = same)
            return null
        }
        val s = account.saved.value as? CareLinkAccount.Saved.Readable ?: return "unknown"
        if (s.role == CareLinkRole.Patient) return if (id == s.username) null else "unknown"
        if (state.data.first().patients.none { it.username == id }) return "unknown"
        if (w?.id == id) waiting.value = null
        settle()
        pick(id, same)
        return null
    }

    private suspend fun pick(
        id: String,
        same: Boolean?,
    ) {
        val another = logic.source.data.first().careLinkPatient != id
        val whose = (account.saved.value as? CareLinkAccount.Saved.Readable)?.let { CareLinkState.whose(it.username, id) }
        logic.readMiniMed(another, same, whose) {
            if (another) leave()
            logic.source.update { it.copy(careLinkPatient = id) }
            look()
        }
        now.value?.channel?.retry()
    }

    /** *Try again*: whom the account follows, and the glucose. */
    private suspend fun retry(): String? {
        // CareLink asked to wait
        if (held) return "rateLimited"
        if (trouble.value == UNREADABLE) turn.withLock { load() }
        if (trouble.value == UNREADABLE) return "unreadable"
        val before = taken
        val d = Desk(read(), logic.source.data.first().careLinkPatient, here = true)
        val r = d.channel.recheck()
        return turn.withLock {
            if (taken != before) return@withLock "changed"
            if (r is CareLinkConnectResult.Connected && r.role == CareLinkRole.CarePartner) {
                state.update { it.copy(patients = r.patients) }
                val picked = r.picked
                when {
                    picked == null -> Unit
                    r.another -> waiting.value = Waiting(picked, nameOf(r))
                    else -> pick(picked, same = null)
                }
            }
            if (r == CareLinkConnectResult.NoOne) state.update { it.copy(patients = emptyList()) }
            now.value?.channel?.retry()
            why(r)
        }
    }

    /** The readings and what the pump logged stay. */
    private suspend fun signOut(): String? {
        val chosen = logic.source.data.first().spec?.kind == SourceKind.MiniMed
        settle()
        desk = null
        drop()
        leave()
        Desk(read(), "", here = true).channel.signOut()
        logic.readMiniMed(another = false, same = null) {
            logic.people.update { it.changed() }
            become(null, logic.source.data.first().careLinkCountry, "") { it.copy(patients = emptyList()) }
        }
        if (chosen) logic.endMonitoring()
        return null
    }

    private fun why(r: CareLinkConnectResult): String? =
        when (r) {
            is CareLinkConnectResult.Connected -> null
            CareLinkConnectResult.Cancelled -> "cancelled"
            CareLinkConnectResult.Refused -> "refused"
            CareLinkConnectResult.Offline -> "offline"
            CareLinkConnectResult.Unreachable -> "unreachable"
            CareLinkConnectResult.RateLimited -> "rateLimited"
            CareLinkConnectResult.Stopped -> "stopped"
            CareLinkConnectResult.NoOne -> "noOne"
        }

    // endregion
    // region what the window sees

    /** How it goes; null = nobody is signed in. */
    val health: Flow<OnlineHealth?> =
        now.flatMapLatest { r -> r?.health ?: account.saved.map(::idle) }
            .combine(trouble) { h, wrong -> if (wrong != null) OnlineHealth.SignedOut else h }
            .distinctUntilChanged()

    /** While another source is read. */
    private fun idle(s: CareLinkAccount.Saved): OnlineHealth? =
        when (s) {
            CareLinkAccount.Saved.None -> null
            CareLinkAccount.Saved.Unreadable -> OnlineHealth.SignedOut
            is CareLinkAccount.Saved.Readable -> if (s.signedOut) OnlineHealth.SignedOut else OnlineHealth.Connecting
        }

    /** The PC's clock is behind CareLink's by so many minutes ([Why.clockBehind]); null = it isn't. */
    val clockBehind: Flow<Long?> = now.flatMapLatest { it?.behind ?: flowOf(null) }

    val sensorLife: Flow<NsSensor?> = now.flatMapLatest { it?.glucose?.sensorLife ?: flowOf(null) }

    /** The glucose is somebody's whom the account follows: a care partner's. */
    val someoneElse: Flow<Boolean> =
        combine(logic.spec, account.saved, whom) { s, saved, w ->
            s?.kind == SourceKind.MiniMed && ((saved as? CareLinkAccount.Saved.Readable)?.role == CareLinkRole.CarePartner || w != null && follows(w))
        }.distinctUntilChanged()

    /** As `sources` says it. */
    val setUp: Flow<SourceSetUp> =
        combine(
            combine(account.saved, trouble, whom, ::Triple),
            state.data,
            logic.source.data.map { it.careLinkCountry },
            combine(health, until, ::Pair),
            waiting,
        ) { (saved, wrong, w), s, country, (h, wait), found -> says(saved, wrong, w, s, country, h, wait, found) }.distinctUntilChanged()

    private fun says(
        saved: CareLinkAccount.Saved,
        wrong: String?,
        whom: String?,
        s: CareLinkKept,
        country: String,
        health: OnlineHealth?,
        wait: Long?,
        found: Waiting?,
    ): SourceSetUp {
        val r = saved as? CareLinkAccount.Saved.Readable
        val name = r?.username ?: whom?.takeIf { wrong != null }?.substringBefore('/')
        val partner = r?.role == CareLinkRole.CarePartner || name != null && whom != null && follows(whom)
        return SourceSetUp(
            kind = SourceKind.MiniMed.id,
            account = name,
            state = health?.name?.replaceFirstChar(Char::lowercase),
            people = if (partner) s.patients.map { Someone(it.username, it.name) } else emptyList(),
            last = whom?.let { s.of[it] }?.newestS?.takeIf { it > 0 },
            reads = whom?.let(::person),
            waits = found?.let { Waits(it.id, it.name, glucose = true, other = true) },
            held = s.held.ifEmpty { null }?.let(::person),
            trouble = wrong,
            until = wait?.takeIf { health == OnlineHealth.RateLimited },
            region = country.ifEmpty { null },
            follows = partner,
        )
    }

    // endregion

    /** A secret of its own, in memory. */
    private class OneSecret : SecureStore {
        @Volatile private var bytes: ByteArray? = null

        override suspend fun read(name: String) = bytes

        override suspend fun write(
            name: String,
            bytes: ByteArray,
        ) {
            this.bytes = bytes
        }

        override suspend fun delete(name: String) {
            bytes = null
        }
    }

    private class InMemory<T>(first: T) : StateStore<T> {
        private val now = MutableStateFlow(first)
        override val data: Flow<T> get() = now

        override suspend fun update(transform: (T) -> T) = now.update(transform)
    }

    companion object {
        private const val UNREADABLE = "unreadable"
        private const val LOST = "lost"
        private const val TOO_MANY = 429

        /** The call that brings the glucose. */
        private const val DISPLAY = "/display/message"
        private const val AGAIN_MS = 60_000L

        /** Longer than any *Cancel* that crossed the answer. */
        private const val UNDO_MS = 60_000L

        /** A clock that was only put right by a little changes nothing. */
        private const val CLOCK_MS = 60_000L

        /** The person of [CareLinkState.whose]: the one a care partner follows, or the account's own. */
        private fun person(whose: String) = whose.substringAfter('/')

        private fun follows(whose: String) = person(whose) != whose.substringBefore('/')

        /** [m] is about this source's account. */
        fun isOf(m: Question): Boolean =
            SourceKind.MiniMed.id ==
                when (m) {
                    is SignInPage -> m.kind
                    is SignIn -> m.kind
                    is Retry -> m.kind
                    is Patient -> m.kind
                    is SignOut -> m.kind
                    else -> null
                }
    }
}
