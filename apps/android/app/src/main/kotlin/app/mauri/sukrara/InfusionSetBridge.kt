// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.data.settings.SetReminderSettings
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.feature.settings.sets.InfusionSetPort
import app.mauri.sukrara.feature.treatments.SetCare
import app.mauri.sukrara.feature.treatments.newestSet
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant

/** Settings › Infusion set's reads and writes: the pump hub, the last month's entries, her sets and [SetCare]. */
class InfusionSetBridge(
    override val clock: Clock,
    override val pump: Flow<PumpState>,
    treatments: TreatmentsRepository,
    config: Flow<GraphConfig>,
    private val sets: SetCare,
    private val settings: SettingsRepository,
    /** This phone's person wears the set (it doesn't follow someone else's glucose). */
    override val wearer: Flow<Boolean>,
    /** Whether this phone may add entries now. */
    override val canLog: Flow<Boolean>,
    override val pendingRefill: Flow<Long?>,
    private val answer: suspend (Boolean, Long) -> Unit,
    override val reminded: Flow<Long> = flowOf(0L),
    override val sensorEnd: Flow<Instant?> = flowOf(null),
    override val sameDayClosed: Flow<Long> = flowOf(0L),
    private val closeDay: suspend (Long) -> Unit = {},
) : InfusionSetPort {
    override val autoSet = settings.flow(MySetsSetting.AutoSet)

    override suspend fun setAutoSet(on: Boolean) = settings.set(MySetsSetting.AutoSet, on)

    override val treatments: Flow<List<Treatment>> = treatments.since(clock.now().minusSeconds(SetCare.RECENT_S))

    override val params: Flow<PumpParams> = config.map { it.pumpParams() }

    override val choice: Flow<SetChoice?> = sets.choice

    // a follower can't say whether they use a pump: a linked one does, or a set change of theirs
    override val hasPump: Flow<Boolean> =
        combine(GraphSettings.usesPump(settings), pump, wearer, choice) { user, p, mine, c ->
            p.source != null || if (mine) user else c != null
        }.distinctUntilChanged()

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

    override suspend fun put(set: MySet) {
        val had =
            MySetsSetting
                .flow(settings)
                .first()
                .sets
                .any { it.id == set.id }
        // the set she wears comes (back) onto the list with the days it was logged with: its due day stays
        val logged =
            treatments
                .first()
                .newestSet(clock.now())
                ?.site
                ?.takeIf { it.type == set.id }
                ?.days
        val put = if (had || logged == null) set else set.copy(days = logged)
        MySetsSetting.update(settings) { list -> if (had) list.map { if (it.id == put.id) put else it } else list + put }
        if (had) sets.lasts(put.id, put.days)
    }

    private val mutableRemoved = MutableStateFlow<List<MySet>?>(null)

    override val removed: StateFlow<List<MySet>?> = mutableRemoved.asStateFlow()

    override suspend fun remove(id: String) {
        sets.leaves(id)
        MySetsSetting.update(settings) { list ->
            mutableRemoved.value = list
            list.filter { it.id != id }
        }
    }

    override suspend fun undoRemove() {
        val before = mutableRemoved.value ?: return
        MySetsSetting.update(settings) { list -> before + list.filter { s -> before.none { it.id == s.id } } }
        mutableRemoved.value = null
    }

    override fun removedGone() {
        mutableRemoved.value = null
    }

    override val reminders: Flow<SetReminderConfig> = SetReminderSettings.flow(settings)

    override suspend fun setReminders(config: SetReminderConfig) = SetReminderSettings.set(settings, config)

    override suspend fun answerRefill(setToo: Boolean, refill: Long) = answer(setToo, refill)

    override suspend fun closeSameDay(day: Long) = closeDay(day)
}
