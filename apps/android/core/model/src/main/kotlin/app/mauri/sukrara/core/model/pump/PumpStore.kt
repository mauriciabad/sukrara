// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import java.security.MessageDigest

/**
 * THE pump stores (contracts/pump/README.md "The stores", cases/store.json; the Mac's PumpFileStore the same): per
 * source its status and info, and the rows of every [PumpUpdate] it sent, kept as readings are (no age limit); a
 * change of whose glucose deletes them all (bolus details are rows of the update: [PumpUpdate.boluses]). `:core:data`'s Room `pump.db` implements it, apart from the main database.
 * The hub stores each update and replays the stores ([replay]) when it starts and when a source attaches.
 */
interface PumpStore {
    /** [u] from [info]'s source, as the hub keeps it ([PumpFeed.accept]): its rows upserted by their keys. */
    suspend fun store(
        info: PumpSourceInfo,
        u: PumpUpdate,
    )

    /** [info]'s source feeds the hub: it replays at the next start. */
    suspend fun attach(info: PumpSourceInfo)

    /** Source [id] left the hub (turned off, removed): its rows stay as history, it no longer replays at start. */
    suspend fun detach(id: String)

    /** The sources attached when the app last ran, as they said who they are: the hub replays them at start. */
    suspend fun attached(): List<PumpSourceInfo>

    /** What the hub keeps of source [id] at [now] ([PumpFeed.window]) as one update; null = nothing stored. */
    suspend fun replay(
        id: String,
        now: Long,
    ): PumpUpdate?

    /**
     * What is stored of source [from] is source [to]'s from here on (the person's Nightscout site moved), all of it or, when
     * the store fails, none; a row or status [to] has itself stays, and [to] isn't attached by it. Nothing stored = nothing
     * changes.
     */
    suspend fun move(
        from: String,
        to: String,
    )

    /** Every row of source [id], no age limit (history, export); null = nothing stored. */
    suspend fun rows(id: String): PumpUpdate?

    /** A change of whose glucose: every pump row and bolus detail goes, no source stays attached. */
    suspend fun deleteAll()

    /**
     * Source [id] reads another person's pump (Medtrum EasyView's *Whose pump*): its rows and status go, so the one
     * before's never show as theirs (the Mac's `take`).
     */
    suspend fun delete(id: String)
}

/**
 * What a pump says about one bolus beyond a treatment's units (docs/53 §4.3 "Boluses stay treatments"): a hub row keyed by
 * its [record] ([PumpRecord.id]), so a bolus she gave keeps its marks beside its [treatment] (delivered of programmed, the
 * extended part, how it ended) and a bolus the pump can't say she gave (CareLink's `UNDETERMINED`) is drawn as
 * [unconfirmed] without ever being a treatment (null [treatment]: never stored as one, never given to an alert).
 */
data class PumpBolusDetail(
    val record: String,
    val t: Long,
    /** The read-only treatment it is (a bolus she gave), null = none (the pump's unconfirmed bolus). */
    val treatment: String? = null,
    val delivered: Double? = null,
    val programmed: Double? = null,
    val extUnits: Double? = null,
    val extMinutes: Int? = null,
    val ended: BolusEnd? = null,
    /** Neither delivered nor known not to be: never shown as delivered. */
    val unconfirmed: Boolean = false,
)

/** A pump record's id as stored and synced: hashed with its source, never the pump's own id (or a serial). */
object PumpRecord {
    /** Lowercase hex of the first 16 bytes of SHA-256(`<source>:<record>`). */
    fun id(
        source: String,
        record: String,
    ): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest("$source:$record".toByteArray())
            .take(16)
            .joinToString("") { "%02x".format(it) }
}
