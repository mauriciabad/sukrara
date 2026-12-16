// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import app.mauri.sukrara.core.data.db.DatabaseSalvage
import app.mauri.sukrara.core.data.db.LiveDatabase
import app.mauri.sukrara.core.data.db.PumpDatabase
import app.mauri.sukrara.core.data.db.QuarantiningOpenHelperFactory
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
import app.mauri.sukrara.core.data.readings.HubReadings
import app.mauri.sukrara.core.data.readings.RecentReadings
import app.mauri.sukrara.core.data.secure.KeystoreSecretBox
import app.mauri.sukrara.core.data.secure.KeystoreSecureStore
import app.mauri.sukrara.core.data.secure.SecretBox
import app.mauri.sukrara.core.data.settings.DataStoreSettingsRepository
import app.mauri.sukrara.core.data.settings.PreferenceStores
import app.mauri.sukrara.core.data.settings.SettingsTransfer
import app.mauri.sukrara.core.data.state.TypedStore
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpStore
import app.mauri.sukrara.core.model.storage.HistoryImportStore
import app.mauri.sukrara.core.model.storage.PenLedgerRepository
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.time.Duration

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
    private val context: Context,
    private val appVersion: String,
    private val dispatchers: DispatcherProvider,
    private val clock: Clock,
    private val retention: Retention = Retention(),
    private val secretBox: SecretBox = KeystoreSecretBox(),
    /** The phone was unlocked since it started (credential-encrypted storage is readable). */
    private val userUnlocked: () -> Boolean = { context.userUnlocked },
) {
    /** Lives as long as the process: DataStore instances must never be closed and reopened on the same file. */
    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)
    private val typedStores = mutableMapOf<String, TypedStore<*>>()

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
    private val deviceFiles: File by lazy { context.createDeviceProtectedStorageContext().filesDir }

    /** The credential-encrypted `files/` dir; refused before the first unlock. */
    private val credentialFiles: File
        get() {
            requireUnlocked("files/")
            return context.filesDir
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
        DiagLog({ File(credentialFiles, "diag") }, clock, dispatchers.io, scope, writable = userUnlocked)
    }

    private val preferenceStores by lazy {
        PreferenceStores({ store -> datastoreDir(store in DeviceProtected.SETTINGS) }, corruption, clock, scope, storage)
    }

    val settings: SettingsRepository by lazy { DataStoreSettingsRepository(preferenceStores) }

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
     * True once this process opened a database of another version and replaced it with an empty one (no migrations,
     * [SukraraDatabase]): setup offers Import history again.
     */
    val databaseReplaced = MutableStateFlow(false)

    val database: SukraraDatabase get() = history.now

    /** [database], opened again when its file was found damaged and replaced while it was open. */
    private val history = LiveDatabase("history") { openHistory() }

    private fun openHistory(): SukraraDatabase {
        requireUnlocked("the database")
        return Room
            .databaseBuilder(context, SukraraDatabase::class.java, SukraraDatabase.FILE)
            .openHelperFactory(QuarantiningOpenHelperFactory(::historyDamaged))
            // no migrations: another version, older or newer, is dropped (every table) and created afresh. This one call
            // covers downgrades too (fallbackToDestructiveMigrationOnDowngrade would require migrations on upgrades again)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .addCallback(
                object : RoomDatabase.Callback() {
                    override fun onDestructiveMigration(db: SupportSQLiteDatabase) {
                        databaseReplaced.value = true
                        diagLog.log("database", "another version was replaced by an empty database")
                    }
                },
            ).setQueryCoroutineContext(dispatchers.io)
            .build()
    }

    /**
     * The pump stores (contracts/pump/README.md "The stores"): a database of their own, so a pump schema change never
     * replaces the history and treatments in [database]. The same policy: another version is replaced by an empty one.
     */
    val pumpDatabase: PumpDatabase get() = pumpHistory.now

    private val pumpHistory = LiveDatabase("pump") { openPump() }

    private fun openPump(): PumpDatabase {
        requireUnlocked("the pump database")
        return Room
            .databaseBuilder(context, PumpDatabase::class.java, PumpDatabase.FILE)
            .openHelperFactory(QuarantiningOpenHelperFactory(::pumpDamaged))
            .fallbackToDestructiveMigration(dropAllTables = true)
            .addCallback(
                object : RoomDatabase.Callback() {
                    override fun onDestructiveMigration(db: SupportSQLiteDatabase) {
                        diagLog.log("database", "another pump database version was replaced by an empty one")
                    }
                },
            ).setQueryCoroutineContext(dispatchers.io)
            .build()
    }

    /** THE pump stores: the pump hub stores every update here and replays it at start; a person change empties them. */
    val pumpStore: PumpStore by lazy { RoomPumpStore(pumpHistory.dao { it.pump() }) }

    /**
     * Every stored reading: the current person's (a person change deletes them). What the hub, the history, the report,
     * the export and the uploads read.
     */
    val readings: ReadingsRepository by lazy { RoomReadingsRepository(history.dao { it.readings() }) { fence() } }

    /**
     * The kept history's fence every store of [readings] respects (`ReadingRank.plan`); the app points it at its
     * `history.json` ([HistoryFence]) before anything is stored. None by default (tests, before that).
     */
    @Volatile
    var fence: suspend () -> java.time.Instant? = { null }

    val treatments: TreatmentsRepository by lazy { RoomTreatmentsRepository(history.dao { it.treatments() }) }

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
     * readings in device-protected storage before. One per process.
     */
    @Synchronized
    fun hubReadings(): HubReadings {
        check(hub == null) { "one hub per process: share the instance" }
        return HubReadings({ readings }, recentReadings, historyOpen, storage) { diagLog.log("readings", it) }.also { h ->
            hub = h
            scope.keep("history again") { h.recover() }
        }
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
            recentReadings.mergeInto(readings)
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
                } + QuarantineRoot(context.getDatabasePath(SukraraDatabase.FILE).parentFile!!, StoreKind.Database),
            )
            // before the databases open: one found damaged now is brought back by itself
            attempt("damaged history") { bringBackRest() }
            // each on its own: a history that can't be opened now never keeps the pump's from opening, nor the reverse
            attempt("history") { database.openHelper.writableDatabase }
            attempt("sharing ledger") { prune() }
            attempt("pump database") { pumpDatabase.openHelper.writableDatabase }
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

    private fun historyDamaged(db: File) = setAside(db, history, HISTORY_TABLES) { database.openHelper.writableDatabase }

    private fun pumpDamaged(db: File) = setAside(db, pumpHistory, PUMP_TABLES) { pumpDatabase.openHelper.writableDatabase }

    private val broughtBack = MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The history got rows back from a damaged database ([DatabaseSalvage]): who holds stored days reads them again. */
    val historyBroughtBack: Flow<Unit> = broughtBack

    /**
     * SQLite found the database damaged and is about to delete it: its file (and its WAL, which holds the newest rows) is
     * moved aside first, which needs no space, and reported. Then [live] opens a new one and every row of [tables] that
     * can still be read comes back into it ([DatabaseSalvage]); the damaged file stays.
     */
    private fun setAside(
        db: File,
        live: LiveDatabase<*>,
        tables: List<String>,
        into: () -> SupportSQLiteDatabase,
    ) {
        val now = clock.now()
        val kept = FileStore.quarantineTarget(db, now.toEpochMilli())
        val moved = db.renameTo(kept)
        if (moved) File(db.path + "-wal").renameTo(File(kept.path + "-wal"))
        corruption.report(CorruptFile(StoreKind.Database, db.name, kept.takeIf { moved }, now, "sqlite corruption"))
        live.replaced()
        if (moved) bringBack(kept, db.name, tables, into)
    }

    /**
     * Brings back what [kept] still holds, until it is done: a full phone can't take the rows now, and a restart in between
     * goes on with it ([ready]). A row already there isn't added twice; [DONE] beside [kept] says it is finished.
     */
    private fun bringBack(
        kept: File,
        name: String,
        tables: List<String>,
        into: () -> SupportSQLiteDatabase,
    ) {
        scope.keep("salvage of $name") {
            // once the reader that found the damage let go of the old file
            delay(SALVAGE_AFTER_MS)
            val rows = DatabaseSalvage.into(kept, into(), tables)
            corruption.broughtBack(kept, rows)
            diagLog.log("database", "$name was damaged: $rows rows brought back")
            broughtBack.tryEmit(Unit)
            runCatching { File(kept.path + CorruptionLog.DONE).writeText("$rows") }
        }
    }

    /** The damaged databases of earlier runs whose rows aren't back yet. */
    private fun bringBackRest() {
        for (f in corruption.files.value.filter { it.kind == StoreKind.Database }) {
            val kept = f.quarantinedTo ?: continue
            val done = File(kept.path + CorruptionLog.DONE)
            if (done.exists()) {
                done.readText().toIntOrNull()?.let { corruption.broughtBack(kept, it) }
            } else if (f.store == SukraraDatabase.FILE) {
                bringBack(kept, f.store, HISTORY_TABLES) { database.openHelper.writableDatabase }
            } else {
                bringBack(kept, f.store, PUMP_TABLES) { pumpDatabase.openHelper.writableDatabase }
            }
        }
    }

    /** Deletes the sharing ledger's entries older than [retention]; pending outbox entries are never deleted. */
    suspend fun prune() {
        val now = clock.now()
        // epoch seconds, as the owner engine marks them
        database.seenWraps().deleteBefore((now - retention.seenWraps).epochSecond)
        database.rejects().deleteBefore((now - retention.rejects).toEpochMilli())
        database.outbox().deleteSentBefore((now - retention.sentOutbox).toEpochMilli())
    }

    private companion object {
        /** What comes back from a damaged database: what the person has, then what sharing already handled. */
        val HISTORY_TABLES = listOf("readings", "treatments", "pen_ledger", "seen_wraps", "outbox", "rejects")
        val PUMP_TABLES =
            listOf("pump_status", "iob", "auto_dose", "delivery", "mode", "pump_part", "pump_alarm", "pump_bolus")
        const val SALVAGE_AFTER_MS = 500L
        val SOURCE_FILES = setOf("source.json", "source-backup.json")
    }
}
