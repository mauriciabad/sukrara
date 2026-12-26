// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

package app.mauri.sukrara.apple

import app.mauri.sukrara.core.data.carelink.CareLink
import app.mauri.sukrara.core.data.carelink.CareLinkRegion
import app.mauri.sukrara.core.data.history.FillMemory
import app.mauri.sukrara.core.data.history.FillStatus
import app.mauri.sukrara.core.data.history.HistoryFill
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.integrations.history.CareLinkCsv
import app.mauri.sukrara.integrations.history.CareLinkImportProgress
import app.mauri.sukrara.integrations.history.CareLinkOnline
import app.mauri.sukrara.integrations.history.CareLinkStop
import app.mauri.sukrara.integrations.history.HistoryImporter
import app.mauri.sukrara.integrations.history.ImportFailure
import app.mauri.sukrara.integrations.history.ImportState
import app.mauri.sukrara.integrations.history.OnlineProgress
import app.mauri.sukrara.integrations.history.OnlineWait
import app.mauri.sukrara.integrations.minimed.CareLinkAccount
import app.mauri.sukrara.integrations.minimed.CareLinkSession
import app.mauri.sukrara.integrations.nightscout.site.NetworkState
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.resume

enum class CareLinkGate { Open, SignedOut, Busy, Changed, NoAnswer }

/** [site]: the account's own CareLink (`https://carelink.minimed.eu…`). */
class CareLinkSays(val gate: CareLinkGate, val site: String, val isCarePartner: Boolean, val waitS: Long)

/** The pump's clocks as the source knows them: where it put each stamp, and what its last answers added to one ([adds], until [until]). */
class PumpClocks(val pins: Map<String, Long>, val adds: List<Long>, val until: List<Long>, val doubtUntil: Long)

/** The one session with CareLink, which is the source's: it alone has the tokens and renews them. Every answer comes once, on any thread. */
interface CareLinkDoor {
    /** Whether CareLink can be asked now. [isRefused]: it answered 401 to the token on the last question. */
    fun session(isRefused: Boolean, answer: (CareLinkSays) -> Unit)

    fun clocks(answer: (PumpClocks) -> Unit)

    fun isOnline(): Boolean

    /** Where it is, for the next start: no reading, no token. */
    fun keep(state: String)
}

/** [Fills]: nothing is missing, or the next look at CareLink begins it. [Retrying]: it broke off and goes on later by itself. [Refused]: only the file is left. */
enum class FillStage { Fills, Running, Stopped, Retrying, Refused }

enum class FillWait { None, Preparing, Network, Busy }

/** How far it is, whole. Days as `2026-12-26`, "" = none. */
class FillNow internal constructor(
    val stage: FillStage,
    val daysDone: Int,
    /** 0: nothing was begun. */
    val days: Int,
    val from: String,
    val to: String,
    val wait: FillWait,
    /** CareLink's first day, when that is later than 90 days ago. */
    val since: String,
    /** CareLink has nothing of the last 90 days. */
    val hasNothing: Boolean,
    val trouble: ImportTrouble?,
    /** When it goes on by itself, epoch s; 0 = it doesn't wait. */
    val nextTry: Long,
)

/**
 * CareLink's last 90 days by themselves, with Android's own rules: `HistoryFill` says which days are missing and when it is time, `CareLinkOnline`
 * asks for the reports one at a time, `HistoryImporter` puts what is new beside what is here and remembers every part that is done.
 */
class CareLinkFill(
    place: ImportPlace,
    private val door: CareLinkDoor,
    web: Web,
    private val version: String,
    /** What [CareLinkDoor.keep] was given last. */
    saved: String?,
    nowMs: () -> Long,
    zone: () -> String,
    /** Times every wait: 1, a test's 0. */
    private val pace: Double,
    log: (String) -> Unit,
    private val tell: (FillNow) -> Unit,
) {
    private val zoneNow = zone
    private val clock =
        object : Clock {
            override fun now(): Instant = Instant.ofEpochMilli(nowMs())

            override val zone: ZoneId get() = ZoneId.of(zoneNow())
        }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Survived.report("carelink history", e) })

    /** No room is a try that failed, as when CareLink doesn't answer: else its reports would be asked for again every half hour. */
    private val store = AskedStore(place, isShort = false, noRoom = { CareLinkStop(ImportFailure.Unavailable) })
    private val memory = Kept(saved, door::keep)
    private val network = Network(door)

    /** One thing after the other: another account, a stop, a new look. */
    private val turn = Mutex()
    private var isStarted = false

    private val pause: suspend (Long) -> Unit = { delay((it * pace).toLong()) }

    private val importer =
        HistoryImporter(
            store,
            tidepool = { null },
            clock = clock,
            io = Dispatchers.IO,
            log = log,
            pause = pause,
            careLink = CareLinkOnline(CareLinkAccount(CareLink(okHttp(web)), ::session), network, clock, Dispatchers.IO, log, pause),
            progress = memory,
            appVersion = version,
            leftOut = { clocks().doubtUntil.takeIf { it > 0 }?.let(Instant::ofEpochSecond) },
            // the source's say what is added to a stamp, the import's how far the pump is ahead
            liveClocks = { clocks().let { c -> c.adds.zip(c.until) { adds, until -> CareLinkCsv.LiveClock(-adds, until) } } },
            livePins = { clocks().pins },
            pump = store::keep,
        )

    init {
        scope.launch { combine(importer.state, memory.data, ::now).collect { tell(it) } }
    }

    /** The source read CareLink, signed in as [account], the person's own: what is missing begins, or goes on. */
    fun heard(account: String) =
        inTurn {
            if (account.isEmpty()) return@inTurn
            val of = memory.data.first().fill.account
            // another person's days are neither gone on with nor held against this one's
            if (of.isNotEmpty() && of != account) importer.leavePerson()
            if (memory.data.first().refusedIn == version) return@inTurn
            start()
            pause(AFTER_READ_MS)
            importer.fillCareLink(account)
        }

    /** The person asks for them: all 90 days, or those that are left. */
    fun bringBack(account: String) =
        inTurn {
            val of = memory.data.first().fill.account
            if (of != account) {
                if (of.isNotEmpty()) importer.leavePerson()
                memory.update { it.copy(fill = FillMemory(account)) }
            }
            start()
            importer.launchCareLink()
        }

    /** The person's *Stop*: what came stays, and nothing begins by itself until they ask for it. */
    fun stop() {
        importer.stop()
        inTurn {
            // one that a look at CareLink was just about to begin
            importer.stop()
            memory.update { it.copy(fill = it.fill.copy(off = true)) }
        }
    }

    /** The person deleted what came: as a stop, and the next time all days are asked for. */
    fun removed(answer: () -> Unit) =
        inTurn {
            val of = memory.data.first()
            importer.leavePerson()
            memory.update { CareLinkImportProgress(refusedIn = of.refusedIn, totalsIn = of.totalsIn, fill = FillMemory(of.fill.account, off = true)) }
            answer()
        }

    fun network(isOnline: Boolean) {
        if (isOnline) network.back.tryEmit(Unit)
    }

    private fun inTurn(what: suspend () -> Unit) {
        scope.launch { turn.withLock { what() } }
    }

    /** What the app's end left in the middle goes on once somebody can be asked for it: not before CareLink answered. */
    private fun start() {
        if (isStarted) return
        isStarted = true
        importer.start(scope)
    }

    private suspend fun session(isRefused: Boolean): CareLinkSession {
        val says = suspendCancellableCoroutine { c -> door.session(isRefused) { if (c.isActive) c.resume(it) } }
        return when (says.gate) {
            CareLinkGate.Open -> CareLinkSession.Ready(CareLinkAccount.Stored(CareLinkRegion("", says.site, "", ""), "", says.isCarePartner))
            CareLinkGate.SignedOut -> CareLinkSession.SignedOut
            CareLinkGate.Busy -> CareLinkSession.RateLimited(says.waitS)
            CareLinkGate.Changed -> CareLinkSession.Retired
            CareLinkGate.NoAnswer -> CareLinkSession.Failed
        }
    }

    private suspend fun clocks(): PumpClocks = suspendCancellableCoroutine { c -> door.clocks { if (c.isActive) c.resume(it) } }

    private fun now(state: ImportState, kept: CareLinkImportProgress): FillNow {
        val running = state as? ImportState.Running
        val failed = (state as? ImportState.Failed)?.why
        val at: OnlineProgress? = running?.online ?: kept.progress()
        val fill = kept.fill
        val stage =
            when (FillStatus.of(online = kept.refusedIn != version, running = running != null, memory = fill)) {
                FillStatus.None -> FillStage.Refused
                FillStatus.Running -> FillStage.Running
                FillStatus.Stopped -> FillStage.Stopped
                FillStatus.Retrying -> FillStage.Retrying
                FillStatus.Fills -> FillStage.Fills
            }
        return FillNow(
            stage,
            at?.daysDone ?: 0,
            at?.days ?: 0,
            at?.window?.first?.toString().orEmpty(),
            at?.window?.last?.toString().orEmpty(),
            when (at?.wait) {
                OnlineWait.Preparing -> FillWait.Preparing
                OnlineWait.Network -> FillWait.Network
                OnlineWait.Busy -> FillWait.Busy
                OnlineWait.None, null -> FillWait.None
            },
            at?.since?.toString().orEmpty(),
            (state as? ImportState.Done)?.online?.none == true,
            failed?.let { if (store.isFull) ImportTrouble.NoRoom else trouble(it) },
            if (stage == FillStage.Retrying) {
                fill.triedAt + HistoryFill.BACK_OFF[minOf(fill.failures, HistoryFill.BACK_OFF.size) - 1].seconds
            } else {
                0
            },
        )
    }

    private companion object {
        /** So that what CareLink just said is stored: it tells the pump's clock. */
        const val AFTER_READ_MS = 2_000L
    }

    private class Network(private val door: CareLinkDoor) : NetworkState {
        override fun online() = door.isOnline()

        override val back = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    }

    /** Android's `carelink-import` file, kept by Swift. One that can't be read costs only asking again for days that are here. */
    private class Kept(saved: String?, private val keep: (String) -> Unit) : StateStore<CareLinkImportProgress> {
        private val json = Json { ignoreUnknownKeys = true }
        private val turn = Mutex()
        private val now =
            MutableStateFlow(
                saved?.let { runCatching { json.decodeFromString(CareLinkImportProgress.serializer(), it) }.getOrNull() } ?: CareLinkImportProgress(),
            )
        override val data: Flow<CareLinkImportProgress> = now

        override suspend fun update(transform: (CareLinkImportProgress) -> CareLinkImportProgress) =
            turn.withLock {
                val new = transform(now.value)
                if (new == now.value) return@withLock
                now.value = new
                keep(json.encodeToString(CareLinkImportProgress.serializer(), new))
            }
    }
}
