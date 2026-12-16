// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import kotlinx.coroutines.flow.Flow

/**
 * A source's rank, highest first: the hub reads one source at a time, the highest-ranked fresh one (contracts/pump/
 * README.md "The hub"; the readings' order, contracts/sources/dedup.json, without the home network: a pump has none).
 */
enum class PumpRank(
    val id: String,
) {
    /** The pump itself over Bluetooth. */
    Pump("pump"),

    /** An app on this phone: MiniMed Mobile's notification, AAPS's broadcast, an official app's notification. */
    PhoneApp("phone_app"),

    /** A service over the internet: CareLink, Nightscout, Medtrum EasyView. */
    Online("online"),

    /** A history-only service (Tandem Source): never live. */
    OnlineHistory("online_history"),

    /** Another Sukrara (a follower's wearer, sharing version 4). */
    Sukrara("sukrara"),
    Imported("imported"),
    ;

    companion object {
        fun of(id: String?): PumpRank? = entries.firstOrNull { it.id == id }
    }
}

/** The pump link now: fresh, old (struck, with its age) or lost (contracts/pump/README.md "The hub"). */
enum class PumpLink(
    val id: String,
) {
    Fresh("fresh"),
    Old("old"),
    Lost("lost"),
    ;

    companion object {
        fun of(id: String?): PumpLink? = entries.firstOrNull { it.id == id }
    }
}

/**
 * What a source can say (docs/54 A2). The hub keeps only what the source can say: a reported rate where it has a live
 * rate, automatic doses split from basal where it tells them apart, and so on ([PumpFeed.apply]).
 */
data class PumpCaps(
    /** Sends the basal rate now (intervals with rates); false = dose-only (auto basal pulses in 5-min slots). */
    val liveRate: Boolean,
    /** Tells automatic boluses (corrections, SMBs) from auto basal; false = every automatic dose counts as basal. */
    val separatesAutoBoluses: Boolean,
    /** Sends the pump's active insulin. */
    val sendsIob: Boolean,
    /** Sends a negative active insulin (a loop's net IOB); false = a minus is never shown. */
    val sendsMinus: Boolean,
    /** Sends the pump's maximum basal rate. */
    val sendsMax: Boolean,
    /** Says a bolus while it goes in (starting, delivering x of y, extended). */
    val liveBolus: Boolean,
)

/** Who a source is and how it speaks: fixed for the source's life. */
data class PumpSourceInfo(
    /** The source's id (contracts/sources: `minimed`, `nightscout`…; `synthetic` in debug builds). */
    val id: String,
    /** The model family id (`minimed_780g`, `omnipod_5`…), null = not said. */
    val model: String?,
    val algorithm: PumpAlgorithm,
    val caps: PumpCaps,
    val rank: PumpRank,
    /** How often its status comes, in seconds (the pump's own cadence, not the glucose's). */
    val everyS: Long,
    /** How late its status reaches this device, in seconds. */
    val delayS: Long,
    /** The automatic boluses' own window for the rate (Control-IQ's 60 min), null = the rate's window. */
    val bolusWindowMin: Int? = null,
    /**
     * The loop system it reads (`aaps`), null = its own: two sources of one system are one pump (contracts/pump/README.md
     * "One pump, two sources", [PumpKin]).
     */
    val system: String? = null,
)

/**
 * A span `[from, to]` (epoch s) an update mirrors: the records a source lists in full there (automatic doses, delivery
 * intervals, bolus details) that the update doesn't hold are gone. Active insulin, modes, alarms and parts are said as
 * the source sees them and never cleared by a span, except an imported history's ([PumpRank.Imported]): its report lists
 * everything there.
 */
data class PumpSpan(
    val from: Long,
    val to: Long,
)

/**
 * One batch from a source, the unit the hub merges (and A3 stores): the latest status (null = unchanged) and series
 * rows, each upserted by its key: active insulin and automatic doses by time (and kind), intervals by start, modes by
 * id, parts by kind and start, alarms by kind and time, bolus details by record. [covers]: the span the batch mirrors
 * (CareLink's answer).
 */
data class PumpUpdate(
    val status: PumpStatus? = null,
    val iob: List<IobPoint> = emptyList(),
    val doses: List<AutoDose> = emptyList(),
    val intervals: List<DeliveryInterval> = emptyList(),
    val modes: List<PumpMode> = emptyList(),
    val parts: List<PumpPart> = emptyList(),
    val alarms: List<PumpAlarm> = emptyList(),
    /** The pump's maximum basal rate (u/h), null = unchanged. */
    val maxBasal: Double? = null,
    val covers: PumpSpan? = null,
    val boluses: List<PumpBolusDetail> = emptyList(),
)

/**
 * A pump source: MiniMed (I2), Nightscout (I1), AAPS's broadcast (I3)… and the debug builds' synthetic pump. It emits
 * [updates] while it is collected; the hub collects every attached source and reads the best one ([PumpHub]).
 */
interface PumpSource {
    val info: PumpSourceInfo
    val updates: Flow<PumpUpdate>
}

/**
 * A reading source that reads a pump too (Nightscout's `devicestatus` and treatments): the pump source it found, null =
 * none (no pump in the data, or the source stopped). A new value replaces the last (the uploader told apart anew).
 */
interface PumpSourcing {
    val pumps: Flow<PumpSource?>
}
