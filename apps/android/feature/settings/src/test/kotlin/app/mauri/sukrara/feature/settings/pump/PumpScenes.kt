// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.AutoSlot
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.core.model.pump.SuspendWhy
import app.mauri.sukrara.feature.settings.source.SourceNow
import app.mauri.sukrara.feature.settings.source.SourceScenes
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.PumpLook
import java.time.Instant
import java.time.ZoneId

/** Settings › Insulin pump's states for the tests and goldens (synthetic: a made-up 780G's numbers). */
object PumpScenes {
    const val NOW = 1_761_591_600L
    private val MADRID = ZoneId.of("Europe/Madrid")
    private const val DAY = 86_400L

    private val CAPS =
        PumpCaps(
            liveRate = false,
            separatesAutoBoluses = true,
            sendsIob = true,
            sendsMinus = false,
            sendsMax = true,
            liveBolus = false,
        )

    /**
     * A 780G through CareLink that tells its automatic boluses apart (and *Pump's clock*: CareLink tells it).
     */
    val SOURCE = PumpSourceInfo("minimed", "minimed_780g", PumpAlgorithm.Pump, CAPS, PumpRank.Pump, 300, 60)
    private val OMNIPOD = SOURCE.copy(id = "omnipod5", model = "omnipod_5")
    private val AAPS = SOURCE.copy(id = AapsSystem.ID, model = "dana_i", algorithm = PumpAlgorithm.Phone)
    private val LOOP = SOURCE.copy(id = "nightscout:loop", model = null, algorithm = PumpAlgorithm.Phone)

    private fun status(
        ageS: Long = 120,
        automation: Automation? = Automation.Automatic,
        delivery: PumpDeliveryNow? = null,
    ) = PumpStatus(
        t = NOW - ageS,
        automation = automation?.let { PumpAutomation(it, t = NOW - ageS) },
        delivery = delivery,
        insulin = PumpInsulin(112.0, t = NOW - ageS),
        battery = PumpBattery(80.0, t = NOW - ageS),
    )

    /** The 780G in [status], with a week of its doses (48u a day), its set of two days ago and a battery of yesterday. */
    private fun state(
        status: PumpStatus,
        modes: List<PumpMode> = emptyList(),
        source: PumpSourceInfo = SOURCE,
    ) = PumpState(
        source = source,
        status = status,
        slots = (1..2016L).map { AutoSlot(NOW - it * 300, basal = 48.0 / 288, count = 1) },
        modes = modes,
        parts =
            listOf(
                PumpPart(PartKind.Site, SiteLook.Set, "minimed-extended", 7, NOW - 2 * DAY),
                PumpPart(PartKind.Battery, start = NOW - DAY - 7200),
            ),
        attached = listOf(source.id),
    )

    private fun ui(
        pump: PumpState,
        usesPump: Boolean = true,
        from: SourceNow? = null,
        names: Map<OverrideKind, String> = mapOf(OverrideKind.Less to "Gym"),
    ) = InsulinPumpUi(
        Instant.ofEpochSecond(NOW),
        pump,
        usesPump,
        from,
        GraphConfig(pump = PumpLook(modeNames = names)),
        params = PumpParams(zone = MADRID),
    )

    private fun mode(
        kind: ModeKind,
        name: String?,
    ) = PumpMode("m", kind, name, start = NOW - 1800, expectedEnd = NOW + 5400)

    /** No pump chosen. */
    val OFF = ui(PumpState.None, usesPump = false, names = emptyMap())

    /** A 780G doing its usual. */
    val PUMP = ui(state(status()))

    /** A pump chosen in Settings › Source that isn't on the card, and why. */
    private fun held(from: SourceNow) = ui(PumpState(withheld = from.pumpState.withheld), from = from)

    /** Every state the top of the page can say, by name. */
    val HEADS: Map<String, InsulinPumpUi> =
        mapOf(
            "auto" to PUMP,
            "mode" to ui(state(status(), listOf(mode(ModeKind.Less, "Temp Target"))), names = emptyMap()),
            "suspended" to
                ui(state(status(delivery = PumpDeliveryNow(DeliveryKind.Suspended, SuspendWhy.Person, until = NOW + 1800, t = NOW - 120)))),
            "stopped" to ui(state(status(delivery = PumpDeliveryNow(DeliveryKind.Suspended, SuspendWhy.Fault, t = NOW - 120)))),
            "limited" to ui(state(status(automation = Automation.Limited), listOf(mode(ModeKind.Limited, null).copy(expectedEnd = null)))),
            "manual" to ui(state(status(automation = Automation.Manual), listOf(mode(ModeKind.Manual, null).copy(expectedEnd = null)))),
            "arrives" to ui(state(status(automation = null), source = LOOP)),
            "old" to ui(state(status(ageS = 25 * 60))),
            "lost" to ui(state(status(ageS = 3 * DAY))),
            "waiting" to ui(PumpState(source = SOURCE)),
            "chosen" to ui(PumpState.None, from = SourceScenes.AAPS.copy(pumpState = PumpState.None)),
            "unread" to ui(PumpState.None, from = SourceScenes.TANDEM),
            "not-listed" to ui(PumpState.None, from = SourceScenes.NOT_LISTED),
            "held" to held(SourceScenes.ANA_YOUR_OMNIPOD).copy(whose = "Ana"),
            "held-account" to held(SourceScenes.MEDTRUM_ASKS),
            "held-else" to held(SourceScenes.MEDTRUM_ELSE),
            "held-own" to held(SourceScenes.M780G_LIBRE3),
            "theirs" to
                ui(state(status(), source = SOURCE.copy(id = "sukrara", rank = PumpRank.Sukrara))).copy(whose = "Ana", readOnly = true),
            "none" to OFF,
        )

    val OMNIPOD_PUMP =
        ui(
            state(status().copy(insulin = null, battery = null), source = OMNIPOD)
                .copy(parts = listOf(PumpPart(PartKind.Site, SiteLook.Pod, "omnipod-5", 3, NOW - DAY))),
            names = emptyMap(),
        )
    val AAPS_PUMP = ui(state(status(), source = AAPS), names = emptyMap())
    val LOOP_PUMP = HEADS.getValue("arrives").let { it.copy(config = GraphConfig()) }
}
