// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.storage

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import kotlinx.coroutines.flow.Flow
import java.lang.Math
import java.time.Instant

/*
 * Storage ports. They live in this JVM module so pure engines and the in-memory fakes (`:core:testing`) can use
 * them; `:core:data` implements them on Android (DataStore, Keystore, Room).
 */

/** One setting of THE schema (`contracts/settings/settings.json`); the generated `SettingsSpec` lists them all. */
interface SettingSpec<T> {
    /** The schema key, also the Preferences DataStore key. */
    val key: String
    val default: T
}

/** Settings in Preferences DataStore, keyed by the schema. Unset settings read as their default. */
interface SettingsRepository {
    fun <T> flow(spec: SettingSpec<T>): Flow<T>

    suspend fun <T> set(
        spec: SettingSpec<T>,
        value: T,
    )

    /** Applies [transform] to the stored value in one atomic edit (two quick edits from different screens both land). */
    suspend fun <T> update(
        spec: SettingSpec<T>,
        transform: (T) -> T,
    )
}

/** One typed state file (typed DataStore with kotlinx.serialization). Updates are atomic. */
interface StateStore<T> {
    val data: Flow<T>

    suspend fun update(transform: (T) -> T)
}

/**
 * Small secrets (identity key, sensor pairing secrets, account passwords / tokens), AES-GCM encrypted with an Android
 * Keystore key (alias `sukrara.<name>`) in `files/secure/<name>.bin`. Never in backups, never logged.
 */
interface SecureStore {
    /**
     * The secret, or null when none was ever written (or it was deleted). A secret that exists but can't be read
     * throws [SecretUnreadableException]: callers must never treat that as "no secret" (e.g. "no identity").
     */
    suspend fun read(name: String): ByteArray?

    suspend fun write(
        name: String,
        bytes: ByteArray,
    )

    suspend fun delete(name: String)

    /**
     * Whether a secret is stored, without opening it: what [read] != null says, an unreadable one included. Stores
     * that can tell without decrypting (a file check) override it.
     */
    suspend fun exists(name: String): Boolean =
        try {
            read(name) != null
        } catch (_: SecretUnreadableException) {
            true
        }
}

/** A stored secret exists but can't be decrypted now. The file stays in place (a damaged one is also copied aside). */
class SecretUnreadableException(
    val name: String,
    /** True when retrying later may work (the Keystore was busy); false when the file is damaged. */
    val transient: Boolean,
    cause: Throwable?,
) : Exception("secret '$name' unreadable (transient=$transient)", cause)

/**
 * How many stored entries there are and when the oldest and newest are (null when [count] is 0); for readings also
 * how many [GLUCOSE_SLOT_S] stretches hold one ([slots]: the glucose time, the same on every screen whatever the
 * source's cadence).
 */
data class StoredSpan(
    val count: Int,
    val first: Instant?,
    val last: Instant?,
    val slots: Int = count,
) {
    /** The glucose time these readings cover, in minutes ([slots] × 5 min). */
    val glucoseMinutes: Long get() = slots * GLUCOSE_SLOT_S / 60

    companion object {
        val EMPTY = StoredSpan(0, null, null)
    }
}

/**
 * The stretch glucose time is counted in (5 min): "18 hours of glucose" counts the 5-minute stretches that hold a
 * reading, so a minute's readings and a 5-minute source's say the same, and the delete-history dialog and the export
 * (a row each 5 minutes) agree.
 */
const val GLUCOSE_SLOT_S = 300L

/** The glucose time [times] cover, in minutes: the [GLUCOSE_SLOT_S] stretches that hold one, × 5 min. */
fun glucoseMinutes(times: Sequence<Instant>): Long =
    times.map { Math.floorDiv(it.epochSecond, GLUCOSE_SLOT_S) }.distinct().count() * GLUCOSE_SLOT_S / 60

/**
 * Glucose history (Room): the current person's readings (a person change deletes them all, [deleteAll]). Upserting
 * goes through THE rank rule ([app.mauri.sukrara.core.model.ReadingRank]): one reading per measurement whichever
 * sources brought it, the same timestamp and source replacing its value. Imported history is stored through
 * [HistoryImportStore].
 */
interface ReadingsRepository {
    /** Readings at or after [from], oldest first, updated as new ones arrive. */
    fun window(from: Instant): Flow<List<Reading>>

    /** The newest reading, updated as new ones arrive. */
    fun latest(): Flow<Reading?>

    /** Readings in [from, to), oldest first (backfill, export). */
    suspend fun range(
        from: Instant,
        to: Instant,
    ): List<Reading>

    suspend fun upsert(readings: List<Reading>)

    /** How many readings from [sources] are stored and their first and last time. */
    suspend fun spanOf(sources: Set<SourceId>): StoredSpan

    /**
     * The readings with `t` in [[from], [to]) (null = no bound): how many, their first and last time, their 5-minute
     * slots, counted in storage (years of readings are never loaded for it). No bounds = what [deleteAll] would delete.
     */
    suspend fun span(
        from: Instant? = null,
        to: Instant? = null,
    ): StoredSpan

    /**
     * A person change: deletes every reading (they were the previous person's); returns how many. [before] = tried again after it
     * failed, with that moment: the new person's readings since then stay.
     */
    suspend fun deleteAll(before: Instant? = null): Int

    /** The phone's clock or its time zone changed: the readings of a clock set back are left out at once (#355). */
    suspend fun clockChanged() = Unit
}

/**
 * How a treatment reached this phone and whether the wearer has it (followers write through an outbox): [Local] = the
 * wearer's own, [Pending] = a writer's version on its way, [Delivered] = a relay or the wearer's phone has it, [Failed]
 * = nothing took it within 2 minutes (or it couldn't be sent at all): shown as *Not sent* with *Retry*, and still sent
 * again on every connect.
 */
enum class TreatmentDelivery { Local, Pending, Delivered, Failed }

/**
 * A stored treatment with what sharing needs: [creator] (the key that created it; writers may change only their
 * own), [author] (the key that signed this version), [via] (relay host / source), the pen-read keys as opaque
 * JSON owned by the pens code, and [importedFrom] for an entry Import history brought back (kept through edits).
 */
data class TreatmentRecord(
    val treatment: Treatment,
    val creator: String? = null,
    val author: String? = null,
    val via: String? = null,
    val receivedAt: Instant? = null,
    val delivery: TreatmentDelivery = TreatmentDelivery.Local,
    val penJson: String? = null,
    val importedFrom: ImportSource? = null,
) {
    /** Imported history: shown, exported and shared with followers, never uploaded to a service ([ImportSource]). */
    val imported: Boolean get() = importedFrom != null

    /**
     * Taken from the Nightscout source's site (another app logged it there): read-only here (*From Nightscout*), never
     * sent back to that site, and not to Tidepool (contracts/sources/outputs.json `nightscout-treatments`).
     */
    val fromSite: Boolean get() = via == FROM_NIGHTSCOUT

    /**
     * Kept from a Sukrara link this phone left with its history (one person, one link): the wearer's log, shown and
     * exported, read-only here and never sent anywhere by the next source (docs/44 Appendix G finding 10).
     */
    val fromLink: Boolean get() = via == FROM_LINK

    /**
     * Logged from Sukrara on the watch (`POST /sukrara/entries`): the watch's *Undo* may take only these back
     * (contracts/watchface/payload README "Undo from the watch"). A version from another device makes it that device's.
     */
    val fromWatch: Boolean get() = via == FROM_WATCH

    /**
     * A manual bolus or meal the MiniMed pump gave, read from CareLink (docs/51 D4): read-only here (*From your pump*),
     * never sent back, not to LibreView, Tidepool only when the source's data goes there (contracts/sources/outputs.json
     * `carelink-treatments`).
     */
    val fromPump: Boolean get() = via == FROM_CARELINK

    companion object {
        /** [via] of an entry the Nightscout source took from its site. */
        const val FROM_NIGHTSCOUT = "nightscout"

        /** [via] of an entry kept from a Sukrara link this phone left ([fromLink]). */
        const val FROM_LINK = "link"

        /** [via] of an entry this phone stored from Sukrara on the watch ([fromWatch]). */
        const val FROM_WATCH = "watch"

        /** [via] of a bolus or meal the MiniMed pump gave, read from CareLink ([fromPump]). */
        const val FROM_CARELINK = "carelink"
    }
}

/**
 * Treatments (Room), merged by the contract's `(u, o)` ([app.mauri.sukrara.core.model.supersedes]). Deleted ones stay
 * as tombstones for sync.
 */
interface TreatmentsRepository {
    /** Not-deleted treatments with `at` in [from, to), oldest first, updated live. */
    fun between(
        from: Instant,
        to: Instant,
    ): Flow<List<Treatment>>

    /** Not-deleted treatments with `at` at or after [from] (later ones included, however far), oldest first, updated live. */
    fun since(from: Instant): Flow<List<Treatment>>

    suspend fun get(id: String): TreatmentRecord?

    /**
     * Stores [record] only if it [supersedes][app.mauri.sukrara.core.model.supersedes] the stored version (or none is
     * stored); returns true when stored.
     */
    suspend fun upsertIfNewer(record: TreatmentRecord): Boolean

    /**
     * Atomically insert a detected set change unless its id or a set change at or after [from] already exists.
     * Tombstones count. Only a store with this transaction can offer automatic logging.
     */
    suspend fun insertDetectedSet(record: TreatmentRecord, from: Instant): Boolean = false

    /** Every record changed after [since], tombstones included (sync). */
    suspend fun changedSince(since: Instant): List<TreatmentRecord>

    /**
     * Every record changed or dated after [since], tombstones included, and whatever [since] is the [newest] last changed and the
     * [newest] last dated ones: a clock that is wrong now, or was, can't make them all look old. Imported history and a left
     * link's log don't count towards those.
     */
    suspend fun recent(
        since: Instant,
        newest: Int,
    ): List<TreatmentRecord>

    /** Stores [record] whatever is stored (the wearer's own entry over a writer's copy, a delivery mark). */
    suspend fun replace(record: TreatmentRecord)

    /**
     * The not-deleted entries with `at` in [[from], [to]) (null = no bound): how many and their first and last `at`. No
     * bounds = what [deleteAll] would remove.
     */
    suspend fun span(
        from: Instant? = null,
        to: Instant? = null,
    ): StoredSpan

    /** The not-deleted records with `at` in [from, to), oldest first (the export reads its period a part at a time). */
    suspend fun records(
        from: Instant,
        to: Instant,
    ): List<TreatmentRecord>

    /**
     * Removes every entry (a person change; a follower stopped following: the wearer's log goes with it). [before] = tried again
     * after it failed, with that moment: what the new person logged on this phone (or its watch) since then stays.
     */
    suspend fun deleteAll(before: Instant? = null)
}

/**
 * The pen ledger (one JSON document owned by `:pen`; the wearer's phone only, never synced) stored next to the
 * treatments a pen change writes: [commit] stores both in one transaction (docs/29), so a crash can never leave a dose
 * in the ledger pointing at an entry that isn't in the log, or an entry the ledger doesn't know it wrote.
 */
interface PenLedgerRepository {
    /** The stored ledger, or null before the first pen. */
    suspend fun ledger(): String?

    /** Insulin entries and pen entries, tombstones included: all the pen engine compares a read with. */
    suspend fun insulin(): List<TreatmentRecord>

    /**
     * Stores [ledger] and each of [records] that is newer (`modifiedAt`) than the stored version, in one transaction;
     * returns the records it stored (sharing then gets them).
     */
    suspend fun commit(
        ledger: String,
        records: List<TreatmentRecord>,
    ): List<TreatmentRecord>
}

/**
 * Until when the uploads to a service (LibreView, Nightscout, Tidepool) hold an entry back, epoch s: a pen entry
 * while its session can still grow (until 10 min after its last dose, docs/29), so a top-up isn't sent as a
 * change right after the first version. Null = send it now.
 */
fun interface UploadHold {
    fun until(record: TreatmentRecord): Long?

    companion object {
        val NONE = UploadHold { null }
    }
}
