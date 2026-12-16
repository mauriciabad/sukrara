// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.AutomaticDose
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.ModeBy
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpRecord
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.pump.SuspendWhy
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.ImportEntry
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.time.Instant
import java.time.format.DateTimeParseException
import kotlin.math.roundToInt

/**
 * Tidepool's data model read back into Sukrara's (Import history's Tidepool download), the inverse of `TidepoolData`.
 *
 * - `cbg` → readings (Tidepool returns mmol/L: × 18.01559, Tidepool's own factor, so what Sukrara sent comes back as
 *   the same mg/dL); its trend rate when it is in mg/dL/minute.
 * - `bolus` (delivered `normal` + `extended`; only the boluses she gave, never an `automated` one or an unknown
 *   subType: the automatic-dose guard, [AutomaticDose]) and `insulin` (`dose.total`, `formulation.simple.actingType` long /
 *   intermediate → long-acting, anything else rapid) → insulin entries; `food` (`nutrition.carbohydrate.net` in grams)
 *   and a bolus calculator's `wizard` `carbInput` (grams) → carbs; a datum's `notes` → the entry's note; Tidepool
 *   notes (message service, not replies) → note entries.
 * - A pump's records ([pump], contracts/history/tidepool-pump.json) → the pump stores as an imported history
 *   ([INFO]): `basal` → delivery intervals, `automated` boluses → automatic doses, her boluses' pump details,
 *   `deviceEvent` → parts, alarms and modes, `dosingDecision` → active insulin.
 * - Not read: `smbg` (finger-stick), `pumpSettings`, `pumpStatus` (the pump now: nothing for past days).
 * - Ids: an entry Sukrara sent (`origin.id` `sukrara-tr-<id>`) comes back with its own id; any other gets a stable id
 *   from Tidepool's datum id, so a second import matches it by id.
 */
object TidepoolHistory {
    /** The data types read (one request per window). */
    val TYPES = listOf("cbg", "bolus", "insulin", "food", "wizard", "basal", "deviceEvent", "dosingDecision")

    /**
     * The imported pump history as a pump source (never read on its own: it fills the time before the live source's
     * data, `PumpHistory`): Tidepool's basal carries rates, its `automated` boluses are apart, a loop's
     * `dosingDecision` carries its (net) active insulin.
     */
    val INFO =
        PumpSourceInfo(
            id = "tidepool",
            model = null,
            algorithm = PumpAlgorithm.Unknown,
            caps =
                PumpCaps(
                    liveRate = true,
                    separatesAutoBoluses = true,
                    sendsIob = true,
                    sendsMinus = true,
                    sendsMax = false,
                    liveBolus = false,
                ),
            rank = PumpRank.Imported,
            everyS = 0,
            delayS = 0,
        )

    const val MGDL_PER_MMOL = 18.01559
    private const val OURS = "sukrara-tr-"
    private val UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

    fun readings(data: JsonArray): List<Reading> =
        data.mapNotNull { e ->
            val d = e as? JsonObject ?: return@mapNotNull null
            if (d.text("type") != "cbg") return@mapNotNull null
            val t = d.time() ?: return@mapNotNull null
            val v = d.number("value") ?: return@mapNotNull null
            val mgdl = if (d.text("units").orEmpty().startsWith("mmol", ignoreCase = true)) v * MGDL_PER_MMOL else v
            val rate = d.number("trendRate")?.takeIf { d.text("trendRateUnits") == "mg/dL/minute" }
            Reading(t, mgdl.roundToInt(), rate, ImportSource.Tidepool.readings)
        }

    fun treatments(data: JsonArray): List<ImportEntry> =
        data.flatMap { e ->
            val d = e as? JsonObject ?: return@flatMap emptyList()
            val t = d.time() ?: return@flatMap emptyList()
            when (d.text("type")) {
                "bolus" -> {
                    // the loop's automatic boluses are never a treatment: they would quiet highs (AutomaticDose)
                    if (AutomaticDose.tidepool(d.text("subType"))) return@flatMap emptyList()
                    listOfNotNull(
                        ((d.number("normal") ?: 0.0) + (d.number("extended") ?: 0.0)).takeIf { it > 0 }?.let {
                            entry(d, TreatmentKind.RapidInsulin, it, t)
                        },
                    )
                }

                "insulin" -> {
                    val acting = d.obj("formulation")?.obj("simple")?.text("actingType")
                    val kind = if (acting == "long" || acting == "intermediate") TreatmentKind.LongInsulin else TreatmentKind.RapidInsulin
                    listOfNotNull(
                        d
                            .obj("dose")
                            ?.number("total")
                            ?.takeIf { it > 0 }
                            ?.let { entry(d, kind, it, t) },
                    )
                }

                "food" -> {
                    val carbs = d.obj("nutrition")?.obj("carbohydrate")
                    val grams = carbs?.number("net")?.takeIf { carbs.text("units").let { u -> u == null || u == "grams" } }
                    listOfNotNull(grams?.takeIf { it > 0 }?.let { entry(d, TreatmentKind.Carbs, it, t) })
                }

                "wizard" -> {
                    val grams = d.number("carbInput")?.takeIf { d.text("carbUnits").let { u -> u == null || u == "grams" } }
                    listOfNotNull(grams?.takeIf { it > 0 }?.let { entry(d, TreatmentKind.Carbs, it, t, key = "wizard") })
                }

                else -> {
                    emptyList()
                }
            }
        }

    /** Tidepool notes (`GET /message/notes`): each top-level note with text becomes a note entry. */
    fun notes(messages: JsonArray): List<ImportEntry> =
        messages.mapNotNull { e ->
            val m = e as? JsonObject ?: return@mapNotNull null
            if (!m.text("parentmessage").isNullOrEmpty()) return@mapNotNull null
            val text = m.text("messagetext")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val at = m.text("timestamp")?.let(::instant) ?: return@mapNotNull null
            val id = HistoryImport.treatmentId(ImportSource.Tidepool, "note:" + (m.text("id") ?: m.text("guid") ?: "$at|$text"))
            ImportEntry(
                TreatmentRecord(
                    Treatment(id, TreatmentKind.Note, 0.0, at, text, at, false, TreatmentOrigin.Phone),
                    importedFrom = ImportSource.Tidepool,
                ),
            )
        }

    private fun entry(
        d: JsonObject,
        kind: TreatmentKind,
        amount: Double,
        at: Instant,
        key: String = kind.name,
    ): ImportEntry {
        val id = id(d, at, amount, key)
        val note =
            (d["notes"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?.joinToString(" ")
                ?.trim()
                .orEmpty()
        val rounded = if (kind == TreatmentKind.Carbs) Math.round(amount * 10) / 10.0 else Math.round(amount * 1000) / 1000.0
        return ImportEntry(
            TreatmentRecord(
                Treatment(id, kind, rounded, at, note, at, false, TreatmentOrigin.Phone),
                importedFrom = ImportSource.Tidepool,
            ),
            // the uploading device: the same dose from two of them is one entry, two from one are two
            device = d.text("deviceId").orEmpty(),
        )
    }

    /** The entry's id: Sukrara's own (`origin.id` `sukrara-tr-<id>`), else a stable one from Tidepool's datum. */
    private fun id(
        d: JsonObject,
        at: Instant,
        amount: Double,
        key: String,
    ): String =
        ours(d) ?: HistoryImport.treatmentId(ImportSource.Tidepool, "${d.text("id") ?: d.obj("origin")?.text("id") ?: "$at|$amount"}:$key")

    private fun ours(d: JsonObject): String? =
        d
            .obj("origin")
            ?.text("id")
            ?.takeIf { it.startsWith(OURS) }
            ?.removePrefix(OURS)
            ?.takeIf { UUID.matches(it) }

    /**
     * A pump's records as one update of the imported history ([INFO]; contracts/history/tidepool-pump.json, from
     * Tidepool's data model, developer.tidepool.org/data-model):
     * - `basal` → a delivery interval of its `deliveryType` (`automated`, `scheduled`, `temp`, `suspend`; any other →
     *   unknown), `[time, time + duration]`, its `rate`, a temp's `percent` (a fraction: × 100), `expectedDuration` →
     *   its set end. No duration, or 0 (a cancelled temp): left out.
     * - `bolus` `automated` → an automatic bolus; `normal` / `square` / `dual/square` (hers, a treatment) → its pump
     *   details beside the treatment: delivered, programmed (`expectedNormal` + `expectedExtended` when interrupted), the
     *   slow part's units and minutes, completed unless interrupted (why it stopped Tidepool doesn't say). Any other
     *   subType: nothing (never guessed); Sukrara's own entries carry no pump details.
     * - `deviceEvent`: `reservoirChange` → an insulin part, `prime` (`cannula` / `tubing`) → a site part (the first of
     *   one change: primes within an hour of it are the same change); `alarm` → its kind (`other`, `over_limit`: other with
     *   Tidepool's word), cleared at its own time (history; when it was cleared Tidepool doesn't say); `status` suspended
     *   by hand (`reason.suspended` `manual`) → a pause, and the suspend starting then is hers; `pumpSettingsOverride`
     *   `sleep` / `physicalActivity` / `preprandial` → sleep / less / more. Any other: nothing.
     * - `dosingDecision` `insulinOnBoard` → an active-insulin point (a loop's net: a minus kept).
     */
    fun pump(data: JsonArray): PumpUpdate {
        val ds = data.mapNotNull { it as? JsonObject }
        val intervals = ArrayList<DeliveryInterval>()
        val doses = ArrayList<AutoDose>()
        val boluses = ArrayList<PumpBolusDetail>()
        val parts = ArrayList<PumpPart>()
        val alarms = ArrayList<PumpAlarm>()
        val modes = ArrayList<PumpMode>()
        val iob = ArrayList<IobPoint>()
        val hers = HashSet<Long>()
        for (d in ds) {
            val at = d.time() ?: continue
            val t = at.epochSecond
            when (d.text("type")) {
                "basal" -> {
                    val ms = d.number("duration")?.takeIf { it > 0 } ?: continue
                    val kind =
                        when (d.text("deliveryType")) {
                            "automated" -> DeliveryKind.Automated
                            "scheduled" -> DeliveryKind.Scheduled
                            "temp" -> DeliveryKind.Temp
                            "suspend" -> DeliveryKind.Suspended
                            else -> DeliveryKind.Unknown
                        }
                    intervals +=
                        DeliveryInterval(
                            kind = kind,
                            start = t,
                            end = t + (ms / 1000).toLong(),
                            expectedEnd = d.number("expectedDuration")?.let { t + (it / 1000).toLong() },
                            rate = d.number("rate"),
                            percent = d.number("percent")?.takeIf { kind == DeliveryKind.Temp }?.let { Math.round(it * 1000) / 10.0 },
                        )
                }

                "bolus" -> {
                    val normal = d.number("normal") ?: 0.0
                    val extended = d.number("extended") ?: 0.0
                    when (d.text("subType")) {
                        "automated" -> {
                            if (normal > 0) doses += AutoDose(t, normal, bolus = true)
                        }

                        in AutomaticDose.TIDEPOOL_GIVEN -> {
                            val delivered = normal + extended
                            if (delivered <= 0 || ours(d) != null) continue
                            val eN = d.number("expectedNormal")
                            val eE = d.number("expectedExtended")
                            val cut = eN != null || eE != null
                            val minutes = d.number("duration")?.takeIf { extended > 0 }?.let { (it / 60_000).roundToInt() }
                            boluses +=
                                PumpBolusDetail(
                                    record = PumpRecord.id(INFO.id, d.text("id") ?: "$at|$delivered"),
                                    t = t,
                                    treatment = id(d, at, delivered, TreatmentKind.RapidInsulin.name),
                                    delivered = round(delivered),
                                    programmed = round(if (cut) (eN ?: normal) + (eE ?: extended) else delivered),
                                    extUnits = extended.takeIf { it > 0 }?.let(::round),
                                    extMinutes = minutes?.takeIf { it > 0 },
                                    ended = if (cut) null else BolusEnd.Completed,
                                )
                        }
                    }
                }

                "deviceEvent" -> {
                    when (d.text("subType")) {
                        "reservoirChange" -> {
                            parts += PumpPart(PartKind.Insulin, start = t, by = PartBy.Pump)
                        }

                        "prime" -> {
                            if (d.text("primeTarget") in PRIMES) parts += PumpPart(PartKind.Site, start = t, by = PartBy.Pump)
                        }

                        "alarm" -> {
                            alarm(d.text("alarmType"))?.let { (kind, code) -> alarms += PumpAlarm(kind, code, t, cleared = t) }
                        }

                        "status" -> {
                            val ms = d.number("duration")
                            val manual = d.obj("reason")?.text("suspended") == "manual"
                            if (d.text("status") == "suspended" && manual && ms != null && ms > 0) {
                                hers += t
                                modes += PumpMode("tidepool-pause-$t", ModeKind.Pause, start = t, end = t + (ms / 1000).toLong())
                            }
                        }

                        "pumpSettingsOverride" -> {
                            val kind = OVERRIDES[d.text("overrideType")] ?: continue
                            val ms = d.number("duration")?.takeIf { it > 0 } ?: continue
                            modes +=
                                PumpMode(
                                    "tidepool-override-$t",
                                    kind,
                                    name = d.text("overridePreset"),
                                    start = t,
                                    expectedEnd = d.number("expectedDuration")?.let { t + (it / 1000).toLong() },
                                    end = t + (ms / 1000).toLong(),
                                    by = if (d.text("method") == "automatic") ModeBy.Automation else ModeBy.Person,
                                )
                        }
                    }
                }

                "dosingDecision" -> {
                    val o = d.obj("insulinOnBoard") ?: continue
                    val units = o.number("amount") ?: continue
                    iob += IobPoint(o.text("time")?.let(::instant)?.epochSecond ?: t, units)
                }
            }
        }
        val sites = parts.filter { it.kind == PartKind.Site }.sortedBy { it.start }
        val firsts = sites.filterIndexed { i, p -> sites.take(i).none { p.start - it.start in 0 until PRIME_GAP_S } }
        return PumpUpdate(
            iob = iob.sortedBy { it.t },
            doses = doses.sortedBy { it.t },
            intervals =
                intervals
                    .map { if (it.kind == DeliveryKind.Suspended && it.start in hers) it.copy(why = SuspendWhy.Person) else it }
                    .sortedBy { it.start },
            modes = modes.sortedBy { it.start },
            parts = (parts.filter { it.kind != PartKind.Site } + firsts).sortedBy { it.start },
            alarms = alarms.sortedBy { it.t },
            boluses = boluses.sortedBy { it.t },
        )
    }

    private val PRIMES = setOf("cannula", "tubing")

    /** Primes this close after another are the same set change (tubing, then cannula). */
    private const val PRIME_GAP_S = 3600L
    private val OVERRIDES = mapOf("sleep" to ModeKind.Sleep, "physicalActivity" to ModeKind.Less, "preprandial" to ModeKind.More)

    /** Tidepool's `alarmType` as a pump alarm (kind, the pump's own word for `other`); null = not an alarm type it has. */
    private fun alarm(type: String?): Pair<AlarmKind, String?>? =
        when (type) {
            "low_insulin" -> AlarmKind.InsulinLow to null
            "no_insulin" -> AlarmKind.InsulinEmpty to null
            "low_power" -> AlarmKind.BatteryLow to null
            "no_power" -> AlarmKind.BatteryEmpty to null
            "occlusion" -> AlarmKind.Occlusion to null
            "no_delivery" -> AlarmKind.DeliveryStopped to null
            "auto_off" -> AlarmKind.AutomationExit to null
            "over_limit", "other" -> AlarmKind.Other to type
            else -> null
        }

    private fun round(u: Double) = Math.round(u * 1000) / 1000.0

    private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.number(k: String) = (this[k] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }

    private fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject

    private fun JsonObject.time(): Instant? = text("time")?.let(::instant)

    private fun instant(s: String): Instant? =
        try {
            Instant.parse(s)
        } catch (e: DateTimeParseException) {
            null
        }
}
