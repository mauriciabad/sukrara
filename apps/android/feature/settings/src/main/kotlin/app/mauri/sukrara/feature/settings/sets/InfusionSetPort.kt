// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

/** What Settings › Infusion set reads and writes (`:app` builds it over the pump hub, the treatments and the settings). */
interface InfusionSetPort {
    val clock: Clock

    /** THE pump hub's state. */
    val pump: Flow<PumpState>

    /** The entries of the last month (the set's changes). */
    val treatments: Flow<List<Treatment>>

    /** Her sets and when a day starts. */
    val params: Flow<PumpParams>

    /** She uses a pump: she said so, or one is linked (a follower: theirs is). */
    val hasPump: Flow<Boolean>

    /** This phone's person wears the set; false = it follows someone, whose phone has the sets and reminds. */
    val wearer: Flow<Boolean>

    /** Whether this phone may log a change. */
    val canLog: Flow<Boolean>

    /** What a set change records now; null = no pump known. */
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

    /** Puts [set] on her list, or a changed one in its place; the change she wears it since follows its days. */
    suspend fun put(set: MySet)

    /** Takes the set [id] off her list; the changes logged with it stay. Says it in [removed]. */
    suspend fun remove(id: String)

    /** The list as it was before the last [remove], for its *Undo*; null = nothing to undo. */
    val removed: StateFlow<List<MySet>?>

    suspend fun undoRemove()

    /** *Undo*'s time ran out. */
    fun removedGone()

    val autoSet: Flow<Boolean>

    suspend fun setAutoSet(on: Boolean)

    /** The set's reminders. */
    val reminders: Flow<SetReminderConfig>

    suspend fun setReminders(config: SetReminderConfig)

    /** When a reminder of the set last showed (epoch s; 0 = none): the daily one has had that day. */
    val reminded: Flow<Long>

    /** The refill the reservoir prompt asks about and she hasn't answered (epoch s), or null. */
    val pendingRefill: Flow<Long?>

    /** The reservoir prompt's answer: *Yes, now* ([setToo]) or *No, only insulin*. */
    suspend fun answerRefill(setToo: Boolean, refill: Long)

    /** When her sensor ends (her own glucose's; null = not known, or not hers): the set-and-sensor hint (docs/54 L3). */
    val sensorEnd: Flow<Instant?>

    /** The day (epoch day) whose hint she closed (0 = none). */
    val sameDayClosed: Flow<Long>

    suspend fun closeSameDay(day: Long)
}
