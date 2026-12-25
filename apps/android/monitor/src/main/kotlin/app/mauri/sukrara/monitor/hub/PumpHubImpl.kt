// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.hub

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpGlucose
import app.mauri.sukrara.core.model.pump.PumpHub
import app.mauri.sukrara.core.model.pump.PumpPerson
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStore
import app.mauri.sukrara.core.model.pump.PumpUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * THE pump hub ([PumpHub]), beside the glucose hub: every attached [PumpSource]'s updates merged into its own
 * [PumpFeed], and [state] = the one [app.mauri.sukrara.core.model.pump.PumpPick] chooses (the highest-ranked fresh
 * source). Bookkeeping runs on one serial dispatcher; [start] re-picks every minute, so a source that turns old hands
 * over to a fresh one without a new update.
 *
 * The pump stores keep every update (contracts/pump/README.md "The stores"). They open with the history ([open], after
 * the first unlock): then the sources attached when the app last ran are replayed (the card has its day before any source
 * speaks), and updates that came before are stored. A source attaching later starts from its stored rows; one that
 * detaches stays stored as history but no longer replays. [forget] empties the stores (a change of whose glucose).
 *
 * **Whose pump** ([PumpPerson], contracts/sources/sources.json `pumpKeying`): a source feeds the hub, is stored and is
 * read only while it is known to be the person's whose glucose shows ([glucose]). An [attach] that isn't waits, its
 * source not even collected, and starts by itself once it is; [PumpState.withheld] names it. This is the one gate: every
 * surface, alert, prompt, the watch and the followers read [state].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PumpHubImpl(
    private val scope: CoroutineScope,
    dispatchers: DispatcherProvider,
    private val clock: Clock,
    /** Whose glucose shows and where from; null = nobody's (no pump shows). */
    glucose: Flow<PumpGlucose?>,
    /** Made-up pumps shown with anyone's glucose: a debug build's synthetic one (release: none). */
    private val madeUp: Set<String> = emptySet(),
    private val log: (String) -> Unit = {},
) : PumpHub {
    private val serial = dispatchers.default.limitedParallelism(1)
    private val mutableState = MutableStateFlow(PumpState.None)
    override val state: StateFlow<PumpState> = mutableState.asStateFlow()

    // serial dispatcher only, under [lock] across the store's suspensions
    private val lock = Mutex()
    private val feeds = LinkedHashMap<String, PumpFeed>()

    /** Every [attach] running, waiting ones too. */
    private val jobs = HashMap<String, Job>()

    /** The attached sources that feed the hub now (known to be the person's). */
    private val feeding = HashSet<String>()

    private val shownGlucose = glucose.distinctUntilChanged()
    private val whose = MutableStateFlow<PumpGlucose?>(null)

    /** The pump stores once [open]ed. */
    private var store: PumpStore? = null

    /** Updates that came before [open], per attached source: stored once the history opens. */
    private val pending = HashMap<String, MutableList<PumpUpdate>>()

    private fun shows(id: String) = id in madeUp || PumpPerson.shows(id, whose.value)

    /**
     * An answer or a change of person reaches [whose] a moment after it is saved: waits for that, so what it hides stores
     * nothing more of what goes now.
     */
    private suspend fun answered() {
        withTimeoutOrNull(ANSWERED_MS) {
            val saved = shownGlucose.first()
            whose.first { it == saved }
        }
    }

    /** Follows whose glucose shows, and re-picks the source every [TICK_MS] while two or more are known. */
    fun start(): Job {
        // another person's glucose: what isn't known to be theirs is gone before anything else runs
        scope.keep("whose pump", serial, vital = true) {
            shownGlucose.collect {
                whose.value = it
                publish()
            }
        }
        return scope.keep("pump hub", serial) {
            while (true) {
                delay(TICK_MS)
                if (feeds.size > 1) publish()
            }
        }
    }

    /**
     * The history is open with [store] (call once the phone was unlocked): the stored sources that were attached
     * replay, the attached ones start from their stored rows plus what came meanwhile, which is stored now.
     */
    suspend fun open(store: PumpStore) {
        withContext(serial) {
            lock.withLock {
                if (this@PumpHubImpl.store != null) return@withLock
                this@PumpHubImpl.store = store
                val now = now()
                val stored = safe("attached") { store.attached() }.orEmpty()
                for (info in stored) {
                    if (info.id in feeding) continue
                    feeds[info.id] = replayed(info, now)
                }
                for (id in feeding.toList()) {
                    val info = feeds.getValue(id).info
                    safe("attach $id") { store.attach(info) }
                    var f = replayed(info, now)
                    for (u in pending.remove(id).orEmpty()) {
                        safe("store $id") { store.store(info, u) }
                        f = f.apply(u, now)
                    }
                    feeds[id] = f
                }
                // an imported history that came before: stored now, it replays from here on
                for ((id, us) in pending) {
                    val info = feeds[id]?.info ?: continue
                    safe("attach $id") { store.attach(info) }
                    var f = replayed(info, now)
                    for (u in us) {
                        safe("store $id") { store.store(info, u) }
                        f = f.apply(u, now)
                    }
                    feeds[id] = f
                }
                pending.clear()
                publish()
            }
        }
    }

    /**
     * Import history's pump rows ([info]'s rank [app.mauri.sukrara.core.model.pump.PumpRank.Imported]): stored and kept
     * replaying at start like an attached source, never read on its own: they fill the time before the read source's
     * data ([app.mauri.sukrara.core.model.pump.PumpHistory]). A second import of the same rows changes nothing (keys).
     */
    suspend fun imported(
        info: PumpSourceInfo,
        u: PumpUpdate,
    ) = withContext(serial) {
        lock.withLock {
            val id = info.id
            val s = store
            if (s == null) {
                pending.getOrPut(id) { mutableListOf() } += u
            } else {
                safe("attach $id") { s.attach(info) }
                safe("store $id") { s.store(info, u) }
            }
            feeds[id] = (feeds[id] ?: PumpFeed(info)).apply(u, now())
            publish()
        }
    }

    /**
     * A change of whose glucose: the stores empty, replayed sources go, attached ones start again from nothing. Stores that can't be
     * emptied (a full phone) say so once the hub has let go of everything: whoever asked asks again.
     */
    suspend fun forget() =
        withContext(serial) {
            answered()
            lock.withLock {
                val emptied = store?.let { s -> runCatching { s.deleteAll() } }
                for (id in feeds.keys.toList()) {
                    val info = feeds.getValue(id).info
                    if (id in feeding) {
                        startAgain(info)
                    } else {
                        feeds -= id
                    }
                }
                pending.clear()
                publish()
                emptied?.getOrThrow()
                Unit
            }
        }

    /** [change] puts another history's rows in the store's place: what came of the ones before goes from here, and the others' replay. */
    suspend fun another(change: suspend () -> Unit) =
        withContext(serial) {
            answered()
            val s =
                lock.withLock {
                    change()
                    feeds.keys.retainAll(feeding)
                    pending.clear()
                    store.also { store = null }
                }
            publish()
            s?.let { open(it) }
        }

    /**
     * Source [id] reads another person's pump now (Medtrum EasyView's *Whose pump*, another account): its stored rows go
     * and it starts again from nothing, so the one before's insulin, modes and parts never show as theirs (the Mac's the
     * same). Call it before the new person's first update. Also once the person said that it is someone else's: then nothing
     * of it stays.
     */
    suspend fun restart(id: String) =
        withContext(serial) {
            answered()
            lock.withLock {
                store?.let { s -> safe("delete $id") { s.delete(id) } }
                pending -= id
                val info = feeds[id]?.info
                if (info != null && id in feeding) {
                    startAgain(info)
                } else {
                    feeds -= id
                }
                publish()
            }
        }

    /** [info]'s source, which feeds the hub, from nothing; one that is about to leave it (not the person's now) isn't stored again. */
    private suspend fun startAgain(info: PumpSourceInfo) {
        feeds[info.id] = PumpFeed(info)
        if (shows(info.id)) store?.let { s -> safe("attach ${info.id}") { s.attach(info) } }
    }

    /**
     * The same pump under another source id (the person's Nightscout site moved): its stored rows go on under [to], whether
     * [from] still feeds the hub or has left it already (the site before is no longer read by then, #324), and whether [to]
     * feeds it already. False = not moved (the store failed, or isn't open yet): every row is where it was, ask again.
     */
    suspend fun moved(
        from: String,
        to: String,
    ): Boolean =
        withContext(serial) {
            lock.withLock {
                val s = store ?: return@withLock false
                safe("move") {
                    s.move(from, to)
                    true
                } ?: return@withLock false
                feeds -= from
                feeds[to]?.let { feeds[to] = replayed(it.info, now()).apply(it.toUpdate(), now()) }
                publish()
                true
            }
        }

    /**
     * Source [id] was removed while it isn't attached (only replayed): it leaves the hub and no longer replays at start;
     * its rows stay as history. An attached source leaves by cancelling its [attach].
     */
    suspend fun detach(id: String) =
        withContext(serial) {
            lock.withLock {
                if (id in feeding) return@withLock
                feeds -= id
                store?.let { s -> safe("detach $id") { s.detach(id) } }
                publish()
            }
        }

    /**
     * [source] feeds the hub until the caller is cancelled, while it is known to be the person's whose glucose shows
     * (else it waits, not collected); attaching the same id again replaces the first.
     */
    override suspend fun attach(source: PumpSource) {
        val id = source.info.id
        withContext(serial) {
            jobs[id]?.cancelAndJoin()
            val self = coroutineContext[Job]!!
            jobs[id] = self
            try {
                whose
                    .map { shows(id) }
                    .distinctUntilChanged()
                    .transformLatest {
                        if (it) {
                            feed(source)
                            emit(Unit)
                        } else {
                            publish()
                        }
                    }.first() // the source ended
            } finally {
                if (jobs[id] === self) {
                    jobs -= id
                    publish()
                }
            }
        }
    }

    /** [source]'s updates into the hub and the stores until cancelled; then it leaves the hub (its stored rows stay). */
    private suspend fun feed(source: PumpSource) {
        val info = source.info
        val id = info.id
        try {
            lock.withLock {
                feeding += id
                val s = store
                feeds[id] =
                    if (s != null) {
                        safe("attach $id") { s.attach(info) }
                        replayed(info, now())
                    } else {
                        PumpFeed(info)
                    }
                publish()
            }
            source.updates.collect { u ->
                lock.withLock {
                    // on its way out: someone else's is neither read nor stored
                    if (!shows(id)) return@withLock
                    feeds[id] = feeds.getValue(id).apply(u, now())
                    publish()
                    val s = store
                    if (s == null) pending.getOrPut(id) { mutableListOf() } += u else safe("store $id") { s.store(info, u) }
                }
            }
        } finally {
            withContext(NonCancellable) {
                lock.withLock {
                    feeding -= id
                    feeds -= id
                    pending -= id
                    store?.let { s -> safe("detach $id") { s.detach(id) } }
                    publish()
                }
            }
        }
    }

    /**
     * [info]'s stored rows as the hub keeps them at [now]; an empty feed when none (or the store failed). A followed
     * wearer's other pump (another model) starts clean, as it does on their own phone: one source of theirs carries every
     * pump they ever shared, and an older version could share one that wasn't theirs.
     */
    private suspend fun replayed(
        info: PumpSourceInfo,
        now: Long,
    ): PumpFeed {
        val s = store ?: return PumpFeed(info)
        val u = safe("replay ${info.id}") { s.replay(info.id, now) } ?: return PumpFeed(info)
        val was = u.status?.model
        if (info.id == PumpPerson.FOLLOWED && was != null && info.model != null && was != info.model) {
            safe("delete ${info.id}") { s.delete(info.id) }
            safe("attach ${info.id}") { s.attach(info) }
            return PumpFeed(info)
        }
        return PumpFeed(info).apply(u, now)
    }

    /** A store that fails never stops the hub: the update is still read, the failure logged. */
    private suspend fun <T> safe(
        what: String,
        block: suspend () -> T,
    ): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("pump store: $what failed: ${e.javaClass.simpleName}")
            null
        }

    private fun now() = clock.now().epochSecond

    /** What can't be worked out from the sources' data leaves the last state (the same person's): it turns old by itself. */
    @Suppress("TooGenericExceptionCaught")
    private fun publish() {
        try {
            val shown = PumpState.of(now(), feeds.values.filter { shows(it.info.id) })
            val live = feeds.values.filter { it.info.rank != PumpRank.Imported }.map { it.info.id }
            val withheld = if (whose.value == null) emptyList() else (live + jobs.keys).filterNot(::shows).distinct().sorted()
            mutableState.value = shown.copy(withheld = withheld)
        } catch (e: Throwable) {
            Survived.report("pump hub", e)
            // never another person's, whatever failed
            if (mutableState.value.source?.let { shows(it.id) } == false) mutableState.value = PumpState.None
        }
    }

    companion object {
        const val TICK_MS = 60_000L

        /** [answered]'s longest wait: whose glucose shows may not be known yet. */
        private const val ANSWERED_MS = 5_000L
    }
}
