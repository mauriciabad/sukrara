// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.readings

import androidx.sqlite.SQLiteException
import app.mauri.sukrara.core.data.StorageHealth
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.StoredSpan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.Duration
import java.time.Instant

/**
 * The glucose hub's readings (#160): the history ([history], Room) once it is open, and before that — after a restart,
 * until the first unlock — this phone's own [recent] readings in device-protected storage. Every own reading also goes
 * to [recent] while the history is open, so the next restart starts with the last hours. [unlock] adds what arrived
 * before it to the history and switches over in one step: a reading arriving meanwhile waits for it, so none is lost
 * between the two and none is stored twice.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HubReadings(
    history: () -> ReadingsRepository,
    private val recent: RecentReadings,
    /** The history can be read (the phone was unlocked since it started and [unlock] ran); this class sets it. */
    private val open: MutableStateFlow<Boolean>,
    /** Told while the history can't be written. */
    private val health: StorageHealth = StorageHealth(),
    /** The diagnostic log (what failed, never values). */
    private val log: (String) -> Unit,
) : ReadingsRepository {
    private val room by lazy(history)
    private val mutex = Mutex()

    /** The history refused the last reading: what it lacks waits in [late]. */
    private val refused = MutableStateFlow(false)

    /** The readings the history refused, whoever's they are (a followed person's too), the last day of them. */
    private val late = MutableStateFlow<List<Reading>>(emptyList())

    /** True from [unlock] on (at once when the phone was already unlocked). */
    val historyOpen: StateFlow<Boolean> = open.asStateFlow()

    override fun window(from: Instant): Flow<List<Reading>> =
        open.flatMapLatest { if (it) orRecent(from, room.window(from)) else recent.window(from) }

    override fun latest(): Flow<Reading?> =
        open
            .flatMapLatest { if (it) orRecent(Instant.EPOCH, room.latest().map(::listOfNotNull)) else recent.window(Instant.EPOCH) }
            .map { it.lastOrNull() }

    /**
     * [stored], joined by this phone's own recent readings while the history can't be read ([stored] is empty then) or
     * refuses what arrives: the card and the alarms go on, whatever the history's storage does (#315).
     */
    private fun orRecent(
        from: Instant,
        stored: Flow<List<Reading>>,
    ): Flow<List<Reading>> =
        combine(stored, refused, ::Pair)
            .flatMapLatest { (all, no) ->
                if (!no && all.isNotEmpty()) {
                    flowOf(all)
                } else {
                    combine(recent.window(from), late) { own, l ->
                        (all + own + l.filter { !it.t.isBefore(from) }).distinctBy { it.t to it.source }.sortedBy { it.t }
                    }
                }
            }.distinctUntilChanged()

    override suspend fun range(
        from: Instant,
        to: Instant,
    ): List<Reading> = if (open.value) room.range(from, to) else recent.window(from).first().filter { it.t.isBefore(to) }

    override suspend fun upsert(readings: List<Reading>) {
        if (readings.isEmpty()) return
        mutex.withLock {
            if (open.value && stored(readings)) {
                keep("recent readings") { recent.add(readings, locked = false) }
            } else {
                // the card and the alerts have it either way; a refused disk loses it only for the history
                keep("readings beside the history") { recent.add(readings, locked = true) }
            }
        }
    }

    /** Puts [readings] in the history; false when its storage refuses (full, failing): never a reason to lose them. */
    private suspend fun stored(readings: List<Reading>): Boolean =
        orRefused(readings) {
            room.upsert(readings)
            if (refused.value) takenAgain()
        }

    /** Runs [write]; false when the history's storage refuses it, [readings] then waiting in [late]. */
    private suspend fun orRefused(
        readings: List<Reading>,
        write: suspend () -> Unit,
    ): Boolean =
        try {
            write()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: SQLiteException) {
            refuse(e, readings)
        } catch (e: IOException) {
            refuse(e, readings)
        } catch (e: IllegalStateException) {
            refuse(e, readings)
        }

    /** The history takes readings again: those it refused go in too, from their file, else from memory (a full phone). */
    private suspend fun takenAgain() {
        recent.mergeInto(room)
        room.upsert(late.value)
        late.value = emptyList()
        log("the history takes readings again")
        refused.value = false
        health.saved(HISTORY)
    }

    /**
     * While the history refuses, tries it again every [every] without waiting for the next reading: what waited is saved,
     * and home's word that nothing is saved goes, as soon as there is room. Runs for the process's life.
     */
    suspend fun recover(every: Duration = RETRY): Nothing =
        refused.collectLatest { r ->
            while (r && refused.value) {
                delay(every.toMillis())
                mutex.withLock { orRefused(emptyList()) { takenAgain() } }
            }
        }

    private fun refuse(
        e: Exception,
        readings: List<Reading>,
    ): Boolean {
        late.update { all ->
            val since = (all + readings).maxOfOrNull { it.t }?.minus(RecentReadings.WINDOW)
            (all + readings).distinctBy { it.t to it.source }.filter { since == null || !it.t.isBefore(since) }
        }
        refused.value = true
        health.failed(HISTORY, e)
        Survived.report("history write", e)
        return false
    }

    override suspend fun spanOf(sources: Set<SourceId>): StoredSpan = if (open.value) room.spanOf(sources) else StoredSpan.EMPTY

    override suspend fun span(
        from: Instant?,
        to: Instant?,
    ): StoredSpan = if (open.value) room.span(from, to) else StoredSpan.EMPTY

    /**
     * The recent ones all go also with [before]: they are only what the next restart begins with. Any that stays is a failure like
     * the history's: [takenAgain] and [unlock] would put it back in the history (#402).
     */
    override suspend fun deleteAll(before: Instant?): Int =
        mutex.withLock {
            recent.deleteAll()
            late.update { all -> if (before == null) emptyList() else all.filter { !it.t.isBefore(before) } }
            if (open.value) room.deleteAll(before) else 0
        }

    /**
     * [change] puts another history in this one's place. What is kept beside this one goes first, or the next start would add it to
     * the other; a disk that refuses that stops the change, and so does a history that still refuses what waits for it: those readings
     * are nobody else's. No reading is stored meanwhile.
     */
    internal suspend fun another(change: suspend () -> Unit) =
        mutex.withLock {
            if (refused.value && !orRefused(emptyList()) { takenAgain() }) throw IOException("the history takes no readings now")
            recent.deleteAll()
            change()
            late.value = emptyList()
            if (refused.value) health.saved(HISTORY)
            refused.value = false
        }

    /**
     * The history is readable: the readings taken before the unlock go into it, then it is the hub's source. Also
     * at every start of an unlocked phone (a process that died before the unlock left some). A failing merge keeps
     * them for the next start and still opens the history.
     */
    suspend fun unlock() =
        mutex.withLock {
            try {
                val merged = recent.mergeInto(room)
                if (merged > 0) log("merged $merged readings taken before the unlock")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("merge before the unlock failed: ${e.javaClass.simpleName}")
            }
            open.value = true
        }

    private suspend fun keep(
        what: String,
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (e: IOException) {
            log("$what not saved: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val HISTORY = "history"
        val RETRY: Duration = Duration.ofSeconds(30)
    }
}
