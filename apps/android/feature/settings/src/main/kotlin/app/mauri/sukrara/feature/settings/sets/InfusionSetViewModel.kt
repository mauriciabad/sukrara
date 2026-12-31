// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.graph.PumpCard
import kotlinx.coroutines.delay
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

/** What just happened to a set change on this page, with its way back (*Undo*). */
sealed interface SetDone {
    data class Logged(val entry: Treatment) : SetDone

    data class Edited(val entry: Treatment, val before: Treatment) : SetDone

    data class Deleted(val before: Treatment) : SetDone

    /** Nothing was stored (the phone refused, or it may not change it). */
    data object Failed : SetDone
}

/** What Settings › Infusion set and its pages show now. */
data class InfusionSetUi(
    val now: Instant = Instant.EPOCH,
    val pump: PumpState = PumpState(),
    val treatments: List<Treatment> = emptyList(),
    val params: PumpParams = PumpParams(),
    val choice: SetChoice? = null,
    val hasPump: Boolean = true,
    val wearer: Boolean = true,
    val canLog: Boolean = true,
    val autoSet: Boolean = true,
    val reminders: SetReminderConfig = SetReminderConfig(),
    val reminded: Long = 0,
    val pendingRefill: Long? = null,
    val sensorEnd: Instant? = null,
    val sameDayClosed: Long = 0,
    /** The newest set change of the log if this phone may correct it (the *Last change* row opens it), else null. */
    val editable: Treatment? = null,
) {
    /** Her list (*My infusion sets*). */
    val mine: List<MySet> get() = params.sets.sets

    /** The pump's model id, when its source says it. */
    val model: String? get() = pump.status?.model ?: pump.source?.model

    /** The set she wears, as the card counts it; null = no change known. */
    val worn: PumpPart? get() = PumpCard.site(pump, now.epochSecond, params, PumpCard.siteEntries(treatments))
}

/** The newest set change in the log at [now]. */
internal fun List<Treatment>.newestSet(now: Instant): Treatment? =
    filter { it.kind == TreatmentKind.SiteChange && !it.deleted && !it.at.isAfter(now) }.maxByOrNull { it.at }

/** Settings › Infusion set (#315): the set she wears, its change's sheet and what it just did ([done]), her sets, the reminders. */
class InfusionSetViewModel(
    private val port: InfusionSetPort,
) : ViewModel() {
    private val ticks =
        flow {
            while (true) {
                val now = port.clock.now()
                emit(now)
                // on each minute too: the minute that just began can be picked at once, not "in the future"
                delay(minOf(TICK_MS, MINUTE_MS - now.toEpochMilli().mod(MINUTE_MS)))
            }
        }

    private val editable =
        port.treatments
            .map { all -> all.newestSet(port.clock.now()) }
            .distinctUntilChanged()
            .map { newest -> newest?.takeIf { port.mayChange(it) } }

    /** Null until everything is read: the page never shows *No infusion sets yet* on the way to her own. */
    val ui: StateFlow<InfusionSetUi?> =
        combine(
            combine(ticks, port.pump, port.treatments, port.params, port.choice) { _, pump, tr, params, choice ->
                // the clock at each change, not the last tick's: a change logged a second ago already counts
                InfusionSetUi(port.clock.now(), pump, tr, params, choice)
            },
            combine(port.hasPump, port.wearer, port.canLog, ::Triple),
            combine(port.reminders, port.reminded, port.pendingRefill, ::Triple),
            combine(port.sensorEnd, port.sameDayClosed, port.autoSet, ::Triple),
            editable,
        ) { s, (hasPump, wearer, canLog), (reminders, reminded, refill), (sensorEnd, closed, autoSet), editable ->
            s.copy(
                hasPump = hasPump,
                wearer = wearer,
                canLog = canLog,
                reminders = reminders,
                reminded = reminded,
                pendingRefill = refill,
                sensorEnd = sensorEnd,
                sameDayClosed = closed,
                autoSet = autoSet,
                editable = editable,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val mutableDone = MutableStateFlow<SetDone?>(null)

    /** What was just done to a set change here; null after *Undo*, once it ran out, or before any. */
    val done: StateFlow<SetDone?> = mutableDone.asStateFlow()

    /** The list before a set was taken off it ([InfusionSetPort.removed]). */
    val removed: StateFlow<List<MySet>?> = port.removed

    /** The sheet's *Save*: a new change ([entry] null) or a corrected one, at [at] (null = now). */
    fun save(
        entry: Treatment?,
        at: Instant?,
        type: String?,
    ) {
        viewModelScope.launch {
            mutableDone.value =
                if (entry == null) {
                    port.changed(at, type)?.let(SetDone::Logged)
                } else {
                    port.edit(entry, at ?: port.clock.now(), type)?.let { SetDone.Edited(it, entry) }
                } ?: SetDone.Failed
        }
    }

    fun delete(entry: Treatment) {
        viewModelScope.launch { mutableDone.value = if (port.undo(entry)) SetDone.Deleted(entry) else SetDone.Failed }
    }

    fun undo() {
        val done = mutableDone.value ?: return
        viewModelScope.launch {
            val undone =
                when (done) {
                    is SetDone.Logged -> port.undo(done.entry)
                    is SetDone.Edited -> port.restore(done.before)
                    is SetDone.Deleted -> port.restore(done.before)
                    SetDone.Failed -> true
                }
            mutableDone.value = if (undone) null else SetDone.Failed
        }
    }

    /** It ran out (the app's Undo time): what was done stays, *Undo* goes. */
    fun doneGone() {
        mutableDone.value = null
    }

    fun put(set: MySet) {
        viewModelScope.launch { port.put(set) }
    }

    fun remove(id: String) {
        viewModelScope.launch { port.remove(id) }
    }

    fun undoRemove() {
        viewModelScope.launch { port.undoRemove() }
    }

    fun removedGone() = port.removedGone()

    fun setAutoSet(on: Boolean) {
        viewModelScope.launch { port.setAutoSet(on) }
    }

    fun setReminders(config: SetReminderConfig) {
        viewModelScope.launch { port.setReminders(config) }
    }

    fun answerRefill(setToo: Boolean, refill: Long) {
        viewModelScope.launch { port.answerRefill(setToo, refill) }
    }

    fun closeSameDay(day: Long) {
        viewModelScope.launch { port.closeSameDay(day) }
    }

    companion object {
        /** The page's times ("Next: today, 20:00", the set's days) move on their own. */
        const val TICK_MS = 30_000L
        private const val MINUTE_MS = 60_000L
    }
}
