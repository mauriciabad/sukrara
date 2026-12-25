// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.data.DataModule
import app.mauri.sukrara.core.data.medtrum.EasyView
import app.mauri.sukrara.core.data.medtrum.EasyViewPoll
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpOf
import app.mauri.sukrara.core.model.pump.PumpPerson
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.integrations.medtrum.EasyViewPump
import app.mauri.sukrara.integrations.medtrum.EasyViewState
import app.mauri.sukrara.integrations.medtrum.EasyViewView
import app.mauri.sukrara.integrations.medtrum.EvSignIn
import app.mauri.sukrara.monitor.hub.PumpHubImpl
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import okhttp3.Dispatcher
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** EasyView asked to wait: when ([at], epoch s) and for how long ([forS]); 0 = it didn't. */
@Serializable
data class AskedToWait(
    val at: Long = 0,
    val forS: Long = 0,
) {
    /** What is left of it (s); a clock put back to before it was asked keeps nobody waiting. */
    fun left(now: Long): Long = if (now in at until at + forS) at + forS - now else 0
}

/**
 * EasyView's account (docs/67 "The sources", `pumps`): Android's [EasyViewPump] behind the window's questions. The pump it reads feeds
 * [hub] while a Medtrum is the pump in use ([used]), and EasyView is asked for it only once somebody said that it is the person's whose
 * glucose shows ([PumpWhose]). Until then only whom the account follows is asked, once: the question names them.
 */
class EasyViewAccount(
    private val data: DataModule,
    /** Tests: an EasyView of this machine instead of Medtrum's (scheme, host). */
    server: Pair<String, String>?,
    private val network: HostNetwork,
    private val clock: Clock,
    io: CoroutineDispatcher,
    elapsed: () -> Long,
    private val hub: PumpHubImpl,
    /** A Medtrum is the pump in use, or none was chosen. */
    private val used: Flow<Boolean>,
    /** Somebody said that the pump it reads is someone else's than whose glucose shows ([PumpWhose.others]): it isn't asked for. */
    others: Flow<Boolean>,
    private val log: (String) -> Unit,
) {
    /** What runs now is a sign-in: what it writes and what it asks are the person's doing. */
    private val signing: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }

    /** A sign-in put its account in the place of the one that was kept ([asIs]). */
    @Volatile private var put = false

    /** What a sign-out leaves in the account's place; null = nothing ([asIs]). */
    @Volatile private var instead: ByteArray? = null
    private val secure =
        object : SecureStore by data.secureStore {
            // called off or not, it is on the disk when `put` says so, and only then
            override suspend fun write(
                name: String,
                bytes: ByteArray,
            ): Unit = withContext(NonCancellable) {
                data.secureStore.write(name, bytes)
                if (signing.get()) put = true
            }

            override suspend fun delete(name: String) = instead?.let { data.secureStore.write(name, it) } ?: data.secureStore.delete(name)
        }

    /** Kept through a start: also whose pump is read may change meanwhile. */
    private val waits = data.typedStore("easyview-wait", AskedToWait.serializer(), AskedToWait(), AskedToWait())
    private val wait = MutableStateFlow(AskedToWait())

    /**
     * Its calls are its own: what the person does never waits for one that EasyView doesn't answer ([stop]). While EasyView asked to wait
     * none goes out, whoever asks and however often [pump] starts again: each has the same answer, with what is left of it. Only a person
     * who signs in is let through.
     */
    private val http =
        data.http
            .newBuilder()
            .dispatcher(Dispatcher())
            .addInterceptor { chain ->
                val left = if (signing.get()) 0L else wait.value.left(now())
                if (left > 0) waitStill(chain.request(), left) else chain.proceed(chain.request()).also { wait.value = askedBy(it) }
            }.build()

    private fun now() = clock.now().epochSecond

    private fun askedBy(r: Response): AskedToWait {
        if (r.code != TOO_MANY) return AskedToWait()
        return AskedToWait(now(), EasyViewPoll.wait("rateLimited", 0, r.header(RETRY_AFTER)?.trim()?.toLongOrNull()) ?: EasyViewPoll.RATE_LIMITED_MIN_S)
    }

    private fun waitStill(
        request: Request,
        s: Long,
    ): Response =
        Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(TOO_MANY)
            .message("asked to wait")
            .header(RETRY_AFTER, "$s")
            .body("".toResponseBody())
            .build()

    /** Its waits too: after a sleep the rules never wait for a pump (it is asked within half a minute, by the clock). */
    private val wakes = Wakes.none(elapsed)
    private val pump =
        EasyViewPump(
            secure,
            server?.let { (scheme, host) -> EasyView(http, scheme, host) } ?: EasyView(http),
            data.typedStore("medtrum-pump", EasyViewState.serializer(), EasyViewState(), EasyViewState()),
            clock,
            io,
            left = { hub.restart(it) },
            wakes = wakes,
            online = network::online,
        )
    val view: StateFlow<EasyViewView> get() = pump.view

    /** The pump it reads, by the hub's id; null = signed out, nobody to read yet, or another pump is in use. */
    val reads: Flow<String?> = combine(pump.pumps, used) { p, on -> p?.info?.id.takeIf { on } }.distinctUntilChanged()

    private val turn = Mutex()

    /** What is wrong with what this PC keeps of the account. */
    private val trouble = MutableStateFlow<String?>(null)

    /** The pump read now, and what the one before had said last: the view still has it. */
    private val before = MutableStateFlow<Pair<String?, Long?>>(null to null)

    /** As `sources` says it. */
    val setUp: Flow<SourceSetUp> = combine(pump.view, before, trouble, others, ::says).distinctUntilChanged()

    // region what this PC keeps

    private class Kept(
        val bytes: ByteArray?,
        val trouble: String?,
    )

    private suspend fun kept(): Kept =
        try {
            Kept(data.secureStore.read(EasyViewPump.NAME), null)
        } catch (e: SecretUnreadableException) {
            Kept(null, if (e.transient) UNREADABLE else LOST)
        } catch (e: IOException) {
            Kept(null, UNREADABLE)
        }

    /** Once, before anything is asked. */
    suspend fun open() {
        wait.value = waits.data.first()
        load()
    }

    /** Reads who is signed in; no network. */
    suspend fun load() {
        pump.load()
        trouble.value =
            when {
                pump.view.value.email.isNotEmpty() -> null
                else -> kept().let { it.trouble ?: LOST.takeIf { _ -> it.bytes != null } }
            }
    }

    /**
     * The account as it is now: what it gives puts it back, whatever a sign-in did meanwhile. One that couldn't be read for a moment is
     * there still, and good, unless the sign-in took its place.
     */
    suspend fun asIs(): suspend () -> Unit {
        val was = kept()
        put = false
        return {
            stop()
            turn.withLock {
                if (put) {
                    put = false
                    // in the turn of its calls, and in one step on the disk: none of them brings back the one called off
                    instead = was.bytes
                    try {
                        pump.signOut()
                    } finally {
                        instead = null
                    }
                    load()
                }
            }
        }
    }

    // endregion
    // region what the window asks

    /** Null = done, else why not. */
    suspend fun answer(m: Question): String? =
        when (m) {
            is SignIn -> signIn(m.account.orEmpty(), m.password.orEmpty(), m.region)
            is Retry -> retry()
            is Patient -> read(m.id)
            is SignOut -> signOut()
            else -> "unknown"
        }

    private suspend fun signIn(
        email: String,
        password: String,
        region: String?,
    ): String? {
        stop()
        return turn.withLock {
            val server = region?.takeIf { it in EasyView.HOSTS } ?: EasyView.DEFAULT_SERVER
            when (calledOff { withContext(signing.asContextElement(true)) { pump.signIn(email, password, server) } }) {
                EvSignIn.Done -> null.also { trouble.value = null }
                EvSignIn.Refused -> "refused"
                EvSignIn.RateLimited -> "rateLimited"
                EvSignIn.Unreachable -> "unreachable"
                EvSignIn.Offline -> "offline"
            }
        }
    }

    /** While the hub reads the pump, how the next call goes is said by `sources`. */
    private suspend fun retry(): String? {
        // EasyView asked to wait
        if (pump.view.value.health == OnlineHealth.RateLimited) return "rateLimited"
        val feeds = pump.view.value.pump?.let { it in hub.state.value.attached } == true
        stop()
        pump.retry()
        if (feeds) return null
        return when (pump.view.value.health) {
            OnlineHealth.Offline -> "offline"
            OnlineHealth.Unreachable -> "unreachable"
            OnlineHealth.RateLimited -> "rateLimited"
            OnlineHealth.SignedOut -> "refused"
            else -> null
        }
    }

    /** Nobody waits to be read here: whose pump it is is a question of its own ([PumpWhose]). */
    private suspend fun read(id: String?): String? {
        if (id == null) return null
        if (pump.view.value.people.none { it.uid == id }) return "unknown"
        stop()
        turn.withLock { pump.choose(id) }
        if (pump.view.value.uid != id) return "not_stored"
        offTheCard()
        nameTimer.kick()
        return null
    }

    private suspend fun signOut(): String? {
        stop()
        turn.withLock {
            pump.signOut()
            trouble.value = null
        }
        offTheCard()
        return null
    }

    /** Until nothing shows of a pump that is read no more. */
    private suspend fun offTheCard() {
        val now = pump.pumps.value?.info?.id
        withTimeoutOrNull(OFF_MS) { hub.state.first { s -> s.source?.id?.let { PumpPerson.of(it) != PumpOf.Account || it == now } ?: true } }
    }

    /** The call on its way ends now, as one that nobody answered. */
    private fun stop() = http.dispatcher.cancelAll()

    /** [call], which ends at once when the person takes it back. */
    private suspend fun <T> calledOff(call: suspend () -> T): T =
        coroutineScope {
            val over = AtomicBoolean()
            val stops =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        if (!over.get()) stop()
                    }
                }
            try {
                call()
            } finally {
                over.set(true)
                stops.cancel()
            }
        }

    // endregion
    // region behind them

    fun start(scope: CoroutineScope) {
        scope.keep("easyview pump") { feed() }
        scope.keep("easyview names") { names() }
        scope.keep("easyview account") { readable() }
        scope.keep("easyview wait") { wait.collect { w -> waits.update { w } } }
        scope.keep("easyview last") { pump.view.distinctUntilChangedBy { it.pump }.collect { before.value = it.pump to it.newest } }
        scope.keep("easyview log") { pump.view.map { it.health }.distinctUntilChanged().collect { log(it.name) } }
        scope.keep("easyview network") { network.back.collect { if (network.online() && pump.view.value.health in SILENT) pump.retry() } }
    }

    private suspend fun feed() =
        combine(pump.pumps, used) { p, on -> p.takeIf { on } }.distinctUntilChanged().collectLatest { p ->
            // one that is read no more doesn't come back at a start, also when the process ended as it left
            val there = data.pumpStore.attached().map { it.id } + hub.state.value.let { it.attached + it.withheld }
            for (id in there.toSet()) if (PumpPerson.of(id) == PumpOf.Account && id != p?.info?.id) hub.detach(id)
            p?.let { hub.attach(it) }
        }

    private val nameTimer = wakes.timer()

    /**
     * Whom the account follows, while the hub doesn't ask for the pump: asked once when nobody knows yet (a start, a sign-in whose second
     * call failed), and again as poll.json says after a failure, or when nobody shares a pump. While the hub asks, this does nothing.
     */
    private suspend fun names() =
        combine(pump.view, used, ::unknown).distinctUntilChanged().collectLatest { open ->
            if (!open) return@collectLatest
            nameTimer.running {
                var wait = if (pump.view.value.health == OnlineHealth.Connecting) 0L else waitS(1)
                var failures = 0
                while (true) {
                    nameTimer.await(wait, held = { pump.view.value.health == OnlineHealth.RateLimited })
                    turn.withLock { if (unknown(pump.view.value, true)) pump.lookUp() }
                    failures = if (pump.view.value.health in SILENT) failures + 1 else 0
                    wait = waitS(failures)
                }
            }
        }

    private fun unknown(
        v: EasyViewView,
        used: Boolean,
    ) = used && v.signedIn && v.health != OnlineHealth.Live && !(v.pick && v.uid == null)

    private fun waitS(failures: Int): Long =
        when (pump.view.value.health) {
            OnlineHealth.NotShared -> EasyViewPoll.NOT_SHARED_S
            OnlineHealth.RateLimited -> wait.value.left(now()).coerceAtLeast(1)
            else -> EasyViewPoll.wait("network", failures, null) ?: EasyViewPoll.EVERY_S
        }

    /** What can't be read now (another program holds the file) is tried again. */
    private suspend fun readable() =
        pump.view.map { it.email.isEmpty() }.distinctUntilChanged().collectLatest { none ->
            while (none) {
                turn.withLock { load() }
                if (trouble.value != UNREADABLE) break
                delay(AGAIN_MS)
            }
        }

    // endregion

    companion object {
        /** `pumps` names it as the pump it reads. */
        val KIND = PumpSystem.Medtrum.id

        private const val UNREADABLE = "unreadable"
        private const val LOST = "lost"
        private val SILENT = setOf(OnlineHealth.Offline, OnlineHealth.Unreachable)
        private const val AGAIN_MS = 60_000L
        private const val OFF_MS = 5_000L
        private const val TOO_MANY = 429
        private const val RETRY_AFTER = "Retry-After"

        /** [m] is about this account. */
        fun isOf(m: Question): Boolean =
            KIND ==
                when (m) {
                    is SignIn -> m.kind
                    is Retry -> m.kind
                    is Patient -> m.kind
                    is SignOut -> m.kind
                    else -> null
                }

        fun says(
            v: EasyViewView,
            before: Pair<String?, Long?>,
            trouble: String?,
            others: Boolean,
        ): SourceSetUp {
            if (v.email.isEmpty()) return SourceSetUp(kind = KIND, trouble = trouble)
            val listed = v.people.any { it.uid == v.uid }
            // someone's pump alone is offered; who is read stands there too
            val people = v.people.filter { it.pump || it.uid == v.uid }.map { Someone(it.uid, it.name) }
            val last = v.newest?.takeIf { !others && !v.noPump && before.first == v.pump && before.second != it }
            return SourceSetUp(
                kind = KIND,
                account = v.email,
                state =
                    when {
                        // their pump isn't read until somebody says whose it is: nothing is known to be wrong. Someone else's never is
                        v.health == OnlineHealth.Live && last == null && !v.noPump && !others -> OnlineHealth.Connecting
                        // chosen just now
                        v.health == OnlineHealth.NotShared && listed -> OnlineHealth.Connecting
                        else -> v.health
                    }.name.replaceFirstChar(Char::lowercase),
                // after a start their name is known before EasyView answers
                people = people.ifEmpty { listOfNotNull(v.uid?.takeIf { v.health != OnlineHealth.NotShared }?.let { Someone(it, v.name) }) },
                last = last,
                reads = v.uid?.takeIf { listed || v.health != OnlineHealth.NotShared },
                trouble = trouble,
                region = v.server,
                follows = true,
            )
        }
    }
}
