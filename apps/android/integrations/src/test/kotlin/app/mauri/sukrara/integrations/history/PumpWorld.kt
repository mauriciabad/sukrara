// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.data.carelink.CareLinkClocks
import app.mauri.sukrara.core.data.carelink.CareLinkParse
import app.mauri.sukrara.core.data.carelink.CareLinkTreatment
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.minimed.MiniMedSlots
import app.mauri.sukrara.core.model.minimed.MiniMedState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryHistoryImport
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.minimed.CareLinkAnswer
import app.mauri.sukrara.integrations.minimed.CareLinkTreatments
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * One made-up 780G and everything that tells Sukrara about it (#315): MiniMed Mobile's notification (the phone's clock),
 * CareLink's live answers (the pump's clock, its seconds dropped) and CareLink's reports (the pump's clock on the days
 * asked, behind the live answers), each through the app's own readers into the same stores. What happened is
 * [readings], [boluses] and [meals]; what Sukrara holds must be exactly that ([problems]).
 */
internal class PumpWorld(
    /** Now, when the import runs. */
    val now: Instant,
    private val phone: ZoneId,
    /** The pump's clock now (pump-local − UTC, s), and the changes before: when, new − old (s). */
    private val pumpS: Long,
    private val changes: List<Pair<Instant, Long>> = emptyList(),
    private val hours: Long = 72,
    /** The phone's zone before a trip, and when it changed ([phone] since). */
    private val phoneBefore: Pair<ZoneId, Instant>? = null,
    private val curve: (Long) -> Int = ::glucose,
) {
    data class Bolus(
        val t: Instant,
        val units: Double,
        val source: String = "CLOSED_LOOP_BG_CORRECTION_AND_FOOD_BOLUS",
        /** How long after it was programmed the pump wrote its delivered row. */
        val lasts: Long = 60,
        val carbs: Int? = null,
        /** The wizard's row this long before the bolus. */
        val wizardBefore: Long = 0,
    )

    val start: Instant = now.minusSeconds(hours * 3600)
    private val grid = Math.floorDiv(start.epochSecond, 300L) * 300 + 138
    val readings: List<Pair<Instant, Int>> =
        generateSequence(grid) { it + 300 }.takeWhile { it < now.epochSecond - 60 }.map { Instant.ofEpochSecond(it) to curve(it) }.toList()
    val boluses = ArrayList<Bolus>()

    val clock = FakeClock(now, phone)
    val stored = InMemoryReadingsRepository()
    val log = InMemoryTreatmentsRepository()
    private val store = InMemoryHistoryImport(stored, log, now = { now })
    private var kept = emptyMap<String, CareLinkTreatment>()
    private val live = CareLinkTreatments(emptyFlow(), flow { emit(kept) }, flowOf(true), log, clock, log = { SentLog.line(it) })
    var clocks = CareLinkClocks()

    private fun offset(t: Instant): Long = pumpS - changes.filter { t < it.first }.sumOf { it.second }

    private fun phone(t: Instant) = phoneBefore?.takeIf { t < it.second }?.first ?: phone

    private fun local(t: Instant) = t.plusSeconds(offset(t)).atOffset(ZoneOffset.UTC)

    private val iso = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")

    /** MiniMed Mobile's notification from [from] to [to]: each post some 60–85 s after its reading, on the phone's clock. */
    suspend fun notification(
        from: Instant = start,
        to: Instant = now,
        careLinkPhase: Boolean = true,
    ) {
        val slots = MiniMedSlots()
        if (careLinkPhase) {
            clocks.pins.entries
                .lastOrNull { it.key.startsWith("SG") }
                ?.let { slots.careLinkPhase((it.value % 300).toInt()) }
        }
        val out = ArrayList<MiniMedSlots.Slot>()
        for ((t, v) in readings.filter { it.first >= from && it.first < to }) {
            val post = t.epochSecond + 60 + (t.epochSecond / 300 * 31 % 25)
            out += slots.offer(MiniMedSlots.Post(post, MiniMedState.Value, v, 0))
        }
        out += slots.flush()
        stored.upsert(out.map { Reading(Instant.ofEpochSecond(it.t), it.mgdl, it.rate, SourceId.MiniMed) })
    }

    /** CareLink's live answer at [at], with the pump's stamps on the clock it wrote them by, through the app's rules. */
    suspend fun answer(
        at: Instant = now,
        /** CareLink rewrote the stamps of before a change onto the clock now. */
        rewritten: Boolean = false,
        /** The phone's clock this far (s) from the server's. */
        phoneOff: Long = 0,
    ) {
        fun stamp(t: Instant) = iso.format(if (rewritten) t.plusSeconds(pumpS).atOffset(ZoneOffset.UTC) else local(t))
        val from = at.minusSeconds(86_400)
        val sgs = readings.filter { it.first > from && it.first <= at.minusSeconds(80) }

        fun marker(
            type: String,
            t: Instant,
            values: String,
        ) = """{"type":"$type","timestamp":"${stamp(t)}","data":{"dataValues":{$values}}}"""
        val markers =
            boluses.filter { it.t > from && it.t < at.minusSeconds(it.lasts + 90) }.flatMap { b ->
                val how = if (b.source.startsWith("CLOSED_LOOP_AUTO")) "AUTOCORRECTION" else "RECOMMENDED"
                val units = """"programmedFastAmount":"${b.units}","deliveredFastAmount":"${b.units}","completed":true"""
                listOfNotNull(
                    marker("INSULIN", b.t, """"activationType":"$how",$units"""),
                    b.carbs?.let { marker("MEAL", b.t.minusSeconds(b.wizardBefore), """"amount":$it.0""") },
                )
            }

        // the readings' seconds go (docs/49: public answers end in :00)
        fun minute(t: Instant) = stamp(t.minusSeconds(Math.floorMod(t.epochSecond + offset(t), 60L)))
        val server = at.toEpochMilli()
        val conduit = iso.format(at.plusSeconds(phoneOff).atZone(phone(at)).toLocalDateTime())
        val body =
            """{"patientData":{"lastConduitDateTime":"$conduit","lastConduitUpdateServerDateTime":$server,
            "medicalDeviceTime":${(at.epochSecond - 4 + offset(at)) * 1000},"lastMedicalDeviceDataUpdateServerTime":$server,
            "lastSG":{"sg":${sgs.last().second},"timestamp":"${minute(sgs.last().first)}"},"lastSGTrend":"NONE",
            "sgs":[${sgs.joinToString(",") { """{"sg":${it.second},"timestamp":"${minute(it.first)}"}""" }}],
            "markers":[${markers.joinToString(",")}]}}"""
        val d = CareLinkParse.display(body, null, clocks)!!
        clocks = d.clocks
        stored.upsert(d.readings)
        val r = CareLinkParse.reconcile(kept, d, at.epochSecond - 7 * 86_400)
        kept = r.kept
        live.store(r.fresh)
        live.remove(r.gone)
        CareLinkAnswer.of(d, kept.values)?.let { live.mirror(it) }
    }

    /** The channel's state lost (the phone rebooted, the file gone), the stores not. */
    fun forget() {
        clocks = CareLinkClocks()
        kept = emptyMap()
    }

    /** CareLink's *Data export (CSV)* of the pump-local days [first]..[last], written [lag] s behind now. */
    fun report(
        first: LocalDate = LocalDate.ofInstant(start, ZoneOffset.UTC).minusDays(1),
        last: LocalDate = LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(1),
        lag: Long = 4 * 3600,
        serial: String = "NG0000001X",
    ): String {
        class Row(
            val t: Instant,
            val cells: Map<Int, String>,
            val old: Boolean = false,
        )

        val pump = ArrayList<Row>()
        boluses.forEachIndexed { i, b ->
            val n = mapOf(37 to "${200 + i}", 45 to b.source, 11 to "Normal", 12 to "${b.units}")
            b.carbs?.let { pump += Row(b.t.minusSeconds(b.wizardBefore), mapOf(27 to "$it.00", 32 to "Delivered")) }
            pump += Row(b.t, n)
            pump += Row(b.t.plusSeconds(b.lasts), n + (13 to "${b.units}"))
        }
        for ((at, d) in changes) {
            val new = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss").format(local(at.minusSeconds(1)).plusSeconds(1 + d))
            pump += Row(at, mapOf(3 to new), true)
        }
        val sensor = readings.map { Row(it.first, mapOf(34 to "${it.second}")) }
        val header = HEADER.joinToString(";")
        val day = DateTimeFormatter.ofPattern("yyyy/MM/dd")
        val time = DateTimeFormatter.ofPattern("HH:mm:ss")

        fun section(
            kind: String,
            rows: List<Row>,
        ) = buildString {
            append("-------;MiniMed 780G MMT-1886;$kind;$serial;-------\r\n$header\r\n")
            rows.filter { it.t <= now.minusSeconds(lag) }.sortedByDescending { it.t }.forEachIndexed { i, r ->
                val l = if (r.old) local(r.t.minusSeconds(1)).plusSeconds(1) else local(r.t)
                if (l.toLocalDate() < first || l.toLocalDate() > last) return@forEachIndexed
                val cells = Array(54) { "" }
                cells[0] = "$i.00000"
                cells[1] = day.format(l)
                cells[2] = time.format(l)
                r.cells.forEach { (k, v) -> cells[k] = v }
                append(cells.joinToString(";")).append("\r\n")
            }
            append("\r\n")
        }
        return "Last Name;First Name\r\nExample;Alex\r\n\r\n" + section("Pump", pump) + section("Sensor", sensor)
    }

    suspend fun import(
        vararg reports: String,
        liveClock: Boolean = true,
    ): ImportState {
        val anchors = clocks.anchors.map { CareLinkCsv.LiveClock(-it.offsetS, it.lastS) }
        val i =
            HistoryImporter(
                store,
                { null },
                clock,
                Dispatchers.Unconfined,
                pause = {},
                liveClocks = { if (liveClock) anchors else emptyList() },
                leftOut = { clocks.doubtUntilS.takeIf { it > 0 }?.let(Instant::ofEpochSecond) },
                livePins = { if (liveClock) clocks.pins else emptyMap() },
                log = { SentLog.line(it) },
            )
        i.importTexts(reports.toList())
        return i.state.value
    }

    /** What an earlier version did (docs/51 "Seen, not fixed here"): [report] placed [offS] s off, by no rule of now. */
    suspend fun misplaced(
        report: String,
        offS: Long,
    ) {
        val parsed = (CareLinkCsv.parse(report) as CareLinkCsv.Result.Ok).parsed
        val h = CareLinkCsv.place(parsed, parsed.devices.associate { it.serial to pumpS - offS })
        stored.addImported(h.readings.filter { r -> stored.all.none { abs(it.t.epochSecond - r.t.epochSecond) <= 120 } })
        log.addImported(h.treatments.map { it.record })
    }

    /**
     * What is wrong in the stores: a reading there twice or at another time, a dose or meal missing, twice or moved.
     * [slack] (s): how far the pump's clock itself may put them off (it is set by hand).
     */
    fun problems(slack: Long = 90): List<String> {
        val out = ArrayList<String>()
        // what an earlier import misplaced before the report's first reading stays: the report doesn't speak for it
        val rs = stored.all.filter { it.t.epochSecond >= grid - slack }.sortedBy { it.t }
        val close = rs.zipWithNext().filter { (a, b) -> b.t.epochSecond - a.t.epochSecond <= 150 }
        if (close.isNotEmpty()) {
            val kinds = close.groupingBy { (a, b) -> "${a.source.id}+${b.source.id}" }.eachCount()
            out += "${close.size} readings twice $kinds"
        }
        // a clock a few minutes off reaches that far past either end, where no better reading is beyond it
        if (rs.size > readings.size + 2 + slack / 300) out += "${rs.size} readings of ${readings.size}"

        fun near(r: Reading) = readings.filter { abs(it.first.epochSecond - r.t.epochSecond) <= slack + 60 }
        val wrong = rs.count { r -> near(r).none { abs(it.second - r.mgdl) <= 1 } }
        if (wrong > 0) out += "$wrong readings at another time"
        for (kind in listOf(TreatmentKind.RapidInsulin, TreatmentKind.Carbs)) {
            val want =
                boluses
                    .filter { !it.source.startsWith("CLOSED_LOOP_AUTO") }
                    .mapNotNull { b ->
                        when {
                            kind == TreatmentKind.RapidInsulin -> b.t to b.units
                            b.carbs != null -> b.t.minusSeconds(b.wizardBefore) to b.carbs.toDouble()
                            else -> null
                        }
                    }.sortedBy { it.first }
            val have =
                log.all
                    .map { it.treatment }
                    .filter { it.kind == kind && !it.deleted }
                    .sortedBy { it.at }
            if (have.size != want.size || want.zip(have).any { (w, h) -> w.second != h.amount }) {
                out += "$kind ${have.map { "${it.amount}@${(now.epochSecond - it.at.epochSecond) / 60}" }} for " +
                    "${want.map { "${it.second}@${(now.epochSecond - it.first.epochSecond) / 60}" }}"
            } else {
                val moved = want.zip(have).count { (w, h) -> abs(w.first.epochSecond - h.at.epochSecond) > slack }
                if (moved > 0) out += "$kind: $moved moved"
            }
        }
        return out
    }

    companion object {
        /** A day that looks like one: waves that don't repeat, and the sensor's noise. */
        fun glucose(t: Long): Int {
            val k = t / 300
            return (140 + 50 * Math.sin(k / 9.0) + 25 * Math.sin(k / 23.0 + 1) + (k * 7919 % 5)).toInt()
        }

        val HEADER: List<String> =
            (
                "Index;Date;Time;New Device Time;BG Source;BG Reading (mg/dL);Linked BG Meter ID;Basal Rate (U/h);Temp Basal Amount;" +
                    "Temp Basal Type;Temp Basal Duration (h:mm:ss);Bolus Type;Bolus Volume Selected (U);Bolus Volume Delivered (U);" +
                    "Bolus Duration (h:mm:ss);Prime Type;Prime Volume Delivered (U);Estimated Reservoir Volume after Fill (U);Alert;" +
                    "User Cleared Alerts;Suspend;Rewind;BWZ Estimate (U);BWZ Target High BG (mg/dL);BWZ Target Low BG (mg/dL);" +
                    "BWZ Carb Ratio (g/U);BWZ Insulin Sensitivity (mg/dL/U);BWZ Carb Input (grams);BWZ BG/SG Input (mg/dL);" +
                    "BWZ Correction Estimate (U);BWZ Food Estimate (U);BWZ Active Insulin (U);BWZ Status;System BG Check (mg/dL);" +
                    "Sensor Glucose (mg/dL);ISIG Value;Event Marker;Bolus Number;Bolus Cancellation Reason;" +
                    "BWZ Unabsorbed Insulin Total (U);" +
                    "Final Bolus Estimate;Scroll Step Size;Insulin Action Curve Time;Sensor System BG Check Rejected Reason;Preset Bolus;" +
                    "Bolus Source;BLE Network Device;Device Update Event;Network Device Associated Reason;" +
                    "Network Device Disassociated Reason;" +
                    "Network Device Disconnected Reason;Sensor Exception;Preset Temp Basal Name;Sensor State"
            ).split(';')
    }
}
