// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.omnipod

import android.content.Context
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.omnipod.Omnipod5Diagnostic
import app.mauri.sukrara.core.model.omnipod.Omnipod5Post
import app.mauri.sukrara.core.model.omnipod.Omnipod5Read
import app.mauri.sukrara.core.model.omnipod.Omnipod5State
import app.mauri.sukrara.core.model.omnipod.Omnipod5Words
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.integrations.minimed.ListenerAccess
import app.mauri.sukrara.integrations.minimed.ListenerKeeper
import app.mauri.sukrara.integrations.minimed.MiniMedFeed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The hand-off from the notification listener (`MiniMedListener`, which reads MiniMed Mobile and Omnipod 5) to the
 * Omnipod 5 source: whether the source wants the listener bound ([wanted]: the reader is on; null until it knows) and
 * where posts go ([receiver]). Calls come on the listener's looper and only hand off.
 */
object Omnipod5Feed {
    interface Receiver {
        /** A post of Omnipod 5 ([pkg]: its package, or the debug stand-in), [key] = the notification's key. */
        fun posted(
            pkg: String,
            key: String,
            post: Omnipod5Post,
        )

        /** The post [key] went away (dismissed on the phone or by the app). */
        fun removed(key: String)

        /** Omnipod 5's posts showing now ([keys]), handed again at the listener's connect. */
        fun showing(keys: Set<String>)
    }

    val wanted = MutableStateFlow<Boolean?>(null)

    @Volatile var receiver: Receiver? = null
}

/** What the phone tells the Omnipod 5 source (Android's; a fake in tests). */
interface Omnipod5Phone {
    /** The package read (Omnipod 5, or the debug stand-in), null = none installed. */
    fun installed(): String?

    fun versionCode(pkg: String): Long?

    fun versionName(pkg: String): String?

    /** When [pkg] was installed (ms); an update keeps it. */
    fun installedAt(pkg: String): Long?

    fun accessGranted(): Boolean

    fun restriction(): AccessRestriction

    /** [pkg]'s words at [versionCode] (on [worker]), null when they can't be read. */
    fun words(
        pkg: String,
        versionCode: Long,
    ): Omnipod5Words?

    /** The listener is bound. */
    val connected: StateFlow<Boolean>

    val worker: CoroutineDispatcher

    fun rebind()

    fun toggle()
}

/** [Omnipod5Phone] on Android: the package manager, Sukrara's notification access, the listener's looper. */
class AndroidOmnipod5Phone(
    private val context: Context,
    private val access: ListenerAccess = ListenerAccess(context),
) : Omnipod5Phone {
    private val loader = Omnipod5Loader(context)

    override fun installed(): String? = Omnipod5App.installed(context.packageManager)

    override fun versionCode(pkg: String): Long? = Omnipod5App.versionCode(context.packageManager, pkg)

    override fun versionName(pkg: String): String? = Omnipod5App.versionName(context.packageManager, pkg)

    override fun installedAt(pkg: String): Long? = Omnipod5App.installedAt(context.packageManager, pkg)

    override fun accessGranted(): Boolean = access.granted()

    override fun restriction(): AccessRestriction = access.restriction()

    override fun words(
        pkg: String,
        versionCode: Long,
    ): Omnipod5Words? = loader.load(pkg, versionCode)

    override val connected: StateFlow<Boolean> = MiniMedFeed.connected

    override val worker: CoroutineDispatcher get() = MiniMedFeed.dispatcher

    override fun rebind() = access.rebind()

    override fun toggle() = access.toggle()
}

/**
 * What Settings › Source › Omnipod 5 shows: the reader [on] (it is the pump chosen), Omnipod 5's version installed (null = not on this
 * phone), the notification access ([access]; [restricted] = Android may block it, an install from a file), the
 * listener bound ([connected]), whether its words loaded ([words]: null = not looked yet), the status line last read,
 * the newest open alarm's title and the newest post's time (epoch s, null = none yet).
 */
data class Omnipod5View(
    val on: Boolean = false,
    val installed: String? = null,
    val access: Boolean = false,
    val restricted: Boolean = false,
    val connected: Boolean = false,
    val words: Boolean? = null,
    val status: Omnipod5Status? = null,
    val alarm: String? = null,
    val lastPostS: Long? = null,
)

/**
 * The Omnipod 5 pump source (docs/54 I4, #292): while it is the pump chosen ([on], schema `source.pump`), Omnipod 5's posts
 * on this phone, read with the app's own words ([Omnipod5Read]), feed the pump hub ([pump]): the status line's mode and
 * active insulin, its alarms until their post goes. Every post not read whole writes one diagnostic line (digits
 * masked), once per distinct line in this process. Read-only: it never acts on a notification.
 *
 * Its posts don't say whose pump it is (docs/44 "Whose pump"). An app removed and installed again is the one sign that
 * another person may have set it up: [again], before anything of it is read.
 */
class Omnipod5Source(
    private val phone: Omnipod5Phone,
    private val store: StateStore<Omnipod5Memory>,
    private val on: Flow<Boolean>,
    private val clock: Clock,
    private val log: (String) -> Unit = {},
    /** The app is another installation than the one read before: what was said of it doesn't hold. */
    private val again: suspend () -> Unit = {},
) : Omnipod5Feed.Receiver {
    private sealed interface Event {
        data class Posted(
            val pkg: String,
            val key: String,
            val post: Omnipod5Post,
        ) : Event

        data class Removed(
            val key: String,
        ) : Event

        data class Showing(
            val keys: Set<String>,
        ) : Event

        data object Refresh : Event
    }

    private val events = Channel<Event>(Channel.UNLIMITED)
    private val updates = MutableSharedFlow<PumpUpdate>(replay = 1, extraBufferCapacity = 16)
    private val viewFlow = MutableStateFlow(Omnipod5View())
    private val logged = LinkedHashSet<String>()
    private var wanted = false
    private val keeper = ListenerKeeper({ phone.accessGranted() }, phone.connected, { phone.rebind() }, { phone.toggle() })
    private var words: Triple<String, Long, Omnipod5Words?>? = null

    val view: StateFlow<Omnipod5View> = viewFlow.asStateFlow()

    /** The pump source the app attaches to the hub while the reader is on. */
    val pump: PumpSource =
        object : PumpSource {
            override val info: PumpSourceInfo = Omnipod5Pump.INFO
            override val updates: Flow<PumpUpdate> = this@Omnipod5Source.updates.asSharedFlow()
        }

    override fun posted(
        pkg: String,
        key: String,
        post: Omnipod5Post,
    ) {
        events.trySend(Event.Posted(pkg, key, post))
    }

    override fun removed(key: String) {
        events.trySend(Event.Removed(key))
    }

    override fun showing(keys: Set<String>) {
        events.trySend(Event.Showing(keys))
    }

    /** Looks at the phone again (the page came back: the access may have changed). */
    fun refresh() {
        keeper.look()
        events.trySend(Event.Refresh)
    }

    /** Runs for the app's life: posts are read while [on]; the hub gets them while it collects [pump]. */
    fun start(scope: CoroutineScope) {
        Omnipod5Feed.receiver = this
        scope.keep("omnipod 5") {
            on.distinctUntilChanged().collect { w ->
                wanted = w
                Omnipod5Feed.wanted.value = w
                // the posts showing now: the listener hands them again
                if (w) MiniMedFeed.reread?.invoke()
                events.trySend(Event.Refresh)
            }
        }
        scope.keep("omnipod 5") { keeper.keep(Omnipod5Feed.wanted.map { it == true }) }
        scope.keep("omnipod 5") { phone.connected.collect { events.trySend(Event.Refresh) } }
        scope.keep("omnipod 5") {
            phone.installed()?.let { sameApp(it) }
            val first = store.data.first()
            updates.tryEmit(Omnipod5Pump.update(first, clock.now().epochSecond))
            while (true) {
                val e = withTimeoutOrNull(TICK_MS) { events.receive() } ?: Event.Refresh
                try {
                    handle(e)
                    publish()
                } catch (x: CancellationException) {
                    throw x
                } catch (x: Exception) {
                    log("omnipod5 source: ${x.javaClass.simpleName}")
                }
            }
        }
    }

    private suspend fun handle(e: Event) {
        when (e) {
            is Event.Posted -> if (wanted) posted(e)
            is Event.Removed -> clear { it == e.key }
            is Event.Showing -> clear { it !in e.keys }
            Event.Refresh -> phone.installed()?.let { sameApp(it) }
        }
    }

    /** Whether [pkg] is the installation read so far; another one starts from nothing, after [again]. */
    private suspend fun sameApp(pkg: String) {
        val at = phone.installedAt(pkg) ?: return
        val was = store.data.first().installedAt
        if (was == at) return
        if (was == 0L) {
            store.update { it.copy(installedAt = at) }
            return
        }
        log("omnipod5: installed again")
        again()
        val fresh = Omnipod5Memory(installedAt = at)
        store.update { fresh }
        updates.tryEmit(Omnipod5Pump.update(fresh, clock.now().epochSecond))
    }

    private suspend fun posted(e: Event.Posted) {
        sameApp(e.pkg)
        val code = phone.versionCode(e.pkg) ?: return
        val version = phone.versionName(e.pkg).orEmpty()
        val w =
            words?.takeIf { it.first == e.pkg && it.second == code }?.third
                ?: withContext(phone.worker) { phone.words(e.pkg, code) }.also { words = Triple(e.pkg, code, it) }
        val ok = w != null && w.complete
        store.update { it.copy(version = version, wordsOk = ok) }
        if (!ok) {
            diagnostic("words", version, e.post)
            return
        }
        val r = Omnipod5Read.decide(e.post, w!!)
        val t = e.post.postTime
        when (r.state) {
            Omnipod5State.Status, Omnipod5State.NoPod -> {
                r.partly?.let { diagnostic("status $it", version, e.post) }
                emit { Omnipod5Pump.status(it, r, t) }
            }

            Omnipod5State.Alarm -> {
                emit { Omnipod5Pump.alarm(it, e.key, r.kind ?: AlarmKind.Other, r.title, t) }
            }

            Omnipod5State.NotRecognised -> {
                diagnostic(r.state.name, version, e.post)
                r.kind?.let { k -> emit { Omnipod5Pump.alarm(it, e.key, k, r.title, t) } }
            }

            Omnipod5State.Glucose, Omnipod5State.Info -> {
                store.update { it.copy(lastPostS = maxOf(it.lastPostS, t)) }
            }
        }
    }

    private suspend fun clear(gone: (String) -> Boolean) {
        val now = clock.now().epochSecond
        emit { m -> Omnipod5Pump.cleared(m, now, gone) }
    }

    /** One step over the memory: its update goes to the hub (null = nothing changed). */
    private suspend fun emit(step: (Omnipod5Memory) -> Pair<PumpUpdate, Omnipod5Memory>?) {
        var out: PumpUpdate? = null
        store.update { m ->
            val r = step(m)
            out = r?.first
            r?.second ?: m
        }
        out?.let { updates.tryEmit(it) }
    }

    private suspend fun publish() {
        val m = store.data.first()
        val pkg = phone.installed()
        viewFlow.value =
            Omnipod5View(
                on = wanted,
                installed = pkg?.let { phone.versionName(it) ?: "" },
                access = phone.accessGranted(),
                restricted = phone.restriction() == AccessRestriction.Restricted,
                connected = phone.connected.value,
                words = m.wordsOk,
                status = m.status,
                alarm =
                    m.alarms
                        .filter { it.cleared == null }
                        .maxByOrNull { it.t }
                        ?.let { it.title ?: it.kind },
                lastPostS = m.lastPostS.takeIf { it > 0 },
            )
    }

    /** The post's diagnostic line ([Omnipod5Diagnostic]), once per distinct line in this process. */
    private fun diagnostic(
        why: String,
        version: String,
        post: Omnipod5Post,
    ) {
        val line = Omnipod5Diagnostic.line(why, version, post)
        if (!logged.add(line)) return
        if (logged.size > MAX_LOGGED) logged.remove(logged.first())
        log(line)
    }

    private companion object {
        const val TICK_MS = 60_000L
        const val MAX_LOGGED = 64
    }
}
