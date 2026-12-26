// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.NotMonitoringReason
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.flow.FlowClinic
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.pump.AapsSystem
import app.mauri.sukrara.core.model.pump.PumpGlucose
import app.mauri.sukrara.core.model.pump.PumpPerson
import app.mauri.sukrara.core.model.pump.PumpRings
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.designsystem.source.WhosePumpState
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsState
import app.mauri.sukrara.feature.settings.source.SourceNow
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.integrations.medtrum.EasyViewView
import app.mauri.sukrara.integrations.omnipod.Omnipod5Pump
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** What the MiniMed source's two ways say, as Settings › Source draws them; null = not read. */
data class MiniMedWays(
    val notification: MiniMedChannelState? = null,
    val careLink: OnlineHealth? = null,
)

/**
 * The pump used (schema `source.pump`), joined with what the hubs say: which one is in use ([system]), whose it is
 * ([whose]: [PumpPerson], the one rule), and the sensor and the pump as Settings › Source shows them ([now]). Nothing here
 * decides what is on the card: the pump hub does.
 */
class AppPump(
    private val settings: SettingsRepository,
    spec: Flow<SourceSpec?>,
    /** Whose glucose shows, as the pump hub is told. */
    private val glucose: Flow<PumpGlucose?>,
    hub: Flow<GlucoseState>,
    pump: Flow<PumpState>,
    easyView: () -> Flow<EasyViewView>,
    /** Omnipod 5's notifications can't be read (the access, or a version it can't read). */
    omnipodBlocked: () -> Flow<Boolean>,
    miniMed: () -> Flow<MiniMedWays>,
    sensor: () -> Flow<SensorSettingsState>,
    clinic: () -> Flow<FlowClinic>,
    /** What the followed phone says of its source. */
    other: () -> Flow<WearerSource?>,
    /** Another pump was chosen (its id, "" = none): what was said of the one before goes too (Alert sources, SPEC §2). */
    private val changed: suspend (String) -> Unit = {},
) {
    /** The stored answer ([PumpSystem.id], [PumpSystem.NONE], "" = not answered). */
    val chosen: Flow<String> = settings.flow(GraphSettings.Pump.System).distinctUntilChanged()

    val system: Flow<PumpSystem?> =
        combine(chosen, spec, pump.map { it.source?.id }.distinctUntilChanged()) { c, s, read -> PumpSystem.inUse(c, s?.kind, read) }
            .distinctUntilChanged()

    /**
     * The pump in use that gets your own glucose too ([PumpRings.hears]; [PumpSystem.id], "" = none, or someone else's glucose
     * shows): what *Where should your alarms ring?* is answered about.
     */
    val alarms: Flow<String> =
        combine(system, spec) { s, g ->
            PumpRings
                .hears(s, g?.kind)
                ?.id
                ?.takeIf { g?.owner == true }
                .orEmpty()
        }.distinctUntilChanged()

    /** Omnipod 5's notifications are read: it is chosen, and no pump that brings the glucose is in use still. */
    val omnipod5: Flow<Boolean> = combine(chosen, spec, ::omnipod).distinctUntilChanged()

    private fun omnipod(
        chosen: String,
        spec: SourceSpec?,
    ) = chosen == PumpSystem.Omnipod5.id && spec?.kind != SourceKind.MiniMed

    /** AAPS's broadcast feeds the hub: chosen, or nothing chosen yet (a pump that speaks first answers the question). */
    val aaps: Flow<Boolean> = chosen.map { it.isEmpty() || it == PumpSystem.Aaps.id }.distinctUntilChanged()

    /** A Medtrum account feeds the hub, as [aaps]. */
    val medtrum: Flow<Boolean> = chosen.map { it.isEmpty() || it == PumpSystem.Medtrum.id }.distinctUntilChanged()

    val whose: Flow<WhosePumpState?> by lazy {
        combine(
            combine(system, chosen, ::Pair),
            glucose,
            easyView(),
            hub.map { it.name }.distinctUntilChanged(),
        ) { (used, answer), g, account, name ->
            val person = g?.person ?: return@combine null
            // signed in to EasyView and no pump chosen yet (an update): its question comes all the same
            val s = used ?: PumpSystem.Medtrum.takeIf { answer.isEmpty() && account.pump != null }
            val (id, follows) =
                when (s) {
                    PumpSystem.Medtrum -> (account.pump ?: return@combine null) to account.name
                    PumpSystem.Omnipod5 -> Omnipod5Pump.ID to null
                    PumpSystem.Aaps -> AapsSystem.ID to null
                    else -> return@combine null
                }
            WhosePumpState(
                id,
                s,
                person,
                name?.takeIf { person == Person.Theirs },
                follows,
                PumpPerson.said(id, g),
                PumpPerson.asks(id, g),
            )
        }.distinctUntilChanged()
    }

    val now: Flow<SourceNow> by lazy {
        combine(
            combine(spec, hub, ::Pair),
            combine(system, pump, whose, omnipodBlocked()) { s, p, w, blocked -> PumpNow(s, p, w, blocked) },
            miniMed(),
            sensor(),
            combine(clinic(), other(), ::Pair),
        ) { (s, g), p, ways, worn, (places, followed) ->
            val reads = s?.kind == SourceKind.Sensor
            val last = g.lastOfSource
            SourceNow(
                spec = s,
                name = g.name,
                latest = last?.t,
                status = g.source,
                sensorSource = last?.source.takeIf { reads },
                sensorName = worn.worn.name.takeIf { reads },
                sensorLook = worn.worn.look.takeIf { reads },
                pump = p.system,
                pumpState = p.state,
                whose = p.whose,
                pumpBlocked = p.system == PumpSystem.Omnipod5 && p.blocked,
                miniMed = ways.notification,
                careLink = ways.careLink,
                clinic = places,
                other = followed,
                signedOut = s?.online == true && g.notMonitoring == NotMonitoringReason.NoSensorYet,
            )
        }.distinctUntilChanged()
    }

    private data class PumpNow(
        val system: PumpSystem?,
        val state: PumpState,
        val whose: WhosePumpState?,
        val blocked: Boolean,
    )

    /** The pump just taken off with *No pump*, until its *Undo* goes (process memory). */
    val removed = MutableStateFlow<PumpSystem?>(null)

    /** *Choose pump* (null = *No pump*). */
    suspend fun choose(pump: PumpSystem?) {
        val was = PumpSystem.of(chosen.first())
        GraphSettings.choosePump(settings, pump)
        removed.value = was.takeIf { pump == null }
        if (pump == null || pump != was) changed(pump?.id.orEmpty())
    }

    /** *Undo* on *Omnipod 5 stops showing*. */
    suspend fun undo() {
        val was = removed.value ?: return
        removed.value = null
        GraphSettings.choosePump(settings, was)
    }
}
