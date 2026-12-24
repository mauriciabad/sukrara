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
import app.mauri.sukrara.core.model.flow.FlowClinic
import app.mauri.sukrara.core.model.flow.FlowLink
import app.mauri.sukrara.core.model.flow.FlowNow
import app.mauri.sukrara.core.model.flow.FlowPump
import app.mauri.sukrara.core.model.flow.FlowSensor
import app.mauri.sukrara.core.model.flow.FlowSource
import app.mauri.sukrara.core.model.flow.FlowState
import app.mauri.sukrara.core.model.flow.FlowWhose
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.pump.PumpLink
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.source.WhosePumpState
import java.time.Instant

/** Why a chosen pump isn't on the card; it must never look in use. */
enum class PumpHeld {
    /** An account that can't say whose pump it is, or another person is shown now: nobody has said it. */
    NotSaid,

    /** Somebody said it is someone else's. */
    SomeoneElses,

    /** This phone's own, and the glucose is someone else's. */
    GlucoseElse,

    /** It brings its own glucose, and the glucose comes from elsewhere: Sukrara reads it only as the glucose's source. */
    OwnGlucose,
}

/**
 * What Settings › Source knows of the glucose and the pump now: the hubs' own answers, never what was only chosen. [pump]:
 * the one in use; [pumpState]: the pump hub's; [whose]: the one that can't say whose it is. [sensorSource] / [sensorLook] /
 * [sensorName]: the sensor this phone reads. [miniMed], [careLink]: the MiniMed source's two ways, null = not read.
 * [pumpBlocked]: its app's notifications can't be read (the access).
 */
data class SourceNow(
    val spec: SourceSpec?,
    val name: String? = null,
    val latest: Instant? = null,
    val status: SourceStatus = SourceStatus.NotStarted,
    val sensorSource: SourceId? = null,
    val sensorName: String? = null,
    val sensorLook: SensorLook? = null,
    val pump: PumpSystem? = null,
    val pumpState: PumpState = PumpState.None,
    val whose: WhosePumpState? = null,
    val pumpBlocked: Boolean = false,
    val miniMed: MiniMedChannelState? = null,
    val careLink: OnlineHealth? = null,
    val clinic: FlowClinic = FlowClinic(),
    /** What the followed phone last said of its own source; null = nothing, or no Sukrara is followed. */
    val other: WearerSource? = null,
    /** A number the source shows now and can't date (the Dexcom app's notification), null = none. */
    val shows: UndatedNumber? = null,
    /** An online source with nobody signed in, or no site connected: nothing is read, whatever the history keeps of it. */
    val signedOut: Boolean = false,
) {
    private val kind get() = spec?.kind

    /** The pump comes with the glucose: one service brings both, so one row. */
    val together: Boolean get() = pump != null && pump.source != null && pump.source == kind

    /** LibreView takes a Libre of this person's read here or by Juggluco, nothing else. */
    val libreView: Boolean
        get() = spec?.person == Person.Yours && (sensorSource == SourceId.Libre3 || kind == SourceKind.PhoneApp)

    /** The hub reads this pump's own source. */
    private val reads: Boolean get() = pump != null && pumpState.source?.let { PumpSystem.ofPump(it.id) } == pump

    /** When the pump last spoke (epoch s), null = nothing of it is on the card. */
    val pumpAt: Long? get() = pumpState.status?.t?.takeIf { reads }

    fun pumpLink(nowS: Long): PumpLink? = pumpState.link(nowS).takeIf { reads }

    /** Why the pump isn't on the card; null = it is, or only its data is missing. */
    val held: PumpHeld?
        get() =
            when {
                pump == null || spec == null -> null
                pump.apart(kind) -> PumpHeld.OwnGlucose
                pump.unread || pump.source != null -> null
                whose == null -> PumpHeld.NotSaid.takeIf { pump == PumpSystem.Medtrum }
                whose.shows && whose.id !in pumpState.withheld -> null
                whose.asks || (whose.said == null && !whose.device) -> PumpHeld.NotSaid
                whose.said == false -> PumpHeld.SomeoneElses
                else -> PumpHeld.GlucoseElse
            }

    /** Glucose that stopped: the source says so, or its newest reading is old. */
    val glucoseNow: FlowNow
        get() =
            when {
                signedOut -> FlowNow.Broken

                // (a first number nobody can date came all the same)
                latest == null && shows == null -> FlowNow.Waiting

                // a number that repeats, or only late: the app shows it and nothing is known to be broken
                kind == SourceKind.DexcomApp &&
                    (status as? SourceStatus.Interrupted)?.problem.let {
                        it == null || it == SourceProblem.DexcomSame || it == SourceProblem.DexcomOld || it == SourceProblem.DexcomUnsure
                    }
                -> FlowNow.Works

                status is SourceStatus.Interrupted -> FlowNow.Broken

                else -> FlowNow.Works
            }

    /**
     * What stopped an online source, null = it reads, or only nothing new came (the row's age says that): its row says the reason,
     * as home does. MiniMed's two ways say theirs on their own page.
     */
    val trouble: OnlineHealth?
        get() =
            (status as? SourceStatus.Interrupted)
                ?.problem
                ?.takeIf { !signedOut && spec?.online == true && kind != SourceKind.MiniMed }
                ?.let { p -> OnlineHealth.entries.firstOrNull { it.problem == p } }
                ?.takeIf { it != OnlineHealth.NoNewReadings }

    private fun pumpNow(nowS: Long): FlowNow =
        when {
            pumpBlocked -> FlowNow.Broken
            pumpAt == null -> FlowNow.Waiting
            pumpLink(nowS) == PumpLink.Fresh -> FlowNow.Works
            else -> FlowNow.Broken
        }

    /** The map's state at [nowS] (epoch s). */
    fun flow(nowS: Long): FlowState {
        val links = HashMap<FlowLink, FlowNow>()

        fun link(
            l: FlowLink,
            now: FlowNow,
        ) {
            if (now != FlowNow.Works) links[l] = now
        }
        when (kind) {
            SourceKind.Sensor -> {
                link(FlowLink.Sensor, glucoseNow)
            }

            SourceKind.PhoneApp -> {
                link(FlowLink.Juggluco, glucoseNow)
            }

            SourceKind.Nightscout, SourceKind.LibreLinkUp, SourceKind.DexcomShare -> {
                link(FlowLink.Account, glucoseNow)
            }

            SourceKind.DexcomApp -> {
                link(FlowLink.DexcomApp, glucoseNow)
            }

            SourceKind.Sukrara -> {
                link(FlowLink.Other, glucoseNow)
                // a number their Dexcom app repeats or can't date isn't a fault: the words say what is known
                if (other?.fine == false && other.st !in WearerSource.STILL_SHOWN) link(FlowLink.OtherSource, FlowNow.Broken)
            }

            SourceKind.MiniMed -> {
                if (miniMed == MiniMedChannelState.PumpOutOfRange && glucoseNow != FlowNow.Works) link(FlowLink.Pump, FlowNow.Broken)
                link(FlowLink.PumpApp, miniMedNow())
                link(FlowLink.CareLink, careLinkNow())
            }

            null -> {
                Unit
            }
        }
        if (pump != null && !together && !pump.unread && held == null) link(FlowLink.PumpApp, pumpNow(nowS))
        return FlowState(
            whose = if (spec?.person == Person.Theirs) FlowWhose.Theirs else FlowWhose.Yours,
            name = name?.takeIf { it.isNotBlank() },
            source = kind?.let(FlowSource::of),
            sensor = sensorSource?.let(FlowSensor::of),
            pump = flowPump(),
            pumpHeld = held != null,
            pumpSaid = whose?.said == true,
            links = links,
            notification = miniMed != null,
            careLink = careLink != null,
            otherSource = other?.kind?.takeIf { kind == SourceKind.Sukrara }?.let(FlowSource::of),
            clinic = clinic,
        )
    }

    /** A pump that only comes with the glucose is drawn once it speaks, or was chosen; a site without one draws none. */
    private fun flowPump(): FlowPump? =
        when (pump) {
            null -> null
            PumpSystem.MiniMed -> FlowPump.MiniMed
            PumpSystem.Nightscout -> FlowPump.Nightscout.takeIf { reads || held != null }
            PumpSystem.Sukrara -> FlowPump.Sukrara
            PumpSystem.Omnipod5 -> FlowPump.Omnipod5
            PumpSystem.Aaps -> FlowPump.Aaps
            PumpSystem.Medtrum -> FlowPump.Medtrum
            PumpSystem.Tandem, PumpSystem.TandemMobi -> FlowPump.Tandem
            PumpSystem.Other -> FlowPump.Other
        }

    private fun miniMedNow(): FlowNow =
        when (miniMed) {
            null, MiniMedChannelState.Live, MiniMedChannelState.NoReading, MiniMedChannelState.WarmingUp,
            MiniMedChannelState.PumpOutOfRange,
            -> FlowNow.Works

            MiniMedChannelState.AccessNeeded, MiniMedChannelState.AppMissing, MiniMedChannelState.AppChanged,
            MiniMedChannelState.NotPosting, MiniMedChannelState.NotRecognised,
            -> FlowNow.Broken
        }

    private fun careLinkNow(): FlowNow =
        when (careLink) {
            null, OnlineHealth.Live, OnlineHealth.Late, OnlineHealth.WarmingUp -> FlowNow.Works
            OnlineHealth.Connecting -> FlowNow.Waiting
            else -> FlowNow.Broken
        }
}
