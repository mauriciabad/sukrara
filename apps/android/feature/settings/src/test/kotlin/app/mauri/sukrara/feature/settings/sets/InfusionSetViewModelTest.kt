// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.Instant

/** What the Infusion set page does to a set change, and what *Undo* does after each (#315). */
@OptIn(ExperimentalCoroutinesApi::class)
class InfusionSetViewModelTest {
    private val clock = FakeClock(Instant.parse("2026-12-16T18:00:00Z"))
    private val before =
        Treatment(
            "s1",
            TreatmentKind.SiteChange,
            0.0,
            Instant.parse("2026-12-14T19:14:00Z"),
            modifiedAt = Instant.parse("2026-12-14T19:14:00Z"),
            origin = TreatmentOrigin.Phone,
            site = SiteSet("minimed-extended", 7),
        )
    private val log = MutableStateFlow(listOf(before))
    private var allowed = true

    private val deps =
        object : InfusionSetPort {
            override val clock = this@InfusionSetViewModelTest.clock
            override val pump = flowOf(PumpState())
            override val treatments: Flow<List<Treatment>> = log
            override val params = flowOf(PumpParams())
            override val choice = flowOf<SetChoice?>(SetChoice(listOf(MySet("minimed-extended", 7)), "minimed-extended"))
            override val hasPump = flowOf(true)
            override val wearer = flowOf(true)
            override val canLog = flowOf(true)
            override val autoSet = MutableStateFlow(true)

            override suspend fun setAutoSet(on: Boolean) {
                autoSet.value = on
            }

            override val reminders = flowOf(SetReminderConfig())
            override val removed = MutableStateFlow<List<MySet>?>(null)
            override val reminded = flowOf(0L)
            override val pendingRefill = flowOf<Long?>(null)
            override val sensorEnd = flowOf<Instant?>(null)
            override val sameDayClosed = flowOf(0L)

            override suspend fun changed(at: Instant?, type: String?): Treatment? {
                if (!allowed) return null
                val t = before.copy(id = "s${log.value.size + 1}", at = at ?: clock.now(), site = SiteSet(type, 3))
                log.value += t
                return t
            }

            override suspend fun mayChange(entry: Treatment) = allowed

            override suspend fun edit(entry: Treatment, at: Instant, type: String?): Treatment? {
                if (!allowed) return null
                val t = entry.copy(at = at, site = SiteSet(type, 3))
                log.value = log.value.map { if (it.id == t.id) t else it }
                return t
            }

            override suspend fun undo(entry: Treatment): Boolean {
                log.value = log.value.filter { it.id != entry.id }
                return true
            }

            override suspend fun restore(entry: Treatment): Boolean {
                log.value = log.value.filter { it.id != entry.id } + entry
                return true
            }

            override suspend fun put(set: MySet) = Unit

            override suspend fun remove(id: String) = Unit

            override suspend fun undoRemove() = Unit

            override fun removedGone() = Unit

            override suspend fun setReminders(config: SetReminderConfig) = Unit

            override suspend fun answerRefill(setToo: Boolean, refill: Long) = Unit

            override suspend fun closeSameDay(day: Long) = Unit
        }

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun mainBack() = Dispatchers.resetMain()

    @Test fun aNewChangeIsNowAndUndoTakesItAway() =
        runTest {
            val vm = InfusionSetViewModel(deps)
            vm.save(null, null, "minimed-mio-advance")
            assertEquals(clock.now(), (vm.done.value as SetDone.Logged).entry.at)
            assertEquals(2, log.value.size)
            vm.undo()
            assertNull(vm.done.value)
            assertEquals(listOf(before), log.value)
        }

    @Test fun anEditToNowIsTheMomentOfTheTapAndUndoBringsBackWhatItWas() =
        runTest {
            val vm = InfusionSetViewModel(deps)
            vm.save(before, null, "minimed-mio-advance")
            assertEquals(clock.now(), log.value.single().at)
            vm.undo()
            assertEquals(listOf(before), log.value)
        }

    @Test fun undoAfterDeletingBringsItBack() =
        runTest {
            val vm = InfusionSetViewModel(deps)
            vm.delete(before)
            assertEquals(SetDone.Deleted(before), vm.done.value)
            assertEquals(emptyList<Treatment>(), log.value)
            vm.undo()
            assertEquals(listOf(before), log.value)
        }

    @Test fun whatWasntStoredIsSaid() =
        runTest {
            allowed = false
            val vm = InfusionSetViewModel(deps)
            vm.save(null, null, "minimed-mio-advance")
            assertEquals(SetDone.Failed, vm.done.value)
            assertEquals(listOf(before), log.value)
        }

    @Test fun onlyTheNewestChangeThisPhoneMayCorrectIsEditable() =
        runTest {
            val older = before.copy(id = "s0", at = before.at.minusSeconds(86_400))
            val later = before.copy(id = "s9", at = clock.now().plusSeconds(60))
            log.value = listOf(older, before, later)
            assertEquals(before, InfusionSetViewModel(deps).ui.first { it != null }?.editable)
            allowed = false
            assertNull(InfusionSetViewModel(deps).ui.first { it != null }?.editable)
        }
}
