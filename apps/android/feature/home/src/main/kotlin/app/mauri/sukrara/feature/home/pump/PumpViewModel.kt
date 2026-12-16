// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.pump

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant

/** What the Pump page reads and writes (`:app` builds it over the pump hub, the treatments area and the settings). */
interface PumpDeps {
    val clock: Clock

    /** THE pump hub's state. */
    val pump: Flow<PumpState>

    /** The entries of the last month (the set's changes, her boluses for insulin's time left). */
    val treatments: Flow<List<Treatment>>

    /** The pump logic's settings (Settings › Pump, the day's start, her set settings). */
    val params: Flow<PumpParams>

    /** What a set change records now; null = this phone may not log one. */
    val choice: Flow<SetChoice?>

    /** *Log change*, now or at [at], with a set of [type]; null = nothing logged. */
    suspend fun changed(
        at: Instant?,
        type: String?,
    ): Treatment?

    /** Whether this phone may correct or delete [entry]. */
    suspend fun mayChange(entry: Treatment): Boolean

    /** *Edit set change*: [entry] at [at] with a set of [type]; null = not saved. */
    suspend fun edit(
        entry: Treatment,
        at: Instant,
        type: String?,
    ): Treatment?

    /** *Delete*, or *Undo* on a change just logged. */
    suspend fun undo(entry: Treatment): Boolean

    /** *Undo* after an edit or a deletion: [entry] as it was. */
    suspend fun restore(entry: Treatment): Boolean

    /** Writes her set settings (Sets I use, her own length, *A new set is*, the default). */
    suspend fun setConfig(config: SetConfig)

    /** The set's reminders; null = this phone doesn't remind (a follower's: the wearer's phone does). */
    val reminders: Flow<SetReminderConfig?>

    suspend fun setReminders(config: SetReminderConfig)

    /** When a reminder of the set last showed (epoch s; 0 = none): the daily one has had that day. */
    val reminded: Flow<Long>

    /** The refill the reservoir prompt asks about and she hasn't answered (epoch s), or null. */
    val pendingRefill: Flow<Long?>

    /** The reservoir prompt's answer: *Yes, now* ([setToo]) or *No, only insulin*. */
    suspend fun answerRefill(setToo: Boolean)

    /** When her sensor ends (her own glucose's; null = not known, or not hers): the set-and-sensor hint (docs/54 L3). */
    val sensorEnd: Flow<Instant?>

    /** The day (epoch day) whose hint she closed (0 = none). */
    val sameDayClosed: Flow<Long>

    suspend fun closeSameDay(day: Long)

    /** How far the pump's clock is behind this phone's (s; negative: ahead) while they don't match, else null. */
    val clockOff: Flow<Long?>
}

/** What just happened to a set change on this page, with its way back (*Undo*). */
sealed interface SetDone {
    data class Logged(val entry: Treatment) : SetDone

    data class Edited(val entry: Treatment, val before: Treatment) : SetDone

    data class Deleted(val before: Treatment) : SetDone

    /** Nothing was stored (the phone refused, or it may not change it). */
    data object Failed : SetDone
}

/** What the Pump page shows now. */
data class PumpPageState(
    val now: Instant = Instant.EPOCH,
    val pump: PumpState = PumpState(),
    val treatments: List<Treatment> = emptyList(),
    val params: PumpParams = PumpParams(),
    val choice: SetChoice? = null,
    val reminders: SetReminderConfig? = null,
    val reminded: Long = 0,
    val pendingRefill: Long? = null,
    val sensorEnd: Instant? = null,
    val sameDayClosed: Long = 0,
    val clockOff: Long? = null,
    /** The newest set change of the log if this phone may correct it (the *Last change* row opens it), else null. */
    val editable: Treatment? = null,
)

/** The newest set change in the log at [now]. */
internal fun List<Treatment>.newestSet(now: Instant): Treatment? =
    filter { it.kind == TreatmentKind.SiteChange && !it.deleted && !it.at.isAfter(now) }.maxByOrNull { it.at }

/**
 * The Pump page (docs/50 "Badges and parts"): the parts with their times, the source, what active insulin counts,
 * the set change's sheet (*Log set change*, *Edit set change*) and what it just did, with *Undo* ([done]).
 */
class PumpViewModel(
    private val deps: PumpDeps,
) : ViewModel() {
    private val ticks =
        flow {
            while (true) {
                val now = deps.clock.now()
                emit(now)
                // on each minute too: the minute that just began can be picked at once, not "in the future"
                delay(minOf(TICK_MS, MINUTE_MS - now.toEpochMilli().mod(MINUTE_MS)))
            }
        }

    private val editable =
        deps.treatments
            .map { all -> all.newestSet(deps.clock.now()) }
            .distinctUntilChanged()
            .map { newest -> newest?.takeIf { deps.mayChange(it) } }

    val state: StateFlow<PumpPageState> =
        combine(
            combine(ticks, deps.pump, deps.treatments, deps.params, deps.choice) { _, pump, tr, params, choice ->
                // the clock at each change, not the last tick's: a change logged a second ago already counts
                PumpPageState(deps.clock.now(), pump, tr, params, choice)
            },
            combine(deps.reminders, deps.reminded, ::Pair),
            deps.pendingRefill,
            deps.sensorEnd,
            combine(deps.sameDayClosed, deps.clockOff, editable, ::Triple),
        ) { s, (r, reminded), refill, end, (closed, clock, editable) ->
            s.copy(
                reminders = r,
                reminded = reminded,
                pendingRefill = refill,
                sensorEnd = end,
                sameDayClosed = closed,
                clockOff = clock,
                editable = editable,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PumpPageState(deps.clock.now()))

    private val mutableDone = MutableStateFlow<SetDone?>(null)

    /** What was just done to a set change here; null after *Undo*, once it ran out, or before any. */
    val done: StateFlow<SetDone?> = mutableDone.asStateFlow()

    /** The sheet's *Save*: a new change ([entry] null) or a corrected one, at [at] (null = now). */
    fun save(
        entry: Treatment?,
        at: Instant?,
        type: String?,
    ) {
        viewModelScope.launch {
            mutableDone.value =
                if (entry == null) {
                    deps.changed(at, type)?.let(SetDone::Logged)
                } else {
                    deps.edit(entry, at ?: deps.clock.now(), type)?.let { SetDone.Edited(it, entry) }
                } ?: SetDone.Failed
        }
    }

    fun delete(entry: Treatment) {
        viewModelScope.launch { mutableDone.value = if (deps.undo(entry)) SetDone.Deleted(entry) else SetDone.Failed }
    }

    fun undo() {
        val done = mutableDone.value ?: return
        viewModelScope.launch {
            val undone =
                when (done) {
                    is SetDone.Logged -> deps.undo(done.entry)
                    is SetDone.Edited -> deps.restore(done.before)
                    is SetDone.Deleted -> deps.restore(done.before)
                    SetDone.Failed -> true
                }
            mutableDone.value = if (undone) null else SetDone.Failed
        }
    }

    /** It ran out (the app's Undo time): what was done stays, *Undo* goes. */
    fun doneGone() {
        mutableDone.value = null
    }

    fun setConfig(config: SetConfig) {
        viewModelScope.launch { deps.setConfig(config) }
    }

    fun setReminders(config: SetReminderConfig) {
        viewModelScope.launch { deps.setReminders(config) }
    }

    fun answerRefill(setToo: Boolean) {
        viewModelScope.launch { deps.answerRefill(setToo) }
    }

    fun closeSameDay(day: Long) {
        viewModelScope.launch { deps.closeSameDay(day) }
    }

    companion object {
        /** The page's times ("2 min ago", the set's days) move on their own. */
        const val TICK_MS = 30_000L
        private const val MINUTE_MS = 60_000L

        fun factory(deps: PumpDeps): ViewModelProvider.Factory = viewModelFactory { initializer { PumpViewModel(deps) } }
    }
}
