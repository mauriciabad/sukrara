// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.core.model.pump.SetReminderPlan
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.feature.settings.graph.PumpHere
import app.mauri.sukrara.feature.settings.sets.InfusionSetPort
import app.mauri.sukrara.feature.settings.source.PumpHeld
import app.mauri.sukrara.feature.settings.source.SourceNow
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.PumpLook
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * What Settings › Insulin pump shows: the pump hub's state ([pump]) at [now], whether the person uses a pump ([usesPump]:
 * one is chosen in Settings › Source, or comes with the glucose) and what Source says of it ([from]), the card's settings ([config]), the entries of the last month and her sets ([treatments],
 * [params]: the set she wears, how long the insulin lasts) and the clock's reminder. [whose] = whose pump it is when this
 * phone shows someone else's: their name, blank when it isn't known; null = this phone's person's. [readOnly] = a follower
 * on *Their settings*.
 */
data class InsulinPumpUi(
    val now: Instant,
    val pump: PumpState = PumpState.None,
    val usesPump: Boolean = false,
    val from: SourceNow? = null,
    val config: GraphConfig = GraphConfig(),
    val treatments: List<Treatment> = emptyList(),
    val params: PumpParams = PumpParams(),
    val clockPrompt: Boolean = true,
    val clockApartMin: Double = 30.0,
    val whose: String? = null,
    val readOnly: Boolean = false,
    /** The set's reminders on this phone, and when one last showed (epoch s). */
    val reminders: SetReminderConfig? = null,
    val reminded: Long = 0,
) {
    val zone: ZoneId get() = params.zone

    val look: PumpLook get() = config.pump

    /** The pump as the card has it: its states, its parts and their time left. */
    val card: PumpCard? by lazy { PumpCard.forCard(pump, now.epochSecond, treatments, params) }

    /** The pump's model id, when its source says it. */
    val model: String? get() = pump.status?.model ?: pump.source?.model

    /** The pump chosen while the hub shows none; null = none, or one shows. */
    val chosen: PumpSystem? get() = from?.pump.takeIf { pump.source == null }

    /** Why the one chosen isn't on the card; null = it is, or only its data is missing. */
    val held: PumpHeld? get() = from?.held.takeIf { pump.source == null }

    /** What the pages that need a pump grey and say of it. */
    val here: PumpHere get() = PumpHere(usesPump, pump.source, from, now)

    /** The set she wears, as the card counts it; null = no change known. */
    val worn: PumpPart? get() = PumpCard.site(pump, now.epochSecond, params, PumpCard.siteEntries(treatments))

    /** When the set's next reminder comes (epoch s); null = none. */
    val nextReminder: Long?
        get() {
            val config = reminders?.takeIf { it.on } ?: return null
            val set = worn ?: return null
            val life = set.lifeDays ?: return null
            val nowS = now.epochSecond
            return SetReminderPlan.slots(set.start, life, config, params.dayStartMin, zone, nowS, reminded).firstOrNull { it > nowS }
        }
}

/** The Insulin pump page's state and what it changes. [port]: the entries and her sets; null = a build without them. */
class InsulinPumpViewModel(
    private val settings: SettingsRepository,
    pump: Flow<PumpState>,
    private val clock: Clock,
    port: InfusionSetPort?,
    source: Flow<SourceSpec?> = flowOf(null),
    sourceName: Flow<String?> = flowOf(null),
    readOnly: Flow<Boolean> = flowOf(false),
    /** Which pump, and what it says now (Settings › Source's own state). */
    sourceNow: Flow<SourceNow?> = flowOf(null),
) : ViewModel() {
    private val p = GraphSettings.Pump

    /** The data's age and a mode's end move on their own. */
    private val ticks =
        flow {
            while (true) {
                emit(Unit)
                delay(TICK_MS)
            }
        }

    val ui: StateFlow<InsulinPumpUi?> =
        combine(
            combine(ticks, pump, GraphSettings.config(settings)) { _, state, config -> state to config },
            combine(settings.flow(p.ClockPrompt), settings.flow(p.ClockApart), ::Pair),
            combine(port?.treatments ?: flowOf(emptyList()), port?.params ?: flowOf(PumpParams()), ::Pair),
            combine(source, sourceName) { s, name -> if (s?.person == Person.Theirs) name.orEmpty() else null },
            combine(
                readOnly,
                combine(GraphSettings.usesPump(settings), sourceNow, ::Pair),
                port?.reminders ?: flowOf(null),
                port?.reminded ?: flowOf(0L),
                port?.wearer ?: flowOf(false),
            ) { ro, (uses, now), config, last, wearer -> OnThisPhone(ro, uses, now, config.takeIf { wearer }, last) },
        ) { (state, config), (prompt, apart), (entries, params), whose, here ->
            InsulinPumpUi(
                clock.now(),
                state,
                here.usesPump || here.from?.pump != null,
                here.from,
                config,
                entries,
                params,
                prompt,
                apart,
                whose,
                here.readOnly,
                here.reminders,
                here.reminded,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun clockPrompt(on: Boolean) {
        viewModelScope.launch { settings.set(p.ClockPrompt, on) }
    }

    fun clockApart(min: Double) {
        viewModelScope.launch { settings.set(p.ClockApart, min) }
    }

    /** Her [name] for the modes of [kind]; blank = the pump's own. */
    fun modeName(
        kind: OverrideKind,
        name: String,
    ) {
        viewModelScope.launch {
            settings.update(p.ModeNames) { PumpLook.modeNamesText(PumpLook.modeNames(it) + (kind to name.trim())) }
        }
    }

    private class OnThisPhone(
        val readOnly: Boolean,
        val usesPump: Boolean,
        val from: SourceNow?,
        val reminders: SetReminderConfig?,
        val reminded: Long,
    )

    private companion object {
        const val TICK_MS = 30_000L
    }
}
