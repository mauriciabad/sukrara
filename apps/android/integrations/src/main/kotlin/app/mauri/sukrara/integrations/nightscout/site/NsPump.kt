// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.AutomaticDose
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.ModeBy
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDelivery
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpSpan
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.core.model.pump.SuspendWhy
import app.mauri.sukrara.core.model.pump.TempRecord
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToLong

/**
 * A Nightscout site's pump (docs/53 §3.1; contracts/sources/nightscout/devicestatus.json, treatments.json `pump`; the
 * Mac's `NightscoutPump` the same): the newest `devicestatus` per device, the uploader told apart, and the treatments
 * mapped into THE pump model (contracts/pump). Pure: the source reads, this decides. What the data doesn't say stays
 * unknown, never a guess.
 */
object NsPump {
    /** Who writes the site's pump data: each says a different part of it (docs/53 §3.10). */
    enum class Uploader(
        val id: String,
    ) {
        Aaps("aaps"),
        Trio("trio"),
        Loop("loop"),
        OpenAps("openaps"),
        Tconnectsync("tconnectsync"),
        Glooko("glooko"),
        Generic("generic"),
    }

    /** What one read says: who uploads, the source's description, and the update for the hub. */
    data class Read(
        val uploader: Uploader,
        val info: PumpSourceInfo,
        val update: PumpUpdate,
    )

    const val SOURCE_ID = "nightscout"

    /**
     * The pump source's id for the site at [root]: one per site, so another site's (another person's) rows never mix
     * into this one's and its replay ends when the site is left (`nightscout:` + FNV-1a 32 of the root, hex).
     */
    fun sourceId(root: String): String {
        var h = 0x811c9dc5L
        for (b in root.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xff)
            h = (h * 0x01000193L) and 0xffffffffL
        }
        return "$SOURCE_ID:" + h.toString(16).padStart(8, '0')
    }

    /** tconnectsync's `enteredBy` / `device` (its parser's `ENTERED_BY`). */
    const val TCONNECTSYNC = "Pump (tconnectsync)"

    /** Pump data older than this isn't a pump now (a loop given up, an old upload). */
    const val RECENT_S = 3 * 86_400L

    /** A loop's evidence of closing the loop counts this long (Loop's 30-min temp basal, plus a cycle). */
    const val EVIDENCE_S = 35 * 60L

    /** Glucose in mmol/L read as mg/dL. */
    private const val MGDL_PER_MMOL = 18.0182

    /** What each uploader can say ([PumpCaps], docs/53 §3.10) and how fresh it is. */
    fun info(
        uploader: Uploader,
        model: String?,
    ): PumpSourceInfo =
        when (uploader) {
            Uploader.Aaps, Uploader.Trio, Uploader.Loop, Uploader.OpenAps -> {
                PumpSourceInfo(
                    SOURCE_ID,
                    model,
                    PumpAlgorithm.Phone,
                    PumpCaps(
                        liveRate = true,
                        separatesAutoBoluses = true,
                        sendsIob = true,
                        sendsMinus = true,
                        sendsMax = false,
                        liveBolus = false,
                    ),
                    PumpRank.Online,
                    everyS = 300,
                    delayS = 60,
                    // AAPS's own broadcast on the phone reads the same pump (PumpKin)
                    system = if (uploader == Uploader.Aaps) AapsSystem.ID else null,
                )
            }

            // Control-IQ runs on the pump; Tandem Source takes "a few minutes to many hours"
            Uploader.Tconnectsync -> {
                PumpSourceInfo(
                    SOURCE_ID,
                    model ?: "tandem",
                    PumpAlgorithm.Pump,
                    PumpCaps(
                        liveRate = false,
                        separatesAutoBoluses = true,
                        sendsIob = false,
                        sendsMinus = false,
                        sendsMax = false,
                        liveBolus = false,
                    ),
                    PumpRank.Online,
                    everyS = 900,
                    delayS = 3600,
                    bolusWindowMin = 60,
                )
            }

            // Omnipod 5's algorithm runs on the pod; Glooko is history, ~40 min late
            Uploader.Glooko -> {
                PumpSourceInfo(
                    SOURCE_ID,
                    model ?: "omnipod_5",
                    PumpAlgorithm.Pump,
                    PumpCaps(
                        liveRate = false,
                        separatesAutoBoluses = false,
                        sendsIob = false,
                        sendsMinus = false,
                        sendsMax = false,
                        liveBolus = false,
                    ),
                    PumpRank.Online,
                    everyS = 3600,
                    delayS = 2400,
                )
            }

            Uploader.Generic -> {
                PumpSourceInfo(
                    SOURCE_ID,
                    model,
                    PumpAlgorithm.Unknown,
                    PumpCaps(
                        liveRate = false,
                        separatesAutoBoluses = false,
                        sendsIob = true,
                        sendsMinus = false,
                        sendsMax = false,
                        liveBolus = false,
                    ),
                    PumpRank.Online,
                    everyS = 300,
                    delayS = 120,
                )
            }
        }

    /**
     * The site's pump from [statuses] (`devicestatus` documents, any devices, any order), [treatments] (the window read
     * plus each part's and long mode's newest) and [profile] (the newest profile document, null = none) at [now]
     * (epoch s); null = no pump in the data. [windowFrom]: [treatments] hold every one created since then (the window
     * read in full, not capped), so the update covers its doses and intervals ([coversOf]); null = not known in full.
     */
    fun read(
        statuses: List<JsonObject>,
        treatments: List<JsonObject>,
        profile: JsonObject?,
        now: Long,
        windowFrom: Long? = null,
    ): Read? {
        val recent = now - RECENT_S
        val docs = statuses.mapNotNull { d -> time(d)?.let { it to d } }.sortedBy { it.first }
        val pumpDocs =
            docs.filter { (t, d) -> t >= recent && (d.obj("pump") != null || d.obj("loop") != null || d.obj("openaps") != null) }
        val chosen = pumpDocs.lastOrNull()
        val device = chosen?.second?.text("device")
        val series = pumpDocs.filter { it.second.text("device") == device }
        val txs = treatments.filter { it.bool("isValid") != false }.mapNotNull { d -> time(d)?.let { Tx(it, d) } }.distinctBy { it.key }
        val lately = txs.filter { it.t >= recent }
        val uploader =
            chosen?.second?.let { uploaderOf(it) }
                ?: when {
                    lately.any { it.doc.text("enteredBy") == TCONNECTSYNC } -> Uploader.Tconnectsync
                    lately.any { glooko(it.doc) } -> Uploader.Glooko
                    else -> return null
                }
        val prof = Profile.of(profile)
        val newest = chosen?.second
        val model = model(uploader, newest, txs)
        val info = info(uploader, model)
        val ctx = Ctx(uploader, txs.sortedBy { it.t }, prof, now)
        val automation = automation(ctx, series)
        val modes = modes(ctx)
        val intervals = intervals(ctx, automation, modes)
        val parts = parts(ctx, model)
        val doses = doses(ctx)
        // the pump's last contact; a history uploader's newest event too (tconnectsync's devicestatus comes once a day)
        val docT =
            chosen?.let { (t, d) ->
                // AAPS sends `pump: {}` once its pump is over an hour out of touch: the last contact it said stands
                if (uploader ==
                    Uploader.Aaps
                ) {
                    series.mapNotNull { (_, x) -> pumpTime(uploader, x) }.maxOrNull() ?: t
                } else {
                    pumpTime(uploader, d) ?: t
                }
            }
        val txT =
            if (uploader == Uploader.Tconnectsync || uploader == Uploader.Glooko) {
                lately.filter { it.fromUploader(uploader) }.maxOfOrNull { it.t }
            } else {
                null
            }
        val statusT = listOfNotNull(docT, txT).maxOrNull() ?: return null
        val iob = if (info.caps.sendsIob) series.mapNotNull { (t, d) -> iobOf(uploader, d, t) } else emptyList()
        val status =
            PumpStatus(
                t = statusT,
                model = model,
                algorithm = info.algorithm,
                automation = automation,
                delivery = deliveryNow(ctx, newest, statusT, intervals),
                iob = iob.lastOrNull()?.let { PumpIob(it.units, iobCounts(uploader, newest), it.t) },
                insulin = newest?.let { insulinOf(it, docT ?: statusT, pod(model)) },
                battery = newest?.let { batteryOf(it, docT ?: statusT) },
                controller =
                    if (info.algorithm == PumpAlgorithm.Phone) {
                        chosen?.let { (t, d) -> controllerOf(d, t) }
                    } else {
                        null
                    },
            )
        return Read(
            uploader,
            info,
            PumpUpdate(
                status = status,
                iob = iob,
                doses = doses,
                intervals = intervals,
                modes = modes,
                parts = parts,
                covers = coversOf(ctx, windowFrom),
            ),
        )
    }

    /**
     * The span the window mirrors in full: from its first temp basal to now, its doses and intervals are all the site
     * has, so the hub drops the ones there it no longer lists (an SMB or temp basal deleted or edited on the site).
     * Before that first temp a stretch at the profile's basal after an older temp isn't known (that temp is outside the
     * window), so nothing earlier is cleared; no temp in the window, nothing.
     */
    private fun coversOf(
        c: Ctx,
        windowFrom: Long?,
    ): PumpSpan? {
        val from = windowFrom ?: return null
        val first = c.txs.filter { it.t >= from && (it.event == "Temp Basal" || it.event == "Temporary Basal") }.minOfOrNull { it.t }
        return first?.let { PumpSpan(it, c.now) }
    }

    // ---------------------------------------------------------------- the uploader

    /** Who wrote this `devicestatus` (its `device` and its blocks; docs/53 §3.1). */
    fun uploaderOf(d: JsonObject): Uploader {
        val device = d.text("device").orEmpty()
        val openaps = d.obj("openaps")
        return when {
            d.obj("loop") != null -> Uploader.Loop
            openaps != null && (device.startsWith("Trio") || openaps.containsKey("dosingMode")) -> Uploader.Trio
            openaps != null && device.contains("iAPS", ignoreCase = true) -> Uploader.Trio
            openaps != null && device.contains("freeaps", ignoreCase = true) -> Uploader.Trio
            openaps != null && (d.containsKey("uploaderBattery") || d.obj("pump")?.obj("extended") != null) -> Uploader.Aaps
            openaps != null -> Uploader.OpenAps
            device == TCONNECTSYNC -> Uploader.Tconnectsync
            device.contains("glooko") -> Uploader.Glooko
            else -> Uploader.Generic
        }
    }

    private fun glooko(d: JsonObject) =
        d.containsKey("glookoGuid") || d.containsKey("glookoPumpState") || d.text("enteredBy")?.contains("glooko") == true

    /** The pump's family where the data names it: pods and patches get the pod badge. */
    private fun model(
        uploader: Uploader,
        d: JsonObject?,
        txs: List<Tx>,
    ): String? {
        val pump = d?.obj("pump")
        val words =
            listOfNotNull(
                pump?.text("manufacturer"),
                pump?.text("model"),
                txs.lastOrNull { it.doc.text("pumpType") != null }?.doc?.text("pumpType"),
                pump?.obj("extended")?.text("PumpType"),
                d?.obj("configuration")?.text("pump"),
            ).joinToString(" ").lowercase()
        return when {
            "omnipod" in words || "insulet" in words || "dash" in words || "eros" in words -> "omnipod"
            "medtrum" in words -> "medtrum"
            "tandem" in words || uploader == Uploader.Tconnectsync -> "tandem"
            "dana" in words -> "dana"
            "combo" in words || "insight" in words || "accu" in words -> "accu_chek"
            "medtronic" in words || "minimed" in words -> "minimed"
            uploader == Uploader.Glooko -> "omnipod_5"
            else -> null
        }
    }

    private fun pod(model: String?) = model == "omnipod" || model == "omnipod_5" || model == "medtrum"

    // ---------------------------------------------------------------- status parts

    /** The pump's last contact: AAPS's `pump.status.timestamp` (its `clock` is the upload), else `pump.clock`. */
    private fun pumpTime(
        uploader: Uploader,
        d: JsonObject,
    ): Long? {
        val pump = d.obj("pump") ?: return null
        val s = if (uploader == Uploader.Aaps) pump.obj("status")?.text("timestamp") ?: pump.text("clock") else pump.text("clock")
        return s?.let(::iso)
    }

    private fun iobOf(
        uploader: Uploader,
        d: JsonObject,
        t: Long,
    ): IobPoint? {
        val o: JsonObject? =
            when (uploader) {
                Uploader.Loop -> {
                    d.obj("loop")?.obj("iob")
                }

                Uploader.Aaps, Uploader.Trio, Uploader.OpenAps -> {
                    d.obj("openaps")?.let {
                        it.obj("iob")
                            ?: (it["iob"] as? JsonArray)?.firstOrNull() as? JsonObject
                    }
                }

                else -> {
                    d.obj("pump")?.obj("iob")
                }
            }
        o ?: return null
        val units =
            when (uploader) {
                Uploader.Generic, Uploader.Glooko, Uploader.Tconnectsync -> o.num("iob") ?: o.num("bolusiob")
                else -> o.num("iob")
            } ?: return null
        val at = (o.text("timestamp") ?: o.text("time"))?.let(::iso) ?: t
        return IobPoint(at, units)
    }

    private fun iobCounts(
        uploader: Uploader,
        d: JsonObject?,
    ): IobCounts =
        when (uploader) {
            Uploader.Aaps, Uploader.Trio, Uploader.Loop, Uploader.OpenAps -> IobCounts.Net
            else -> if (d?.obj("pump")?.obj("iob")?.num("iob") == null) IobCounts.Bolus else IobCounts.Delivered
        }

    /**
     * `pump.reservoir`. Omnipod's rule: a pod measures only up to [POD_MEASURES] U, so a pod above it is "at least 50":
     * AAPS 4.0.1's "50+ U" (`reservoir_display_override`), the 75 stand-in older AAPS sent, Loop leaving the reservoir
     * out for an Insulet pump (Nightscout's own rule, pump.js).
     */
    private fun insulinOf(
        d: JsonObject,
        t: Long,
        pod: Boolean,
    ): PumpInsulin? {
        val pump = d.obj("pump") ?: return null
        val floor =
            pump
                .text("reservoir_display_override")
                ?.let { Regex("""^\s*(\d+(?:\.\d+)?)\s*\+""").find(it) }
                ?.groupValues
                ?.get(1)
                ?.toDoubleOrNull()
        if (floor != null) return PumpInsulin(null, atLeast = floor, t = t)
        val units = pump.num("reservoir")
        if (pod && (units ?: 0.0) > POD_MEASURES) return PumpInsulin(null, atLeast = POD_MEASURES, t = t)
        if (units == null && pump.text("manufacturer") == "Insulet") return PumpInsulin(null, atLeast = POD_MEASURES, t = t)
        return units?.let { PumpInsulin(it, t = t) }
    }

    /** What a pod measures its insulin up to. */
    private const val POD_MEASURES = 50.0

    private fun batteryOf(
        d: JsonObject,
        t: Long,
    ): PumpBattery? {
        val b = d.obj("pump")?.obj("battery") ?: return null
        // Trio writes 100 for a pump that reports no battery (a pod), with display false
        if (b.bool("display") == false) return null
        val pct = b.num("percent")?.takeIf { it > 0 } ?: return null
        return PumpBattery(pct, t = t)
    }

    /** The phone that runs the loop: AAPS's `uploaderBattery` / `isCharging`, the others' `uploader`. */
    private fun controllerOf(
        d: JsonObject,
        t: Long,
    ): PumpBattery? {
        val up = d.obj("uploader")
        val pct = d.num("uploaderBattery") ?: up?.num("battery") ?: return null
        return PumpBattery(pct, d.bool("isCharging") ?: up?.bool("isCharging"), t)
    }

    // ---------------------------------------------------------------- automation

    /**
     * The automation level now: Trio's `dosingMode`; AAPS's running mode (`OpenAPS Offline` `mode`); Glooko's newest
     * pump-state note; for Loop and OpenAPS only evidence of the loop dosing by itself in the last [EVIDENCE_S] (an
     * enacted temp, an automatic temp basal or bolus), or a manual temp basal running. Else unknown (Loop's open loop,
     * Control-IQ through tconnectsync: docs/54 "Risks").
     */
    private fun automation(
        c: Ctx,
        series: List<Pair<Long, JsonObject>>,
    ): PumpAutomation {
        val unknown = PumpAutomation(Automation.Unknown, t = series.lastOrNull()?.first ?: c.txs.lastOrNull()?.t ?: c.now)
        when (c.uploader) {
            Uploader.Trio -> {
                val modes = series.mapNotNull { (t, d) -> d.obj("openaps")?.text("dosingMode")?.let { t to it } }
                val (t, m) = modes.lastOrNull() ?: return evidence(c, series) ?: unknown
                val since = modes.takeLastWhile { it.second == m }.first().first
                val (state, name) =
                    when (m) {
                        "closed" -> Automation.Automatic to "Closed loop"
                        "open" -> Automation.Manual to "Open loop"
                        "lowGlucoseSuspend" -> Automation.Limited to "Low glucose suspend"
                        "basalTesting" -> Automation.Limited to "Basal testing"
                        else -> return unknown.copy(t = t)
                    }
                return PumpAutomation(state, name, since, t)
            }

            Uploader.Aaps -> {
                return aapsMode(c)?.let { (m, start) ->
                    val (state, name) = aapsAutomation(m) ?: return@let null
                    PumpAutomation(state, name, start, maxOf(start, series.lastOrNull()?.first ?: start))
                } ?: evidence(c, series) ?: unknown
            }

            // Loop says it only in its profile (`loopSettings.dosingEnabled`): its enacted temp shows in open loop too
            Uploader.Loop -> {
                manualTemp(c)?.let { return it }
                val on = c.profile?.dosingEnabled ?: return unknown
                val since = c.profile.t
                return if (on) {
                    PumpAutomation(Automation.Automatic, "Closed loop", since, maxOf(since ?: 0, unknown.t))
                } else {
                    PumpAutomation(Automation.Manual, "Open loop", since, maxOf(since ?: 0, unknown.t))
                }
            }

            Uploader.OpenAps -> {
                return evidence(c, series) ?: unknown
            }

            Uploader.Glooko -> {
                val n = c.txs.lastOrNull { it.doc.obj("glookoPumpState")?.text("mode") != null } ?: return unknown
                val (state, name) =
                    when (n.doc.obj("glookoPumpState")?.text("mode")) {
                        "automatic", "activity" -> Automation.Automatic to "Automated mode"
                        "limited" -> Automation.Limited to "Limited"
                        "manual" -> Automation.Manual to "Manual mode"
                        else -> return unknown
                    }
                return PumpAutomation(state, name, n.t, n.end ?: n.t)
            }

            else -> {
                return unknown
            }
        }
    }

    /** A manual temp basal running (Loop's `automatic: false`, not a suspend). */
    private fun manualTemp(c: Ctx): PumpAutomation? {
        val tb =
            c.txs.lastOrNull { it.event == "Temp Basal" }?.takeIf { tb ->
                tb.doc.bool("automatic") == false && !tb.doc.text("reason").equals("suspend", true) && tb.durationS > 0 &&
                    tb.t + tb.durationS > c.now
            } ?: return null
        return PumpAutomation(Automation.Manual, "Manual temp basal", tb.t, tb.t)
    }

    /** OpenAPS (and an AAPS without running modes): the loop enacting by itself lately (oref enacts only closed). */
    private fun evidence(
        c: Ctx,
        series: List<Pair<Long, JsonObject>>,
    ): PumpAutomation? {
        val from = c.now - EVIDENCE_S
        val enacted =
            series.lastOrNull { (t, d) ->
                val e = d.obj("loop")?.obj("enacted") ?: d.obj("openaps")?.obj("enacted")
                t >= from && e != null && e.bool("received") != false
            }
        val dose =
            c.txs.lastOrNull { tx ->
                tx.t >= from &&
                    (
                        (tx.event == "Temp Basal" && tx.doc.bool("automatic") == true) ||
                            ((tx.doc.num("insulin") ?: 0.0) > 0 && automaticDose(tx.doc))
                    )
            }
        val t = maxOf(enacted?.first ?: Long.MIN_VALUE, dose?.t ?: Long.MIN_VALUE)
        if (t == Long.MIN_VALUE) return null
        return PumpAutomation(Automation.Automatic, "Closed loop", null, t)
    }

    /** AAPS's running mode at now: a temporary one (a suspend, a disconnect, a superbolus) over the lasting one. */
    private fun aapsMode(c: Ctx): Pair<String, Long>? {
        val all = c.txs.filter { it.event == "OpenAPS Offline" && it.doc.text("mode") != null && it.t <= c.now }
        val temporary =
            all.lastOrNull { tx ->
                tx.doc.text("mode") in AAPS_TEMPORARY && tx.durationS > 0 && tx.t + tx.durationS > c.now
            }
        if (temporary != null) return temporary.doc.text("mode")!! to temporary.t
        val lasting = all.lastOrNull { it.doc.text("mode") !in AAPS_TEMPORARY } ?: return null
        return lasting.doc.text("mode")!! to lasting.t
    }

    private val AAPS_TEMPORARY = setOf("SUPER_BOLUS", "DISCONNECTED_PUMP", "SUSPENDED_BY_PUMP", "SUSPENDED_BY_USER", "SUSPENDED_BY_DST")

    /** AAPS's running modes ([RM.Mode]) as automation; null = says nothing of it. */
    private fun aapsAutomation(mode: String): Pair<Automation, String>? =
        when (mode) {
            "CLOSED_LOOP" -> Automation.Automatic to "Closed loop"
            "CLOSED_LOOP_LGS" -> Automation.Limited to "LGS"
            "OPEN_LOOP" -> Automation.Manual to "Open loop"
            "DISABLED_LOOP" -> Automation.Off to "Loop disabled"
            "SUSPENDED_BY_USER" -> Automation.Off to "Loop suspended"
            "SUSPENDED_BY_DST" -> Automation.Off to "Loop suspended"
            "SUPER_BOLUS" -> Automation.Manual to "Superbolus"
            "DISCONNECTED_PUMP" -> Automation.Off to "Pump disconnected"
            "SUSPENDED_BY_PUMP" -> Automation.Off to "Pump suspended"
            else -> null
        }

    // ---------------------------------------------------------------- delivery

    /**
     * Temp basal records into intervals ([PumpDelivery.fromTemps]: a cancel, a 0 temp, absolute over percent), a percent
     * from the profile's basal then, the gaps at the profile's basal (split where its schedule changes), suspends
     * (Loop's `reason: suspend`, AAPS's suspend types, `Suspend Pump` / `Basal Suspension` until the resume), a loop's
     * temps as automated while it isn't in manual.
     */
    private fun intervals(
        c: Ctx,
        auto: PumpAutomation,
        modes: List<PumpMode>,
    ): List<DeliveryInterval> {
        val temps = c.txs.filter { it.event == "Temp Basal" || it.event == "Temporary Basal" }
        val loop = c.uploader in setOf(Uploader.Aaps, Uploader.Trio, Uploader.Loop, Uploader.OpenAps)
        val records =
            temps.map { tx ->
                val d = tx.doc
                val type = d.text("type")
                val suspend = d.text("reason").equals("suspend", true) || type == "PUMP_SUSPEND" || type == "EMULATED_PUMP_SUSPEND"
                val percent = d.num("percent")
                // `absolute`, else `rate` (AAPS's is always the absolute rate; a careportal percent temp's isn't)
                val rateIsAbsolute = c.uploader == Uploader.Aaps || (d.text("temp") != "percentage" && percent == null)
                val absolute = d.num("absolute") ?: d.num("rate")?.takeIf { rateIsAbsolute }
                TempRecord(
                    tx.t,
                    tx.durationS / 60.0,
                    absolute ?: percent?.let { p -> c.profile?.basal(tx.t)?.let { it * (100 + p) / 100 } },
                    percent,
                    suspend,
                )
            }
        // a pump's own suspend events: from the suspend until the resume (or still running)
        val suspends = suspendSpans(c)
        val base = PumpDelivery.fromTemps(records, null, c.now)
        // a manual temp: Loop's `automatic: false`, or one a person entered (the careportal), not the loop app
        val manualTemps = temps.filter { it.doc.bool("automatic") == false || !it.fromUploader(c.uploader) }.map { it.t }.toSet()
        // tconnectsync and Glooko send every basal segment as a temp basal, saying what set it
        val segments =
            temps.mapNotNull { tx -> segmentKind(c.uploader, tx.doc)?.let { tx.t to it } }.toMap()
        val out = ArrayList<DeliveryInterval>()
        for (iv in base) {
            when (iv.kind) {
                DeliveryKind.Scheduled -> {
                    out += scheduled(c, iv.start, iv.end)
                }

                DeliveryKind.Temp -> {
                    val seg = segments[iv.start]
                    out +=
                        when {
                            seg != null -> iv.copy(kind = seg, percent = null, why = null)
                            iv.start in manualTemps || !loop || inManual(auto, modes, iv.start) -> iv
                            else -> iv.copy(kind = DeliveryKind.Automated)
                        }
                }

                else -> {
                    out += iv
                }
            }
        }
        // a pump's suspend cuts what ran into it; what started inside it never ran (the gap before the first record isn't
        // known: nothing is drawn there)
        val merged =
            out
                .filter { iv -> suspends.none { s -> iv.start >= s.start && iv.start < (s.end ?: Long.MAX_VALUE) } }
                .map { iv ->
                    val cut = suspends.filter { s -> s.start > iv.start && s.start < (iv.end ?: Long.MAX_VALUE) }.minOfOrNull { it.start }
                    if (cut != null) iv.copy(end = cut) else iv
                }
        return (merged + suspends).sortedBy { it.start }
    }

    /** A history uploader's basal segment: what set it (tconnectsync's `reason`, Glooko's `glookoBasalType`). */
    private fun segmentKind(
        u: Uploader,
        d: JsonObject,
    ): DeliveryKind? =
        when (u) {
            Uploader.Tconnectsync -> {
                when (d.text("reason")) {
                    "Profile" -> DeliveryKind.Scheduled
                    "Algorithm", "TempRateAndAlgorithm" -> DeliveryKind.Automated
                    "TempRate" -> DeliveryKind.Temp
                    "Suspended" -> DeliveryKind.Suspended
                    else -> null
                }
            }

            Uploader.Glooko -> {
                when (d.text("glookoBasalType")) {
                    "delivered" -> DeliveryKind.Automated
                    "temporary" -> DeliveryKind.Temp
                    "suspended" -> DeliveryKind.Suspended
                    else -> null
                }
            }

            else -> {
                null
            }
        }

    private fun inManual(
        auto: PumpAutomation,
        modes: List<PumpMode>,
        t: Long,
    ): Boolean {
        if ((auto.state == Automation.Manual || auto.state == Automation.Off) && (auto.since ?: Long.MAX_VALUE) <= t) return true
        return modes.any { it.kind == ModeKind.Manual && it.start <= t && (it.end ?: Long.MAX_VALUE) > t }
    }

    /** `Suspend Pump` / `Basal Suspension` (Trio's and OpenAPS's `PumpSuspend` note) to the resume. */
    private fun suspendSpans(c: Ctx): List<DeliveryInterval> {
        val out = ArrayList<DeliveryInterval>()

        fun suspend(tx: Tx) = tx.event in SUSPEND_EVENTS || (tx.event == "Note" && tx.doc.text("notes")?.startsWith("PumpSuspend") == true)

        fun resume(tx: Tx) = tx.event in RESUME_EVENTS || (tx.event == "Note" && tx.doc.text("notes")?.startsWith("PumpResume") == true)
        val events = c.txs.filter { suspend(it) || resume(it) }
        for ((i, tx) in events.withIndex()) {
            if (!suspend(tx)) continue
            val end = events.drop(i + 1).firstOrNull { resume(it) }?.t
            out += DeliveryInterval(DeliveryKind.Suspended, tx.t, end, rate = 0.0, why = suspendWhy(tx.doc))
        }
        // Omnipod 5's automated delivery paused before a low (Glooko's pump-state notes)
        for (tx in c.txs) {
            if (tx.doc.obj("glookoPumpState")?.text("state") != "paused") continue
            out += DeliveryInterval(DeliveryKind.Suspended, tx.t, tx.end, rate = 0.0, why = SuspendWhy.Low)
        }
        return out
    }

    private val SUSPEND_EVENTS = setOf("Suspend Pump", "Basal Suspension")
    private val RESUME_EVENTS = setOf("Resume Pump", "Basal Resume")

    /** tconnectsync's reasons (Tandem's `suspendReason`): before a low, an alarm or fault, or hers; else not said. */
    private fun suspendWhy(d: JsonObject): SuspendWhy? {
        val r = (d.text("reason") ?: d.text("notes")).orEmpty()
        return when {
            "AutoSuspendByPlgs" in r -> SuspendWhy.Low
            "TerminatedByAlarm" in r || "TerminatedByMalfunction" in r -> SuspendWhy.Fault
            "UserAborted" in r -> SuspendWhy.Person
            else -> null
        }
    }

    /** A gap at the profile's basal, split where its schedule changes; unknown without a profile. */
    private fun scheduled(
        c: Ctx,
        start: Long,
        end: Long?,
    ): List<DeliveryInterval> {
        val p = c.profile ?: return listOf(DeliveryInterval(DeliveryKind.Scheduled, start, end))
        val stop = end ?: c.now
        val out = ArrayList<DeliveryInterval>()
        var t = start
        while (true) {
            val next = p.nextChange(t)
            if (next >= stop || out.size > 200) {
                out += DeliveryInterval(DeliveryKind.Scheduled, t, end, rate = p.basal(t))
                break
            }
            out += DeliveryInterval(DeliveryKind.Scheduled, t, next, rate = p.basal(t))
            t = next
        }
        return out
    }

    /**
     * What the basal does now: AAPS's own (`pump.extended` TempBasalAbsoluteRate / BaseBasalRate) where it sends them, else
     * the interval running at the status time; a pump that says it is suspended (`pump.suspended`,
     * `pump.status.suspended`) is suspended.
     */
    private fun deliveryNow(
        c: Ctx,
        d: JsonObject?,
        t: Long,
        intervals: List<DeliveryInterval>,
    ): PumpDeliveryNow? {
        val pump = d?.obj("pump")
        val ext = pump?.obj("extended")
        val running = intervals.lastOrNull { it.start <= t && (it.end ?: Long.MAX_VALUE) > t }
        // Loop's `pump.suspended`, OpenAPS's `pump.status.suspended`; Trio's says true when the state is unknown
        val suspended =
            pump?.bool("suspended") == true || (c.uploader != Uploader.Trio && pump?.obj("status")?.bool("suspended") == true)
        if (suspended || running?.kind == DeliveryKind.Suspended) {
            return PumpDeliveryNow(
                DeliveryKind.Suspended,
                running?.why ?: SuspendWhy.Person.takeIf { suspended },
                0.0,
                running?.expectedEnd,
                t,
            )
        }
        if (c.uploader == Uploader.Aaps && ext != null) {
            // a zero temp leaves its rate out (AAPS skips zeros): its time left still says it runs
            val remaining = ext.num("TempBasalRemaining")
            if (ext.num("TempBasalAbsoluteRate") != null || remaining != null) {
                val until = remaining?.let { t + (it * 60).roundToLong() }
                val kind = if (running?.kind == DeliveryKind.Temp) DeliveryKind.Temp else DeliveryKind.Automated
                return PumpDeliveryNow(kind, rate = ext.num("TempBasalAbsoluteRate") ?: 0.0, until = until, t = t)
            }
            ext.num("BaseBasalRate")?.let { return PumpDeliveryNow(DeliveryKind.Scheduled, rate = it, t = t) }
        }
        running ?: return null
        return PumpDeliveryNow(running.kind, running.why, running.rate, running.expectedEnd, t)
    }

    // ---------------------------------------------------------------- automatic doses

    /** The loop's own boluses (SMBs, automatic boluses, Control-IQ's): the automatic-dose guard's, never treatments. */
    private fun doses(c: Ctx): List<AutoDose> =
        c.txs.mapNotNull { tx ->
            val u = tx.doc.num("insulin") ?: return@mapNotNull null
            if (u <= 0 || tx.event == "Temp Basal" || tx.event == "Temporary Basal" || !automaticDose(tx.doc)) return@mapNotNull null
            AutoDose(tx.t, u, bolus = true)
        }

    private fun automaticDose(d: JsonObject) =
        AutomaticDose.nightscout(d.text("eventType"), d.bool("isSMB"), d.text("type"), d.bool("automatic"), d.text("notes"))

    // ---------------------------------------------------------------- modes

    /**
     * The temporary modes, with the vendor's words and values: `Temporary Target` (AAPS, Trio), `Temporary Override`
     * (Loop), `Exercise` / `Sleep` (Trio's overrides, tconnectsync), `Profile Switch` ≠ 100 % with a duration (AAPS),
     * AAPS's running modes (`OpenAPS Offline`), Glooko's Omnipod 5 modes. A target whose direction can't be told (no
     * reason that says it, no profile target to compare) is left out.
     */
    private fun modes(c: Ctx): List<PumpMode> {
        val out = ArrayList<PumpMode>()
        val loop = c.uploader in setOf(Uploader.Aaps, Uploader.Trio, Uploader.Loop, Uploader.OpenAps)
        val targets = c.txs.filter { it.event == "Temporary Target" }
        for ((i, tx) in targets.withIndex()) {
            if (tx.durationS <= 0) continue // a cancel: it ends the one before
            val d = tx.doc
            val top = mgdl(d.num("targetTop"), d) ?: continue
            val bottom = mgdl(d.num("targetBottom"), d) ?: top
            val target = (top + bottom) / 2
            val reason = (d.text("reason") ?: d.text("notes"))?.takeIf { it.isNotBlank() }
            val kind =
                when {
                    reason != null && Regex("activity|exercise|sport|hypo", RegexOption.IGNORE_CASE).containsMatchIn(reason) -> {
                        ModeKind.Less
                    }

                    reason != null && Regex("eating soon|pre-?meal", RegexOption.IGNORE_CASE).containsMatchIn(reason) -> {
                        ModeKind.More
                    }

                    else -> {
                        c.profile?.target(tx.t)?.let { normal ->
                            if (target >
                                normal
                            ) {
                                ModeKind.Less
                            } else if (target < normal) {
                                ModeKind.More
                            } else {
                                null
                            }
                        }
                    }
                } ?: continue
            val cut = targets.drop(i + 1).firstOrNull()?.t
            out += timed(c.now, tx, kind, reason ?: "Temporary target", target = target, cutAt = cut)
        }
        for (tx in c.txs.filter { it.event == "Temporary Override" }) {
            val d = tx.doc
            val factor = d.num("insulinNeedsScaleFactor") ?: 1.0
            val range = (d["correctionRange"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
            val target = range?.takeIf { it.size == 2 }?.let { (it[0] + it[1]) / 2 }
            val name = d.text("reason")?.takeIf { it.isNotBlank() }
            val kind =
                when {
                    factor < 1 -> {
                        ModeKind.Less
                    }

                    factor > 1 -> {
                        ModeKind.More
                    }

                    name != null && Regex("pre-?meal", RegexOption.IGNORE_CASE).containsMatchIn(name) -> {
                        ModeKind.More
                    }

                    target != null -> {
                        c.profile?.target(tx.t)?.let { n ->
                            if (target >
                                n
                            ) {
                                ModeKind.Less
                            } else if (target < n) {
                                ModeKind.More
                            } else {
                                null
                            }
                        }
                    }

                    else -> {
                        null
                    }
                } ?: continue
            val open = d.text("durationType") == "indefinite"
            out +=
                timed(
                    c.now,
                    tx,
                    kind,
                    name ?: "Override",
                    target = target,
                    percent = round1(factor * 100).takeIf { factor != 1.0 },
                    open = open,
                )
        }
        // Exercise / Sleep: a mode only when a loop or the pump's uploader wrote it (else her own exercise entry)
        for (tx in c.txs.filter { it.event == "Exercise" || it.event == "Sleep" || it.event == "Sleeping" }) {
            if (!tx.fromUploader(c.uploader) || !(loop || c.uploader == Uploader.Tconnectsync)) continue
            val d = tx.doc
            val words = (d.text("notes") ?: d.text("reason"))?.takeIf { it.isNotBlank() }
            val running = words?.contains("Not Ended", true) == true
            val name = words?.replace(Regex("""\s*-\s*Not Ended""", RegexOption.IGNORE_CASE), "")?.trim()
            if (tx.event != "Exercise") {
                out += timed(c.now, tx, ModeKind.Sleep, name ?: "Sleep", open = running)
                continue
            }
            // Trio's override: its preset (the profile's overridePresets) says the direction; the rest is Exercise
            val preset = name?.let { n -> c.profile?.presets?.firstOrNull { it.name == n } }
            val pct = preset?.percentage
            val kind = if (pct != null && pct > 100) ModeKind.More else ModeKind.Less
            // Trio's open-ended override is uploaded as 43 200 min (30 days)
            val open = running || (c.uploader == Uploader.Trio && tx.durationS >= 43_200 * 60L)
            out += timed(c.now, tx, kind, name ?: "Exercise", target = preset?.target, percent = pct?.takeIf { it != 100.0 }, open = open)
        }
        for (tx in c.txs.filter { it.event == "Profile Switch" }) {
            val pct = tx.doc.num("percentage") ?: continue
            if (pct == 100.0 || tx.durationS <= 0) continue
            out += timed(c.now, tx, if (pct < 100) ModeKind.Less else ModeKind.More, "Profile switch", percent = pct)
        }
        if (c.uploader == Uploader.Aaps) out += aapsModes(c)
        if (c.uploader == Uploader.Glooko) out += glookoModes(c)
        return out.sortedBy { it.start }
    }

    /** AAPS's running modes as modes: LGS limited, open loop / disabled / a superbolus manual, a disconnect a pause. */
    private fun aapsModes(c: Ctx): List<PumpMode> {
        val all = c.txs.filter { it.event == "OpenAPS Offline" && it.doc.text("mode") != null }
        val out = ArrayList<PumpMode>()
        for ((i, tx) in all.withIndex()) {
            val m = tx.doc.text("mode")!!
            val temporary = m in AAPS_TEMPORARY
            // a lasting mode runs until the next lasting one (a suspend over it doesn't end it); a temporary one until
            // its set end or the next mode
            val next = all.drop(i + 1).firstOrNull { temporary || it.doc.text("mode") !in AAPS_TEMPORARY }?.t
            val (kind, by) =
                when (m) {
                    "CLOSED_LOOP_LGS" -> ModeKind.Limited to ModeBy.Person
                    "OPEN_LOOP", "DISABLED_LOOP", "SUPER_BOLUS", "SUSPENDED_BY_USER", "SUSPENDED_BY_DST" -> ModeKind.Manual to ModeBy.Person
                    "DISCONNECTED_PUMP" -> ModeKind.Pause to ModeBy.Person
                    "SUSPENDED_BY_PUMP" -> ModeKind.Pause to ModeBy.Pump
                    else -> continue
                }
            val name = aapsAutomation(m)?.second
            val autoBy = if (tx.doc.bool("autoForced") == true) ModeBy.Automation else by
            // a lasting mode (duration 0, or DISABLED_LOOP's ten years) runs until the next mode
            val expected = if (temporary && tx.durationS > 0) tx.t + tx.durationS else null
            val end = listOfNotNull(next, expected?.takeIf { it <= c.now }).minOrNull()
            out += PumpMode(tx.key, kind, name, start = tx.t, expectedEnd = expected, end = end, by = autoBy)
        }
        return out
    }

    /** Glooko's Omnipod 5 pump-state notes (nightscout-connect): manual, limited, activity. */
    private fun glookoModes(c: Ctx): List<PumpMode> =
        c.txs.mapNotNull { tx ->
            val s = tx.doc.obj("glookoPumpState") ?: return@mapNotNull null
            val (kind, name) =
                when (s.text("mode")) {
                    "manual" -> ModeKind.Manual to "Manual mode"
                    "limited" -> ModeKind.Limited to "Limited"
                    "activity" -> ModeKind.Less to "Activity"
                    else -> return@mapNotNull null
                }
            PumpMode(tx.key, kind, name, start = tx.t, expectedEnd = tx.end, end = tx.end, by = ModeBy.Person)
        }

    /** A mode from its start for its duration (cut by the next of its kind); [open] = until it's said to end. */
    private fun timed(
        now: Long,
        tx: Tx,
        kind: ModeKind,
        name: String?,
        target: Double? = null,
        percent: Double? = null,
        open: Boolean = false,
        cutAt: Long? = null,
    ): PumpMode {
        val expected = if (open || tx.durationS <= 0) null else tx.t + tx.durationS
        // its actual end: cut by the next, or its set end once passed (null while it runs)
        val end = listOfNotNull(cutAt, expected?.takeIf { it <= now }).minOrNull()
        return PumpMode(tx.key, kind, name, target?.let { round1(it) }, percent, tx.t, expected, end, ModeBy.Person)
    }

    private fun mgdl(
        v: Double?,
        d: JsonObject,
    ): Double? {
        v ?: return null
        val mmol = d.text("units")?.contains("mmol", true) == true || v < 30
        return if (mmol) v * MGDL_PER_MMOL else v
    }

    private fun round1(v: Double) = Math.round(v * 10) / 10.0

    // ---------------------------------------------------------------- parts

    /** `Site Change`, `Insulin Change`, `Pump Battery Change`: the parts' sessions (a pod's site lasts 3 days). */
    private fun parts(
        c: Ctx,
        model: String?,
    ): List<PumpPart> =
        c.txs.mapNotNull { tx ->
            val kind =
                when (tx.event) {
                    "Site Change" -> PartKind.Site
                    "Insulin Change" -> PartKind.Insulin
                    "Pump Battery Change" -> PartKind.Battery
                    else -> return@mapNotNull null
                }
            val by = if (tx.fromUploader(c.uploader)) PartBy.Pump else PartBy.Person
            if (kind == PartKind.Site) {
                val pod = pod(model)
                // a system that only says *Omnipod* doesn't say which: the type stays open, the pod's 3 days don't
                PumpPart(kind, if (pod) SiteLook.Pod else null, if (pod) PumpSets.only(model)?.id else null, if (pod) 3 else null, tx.t, by)
            } else {
                PumpPart(kind, start = tx.t, by = by)
            }
        }

    // ---------------------------------------------------------------- the profile

    /** The newest profile document's default profile: basal and target by local time, Trio's override presets. */
    class Profile(
        private val basal: List<Pair<Int, Double>>,
        private val targets: List<Pair<Int, Double>>,
        private val zone: ZoneId,
        val presets: List<Preset>,
        /** Loop's closed loop switch (`loopSettings.dosingEnabled`), null = not said. */
        val dosingEnabled: Boolean?,
        /** When the profile was saved (epoch s). */
        val t: Long?,
    ) {
        data class Preset(
            val name: String,
            val percentage: Double?,
            val target: Double?,
        )

        /** The scheduled basal at [t] (u/h), null = none. */
        fun basal(t: Long): Double? = at(basal, t)

        /** Her usual target at [t] (mg/dL, the middle of low and high), null = none. */
        fun target(t: Long): Double? = at(targets, t)

        /** The next time after [t] the basal schedule changes. */
        fun nextChange(t: Long): Long {
            val local = Instant.ofEpochSecond(t).atZone(zone)
            val sec = local.toLocalTime().toSecondOfDay()
            val day = local.toLocalDate().atStartOfDay(zone)
            val next = basal.map { it.first }.firstOrNull { it > sec }
            return if (next != null) {
                day.plusSeconds(next.toLong()).toEpochSecond()
            } else {
                day.plusDays(1).plusSeconds((basal.firstOrNull()?.first ?: 0).toLong()).toEpochSecond()
            }
        }

        private fun at(
            list: List<Pair<Int, Double>>,
            t: Long,
        ): Double? {
            if (list.isEmpty()) return null
            val sec =
                Instant
                    .ofEpochSecond(t)
                    .atZone(zone)
                    .toLocalTime()
                    .toSecondOfDay()
            return (list.lastOrNull { it.first <= sec } ?: list.last()).second
        }

        companion object {
            fun of(doc: JsonObject?): Profile? {
                doc ?: return null
                val store = doc.obj("store") ?: return null
                val name = doc.text("defaultProfile")
                val p = (name?.let { store.obj(it) } ?: store.values.firstOrNull() as? JsonObject) ?: return null
                val zone = p.text("timezone")?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneOffset.UTC
                val mmol = (p.text("units") ?: doc.text("units"))?.contains("mmol", true) == true

                fun schedule(k: String): List<Pair<Int, Double>> =
                    (p[k] as? JsonArray)
                        ?.mapNotNull { e ->
                            val o = e as? JsonObject ?: return@mapNotNull null
                            val v = o.num("value") ?: return@mapNotNull null
                            val s = o.num("timeAsSeconds")?.toInt() ?: o.text("time")?.let(::hhmm) ?: return@mapNotNull null
                            s to v
                        }?.sortedBy { it.first }
                        .orEmpty()
                val low = schedule("target_low")
                val high = schedule("target_high")
                val targets =
                    low.map { (s, v) ->
                        val h = (high.lastOrNull { it.first <= s } ?: high.firstOrNull())?.second ?: v
                        val mid = (v + h) / 2
                        s to if (mmol || mid < 30) mid * MGDL_PER_MMOL else mid
                    }
                val presets =
                    (doc["overridePresets"] as? JsonArray)
                        ?.mapNotNull { e ->
                            val o = e as? JsonObject ?: return@mapNotNull null
                            Preset(o.text("name") ?: return@mapNotNull null, o.num("percentage"), o.num("target"))
                        }.orEmpty()
                val saved = time(doc) ?: doc.text("startDate")?.let(::iso)
                return Profile(schedule("basal"), targets, zone, presets, doc.obj("loopSettings")?.bool("dosingEnabled"), saved)
            }

            private fun hhmm(s: String): Int? {
                val parts = s.split(":")
                val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
                val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
                return h * 3600 + m * 60
            }
        }
    }

    // ---------------------------------------------------------------- documents

    private class Ctx(
        val uploader: Uploader,
        val txs: List<Tx>,
        val profile: Profile?,
        val now: Long,
    )

    /** A treatment with its time and duration. */
    private class Tx(
        val t: Long,
        val doc: JsonObject,
    ) {
        val event: String? = doc.text("eventType")
        val key: String = "ns-" + (doc.text("identifier") ?: doc.text("_id") ?: "$event@$t")

        /** `durationInMilliseconds` (AAPS) else `duration` (minutes). */
        val durationS: Long =
            doc.num("durationInMilliseconds")?.let { (it / 1000).roundToLong() }
                ?: doc.num("duration")?.let { (it * 60).roundToLong() }
                ?: 0L

        /** Glooko's pump-state end. */
        val end: Long? =
            doc.obj("glookoPumpState")?.text("end")?.let(::iso)
                ?: if (durationS > 0 && doc.containsKey("glookoPumpState")) t + durationS else null

        /** Written by the uploader that sends the pump (a loop app, tconnectsync), not by a person in the careportal. */
        fun fromUploader(u: Uploader): Boolean {
            val by = doc.text("enteredBy").orEmpty()
            return when (u) {
                Uploader.Tconnectsync -> by == TCONNECTSYNC
                Uploader.Trio -> by.startsWith("Trio") || by.contains("iAPS") || by.contains("freeaps", true)
                Uploader.Loop -> by.startsWith("loop://") || by == "Loop"
                Uploader.Aaps -> by.contains("AndroidAPS", true) || by.startsWith("openaps://") || doc.text("app") == "AAPS"
                Uploader.OpenAps -> by.startsWith("openaps://")
                Uploader.Glooko -> by.contains("glooko") || doc.containsKey("glookoGuid")
                Uploader.Generic -> false
            }
        }
    }

    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it != JsonNull }?.contentOrNull

    private fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.takeIf { it != JsonNull }?.booleanOrNull

    private fun JsonObject.num(k: String): Double? {
        val p = this[k] as? JsonPrimitive ?: return null
        if (p == JsonNull) return null
        return (p.doubleOrNull ?: p.contentOrNull?.toDoubleOrNull())?.takeIf { it.isFinite() }
    }

    private fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject

    /** A document's time (epoch s): `created_at` (ISO, or ms as some v3 documents have it), else `eventTime`, `date` / `mills`. */
    fun time(d: JsonObject): Long? {
        val c: JsonElement? = d["created_at"]
        (c as? JsonPrimitive)?.takeIf { it != JsonNull }?.let { p ->
            if (p.isString) iso(p.content)?.let { return it } else p.doubleOrNull?.let { return (it / 1000).roundToLong() }
        }
        d.text("eventTime")?.let(::iso)?.let { return it }
        for (k in listOf("date", "mills")) d.num(k)?.let { return (it / 1000).roundToLong() }
        return null
    }

    /** ISO 8601 (a zone-less one as UTC) to epoch s. */
    fun iso(raw: String): Long? {
        // tconnectsync writes "2026-05-14 00:01:00-04:00": a space for the T
        val s = if (raw.length > 10 && raw[10] == ' ') raw.substring(0, 10) + "T" + raw.substring(11) else raw
        runCatching { OffsetDateTime.parse(s).toEpochSecond() }.getOrNull()?.let { return it }
        runCatching { Instant.parse(s).epochSecond }.getOrNull()?.let { return it }
        runCatching { LocalDateTime.parse(s).toEpochSecond(ZoneOffset.UTC) }.getOrNull()?.let { return it }
        // "+0100" offsets (no colon)
        Regex("""^(.*)([+-]\d{2})(\d{2})$""").find(s)?.let { m ->
            runCatching {
                OffsetDateTime
                    .parse(
                        "${m.groupValues[1]}${m.groupValues[2]}:${m.groupValues[3]}",
                    ).toEpochSecond()
            }.getOrNull()?.let {
                return it
            }
        }
        return null
    }
}
