// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.data.settings.SetReminderSettings
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.feature.home.pump.PumpDeps
import app.mauri.sukrara.feature.treatments.SetCare
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant

/** The Pump page's reads and writes: the pump hub, the last month's entries, the card's pump settings, [SetCare]. */
class PumpPageDeps(
    override val clock: Clock,
    override val pump: Flow<PumpState>,
    treatments: TreatmentsRepository,
    config: Flow<GraphConfig>,
    private val sets: SetCare,
    private val settings: SettingsRepository,
    /** This phone reads its own glucose: only it reminds (the set's reminders are the wearer's). */
    wearer: Flow<Boolean>,
    override val pendingRefill: Flow<Long?>,
    private val answer: suspend (Boolean) -> Unit,
    override val reminded: Flow<Long> = flowOf(0L),
    override val sensorEnd: Flow<Instant?> = flowOf(null),
    override val sameDayClosed: Flow<Long> = flowOf(0L),
    private val closeDay: suspend (Long) -> Unit = {},
    override val clockOff: Flow<Long?> = flowOf(null),
    /** Whether this phone may add entries now. */
    canAdd: Flow<Boolean> = flowOf(true),
) : PumpDeps {
    override val treatments: Flow<List<Treatment>> = treatments.since(clock.now().minusSeconds(SetCare.RECENT_S))

    override val params: Flow<PumpParams> = config.map { it.pumpParams() }

    // a follower sees the wearer's set, and logs one only where it may
    override val choice: Flow<SetChoice?> = combine(sets.choice, canAdd) { c, can -> c.takeIf { can } }

    override suspend fun changed(
        at: Instant?,
        type: String?,
    ): Treatment? = sets.changed(at, type)

    override suspend fun mayChange(entry: Treatment): Boolean = sets.mayChange(entry)

    override suspend fun edit(
        entry: Treatment,
        at: Instant,
        type: String?,
    ): Treatment? = sets.edit(entry, at, type)

    override suspend fun undo(entry: Treatment): Boolean = sets.undo(entry)

    override suspend fun restore(entry: Treatment): Boolean = sets.restore(entry)

    override val reminders: Flow<SetReminderConfig?> =
        combine(wearer, SetReminderSettings.flow(settings)) { w, r -> r.takeIf { w } }

    override suspend fun setReminders(config: SetReminderConfig) = SetReminderSettings.set(settings, config)

    override suspend fun answerRefill(setToo: Boolean) = answer(setToo)

    override suspend fun closeSameDay(day: Long) = closeDay(day)

    override suspend fun setConfig(config: SetConfig) {
        settings.set(GraphSettings.Pump.Sets, config.chosen.joinToString(","))
        settings.set(GraphSettings.Pump.SetOwnDays, config.ownDays.toDouble())
        settings.set(GraphSettings.Pump.SetRule, config.rule.id)
        settings.set(GraphSettings.Pump.SetDefault, config.default)
    }
}
