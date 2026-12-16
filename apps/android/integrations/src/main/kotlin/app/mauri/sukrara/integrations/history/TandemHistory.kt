// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.GlucoseRange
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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/**
 * Tandem Source's pump log (`GET api/reports/bff/pump-logs/{deviceAssignmentId}`, its `events`: each already decoded by
 * Tandem into `eventCode`, `pumpDateTime` and `eventProperties`) read into Sukrara's history: Import history's Tandem
 * Source download (docs/54 I6, contracts/history/tandem-source.json). The events, their codes and fields are
 * tconnectsync's (MIT, github.com/jwoglom/tconnectsync, `tconnectsync/eventparser/events.json`); nothing here reads a
 * field tconnectsync doesn't document.
 *
 * - Times: `pumpDateTime` is the pump's own wall clock (no zone): placed in the phone's time zone, its daylight-saving
 *   rule per date. A CGM reading carries its own time (`egvTimeStamp`, seconds since 2008-01-01 on the same clock).
 * - Readings: `LID_CGM_DATA_GXB` (256), `LID_CGM_DATA_G7` (399), `LID_CGM_DATA_FSL2` (372): the displayed value in mg/dL;
 *   Tandem's high / low (status 1 / 2) as HI / LO; anything else (G7's "do not show") left out.
 * - Boluses (`LID_BOLUS_REQUESTED_MSG1..3` 64–66, `LID_BOLUS_COMPLETED` 20, `LID_BOLEX_COMPLETED` 21, one `bolusId`): a bolus
 *   whose request says she gave it ([AutomaticDose.tandem]) → rapid insulin (what was delivered, the extended part
 *   included) at its first event, its carbs (grams) beside it, and its pump details (programmed, the extended part, how
 *   it ended); Control-IQ's automatic boluses and a bolus whose request isn't in the log → automatic doses.
 * - Basal (`LID_BASAL_DELIVERY` 279): each one starts an interval that lasts until the next (the last until the log's
 *   last event): `commandedRateSource` suspended / profile / temp rate / algorithm (algorithm with a temp rate too) →
 *   suspended / scheduled / temp / automated, at `commandedRate` (milliunits an hour). `LID_BASAL_RATE_CHANGE` (3) isn't
 *   read: its `maxBasalRate` isn't known to be the pump's maximum (docs/54 "Risks"), and 279 carries the same rates.
 * - Stops (`LID_PUMPING_SUSPENDED` 11 / `LID_PUMPING_RESUMED` 12): the suspended interval's why (`suspendReason` user /
 *   alarm, malfunction / Control-IQ's suspend for a predicted low); one she started is also a pause until it resumed.
 * - Parts: `LID_CARTRIDGE_FILLED` (33) → insulin; `LID_TUBING_FILLED` (63) and `LID_CANNULA_FILLED` (61), completed → the
 *   site (primes within an hour are one change).
 * - Alarms (`LID_ALARM_ACTIVATED` 5 / `LID_ALARM_CLEARED` 28) and the alerts that are a pump alarm kind
 *   (`LID_ALERT_ACTIVATED` 4 / `LID_ALERT_CLEARED` 26: low insulin, low power), cleared when the log says (else at once:
 *   history, never an alarm on now); Tandem's resume reminder isn't one (as tconnectsync).
 * - Modes (`LID_AA_USER_MODE_CHANGE` 229): Sleep → sleep, Exercise → less insulin (a timed one with its end), Eating Soon →
 *   more, each until the next change (or the log's last event); started on the pump's screen → hers, else its schedule.
 * - Not read: Control-IQ's state changes (230: the basal source says it), active insulin at each bolus (sparse points
 *   would draw a false curve), battery, settings, finger-sticks.
 */
object TandemHistory {
    /**
     * The imported pump history as a pump source (never read on its own: it fills the time before the live source's data,
     * `PumpHistory`): Tandem's basal carries rates, its automatic boluses are apart, Control-IQ runs on the pump.
     */
    val INFO =
        PumpSourceInfo(
            id = "tandem-source",
            model = null,
            algorithm = PumpAlgorithm.Pump,
            caps =
                PumpCaps(
                    liveRate = true,
                    separatesAutoBoluses = true,
                    sendsIob = false,
                    sendsMinus = false,
                    sendsMax = false,
                    liveBolus = false,
                ),
            rank = PumpRank.Imported,
            everyS = 0,
            delayS = 0,
        )

    // tconnectsync events.json's event codes
    const val ALERT_ACTIVATED = 4
    const val ALARM_ACTIVATED = 5
    const val PUMPING_SUSPENDED = 11
    const val PUMPING_RESUMED = 12
    const val BOLUS_COMPLETED = 20
    const val BOLEX_COMPLETED = 21
    const val ALERT_CLEARED = 26
    const val ALARM_CLEARED = 28
    const val CARTRIDGE_FILLED = 33
    const val CANNULA_FILLED = 61
    const val TUBING_FILLED = 63
    const val BOLUS_REQUESTED_1 = 64
    const val BOLUS_REQUESTED_2 = 65
    const val BOLUS_REQUESTED_3 = 66
    const val USER_MODE_CHANGE = 229
    const val CGM_GXB = 256
    const val BASAL_DELIVERY = 279
    const val CGM_FSL2 = 372
    const val CGM_G7 = 399

    /** The events asked for: those read here (Tandem filters by `eventCodes`, as its own site does). */
    val CODES =
        listOf(
            ALERT_ACTIVATED,
            ALARM_ACTIVATED,
            PUMPING_SUSPENDED,
            PUMPING_RESUMED,
            BOLUS_COMPLETED,
            BOLEX_COMPLETED,
            ALERT_CLEARED,
            ALARM_CLEARED,
            CARTRIDGE_FILLED,
            CANNULA_FILLED,
            TUBING_FILLED,
            BOLUS_REQUESTED_1,
            BOLUS_REQUESTED_2,
            BOLUS_REQUESTED_3,
            USER_MODE_CHANGE,
            CGM_GXB,
            BASAL_DELIVERY,
            CGM_FSL2,
            CGM_G7,
        )

    /** Tandem's clock starts here: `egvTimeStamp` counts seconds from 2008-01-01 00:00 (tconnectsync `TANDEM_EPOCH`). */
    const val TANDEM_EPOCH = 1_199_145_600L

    /** Primes this close after another are the same set change (tubing, then cannula). */
    private const val PRIME_GAP_S = 3600L

    /** One event of the log: its code, the pump's clock as an instant ([t]) and day, and its fields (names normalised). */
    data class Event(
        val code: Int,
        val seq: Long,
        val t: Long,
        val day: LocalDate,
        val p: Map<String, JsonElement>,
        /** The pump's wall clock as it wrote it (read as UTC): the same event has the same one in every time zone. */
        val wall: Long,
    ) {
        fun int(k: String): Int? = (p[k] as? JsonPrimitive)?.let { it.contentOrNull?.toDoubleOrNull()?.toInt() }

        fun num(k: String): Double? = (p[k] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
    }

    /** What one window of the log gives. */
    data class Parsed(
        val readings: List<Reading>,
        val treatments: List<ImportEntry>,
        val pump: PumpUpdate,
    ) {
        val pumpRows: Int
            get() = pump.doses.size + pump.intervals.size + pump.modes.size + pump.parts.size + pump.alarms.size + pump.boluses.size
    }

    /** The log's events (unknown or unreadable ones left out), oldest first; times in [zone]. */
    fun events(
        data: JsonArray,
        zone: ZoneId,
    ): List<Event> =
        data
            .mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val code = (o["eventCode"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: return@mapNotNull null
                val local = (o["pumpDateTime"] as? JsonPrimitive)?.contentOrNull?.let(::local) ?: return@mapNotNull null
                val seq = (o["sequenceNumber"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L
                val props = (o["eventProperties"] as? JsonObject).orEmpty().mapKeys { norm(it.key) }
                Event(code, seq, local.atZone(zone).toEpochSecond(), local.toLocalDate(), props, local.toEpochSecond(ZoneOffset.UTC))
            }.sortedWith(compareBy({ it.t }, { it.seq }))

    /**
     * One window of the log, keeping only the rows that start on the days in [keep] (the window is asked for with a day
     * more on each side, so a bolus, an interval or a mode crossing its edge is read whole once); null keeps all.
     */
    fun parse(
        data: JsonArray,
        zone: ZoneId,
        keep: ClosedRange<LocalDate>? = null,
    ): Parsed {
        val es = events(data, zone)
        val kept = { day: LocalDate -> keep == null || day in keep }
        val last = es.lastOrNull()?.t
        val readings = ArrayList<Reading>()
        val treatments = ArrayList<ImportEntry>()
        val intervals = ArrayList<DeliveryInterval>()
        val doses = ArrayList<AutoDose>()
        val boluses = ArrayList<PumpBolusDetail>()
        val parts = ArrayList<PumpPart>()
        val alarms = ArrayList<PumpAlarm>()
        val modes = ArrayList<PumpMode>()

        // readings
        for (e in es) {
            if (e.code != CGM_GXB && e.code != CGM_G7 && e.code != CGM_FSL2) continue
            val mgdl =
                when (e.int("glucosevaluestatus") ?: 0) {
                    0 -> e.int("currentglucosedisplayvalue")?.takeIf { it > 0 }

                    1 -> GlucoseRange.HI

                    // card-ok: Tandem's "high" status, stored as a reading's HI
                    2 -> GlucoseRange.LO

                    // card-ok: Tandem's "low" status, stored as a reading's LO
                    else -> null
                } ?: continue
            val own = e.int("egvtimestamp")?.takeIf { it > 0 }?.let { LocalDateTime.ofEpochSecond(TANDEM_EPOCH + it, 0, ZoneOffset.UTC) }
            val at = own?.atZone(zone)?.toInstant() ?: Instant.ofEpochSecond(e.t)
            if (kept(own?.toLocalDate() ?: e.day)) readings += Reading(at, mgdl, null, ImportSource.Tandem.readings)
        }

        // boluses: every event of one bolusId, read once its completion is in the log
        val byBolus = es.filter { it.code in BOLUS_CODES }.groupBy { it.int("bolusid") }
        for ((id, group) in byBolus) {
            if (id == null) continue
            val now = group.lastOrNull { it.code == BOLUS_COMPLETED }
            val ext = group.lastOrNull { it.code == BOLEX_COMPLETED }
            val end = ext ?: now ?: continue
            val first = group.first()
            if (!kept(first.day)) continue
            val options = group.lastOrNull { it.code == BOLUS_REQUESTED_2 }?.int("options")
            val nowUnits = now?.num("insulindelivered") ?: 0.0
            val extUnits = ext?.num("insulindelivered") ?: 0.0
            val delivered = round(nowUnits + extUnits)
            if (delivered <= 0) continue
            val t = first.t
            if (AutomaticDose.tandem(options)) {
                doses += AutoDose(t, delivered, bolus = true)
                continue
            }
            val at = Instant.ofEpochSecond(t)
            val key = "${first.wall}:$id"
            val treatment = entry("bolus:$key", TreatmentKind.RapidInsulin, delivered, at)
            treatments += treatment
            group
                .lastOrNull { it.code == BOLUS_REQUESTED_1 }
                ?.int("carbamount")
                ?.takeIf { it > 0 }
                ?.let { treatments += entry("carbs:$key", TreatmentKind.Carbs, it.toDouble(), at) }
            val programmed = (now?.num("insulinrequested") ?: nowUnits) + (ext?.num("insulinrequested") ?: extUnits)
            val minutes = group.lastOrNull { it.code == BOLUS_REQUESTED_2 }?.int("duration")?.takeIf { it > 0 }
            boluses +=
                PumpBolusDetail(
                    record = PumpRecord.id(INFO.id, "bolus:$key"),
                    t = t,
                    treatment = treatment.treatment.id,
                    delivered = delivered,
                    programmed = round(programmed),
                    extUnits = ext?.let { round(extUnits) },
                    extMinutes = minutes.takeIf { ext != null },
                    ended = ended(end.int("completionstatus")),
                )
        }

        // basal: each delivery record until the next
        val basal = es.filter { it.code == BASAL_DELIVERY }
        val suspends = es.filter { it.code == PUMPING_SUSPENDED }
        for ((i, e) in basal.withIndex()) {
            val endT = basal.getOrNull(i + 1)?.t ?: last ?: continue
            if (endT <= e.t || !kept(e.day)) continue
            val kind =
                when (e.int("commandedratesource")) {
                    0 -> DeliveryKind.Suspended
                    1 -> DeliveryKind.Scheduled
                    2 -> DeliveryKind.Temp
                    3, 4 -> DeliveryKind.Automated
                    else -> DeliveryKind.Unknown
                }
            val why =
                if (kind == DeliveryKind.Suspended) {
                    suspends.lastOrNull { it.t in e.t - SUSPEND_NEAR_S..e.t + SUSPEND_NEAR_S }?.let { suspendWhy(it.int("suspendreason")) }
                } else {
                    null
                }
            intervals +=
                DeliveryInterval(
                    kind = kind,
                    start = e.t,
                    end = endT,
                    rate = if (kind == DeliveryKind.Suspended) null else e.int("commandedrate")?.let { it / 1000.0 },
                    why = why,
                )
        }

        // a stop she started: a pause until it resumed
        for (s in suspends) {
            if (s.int("suspendreason") != 0 || !kept(s.day)) continue
            val resumed = es.firstOrNull { it.code == PUMPING_RESUMED && it.t >= s.t }?.t ?: last
            modes += PumpMode("tandem-pause-${s.t}", ModeKind.Pause, start = s.t, end = resumed?.takeIf { it > s.t } ?: s.t)
        }

        // parts
        for (e in es) {
            if (!kept(e.day)) continue
            when (e.code) {
                CARTRIDGE_FILLED -> {
                    parts += PumpPart(PartKind.Insulin, start = e.t, by = PartBy.Pump)
                }

                TUBING_FILLED, CANNULA_FILLED -> {
                    if (e.int("completionstatus") ==
                        3
                    ) {
                        parts += PumpPart(PartKind.Site, start = e.t, by = PartBy.Pump)
                    }
                }
            }
        }

        // alarms and the alerts that are a pump alarm kind
        for (e in es) {
            if (!kept(e.day)) continue
            val (kind, code, clear) =
                when (e.code) {
                    ALARM_ACTIVATED -> alarm(e.int("alarmid"))?.let { Triple(it.first, it.second, ALARM_CLEARED) }
                    ALERT_ACTIVATED -> alert(e.int("alertid"))?.let { Triple(it, null, ALERT_CLEARED) }
                    else -> null
                } ?: continue
            val idKey = if (e.code == ALARM_ACTIVATED) "alarmid" else "alertid"
            val cleared = es.firstOrNull { it.code == clear && it.t >= e.t && it.int(idKey) == e.int(idKey) }?.t ?: e.t
            alarms += PumpAlarm(kind, code, e.t, cleared)
        }

        // Control-IQ's modes: each change starts the mode it names, until the next change
        val changes = es.filter { it.code == USER_MODE_CHANGE }
        for ((i, e) in changes.withIndex()) {
            val kind =
                when (e.int("currentusermode")) {
                    1 -> ModeKind.Sleep
                    2 -> ModeKind.Less
                    3 -> ModeKind.More
                    else -> null
                } ?: continue
            if (!kept(e.day)) continue
            val endT = changes.getOrNull(i + 1)?.t ?: last ?: e.t
            val timed = kind == ModeKind.Less && e.int("exercisechoice") == 1
            val by =
                when (kind) {
                    ModeKind.Sleep -> if (e.int("sleepstartedbygui") == 1) ModeBy.Person else ModeBy.Pump
                    else -> ModeBy.Person
                }
            modes +=
                PumpMode(
                    "tandem-mode-${e.t}",
                    kind,
                    start = e.t,
                    expectedEnd = e.int("exercisetime")?.takeIf { timed && it > 0 }?.let { e.t + it * 60L },
                    end = endT,
                    by = by,
                )
        }

        val sites = parts.filter { it.kind == PartKind.Site }.sortedBy { it.start }
        val firsts = sites.filterIndexed { i, p -> sites.take(i).none { p.start - it.start in 0 until PRIME_GAP_S } }
        return Parsed(
            readings.sortedBy { it.t },
            treatments.sortedBy { it.treatment.at },
            PumpUpdate(
                doses = doses.sortedBy { it.t },
                intervals = intervals.sortedBy { it.start },
                modes = modes.sortedBy { it.start },
                parts = (parts.filter { it.kind != PartKind.Site } + firsts).sortedBy { it.start },
                alarms = alarms.sortedBy { it.t },
                boluses = boluses.sortedBy { it.t },
            ),
        )
    }

    private val BOLUS_CODES = setOf(BOLUS_REQUESTED_1, BOLUS_REQUESTED_2, BOLUS_REQUESTED_3, BOLUS_COMPLETED, BOLEX_COMPLETED)

    /** A suspend record this close to a suspended basal record says why it stopped. */
    private const val SUSPEND_NEAR_S = 120L

    /** `completionStatus`: completed; stopped by her or by Control-IQ's suspend; ended by an alarm or a malfunction. */
    private fun ended(status: Int?): BolusEnd =
        when (status) {
            3 -> BolusEnd.Completed
            0, 6 -> BolusEnd.Cancelled
            1, 2 -> BolusEnd.Alarm
            else -> BolusEnd.Uncertain
        }

    /** `suspendReason`: she stopped it; an alarm or a malfunction; Control-IQ's (or Basal-IQ's) suspend for a low. */
    private fun suspendWhy(reason: Int?): SuspendWhy? =
        when (reason) {
            0 -> SuspendWhy.Person
            1, 2 -> SuspendWhy.Fault
            6 -> SuspendWhy.Low
            else -> null
        }

    /**
     * `alarmId` (tconnectsync static_dicts.py `ALARMS_DICT`) as a pump alarm; Tandem's name as the code of the ones
     * Sukrara has no kind for; the resume reminders (18, 23) and an id the dictionary doesn't name: nothing.
     */
    private fun alarm(id: Int?): Pair<AlarmKind, String?>? =
        when (id) {
            2, 26 -> AlarmKind.Occlusion to null
            8 -> AlarmKind.InsulinEmpty to null
            12 -> AlarmKind.BatteryEmpty to null
            18, 23, null -> null
            else -> ALARM_NAMES[id]?.let { AlarmKind.Other to it }
        }

    /** `alertId` (`ALERTS_DICT`): low insulin and low power are pump alarm kinds; the other alerts aren't read. */
    private fun alert(id: Int?): AlarmKind? =
        when (id) {
            0, 17 -> AlarmKind.InsulinLow
            2, 3 -> AlarmKind.BatteryLow
            else -> null
        }

    /** The alarms tconnectsync's dictionary names (its numbered defaults aren't names: left out). */
    private val ALARM_NAMES =
        mapOf(
            0 to "CARTRIDGE_ALARM",
            1 to "CARTRIDGE_ALARM2",
            3 to "PUMP_RESET_ALARM",
            5 to "CARTRIDGE_ALARM3",
            6 to "CARTRIDGE_ALARM4",
            7 to "AUTO_OFF_ALARM",
            9 to "CARTRIDGE_ALARM5",
            10 to "TEMPERATURE_ALARM",
            11 to "TEMPERATURE_ALARM2",
            14 to "INVALID_DATE_ALARM",
            15 to "TEMPERATURE_ALARM3",
            16 to "CARTRIDGE_ALARM6",
            20 to "CARTRIDGE_ALARM7",
            21 to "ALTITUDE_ALARM",
            22 to "STUCK_BUTTON_ALARM",
            24 to "ATMOSPHERIC_PRESSURE_OUT_OF_RANGE_ALARM",
            25 to "CARTRIDGE_REMOVED_ALARM",
            29 to "CARTRIDGE_ALARM10",
            30 to "CARTRIDGE_ALARM11",
            31 to "CARTRIDGE_ALARM12",
        )

    private fun entry(
        key: String,
        kind: TreatmentKind,
        amount: Double,
        at: Instant,
    ): ImportEntry =
        ImportEntry(
            TreatmentRecord(
                Treatment(HistoryImport.treatmentId(ImportSource.Tandem, key), kind, amount, at, "", at, false, TreatmentOrigin.Phone),
                importedFrom = ImportSource.Tandem,
            ),
        )

    private fun round(u: Double) = Math.round(u * 1000) / 1000.0

    /** tconnectsync's `_norm`: field names lower case, letters and digits only. */
    private fun norm(s: String) = s.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }

    /** The pump's wall clock (Tandem sends no zone); anything else: unreadable. */
    private fun local(s: String): LocalDateTime? =
        try {
            LocalDateTime.parse(s)
        } catch (e: DateTimeParseException) {
            null
        }
}
