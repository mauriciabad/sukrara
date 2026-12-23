// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.db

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
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpStore
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.core.model.pump.SuspendWhy

/**
 * [PumpStore] in Room's `pump.db` ([PumpDatabase]): each update accepted as the hub keeps it ([PumpFeed.accept]) and
 * stored in one transaction; rows kept with no age limit, as readings.
 */
class RoomPumpStore(
    private val live: LiveDao<PumpDao>,
    /** What was set aside of this database: an earlier person's pump never comes back from it ([DamagedDatabase]). */
    private val damaged: DamagedDatabase<*>? = null,
) : PumpStore {
    /** On one database for good. */
    constructor(dao: PumpDao) : this(LiveDao.of(dao))

    private val dao get() = live.now

    override suspend fun store(
        info: PumpSourceInfo,
        u: PumpUpdate,
    ) {
        val a = PumpFeed(info).accept(u)
        val had = dao.status(info.id)
        val status = a.status ?: had?.toStatus()
        val max = if (info.caps.sendsMax) a.maxBasal ?: had?.maxBasal else null
        val s = info.id
        dao.store(
            PumpRowsEntity(
                entity(info, attached = had?.attached ?: false, maxBasal = max, status = status),
                a.iob.map { PumpIobEntity(s, it.t, it.units) },
                a.doses.map { AutoDoseEntity(s, it.t, it.bolus, it.units) },
                a.intervals.map {
                    DeliveryEntity(s, it.start, it.kind.id, it.end, it.expectedEnd, it.rate, it.percent, it.units, it.why?.id)
                },
                a.modes.map {
                    PumpModeEntity(s, it.id, it.kind.id, it.name, it.target, it.percent, it.start, it.expectedEnd, it.end, it.by.id)
                },
                a.parts.map { PumpPartEntity(s, it.kind.id, it.start, it.look?.id, it.type, it.lifeDays, it.by.id) },
                a.alarms.map { PumpAlarmEntity(s, it.kind.id, it.t, it.code, it.cleared) },
                a.boluses.map {
                    PumpBolusEntity(
                        s,
                        it.record,
                        it.t,
                        it.treatment,
                        it.delivered,
                        it.programmed,
                        it.extUnits,
                        it.extMinutes,
                        it.ended?.id,
                        it.unconfirmed,
                    )
                },
            ),
            a.covers?.let { it.from..it.to },
            all = info.rank == PumpRank.Imported,
        )
    }

    override suspend fun attach(info: PumpSourceInfo) {
        val had = dao.status(info.id)
        dao.putStatus(entity(info, attached = true, maxBasal = had?.maxBasal, status = had?.toStatus()))
    }

    override suspend fun detach(id: String) = dao.detach(id)

    override suspend fun attached(): List<PumpSourceInfo> = dao.attached().map { it.toInfo() }

    override suspend fun replay(
        id: String,
        now: Long,
    ): PumpUpdate? = dao.window(id, now - PumpFeed.KEEP_S, now)?.toUpdate()

    override suspend fun move(
        from: String,
        to: String,
    ) = dao.move(from, to)

    override suspend fun rows(id: String): PumpUpdate? = dao.rows(id)?.toUpdate()

    override suspend fun deleteAll() = damaged.emptying { dao.deleteAll() }

    override suspend fun delete(id: String) {
        if (damaged == null) dao.deleteSource(id) else damaged.without(id) { dao.deleteSource(id) }
    }

    private companion object {
        fun entity(
            info: PumpSourceInfo,
            attached: Boolean,
            maxBasal: Double?,
            status: PumpStatus?,
        ): PumpStatusEntity {
            val c = info.caps
            return PumpStatusEntity(
                source = info.id,
                model = info.model,
                algorithm = info.algorithm.id,
                liveRate = c.liveRate,
                separatesAutoBoluses = c.separatesAutoBoluses,
                sendsIob = c.sendsIob,
                sendsMinus = c.sendsMinus,
                sendsMax = c.sendsMax,
                liveBolus = c.liveBolus,
                rank = info.rank.id,
                everyS = info.everyS,
                delayS = info.delayS,
                bolusWindowMin = info.bolusWindowMin,
                attached = attached,
                maxBasal = maxBasal,
                t = status?.t,
                statusModel = status?.model,
                statusAlgorithm = status?.algorithm?.id,
                automationState = status?.automation?.state?.id,
                automationName = status?.automation?.name,
                automationSince = status?.automation?.since,
                automationT = status?.automation?.t,
                deliveryKind = status?.delivery?.kind?.id,
                deliveryWhy = status?.delivery?.why?.id,
                deliveryRate = status?.delivery?.rate,
                deliveryUntil = status?.delivery?.until,
                deliveryT = status?.delivery?.t,
                iobUnits = status?.iob?.units,
                iobCounts = status?.iob?.counts?.id,
                iobT = status?.iob?.t,
                insulinUnits = status?.insulin?.units,
                insulinAtLeast = status?.insulin?.atLeast,
                insulinT = status?.insulin?.t,
                batteryPct = status?.battery?.pct,
                batteryCharging = status?.battery?.charging,
                batteryT = status?.battery?.t,
                controllerPct = status?.controller?.pct,
                controllerCharging = status?.controller?.charging,
                controllerT = status?.controller?.t,
                bolusPhase = status?.bolus?.phase?.id,
                bolusDelivered = status?.bolus?.delivered,
                bolusProgrammed = status?.bolus?.programmed,
                bolusExtUnits = status?.bolus?.extUnits,
                bolusExtMinutes = status?.bolus?.extMinutes,
                bolusEstimated = status?.bolus?.estimated,
                bolusEnd = status?.bolus?.end,
                bolusEnded = status?.bolus?.ended?.id,
                bolusT = status?.bolus?.t,
                bolusMeal = status?.bolus?.meal?.id,
                uncertain = status?.uncertain,
                alarmKind = status?.alarm?.kind?.id,
                alarmCode = status?.alarm?.code,
                alarmT = status?.alarm?.t,
                alarmCleared = status?.alarm?.cleared,
                statusUsual = status?.usual,
                statusPeak = status?.peak,
            )
        }

        fun PumpStatusEntity.toInfo() =
            PumpSourceInfo(
                id = source,
                model = model,
                algorithm = PumpAlgorithm.of(algorithm) ?: PumpAlgorithm.Unknown,
                caps = PumpCaps(liveRate, separatesAutoBoluses, sendsIob, sendsMinus, sendsMax, liveBolus),
                rank = PumpRank.of(rank) ?: PumpRank.Imported,
                everyS = everyS,
                delayS = delayS,
                bolusWindowMin = bolusWindowMin,
            )

        fun PumpStatusEntity.toStatus(): PumpStatus? {
            val t = t ?: return null
            return PumpStatus(
                t = t,
                model = statusModel,
                algorithm = PumpAlgorithm.of(statusAlgorithm) ?: PumpAlgorithm.Unknown,
                automation =
                    automationT?.let {
                        PumpAutomation(Automation.of(automationState) ?: Automation.Unknown, automationName, automationSince, it)
                    },
                delivery =
                    deliveryT?.let {
                        PumpDeliveryNow(
                            DeliveryKind.of(deliveryKind) ?: DeliveryKind.Unknown,
                            SuspendWhy.of(deliveryWhy),
                            deliveryRate,
                            deliveryUntil,
                            it,
                        )
                    },
                iob = iobT?.let { PumpIob(iobUnits ?: 0.0, IobCounts.of(iobCounts) ?: IobCounts.Bolus, it) },
                insulin = insulinT?.let { PumpInsulin(insulinUnits, insulinAtLeast, it) },
                battery = batteryT?.let { PumpBattery(batteryPct ?: 0.0, batteryCharging, it) },
                controller = controllerT?.let { PumpBattery(controllerPct ?: 0.0, controllerCharging, it) },
                bolus =
                    bolusT?.let {
                        PumpBolus(
                            BolusPhase.of(bolusPhase) ?: BolusPhase.None,
                            bolusDelivered,
                            bolusProgrammed,
                            bolusExtUnits,
                            bolusExtMinutes,
                            bolusEstimated ?: false,
                            bolusEnd,
                            BolusEnd.of(bolusEnded),
                            it,
                            MealSize.of(bolusMeal),
                        )
                    },
                uncertain = uncertain ?: false,
                alarm = alarmT?.let { PumpAlarm(AlarmKind.of(alarmKind) ?: AlarmKind.Other, alarmCode, it, alarmCleared) },
                usual = statusUsual,
                peak = statusPeak,
            )
        }

        fun PumpRowsEntity.toUpdate() =
            PumpUpdate(
                status = status.toStatus(),
                iob = iob.map { IobPoint(it.t, it.units) },
                doses = doses.map { AutoDose(it.t, it.units, it.bolus) },
                intervals =
                    intervals.map {
                        DeliveryInterval(
                            DeliveryKind.of(it.kind) ?: DeliveryKind.Unknown,
                            it.start,
                            it.endAt,
                            it.expectedEnd,
                            it.rate,
                            it.percent,
                            it.units,
                            SuspendWhy.of(it.why),
                        )
                    },
                modes =
                    modes.mapNotNull { m ->
                        val kind = ModeKind.of(m.kind) ?: return@mapNotNull null
                        PumpMode(m.id, kind, m.name, m.target, m.percent, m.start, m.expectedEnd, m.endAt, ModeBy.of(m.by) ?: ModeBy.Person)
                    },
                parts =
                    parts.mapNotNull { p ->
                        val kind = PartKind.of(p.kind) ?: return@mapNotNull null
                        PumpPart(kind, SiteLook.of(p.look), p.type, p.lifeDays, p.start, PartBy.of(p.by) ?: PartBy.Person)
                    },
                alarms = alarms.map { PumpAlarm(AlarmKind.of(it.kind) ?: AlarmKind.Other, it.code, it.t, it.cleared) },
                maxBasal = status.maxBasal,
                boluses =
                    boluses.map {
                        PumpBolusDetail(
                            it.record,
                            it.t,
                            it.treatment,
                            it.delivered,
                            it.programmed,
                            it.extUnits,
                            it.extMinutes,
                            BolusEnd.of(it.ended),
                            it.unconfirmed,
                        )
                    },
            )
    }
}
