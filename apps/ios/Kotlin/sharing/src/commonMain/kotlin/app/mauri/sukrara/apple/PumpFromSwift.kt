// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.MealSize
import app.mauri.sukrara.core.model.pump.ModeBy
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.model.pump.PumpBolus
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.core.model.pump.SuspendWhy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/**
 * The wearer's pump as Swift's hub has it, `{"info": PumpSourceInfo, "data": PumpUpdate}` with the names of both sides (contracts/pump):
 * the way back of [PumpJson]. A row that lacks what every row has is left out.
 */
internal object PumpFromSwift {
    fun state(text: String): PumpState {
        val said = Json.parseToJsonElement(text).jsonObject
        val u = said.row("data") ?: return PumpState.None
        return PumpState(
            source = info(said.row("info") ?: return PumpState.None),
            status = u.row("status")?.let(::status),
            iob = u.rows("iob") { IobPoint(it.long("t") ?: return@rows null, it.real("units") ?: return@rows null) },
            doses = u.rows("doses") { AutoDose(it.long("t") ?: return@rows null, it.real("units") ?: return@rows null, it.flag("bolus") ?: false) },
            intervals = u.rows("intervals", ::interval),
            modes = u.rows("modes", ::mode),
            parts = u.rows("parts", ::part),
            alarms = u.rows("alarms", ::alarm),
            maxBasal = u.real("maxBasal"),
        )
    }

    private fun info(o: JsonObject): PumpSourceInfo {
        val caps = o.row("caps")
        return PumpSourceInfo(
            id = checkNotNull(o.text("id")),
            model = o.text("model"),
            algorithm = PumpAlgorithm.of(o.text("algorithm")) ?: PumpAlgorithm.Unknown,
            caps =
                PumpCaps(
                    liveRate = caps?.flag("liveRate") ?: false,
                    separatesAutoBoluses = caps?.flag("separatesAutoBoluses") ?: false,
                    sendsIob = caps?.flag("sendsIob") ?: false,
                    sendsMinus = caps?.flag("sendsMinus") ?: false,
                    sendsMax = caps?.flag("sendsMax") ?: false,
                    liveBolus = caps?.flag("liveBolus") ?: false,
                ),
            rank = checkNotNull(PumpRank.of(o.text("rank"))),
            everyS = checkNotNull(o.long("everyS")),
            delayS = checkNotNull(o.long("delayS")),
            bolusWindowMin = o.long("bolusWindowMin")?.toInt(),
            system = o.text("system"),
        )
    }

    private fun status(o: JsonObject): PumpStatus? =
        PumpStatus(
            t = o.long("t") ?: return null,
            model = o.text("model"),
            algorithm = PumpAlgorithm.of(o.text("algorithm")) ?: PumpAlgorithm.Unknown,
            automation =
                o.row("automation")?.let { a ->
                    val state = Automation.of(a.text("state"))
                    a.long("t")?.takeIf { state != null }?.let { PumpAutomation(state!!, a.text("name"), a.long("since"), it) }
                },
            delivery =
                o.row("delivery")?.let { d ->
                    val kind = DeliveryKind.of(d.text("kind"))
                    d.long("t")?.takeIf { kind != null }?.let {
                        PumpDeliveryNow(kind!!, SuspendWhy.of(d.text("why")), d.real("rate"), d.long("until"), it)
                    }
                },
            iob =
                o.row("iob")?.let { i ->
                    val counts = IobCounts.of(i.text("counts"))
                    val units = i.real("units")
                    i.long("t")?.takeIf { counts != null && units != null }?.let { PumpIob(units!!, counts!!, it) }
                },
            insulin = o.row("insulin")?.let { i -> i.long("t")?.let { PumpInsulin(i.real("units"), i.real("atLeast"), it) } },
            battery = o.row("battery")?.let(::battery),
            controller = o.row("controller")?.let(::battery),
            bolus = o.row("bolus")?.let(::bolus),
            uncertain = o.flag("uncertain") ?: false,
            alarm = o.row("alarm")?.let(::alarm),
            usual = o.real("usual"),
            peak = o.real("peak"),
        )

    private fun battery(o: JsonObject): PumpBattery? = PumpBattery(o.real("pct") ?: return null, o.flag("charging"), o.long("t") ?: return null)

    private fun bolus(o: JsonObject): PumpBolus? =
        PumpBolus(
            phase = BolusPhase.of(o.text("phase")) ?: return null,
            delivered = o.real("delivered"),
            programmed = o.real("programmed"),
            extUnits = o.real("extUnits"),
            extMinutes = o.long("extMinutes")?.toInt(),
            estimated = o.flag("estimated") ?: false,
            end = o.long("end"),
            ended = BolusEnd.of(o.text("ended")),
            t = o.long("t") ?: return null,
            meal = MealSize.of(o.text("meal")),
            percent = o.real("percent"),
        )

    private fun alarm(o: JsonObject): PumpAlarm? =
        PumpAlarm(AlarmKind.of(o.text("kind")) ?: return null, o.text("code"), o.long("t") ?: return null, o.long("cleared"))

    private fun interval(o: JsonObject): DeliveryInterval? =
        DeliveryInterval(
            kind = DeliveryKind.of(o.text("kind")) ?: return null,
            start = o.long("start") ?: return null,
            end = o.long("end"),
            expectedEnd = o.long("expectedEnd"),
            rate = o.real("rate"),
            percent = o.real("percent"),
            units = o.real("units"),
            why = SuspendWhy.of(o.text("why")),
        )

    private fun mode(o: JsonObject): PumpMode? =
        PumpMode(
            id = o.text("id") ?: return null,
            kind = ModeKind.of(o.text("kind")) ?: return null,
            name = o.text("name"),
            target = o.real("target"),
            percent = o.real("percent"),
            start = o.long("start") ?: return null,
            expectedEnd = o.long("expectedEnd"),
            end = o.long("end"),
            by = ModeBy.of(o.text("by")) ?: ModeBy.Person,
        )

    private fun part(o: JsonObject): PumpPart? =
        PumpPart(
            kind = PartKind.of(o.text("kind")) ?: return null,
            look = SiteLook.of(o.text("look")),
            type = o.text("type"),
            lifeDays = o.long("lifeDays")?.toInt(),
            start = o.long("start") ?: return null,
            by = PartBy.of(o.text("by")) ?: PartBy.Person,
        )

    private fun JsonObject.value(name: String) = this[name] as? JsonPrimitive

    private fun JsonObject.text(name: String) = value(name)?.contentOrNull

    private fun JsonObject.long(name: String) = value(name)?.longOrNull

    private fun JsonObject.real(name: String) = value(name)?.doubleOrNull

    private fun JsonObject.flag(name: String) = value(name)?.booleanOrNull

    private fun JsonObject.row(name: String) = this[name] as? JsonObject

    private inline fun <T : Any> JsonObject.rows(name: String, of: (JsonObject) -> T?): List<T> =
        (this[name] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(of) }
}
