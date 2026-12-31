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
import app.mauri.sukrara.core.model.pump.PumpPerson
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.wake.SleepPoll
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** What the Medtrum source keeps between answers (typed state file `medtrum-pump`): the mapping's memory. */
@Serializable
data class EasyViewState(
    /** The pump id the memory is about ([EasyViewPump.idOf]; another account's or person's starts it over). */
    val pump: String? = null,
    val memory: EasyViewPumpMemory = EasyViewPumpMemory(),
    /** Only an actual activation with a matching fresh patch clock, never a replay of a running patch. */
    val activated: Long? = null,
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
 * whose pump among [people] ([uid], [name]) as the hub knows it ([pump]; null = nobody found yet), the pump's last data
 * ([newest], epoch s). [pick]: several people with a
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
    val pump: String? = null,
)

/**
 * THE Medtrum EasyView pump source (docs/54 I5; contracts/sources/medtrum; the Mac's `EasyViewPumpSource`): the
 * follower account (schema `pump.easyViewSecret`, the secure store: email, password, server, cookie, whose pump) and,
 * while the hub collects the pump ([pumps]: one per account and person it follows, so another's is another source the
 * hub knows nothing of: `PumpPerson`), the status call every 2 min with the failures' backoff (poll.json). Until somebody
 * says whose pump it is the hub doesn't collect it, so the sign-in and [lookUp] ask once for the names alone. A cookie EasyView stops taking signs in once more with the saved password; a
 * refused password is forgotten and never retried by itself (the page says *Sign in again*).
 */
class EasyViewPump(
    private val secure: SecureStore,
    private val api: EasyView,
    private val store: StateStore<EasyViewState>,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    /** Another person's pump is read now: the rows of the one before ([idOf]) go from the stores (`PumpHubImpl.restart`). */
    private val left: suspend (pump: String) -> Unit = {},
    /** Wakes a sleeping phone for the next call ([SleepPoll] says when): the pump's alarms reach the followers from here. */
    wakes: Wakes = Wakes.none { clock.now().toEpochMilli() },
    private val online: () -> Boolean,
) {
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
    private val timer = wakes.timer()
    private val viewFlow = MutableStateFlow(EasyViewView())
    val view: StateFlow<EasyViewView> = viewFlow.asStateFlow()

    private val pumpFlow = MutableStateFlow<PumpSource?>(null)

    /** The pump the account reads, for the hub; null = signed out, or whose it is isn't known yet. */
    val pumps: StateFlow<PumpSource?> = pumpFlow.asStateFlow()

    /** Reads the saved account (once at the app's load step). */
    suspend fun load() {
        val s = runCatching { read() }.getOrNull()
        show(s)
    }

    /** The account and its people, before anything is heard of the pump. */
    private fun EasyViewView.unheard() = copy(health = OnlineHealth.Connecting, newest = null, pick = false, noPump = false)

    private fun show(s: Stored?) {
        val id = s?.takeIf { it.password != null }?.let { idOf(it) }
        if (id != pumpFlow.value?.info?.id) pumpFlow.value = id?.let(::Reading)
        viewFlow.update {
            if (s == null) {
                EasyViewView()
            } else {
                val pump = idOf(s)
                // another person's pump: what the one before's said, or didn't, is never on the page as theirs
                val was = if (pump == it.pump) it else it.unheard()
                was.copy(
                    email = s.email,
                    server = s.server,
                    signedIn = s.password != null,
                    health = if (s.password == null) OnlineHealth.SignedOut else was.health,
                    uid = s.uid,
                    name = s.name,
                    pump = pump,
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

    /**
     * Signs in (the page's dialog): saved only when EasyView takes it; the same email keeps whose pump. The people it
     * follows are read at once, so the person can be asked by name.
     */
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
                    viewFlow.update { it.unheard() }
                    val s = Stored(e, password, server, l.cookie, old?.uid, old?.name.orEmpty())
                    write(s)
                    l.cookie
                        ?.let { c -> withContext(io) { api.status(server, c) } }
                        ?.body
                        ?.let { whose(s, it) }
                    kick()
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
     * *Sign out*: the account goes; the pump leaves the card (its stored rows stay as history). The memory stays: signing
     * in again with the same account ends a pause or stop that was open then, and another person's pump starts clean.
     */
    suspend fun signOut() =
        mutex.withLock {
            secure.delete(NAME)
            show(null)
        }

    /** *Try again* now: the pump while the hub reads it, else the names. */
    suspend fun retry() {
        kick()
        lookUp()
    }

    /** Whom the account follows, read once while the hub doesn't collect the pump (nobody said whose it is). */
    suspend fun lookUp() {
        if (collected > 0) return
        mutex.withLock { answer(reading = null) }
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
        kick()
    }

    /** One round's result: what was said, and the update for the hub. */
    private data class Round(
        val outcome: String,
        val retryAfterS: Long? = null,
        val update: PumpUpdate? = null,
    )

    @Volatile private var collected = 0

    /** Ask now, when the hub collects the pump: a kick left for later would be one call more at its start. */
    private fun kick() {
        if (collected > 0) timer.kick()
    }

    /** The pump [id] reads: it says nothing once the account reads another one. */
    private inner class Reading(
        id: String,
    ) : PumpSource {
        override val info: PumpSourceInfo = EasyViewPumpMap.INFO.copy(id = id)
        override val updates: Flow<PumpUpdate> = rounds(id)
    }

    private fun rounds(id: String): Flow<PumpUpdate> =
        flow {
            timer.running {
                var failures = 0
                var answeredS = clock.now().epochSecond
                while (true) {
                    val r = mutex.withLock { round(id) }
                    r.update?.let { emit(it) }
                    failures = if (r.outcome == "network" || r.outcome == "server") failures + 1 else 0
                    val nowS = clock.now().epochSecond
                    if (r.outcome == "ok") answeredS = nowS
                    val wait = EasyViewPoll.wait(r.outcome, failures, r.retryAfterS)
                    // a kick asks now (also mid-wait), unless EasyView asked to wait
                    val limited = r.outcome == "rateLimited"
                    timer.await(wait, SleepPoll.waitS(wait, nowS - answeredS, failures), held = { limited })
                }
            }
        }.onStart { collected++ }.onCompletion { collected-- }

    private fun health(o: EvOutcome): OnlineHealth =
        when (o) {
            EvOutcome.RateLimited -> OnlineHealth.RateLimited
            EvOutcome.Refused, EvOutcome.Expired -> OnlineHealth.SignedOut
            else -> if (online()) OnlineHealth.Unreachable else OnlineHealth.Offline
        }

    /** [body]'s people on the page and whose pump is read ([EasyView.pick]), saved; null = nobody yet. */
    private suspend fun whose(
        s: Stored,
        body: JsonObject,
    ): Stored? {
        val people = EasyView.people(body)
        val uid = EasyView.pick(people, s.uid)
        if (uid == null) {
            viewFlow.update {
                it.copy(health = OnlineHealth.NotShared, people = people, pick = people.count { p -> p.pump } > 1, noPump = false)
            }
            return null
        }
        val now = s.copy(uid = uid, name = people.firstOrNull { it.uid == uid }?.name.orEmpty())
        // another person is another pump: it leaves the hub with this, before anything of theirs is read
        if (now != s) write(now)
        viewFlow.update {
            it.copy(health = OnlineHealth.Live, people = people, pick = false, noPump = EasyView.pumpStatus(body, uid) == null)
        }
        return now
    }

    /** Asks EasyView and hands its answer to [reading] (null = only whose pump); what went wrong as [Round]. */
    private suspend fun answer(reading: (suspend (Stored, JsonObject) -> Round)?): Round {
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
        val now = whose(s.copy(cookie = cookie), body) ?: return Round("notShared")
        return reading?.invoke(now, body) ?: Round("ok")
    }

    private suspend fun round(id: String): Round =
        answer { s, body ->
            // the account reads another person since this one was attached: theirs is never said as this one's
            if (idOf(s) != id) return@answer Round("notShared")
            val kept = store.data.first()
            val st =
                if (kept.pump == id) {
                    kept
                } else {
                    // the rows go first: an app that ends in between still has the one before here, and drops them at its next start
                    kept.pump?.let { left(it) }
                    EasyViewState(id).also { fresh -> store.update { fresh } }
                }
            val ps = EasyView.pumpStatus(body, s.uid!!) ?: return@answer Round("notShared")
            val (u, m) = EasyViewPumpMap.update(ps, st.memory)
            val activated = EasyViewPumpMap.activation(ps, u, st.memory)
            store.update { EasyViewState(id, m, activated) }
            viewFlow.update { it.copy(newest = u?.status?.t ?: it.newest) }
            Round("ok", update = u)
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

    companion object {
        /** The secure store's name (schema `pump.easyViewSecret`). */
        val NAME = SettingsSpec.Keys.EASY_VIEW_PUMP
        private val json = Json { ignoreUnknownKeys = true }

        /** The hub's id for the pump account [email] reads of [uid] (`medtrum:…`): another account or person is another one. */
        fun idOf(
            email: String,
            uid: String,
        ): String = PumpPerson.id(EasyViewPumpMap.INFO.id, "${email.trim().lowercase()}/$uid")

        private fun idOf(s: Stored): String? = s.uid?.let { idOf(s.email, it) }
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
