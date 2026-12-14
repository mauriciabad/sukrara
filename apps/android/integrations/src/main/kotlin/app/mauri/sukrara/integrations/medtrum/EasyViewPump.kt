// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.medtrum

import app.mauri.sukrara.core.data.medtrum.EasyView
import app.mauri.sukrara.core.data.medtrum.EasyViewPoll
import app.mauri.sukrara.core.data.medtrum.EasyViewPumpMap
import app.mauri.sukrara.core.data.medtrum.EasyViewPumpMemory
import app.mauri.sukrara.core.data.medtrum.EvOutcome
import app.mauri.sukrara.core.data.medtrum.EvPerson
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the Medtrum source keeps between answers (typed state file `medtrum-pump`): the mapping's memory. */
@Serializable
data class EasyViewState(
    /** Whose pump the memory is about (a new person starts it over). */
    val uid: String? = null,
    val memory: EasyViewPumpMemory = EasyViewPumpMemory(),
)

/** A sign-in's result, as the sign-in dialog says it. */
enum class EvSignIn {
    Done,
    Refused,
    RateLimited,
    Unreachable,
    Offline,
}

/**
 * What Settings › Insulin pump › Medtrum EasyView shows: the account ([email] empty = none), the server, the health,
 * whose pump among [people] ([uid], [name]), the pump's last data ([newest], epoch s). [pick]: several people with a
 * pump and none chosen; [noPump]: the person chosen sends no pump data.
 */
data class EasyViewView(
    val email: String = "",
    val server: String = EasyView.DEFAULT_SERVER,
    val signedIn: Boolean = false,
    val health: OnlineHealth = OnlineHealth.Connecting,
    val people: List<EvPerson> = emptyList(),
    val uid: String? = null,
    val name: String = "",
    val newest: Long? = null,
    val pick: Boolean = false,
    val noPump: Boolean = false,
)

/**
 * THE Medtrum EasyView pump source (docs/54 I5; contracts/sources/medtrum; the Mac's `EasyViewPumpSource`): the
 * follower account (schema `pump.easyViewSecret`, the secure store: email, password, server, cookie, whose pump) and,
 * while the hub collects [updates] (the app attaches it while an account is signed in), the status call every 2 min
 * with the failures' backoff (poll.json). A cookie EasyView stops taking signs in once more with the saved password; a
 * refused password is forgotten and never retried by itself (the page says *Sign in again*).
 */
class EasyViewPump(
    private val secure: SecureStore,
    private val api: EasyView,
    private val store: StateStore<EasyViewState>,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    /**
     * Another person's pump is read now (*Whose pump*, another account): the hub drops this source's rows before their
     * first update (`PumpHubImpl.restart`), so the one before's insulin, modes and parts never show as theirs.
     */
    private val newPerson: suspend () -> Unit = {},
    private val online: () -> Boolean,
) : PumpSource {
    override val info: PumpSourceInfo = EasyViewPumpMap.INFO

    @Serializable
    private data class Stored(
        val email: String,
        /** null: EasyView refused it; sign in again. */
        val password: String? = null,
        val server: String = EasyView.DEFAULT_SERVER,
        val cookie: String? = null,
        val uid: String? = null,
        val name: String = "",
    ) {
        override fun toString() = "Stored(***)"
    }

    private val mutex = Mutex()
    private val kicks = Channel<Unit>(Channel.CONFLATED)
    private val viewFlow = MutableStateFlow(EasyViewView())
    val view: StateFlow<EasyViewView> = viewFlow.asStateFlow()

    /** An account with a password: the app attaches the source while this is true. */
    private val onFlow = MutableStateFlow(false)
    val on: StateFlow<Boolean> = onFlow.asStateFlow()

    /** Reads the saved account (once at the app's load step). */
    suspend fun load() {
        val s = runCatching { read() }.getOrNull()
        show(s)
    }

    private fun show(s: Stored?) {
        onFlow.value = s?.password != null
        viewFlow.update {
            if (s == null) {
                EasyViewView()
            } else {
                it.copy(
                    email = s.email,
                    server = s.server,
                    signedIn = s.password != null,
                    health = if (s.password == null) OnlineHealth.SignedOut else it.health,
                    uid = s.uid,
                    name = s.name,
                )
            }
        }
    }

    private suspend fun read(): Stored? {
        val bytes = secure.read(NAME) ?: return null
        return try {
            json.decodeFromString(Stored.serializer(), bytes.decodeToString())
        } catch (e: IllegalArgumentException) {
            throw SecretUnreadableException(NAME, transient = false, cause = e)
        }
    }

    private suspend fun write(s: Stored) {
        secure.write(NAME, json.encodeToString(Stored.serializer(), s).encodeToByteArray())
        show(s)
    }

    /** Signs in (the page's dialog): saved only when EasyView takes it; the same email keeps whose pump. */
    suspend fun signIn(
        email: String,
        password: String,
        server: String,
    ): EvSignIn =
        mutex.withLock {
            val e = email.trim()
            val l = withContext(io) { api.login(server, e, password) }
            when (l.outcome) {
                EvOutcome.Ok -> {
                    val old = runCatching { read() }.getOrNull()?.takeIf { it.email.equals(e, ignoreCase = true) }
                    viewFlow.update { it.copy(health = OnlineHealth.Connecting, newest = null, pick = false, noPump = false) }
                    write(Stored(e, password, server, l.cookie, old?.uid, old?.name.orEmpty()))
                    kicks.trySend(Unit)
                    EvSignIn.Done
                }

                EvOutcome.Refused -> {
                    EvSignIn.Refused
                }

                EvOutcome.RateLimited -> {
                    EvSignIn.RateLimited
                }

                else -> {
                    if (online()) EvSignIn.Unreachable else EvSignIn.Offline
                }
            }
        }

    /**
     * *Sign out*: the account goes; the pump leaves the card (its stored rows stay as history). Whose pump and the memory
     * stay: signing in again ends a pause or stop that was open then, and another person's pump starts clean.
     */
    suspend fun signOut() =
        mutex.withLock {
            secure.delete(NAME)
            show(null)
        }

    /** *Try again* now. */
    fun retry() {
        kicks.trySend(Unit)
    }

    /** Whose pump among the account's people. */
    suspend fun choose(uid: String) {
        mutex.withLock {
            val s = runCatching { read() }.getOrNull() ?: return@withLock
            val name =
                viewFlow.value.people
                    .firstOrNull { it.uid == uid }
                    ?.name
                    .orEmpty()
            write(s.copy(uid = uid, name = name))
        }
        kicks.trySend(Unit)
    }

    /** One round's result: what was said, and the update for the hub. */
    private data class Round(
        val outcome: String,
        val retryAfterS: Long? = null,
        val update: PumpUpdate? = null,
    )

    override val updates: Flow<PumpUpdate> =
        flow {
            var failures = 0
            while (true) {
                val r = mutex.withLock { round() }
                r.update?.let { emit(it) }
                failures = if (r.outcome == "network" || r.outcome == "server") failures + 1 else 0
                waitFor(EasyViewPoll.wait(r.outcome, failures, r.retryAfterS))
            }
        }

    private fun health(o: EvOutcome): OnlineHealth =
        when (o) {
            EvOutcome.RateLimited -> OnlineHealth.RateLimited
            EvOutcome.Refused, EvOutcome.Expired -> OnlineHealth.SignedOut
            else -> if (online()) OnlineHealth.Unreachable else OnlineHealth.Offline
        }

    private suspend fun round(): Round {
        val s =
            try {
                read()
            } catch (e: SecretUnreadableException) {
                null
            }
        if (s?.password == null) {
            show(s)
            return Round("refused")
        }
        var cookie = s.cookie
        var answer = cookie?.let { c -> withContext(io) { api.status(s.server, c) } }
        if (answer == null || answer.outcome == EvOutcome.Expired) {
            // no cookie yet, or EasyView stopped taking it: sign in once with the saved password
            val l = withContext(io) { api.login(s.server, s.email, s.password) }
            if (l.outcome == EvOutcome.Refused) {
                write(s.copy(password = null, cookie = null))
                viewFlow.update { it.copy(health = OnlineHealth.SignedOut) }
                return Round("refused")
            }
            if (l.outcome != EvOutcome.Ok) return failed(l.outcome, l.retryAfterS)
            cookie = l.cookie
            write(s.copy(cookie = cookie))
            answer = withContext(io) { api.status(s.server, cookie!!) }
        }
        if (answer.outcome != EvOutcome.Ok) {
            if (answer.outcome == EvOutcome.Expired) write(s.copy(cookie = null))
            return failed(answer.outcome, answer.retryAfterS)
        }
        val body = answer.body!!
        val people = EasyView.people(body)
        val uid = EasyView.pick(people, s.uid)
        if (uid == null) {
            viewFlow.update {
                it.copy(health = OnlineHealth.NotShared, people = people, pick = people.count { p -> p.pump } > 1, noPump = false)
            }
            return Round("notShared")
        }
        val name = people.firstOrNull { it.uid == uid }?.name.orEmpty()
        if (uid != s.uid || name != s.name) write(s.copy(cookie = cookie, uid = uid, name = name))
        val kept = store.data.first()
        // another person's pump (with data or not yet): the rows of the one before go first, their memory with them
        val st =
            if (kept.uid == uid) {
                kept
            } else {
                if (kept.uid != null) newPerson()
                EasyViewState(uid).also { fresh -> store.update { fresh } }
            }
        val ps = EasyView.pumpStatus(body, uid)
        if (ps == null) {
            viewFlow.update { it.copy(health = OnlineHealth.Live, people = people, pick = false, noPump = true) }
            return Round("notShared")
        }
        val (u, m) = EasyViewPumpMap.update(ps, st.memory)
        store.update { EasyViewState(uid, m) }
        viewFlow.update {
            it.copy(
                health = OnlineHealth.Live,
                people = people,
                pick = false,
                noPump = false,
                newest = u?.status?.t ?: it.newest,
            )
        }
        return Round("ok", update = u)
    }

    private fun failed(
        o: EvOutcome,
        retryAfterS: Long?,
    ): Round {
        viewFlow.update { it.copy(health = health(o)) }
        return Round(
            when (o) {
                EvOutcome.RateLimited -> "rateLimited"
                EvOutcome.Network -> "network"
                else -> "server"
            },
            retryAfterS,
        )
    }

    /** Waits [seconds] (null = until a kick); a kick asks now (also mid-wait), unless EasyView asked to wait. */
    private suspend fun waitFor(seconds: Long?) {
        val limited = viewFlow.value.health == OnlineHealth.RateLimited
        if (seconds == null) {
            kicks.receive()
            return
        }
        val until = clock.now().epochSecond + seconds
        while (true) {
            val left = until - clock.now().epochSecond
            if (left <= 0) return
            val kicked = withTimeoutOrNull(minOf(left, TICK_S) * 1000) { kicks.receive() } != null
            if (kicked && !limited) return
        }
    }

    companion object {
        /** The secure store's name (schema `pump.easyViewSecret`). */
        val NAME = SettingsSpec.Keys.EASY_VIEW_PUMP
        private const val TICK_S = 30L
        private val json = Json { ignoreUnknownKeys = true }
    }
}

/** The state in memory only (tests, previews; the app passes its typed state file). */
class InMemoryEasyViewState : StateStore<EasyViewState> {
    private val flow = MutableStateFlow(EasyViewState())
    override val data: Flow<EasyViewState> = flow

    override suspend fun update(transform: (EasyViewState) -> EasyViewState) {
        flow.value = transform(flow.value)
    }
}
