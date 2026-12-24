// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.source

import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorLook
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.source.WhosePumpState
import java.time.Instant

/** Made-up moments of Settings › Source, for its pictures and its tests. */
internal object SourceScenes {
    val NOW: Instant = Instant.parse("2026-12-16T12:00:00Z")
    private val S = NOW.epochSecond
    private val libreLinkUp = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)

    private fun ago(min: Long) = NOW.minusSeconds(min * 60)

    private fun info(id: String) =
        PumpSourceInfo(id, null, PumpAlgorithm.Unknown, PumpCaps(false, false, true, false, false, false), PumpRank.Online, 300, 60)

    private fun speaks(
        id: String,
        min: Long,
    ) = PumpState(source = info(id), status = PumpStatus(S - min * 60), attached = listOf(id))

    private fun sensor(
        source: SourceId,
        name: String,
        look: SensorLook,
        min: Long,
    ) = SourceNow(
        SourceSpec.YourSensor,
        latest = ago(min),
        status = SourceStatus.Live(ago(min)),
        sensorSource = source,
        sensorName = name,
        sensorLook = look,
    )

    val LIBRE3 = sensor(SourceId.Libre3, "FreeStyle Libre 3 / 3 Plus", SensorLook.Libre3, 1)
    val DEXCOM = sensor(SourceId.DexcomG7, "Dexcom G7 / ONE+", SensorLook.DexcomG7, 3)

    /** The Dexcom app's notification: a glucose that comes, its number repeating, and its access taken away. */
    val DEXCOM_APP =
        SourceNow(SourceSpec(Person.Yours, SourceKind.DexcomApp), latest = ago(3), status = SourceStatus.Live(ago(3)))
    val DEXCOM_APP_SAME =
        DEXCOM_APP.copy(latest = ago(24), status = SourceStatus.Interrupted(ago(24), SourceProblem.DexcomSame))
    val DEXCOM_APP_FIRST = DEXCOM_APP.copy(latest = null, status = SourceStatus.Connecting, shows = UndatedNumber(NOW, 39))
    val DEXCOM_APP_BLOCKED =
        DEXCOM_APP.copy(latest = ago(24), status = SourceStatus.Interrupted(ago(24), SourceProblem.DexcomAccess))
    val NONE = SourceNow(null)
    val M780G =
        SourceNow(
            SourceSpec(Person.Yours, SourceKind.MiniMed),
            latest = ago(2),
            status = SourceStatus.Live(ago(2)),
            pump = PumpSystem.MiniMed,
            pumpState = speaks("minimed", 2),
            miniMed = MiniMedChannelState.Live,
            careLink = OnlineHealth.Live,
        )
    val M780G_LOST =
        M780G.copy(
            latest = ago(14),
            status = SourceStatus.Interrupted(ago(14)),
            pumpState = speaks("minimed", 14),
            miniMed = MiniMedChannelState.PumpOutOfRange,
        )

    /** A 780G beside a Libre 3: read only with its own glucose for now. */
    val M780G_LIBRE3 = LIBRE3.copy(pump = PumpSystem.MiniMed)

    private fun omnipod(person: Person = Person.Yours) = WhosePumpState("omnipod5", PumpSystem.Omnipod5, person)

    val OMNIPOD = DEXCOM.copy(pump = PumpSystem.Omnipod5, pumpState = speaks("omnipod5", 1), whose = omnipod())
    val OMNIPOD_BLOCKED = OMNIPOD.copy(pumpState = PumpState.None, pumpBlocked = true)
    val OMNIPOD_LIBRE =
        OMNIPOD.copy(spec = libreLinkUp, latest = ago(4), sensorSource = null, sensorName = null, sensorLook = null)
    val AAPS =
        SourceNow(
            SourceSpec(Person.Yours, SourceKind.PhoneApp),
            latest = ago(1),
            status = SourceStatus.Live(ago(1)),
            pump = PumpSystem.Aaps,
            pumpState = speaks("aaps", 3),
            whose = WhosePumpState("aaps", PumpSystem.Aaps, Person.Yours),
        )
    val LOOP =
        SourceNow(
            SourceSpec(Person.Yours, SourceKind.Nightscout),
            latest = ago(4),
            status = SourceStatus.Live(ago(4)),
            pump = PumpSystem.Nightscout,
            pumpState = speaks("nightscout:0000000a", 4),
        )
    val TANDEM = DEXCOM.copy(pump = PumpSystem.Tandem)
    val NOT_LISTED = LIBRE3.copy(pump = PumpSystem.Other)

    private const val MT = "medtrum:0000000a"
    private val medtrum = WhosePumpState(MT, PumpSystem.Medtrum, Person.Yours, follows = "Lucía García", asks = true)
    val MEDTRUM_ASKS = LIBRE3.copy(pump = PumpSystem.Medtrum, pumpState = PumpState(withheld = listOf(MT)), whose = medtrum)
    val MEDTRUM_YOURS =
        LIBRE3.copy(pump = PumpSystem.Medtrum, pumpState = speaks(MT, 2), whose = medtrum.copy(said = true, asks = false))
    val MEDTRUM_ELSE =
        MEDTRUM_ASKS.copy(whose = medtrum.copy(said = false, asks = false))
    val ANA =
        SourceNow(
            SourceSpec.TheirSukrara,
            name = "Ana",
            latest = ago(1),
            status = SourceStatus.Live(ago(1)),
            pump = PumpSystem.Sukrara,
            pumpState = speaks("sukrara", 1),
            other = WearerSource("sensor", "live", at = ago(1)),
        )
    val ANA_LLU =
        SourceNow(
            SourceSpec(Person.Theirs, SourceKind.LibreLinkUp),
            name = "Ana",
            latest = ago(2),
            status = SourceStatus.Live(ago(2)),
        )

    /** Your own Omnipod 5 after *Whose glucose* became Ana's. */
    val ANA_YOUR_OMNIPOD =
        ANA_LLU.copy(
            pump = PumpSystem.Omnipod5,
            pumpState = PumpState(withheld = listOf("omnipod5")),
            whose = omnipod(Person.Theirs).copy(shownName = "Ana"),
        )

    /** Ana's Omnipod 5 runs on her parent's phone, said. */
    val ANA_HER_OMNIPOD =
        ANA_YOUR_OMNIPOD.copy(pumpState = speaks("omnipod5", 1), whose = ANA_YOUR_OMNIPOD.whose!!.copy(said = true))

    /** EasyView follows Lucía and Ana's glucose shows. */
    val ANA_MEDTRUM_ASKS =
        ANA_LLU.copy(
            pump = PumpSystem.Medtrum,
            pumpState = PumpState(withheld = listOf(MT)),
            whose = medtrum.copy(shown = Person.Theirs, shownName = "Ana"),
        )
}
