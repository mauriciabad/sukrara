// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.room.RoomDatabase
import app.mauri.sukrara.core.data.db.DamagedDatabase
import app.mauri.sukrara.core.data.db.LiveDatabase
import app.mauri.sukrara.core.data.db.PumpDatabase
import app.mauri.sukrara.core.data.db.RoomHistoryImport
import app.mauri.sukrara.core.data.db.RoomPenLedgerRepository
import app.mauri.sukrara.core.data.db.RoomPumpStore
import app.mauri.sukrara.core.data.db.RoomReadingsRepository
import app.mauri.sukrara.core.data.db.RoomTreatmentsRepository
import app.mauri.sukrara.core.data.db.SeenWrapEntity
import app.mauri.sukrara.core.data.db.SukraraDatabase
import app.mauri.sukrara.core.data.diag.DiagLog
import app.mauri.sukrara.core.data.files.FileCodec
import app.mauri.sukrara.core.data.files.FileStore
import app.mauri.sukrara.core.data.json.SukraraJson
import app.mauri.sukrara.core.data.libreview.LibreViewLogin
import app.mauri.sukrara.core.data.net.Http
import app.mauri.sukrara.core.data.readings.ClockedReadings
import app.mauri.sukrara.core.data.readings.EarlierClock
import app.mauri.sukrara.core.data.readings.EarlierReadings
import app.mauri.sukrara.core.data.readings.HubReadings
import app.mauri.sukrara.core.data.readings.RecentReadings
import app.mauri.sukrara.core.data.secure.KeystoreSecureStore
import app.mauri.sukrara.core.data.secure.SecretBox
import app.mauri.sukrara.core.data.settings.DataStoreSettingsRepository
import app.mauri.sukrara.core.data.settings.PreferenceStores
import app.mauri.sukrara.core.data.settings.SettingsTransfer
import app.mauri.sukrara.core.data.state.TypedStore
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpPerson
import app.mauri.sukrara.core.model.pump.PumpStore
import app.mauri.sukrara.core.model.storage.HistoryImportStore
import app.mauri.sukrara.core.model.storage.PenLedgerRepository
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * How long the sharing ledger is kept: protocol bookkeeping only. Readings and treatments are never deleted for their
 * age (#302: the person's whole history stays, the wearer's and a follower's).
 */
data class Retention(
    /** Longer than a gift wrap to the wearer lives on the relays (7 days), so none is handled twice. */
    val seenWraps: Duration = Duration.ofDays(14),
    val rejects: Duration = Duration.ofDays(14),
    val sentOutbox: Duration = Duration.ofDays(14),
)

/**
 * Storage and network for the whole app (docs/ARCHITECTURE.md "Storage"). `AppGraph` builds it on the main thread,
 * so construction does no I/O: every member is lazy and [ready] opens the database on the IO dispatcher.
 *
 * Layout under the app's private dirs (none of it in backups), each file in credential-encrypted storage unless
 * [DeviceProtected] lists it (then the same path under the device-protected dir, `/data/user_de/…`):
 * - `datastore/<store>.preferences_pb`: settings, one file per schema store;
 * - `files/state/<name>.json`: typed state ([typedStore]);
 * - `files/secure/<name>.bin`: secrets ([secureStore]);
 * - `databases/sukrara.db`: readings, treatments, sharing ledger, the pen ledger;
 * - `databases/pump.db`: the pump stores ([pumpStore]), a database of their own;
 * - `files/diag/`: the diagnostic log;
 * - device-protected only: `files/recent-readings.json` and `files/locked-readings.csv` ([hubReadings]).
 *
 * Before the first unlock after a restart ([userUnlocked] false) only the device-protected files can be used: every
 * credential-encrypted one throws [LockedStorageException] when read or written (never "missing"), the diagnostic
 * log waits in memory, and the history opens at [unlock].
 */
class DataModule(
    private val place: StoragePlace,
    private val appVersion: String,
    private val dispatchers: DispatcherProvider,
    private val clock: Clock,
    private val retention: Retention = Retention(),
    private val secretBox: SecretBox,
    /** The phone was unlocked since it started (credential-encrypted storage is readable). */
    private val userUnlocked: () -> Boolean,
) {
    /** Lives as long as the process: DataStore instances must never be closed and reopened on the same file. */
    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val typedStores: MutableMap<String, TypedStore<*>> = ConcurrentHashMap()

    /** Every damaged file found; non-empty = the home screen shows the problem. */
    val corruption = CorruptionLog()

    /** A copy of whose glucose and where from (typed state `source`, `source-backup`) was found damaged and not acknowledged. */
    val sourceLost: Boolean get() = sourceIn(corruption.files.value)

    /** [sourceLost] as it changes (setup's notice). */
    val sourceLosses: Flow<Boolean> = corruption.files.map(::sourceIn)

    private fun sourceIn(damaged: List<CorruptFile>) = damaged.any { it.kind == StoreKind.File && it.store in SOURCE_FILES }

    /** Whether what is saved reaches the phone's storage; home says when it doesn't (a full phone, #315). */
    val storage = StorageHealth(StorageHealth.freeAt { deviceFiles })

    val json: Json = SukraraJson

    /** The device-protected `files/` dir: readable before the first unlock ([DeviceProtected]). */
    private val deviceFiles: File by lazy { place.deviceFiles }

    /** The credential-encrypted `files/` dir; refused before the first unlock. */
    private val credentialFiles: File
        get() {
            requireUnlocked("files/")
            return place.files
        }

    private fun filesDir(deviceProtected: Boolean): File = if (deviceProtected) deviceFiles else credentialFiles

    private fun datastoreDir(deviceProtected: Boolean): File = File(filesDir(deviceProtected).parentFile, "datastore")

    private fun secureDir(deviceProtected: Boolean): File = File(filesDir(deviceProtected), "secure")

    /** Throws [LockedStorageException] for [what] before the first unlock after a restart. */
    private fun requireUnlocked(what: String) {
        if (!userUnlocked()) throw LockedStorageException(what)
    }

    /** The history is open to this process ([hubReadings] reads it): at once when unlocked, else from [unlock]. */
    private val historyOpen = MutableStateFlow(userUnlocked())

    /**
     * False from a start before the first unlock until [unlock] ran: whatever needs credential-encrypted storage (the
     * history, treatments, sharing, uploads) waits for it.
     */
    val unlocked: StateFlow<Boolean> = historyOpen.asStateFlow()

    val http: OkHttpClient by lazy { Http.client(appVersion) }

    val diagLog: DiagLog by lazy {
        DiagLog({ File(credentialFiles, DiagLog.DIR) }, clock, dispatchers.io, scope, writable = userUnlocked)
    }

    private val preferenceStores by lazy {
        PreferenceStores({ store -> datastoreDir(store in DeviceProtected.SETTINGS) }, corruption, clock, scope, storage)
    }

    val settings: SettingsRepository by lazy { DataStoreSettingsRepository(preferenceStores) }

    /**
     * A switch an earlier version kept in [store] under [key] and this one no longer has: whether it is still there and on.
     * Only for what would go missing without a word; nothing is carried over from it.
     */
    fun earlierSwitch(
        store: String,
        key: String,
    ): Flow<Boolean> =
        flow { emitAll(preferenceStores.store(store).data) }
            .map { it[booleanPreferencesKey(key)] == true }
            .distinctUntilChanged()

    /** Settings › Advanced's settings file; [normalize] checks JSON values by `store:key` (the alert settings). */
    fun settingsTransfer(
        normalize: Map<String, (String) -> String?>,
    ): SettingsTransfer = SettingsTransfer(preferenceStores, appVersion, normalize)

    val secureStore: SecureStore by lazy {
        KeystoreSecureStore({ name -> secureDir(name in DeviceProtected.SECRETS) }, secretBox, corruption, clock, dispatchers.io)
    }

    /** THE LibreView account (one per app): the sensor, the LibreView upload and Import history use it. */
    val libreViewLogin: LibreViewLogin by lazy { LibreViewLogin(secureStore) }

    /**
     * True once this process found the database of another version and began a new one (no migrations, [SukraraDatabase]): setup
     * offers Import history again.
     */
    val databaseReplaced = MutableStateFlow(false)

    val database: SukraraDatabase get() = history.now

    /** [database], opened again when its file was found damaged and replaced while it was open. */
    private val history = LiveDatabase("history") { openHistory() }

    private fun openHistory(): SukraraDatabase {
        requireUnlocked("the database")
        return place
            .builder(SukraraDatabase::class, SukraraDatabase.FILE, damagedHistory) {
                databaseReplaced.value = true
                diagLog.log("database", "of another version: a new one begins")
            }
            // no migrations. [place] puts another version aside before Room sees it; one that gets here all the same is dropped (every table)
            // and created afresh. This one call covers downgrades too (fallbackToDestructiveMigrationOnDowngrade would require migrations
            // on upgrades again)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .setQueryCoroutineContext(dispatchers.io)
            .build()
    }

    /**
     * The pump stores (contracts/pump/README.md "The stores"): a database of their own, so a pump schema change never
     * replaces the history and treatments in [database]. The same policy: a new one begins beside another version's.
     */
    val pumpDatabase: PumpDatabase get() = pumpHistory.now

    private val pumpHistory = LiveDatabase("pump") { openPump() }

    private fun openPump(): PumpDatabase {
        requireUnlocked("the pump database")
        return place
            .builder(PumpDatabase::class, PumpDatabase.FILE, damagedPump) {
                diagLog.log("database", "the pump's is of another version: a new one begins")
            }.fallbackToDestructiveMigration(dropAllTables = true)
            .setQueryCoroutineContext(dispatchers.io)
            .build()
    }

    /** THE pump stores: the pump hub stores every update here and replays it at start; a person change empties them. */
    val pumpStore: PumpStore by lazy { RoomPumpStore(pumpHistory.dao { it.pump() }, damagedPump) }

    /** THE readings a clock set back leaves out (#355): one for [readings] and [hubReadings], which both read without them. */
    private val earlierClock by lazy {
        EarlierClock(
            typedStore("earlier-clock", EarlierReadings.serializer(), EarlierReadings(), whenCorrupt = EarlierReadings()),
            clock,
            place::elapsedMs,
        ) { diagLog.log("readings", it) }
    }

    /** Every reading in the database, also those a clock set back leaves out. */
    private val stored: ReadingsRepository by lazy {
        RoomReadingsRepository(history.dao { it.readings() }, damagedHistory, { earlierClock.leavesOut(it) }) { fence() }
    }

    /**
     * Every stored reading: the current person's (a person change deletes them), without those a clock set back leaves
     * out ([ClockedReadings]). What the hub, the history, the report, the export and the uploads read.
     */
    val readings: ReadingsRepository by lazy { ClockedReadings(stored, earlierClock, clock) }

    /**
     * The kept history's fence every store of [readings] respects (`ReadingRank.plan`); the app points it at its
     * `history.json` ([HistoryFence]) before anything is stored. None by default (tests, before that).
     */
    @Volatile
    var fence: suspend () -> java.time.Instant? = { null }

    val treatments: TreatmentsRepository by lazy { RoomTreatmentsRepository(history.dao { it.treatments() }, damagedHistory) }

    /**
     * Emits at once and after every change of the stored treatments, reading none of them: a trigger for whoever reads
     * its own part of the log (the pen's *Doses read*), where watching the whole log would re-read years of entries.
     */
    val treatmentChanges: Flow<Unit> =
        history.dao { it }.flow(Unit) { it.invalidationTracker.createFlow("treatments").map { } }

    /** The sharing ledger: whether the wearer's inbox already handled gift wrap [id]. */
    suspend fun wrapSeen(id: String): Boolean = database.seenWraps().contains(id)

    /** Records gift wrap [id] as handled at [at] (epoch seconds); kept [Retention.seenWraps]. */
    suspend fun markWrapSeen(
        id: String,
        at: Long,
    ) {
        database.seenWraps().insert(SeenWrapEntity(id, at))
    }

    private val recentReadings by lazy {
        RecentReadings(
            File(deviceFiles, DeviceProtected.RECENT_READINGS),
            File(deviceFiles, DeviceProtected.LOCKED_READINGS),
            corruption,
            clock,
            dispatchers.io,
        )
    }

    private var hub: HubReadings? = null

    /**
     * THE glucose hub's readings ([HubReadings]): the history once it is open ([readings]), this phone's own recent
     * readings in device-protected storage before; without those a clock set back leaves out, as [readings]. One per process.
     */
    @Synchronized
    fun hubReadings(): ReadingsRepository {
        check(hub == null) { "one hub per process: share the instance" }
        val h = HubReadings({ stored }, recentReadings, historyOpen, storage) { diagLog.log("readings", it) }
        hub = h
        scope.keep("history again") { h.recover() }
        return ClockedReadings(h, earlierClock, clock)
    }

    /**
     * The phone is unlocked: the readings taken before it go into the history, which opens ([unlocked]). Also at every
     * start of an unlocked phone (a process that died before the unlock may have left some). Call off the main thread.
     */
    suspend fun unlock() {
        requireUnlocked("the history")
        val h = synchronized(this) { hub }
        if (h != null) {
            h.unlock()
        } else {
            recentReadings.mergeInto(stored)
            historyOpen.value = true
        }
    }

    /** THE import path (Import history): every importer stores through it, deduplicated (`HistoryImport`). */
    val historyImport: HistoryImportStore by lazy { RoomHistoryImport(history.dao { it.readings() }, history.dao { it.treatments() }) }

    /** The pen ledger, stored with the treatments of each pen change in one transaction (`:pen`). */
    val penLedger: PenLedgerRepository by lazy { RoomPenLedgerRepository(history.dao { it.penLedger() }) }

    /**
     * The typed state file `files/state/<name>.json`. [whenCorrupt] is what the store continues from if the file is
     * damaged (it is also reported); choose it on purpose. One call per name for the process.
     */
    @Synchronized
    fun <T> typedStore(
        name: String,
        serializer: KSerializer<T>,
        initial: T,
        whenCorrupt: T,
    ): TypedStore<T> {
        require(name !in typedStores) { "typed store '$name' already exists: share the instance" }
        val deviceProtected = name in DeviceProtected.STATES
        val store =
            TypedStore(
                { File(filesDir(deviceProtected), "state/$name.json") },
                serializer,
                initial,
                whenCorrupt,
                json,
                corruption,
                clock,
                scope,
                open = { if (!deviceProtected) requireUnlocked("typed state '$name'") },
                health = storage,
            )
        typedStores[name] = store
        return store
    }

    /**
     * Before the process ends: every typed state the disk refused just now is written as soon as it takes it. A full disk never does,
     * so the caller says how long.
     */
    suspend fun saveWhatWaits() =
        coroutineScope {
            for (store in typedStores.values) launch { while (!store.saveNow()) delay(SAVE_AGAIN_MS) }
        }

    /** A plain file under `files/` with atomic writes and quarantine on damage (for formats DataStore doesn't fit). */
    fun <T> fileStore(
        relativePath: String,
        codec: FileCodec<T>,
    ): FileStore<T> = FileStore(File(credentialFiles, relativePath), codec, corruption, clock, dispatchers.io)

    /**
     * Re-reports damaged files earlier runs kept and nobody acknowledged, opens the databases and prunes the sharing
     * ledger ([Retention]), off the main thread. Call from `AppGraph.ready()`, once the phone is unlocked.
     */
    suspend fun ready() =
        withContext(dispatchers.io) {
            corruption.rescan(
                listOf(false, true).flatMap { deviceProtected ->
                    listOf(
                        QuarantineRoot(filesDir(deviceProtected), StoreKind.File),
                        QuarantineRoot(secureDir(deviceProtected), StoreKind.Secret),
                        QuarantineRoot(datastoreDir(deviceProtected), StoreKind.Settings),
                    )
                } + QuarantineRoot(place.database(SukraraDatabase.FILE).parentFile!!, StoreKind.Database),
            )
            // before the databases open: one found damaged now is brought back by itself
            attempt("damaged history") { damagedHistory.goOn() }
            attempt("damaged pump database") { damagedPump.goOn() }
            // each on its own: a history that can't be opened now never keeps the pump's from opening, nor the reverse
            attempt("history") { place.open(database) }
            attempt("sharing ledger") { prune() }
            attempt("pump database") { place.open(pumpDatabase) }
        }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun attempt(
        what: String,
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Survived.report(what, e)
        }
    }

    /**
     * Another history from here on, where [place] keeps several apart: [change] makes it name the other's files. The one before is
     * closed and stays as it is. No source runs meanwhile (the caller's part), and nothing of either is copied or deleted. Returns
     * once the readers follow; what was open is closed behind them.
     */
    suspend fun anotherHistory(change: suspend () -> Unit): Job {
        val h = checkNotNull(synchronized(this) { hub }) { "no hub" }
        var open = emptyList<RoomDatabase>()
        h.another {
            change()
            damagedHistory.leave()
            damagedPump.leave()
            open = listOfNotNull(history.another(), pumpHistory.another())
        }
        earlierClock.clear()
        attempt("damaged history") { damagedHistory.goOn() }
        attempt("damaged pump database") { damagedPump.goOn() }
        attempt("history") { place.open(database) }
        attempt("pump database") { place.open(pumpDatabase) }
        return scope.keep("the history before") {
            // once its last readers let go of it: closed under them, they would fail
            delay(LET_GO_MS)
            open.forEach { it.close() }
        }
    }

    /**
     * The followed Sukrara was left and its history stays: [kept] makes what is here of their log read-only, and what is still to come out of
     * a damaged history comes back like that too, but for their pump, which nothing shows any more. [kept] runs once more if it is what
     * finds the damage. Left without its history, there is nothing to say here: every delete takes the copies with it.
     */
    suspend fun linkLeft(kept: suspend () -> Unit) =
        damagedHistory.without(DamagedDatabase.LINK_LEFT) {
            damagedPump.without(PumpPerson.FOLLOWED) {
                // entries on their way back since before it was noted are in before [kept] looks
                database.treatments().afterWrites()
                kept()
            }
        }

    /** Whether the history holds readings or treatments that a followed Sukrara sent. */
    suspend fun holdsReceived(): Boolean = stored.spanOf(SourceId.Relayed).count > 0 || database.treatments().anyReceived()

    /**
     * Deletes those, and nothing that was read or logged here. A damaged copy whose rows are still to come back goes
     * whole: theirs would be here again after it.
     */
    suspend fun deleteReceived() {
        damagedHistory.emptied {
            database.readings().deleteOf(SourceId.Relayed.map { it.id })
            database.treatments().deleteReceived()
        }
    }

    private val broughtBack = MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The history got rows back from a damaged database ([DamagedDatabase]): who holds stored days reads them again. */
    val historyBroughtBack: Flow<Unit> = broughtBack

    private fun <T : RoomDatabase> damaged(
        live: LiveDatabase<T>,
        name: String,
        tables: List<String>,
    ) = DamagedDatabase(live, { place.database(name) }, tables, corruption, clock, scope, place::salvage) { rows ->
        diagLog.log("database", "$name was damaged: $rows rows brought back")
        broughtBack.tryEmit(Unit)
    }

    private val damagedHistory: DamagedDatabase<SukraraDatabase> by lazy { damaged(history, SukraraDatabase.FILE, HISTORY_TABLES) }

    private val damagedPump: DamagedDatabase<PumpDatabase> by lazy { damaged(pumpHistory, PumpDatabase.FILE, PUMP_TABLES) }

    /** Deletes the sharing ledger's entries older than [retention]; pending outbox entries are never deleted. */
    suspend fun prune() {
        val now = clock.now()
        // epoch seconds, as the owner engine marks them
        database.seenWraps().deleteBefore((now - retention.seenWraps).epochSecond)
        database.rejects().deleteBefore((now - retention.rejects).toEpochMilli())
        database.outbox().deleteSentBefore((now - retention.sentOutbox).toEpochMilli())
    }

    private companion object {
        const val LET_GO_MS = 3_000L
        const val SAVE_AGAIN_MS = 50L

        /**
         * What comes back from a damaged database: what the person has, then what sharing already handled. The readings first: they say
         * whether the log beside them came through a link.
         */
        val HISTORY_TABLES = listOf("readings", "treatments", "pen_ledger", "seen_wraps", "outbox", "rejects")
        val PUMP_TABLES =
            listOf("pump_status", "iob", "auto_dose", "delivery", "mode", "pump_part", "pump_alarm", "pump_bolus")
        val SOURCE_FILES = setOf("source.json", "source-backup.json")
    }
}
