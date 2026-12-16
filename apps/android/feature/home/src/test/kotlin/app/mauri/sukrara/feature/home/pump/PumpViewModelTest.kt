// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.pump

import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetConfig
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

/** What the Pump page does to a set change, and what *Undo* does after each (#315). */
@OptIn(ExperimentalCoroutinesApi::class)
class PumpViewModelTest {
    private val clock = FakeClock(Instant.parse("2026-12-16T18:00:00Z"))
    private val before =
        Treatment(
            "s1",
            TreatmentKind.SiteChange,
            0.0,
            Instant.parse("2026-12-14T19:14:00Z"),
            modifiedAt = Instant.parse("2026-12-14T19:14:00Z"),
            origin = TreatmentOrigin.Phone,
            site = SiteSet("extended", 7),
        )
    private val log = MutableStateFlow(listOf(before))
    private var allowed = true

    private val deps =
        object : PumpDeps {
            override val clock = this@PumpViewModelTest.clock
            override val pump = flowOf(PumpState())
            override val treatments: Flow<List<Treatment>> = log
            override val params = flowOf(PumpParams())
            override val choice = flowOf<SetChoice?>(SetChoice(listOf("set3", "extended"), "extended", 3))
            override val reminders = flowOf<SetReminderConfig?>(null)
            override val reminded = flowOf(0L)
            override val pendingRefill = flowOf<Long?>(null)
            override val sensorEnd = flowOf<Instant?>(null)
            override val sameDayClosed = flowOf(0L)
            override val clockOff = flowOf<Long?>(null)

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

            override suspend fun setConfig(config: SetConfig) = Unit

            override suspend fun setReminders(config: SetReminderConfig) = Unit

            override suspend fun answerRefill(setToo: Boolean) = Unit

            override suspend fun closeSameDay(day: Long) = Unit
        }

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun mainBack() = Dispatchers.resetMain()

    @Test fun aNewChangeIsNowAndUndoTakesItAway() =
        runTest {
            val vm = PumpViewModel(deps)
            vm.save(null, null, "set3")
            assertEquals(clock.now(), (vm.done.value as SetDone.Logged).entry.at)
            assertEquals(2, log.value.size)
            vm.undo()
            assertNull(vm.done.value)
            assertEquals(listOf(before), log.value)
        }

    @Test fun anEditToNowIsTheMomentOfTheTapAndUndoBringsBackWhatItWas() =
        runTest {
            val vm = PumpViewModel(deps)
            vm.save(before, null, "set3")
            assertEquals(clock.now(), log.value.single().at)
            vm.undo()
            assertEquals(listOf(before), log.value)
        }

    @Test fun undoAfterDeletingBringsItBack() =
        runTest {
            val vm = PumpViewModel(deps)
            vm.delete(before)
            assertEquals(SetDone.Deleted(before), vm.done.value)
            assertEquals(emptyList<Treatment>(), log.value)
            vm.undo()
            assertEquals(listOf(before), log.value)
        }

    @Test fun whatWasntStoredIsSaid() =
        runTest {
            allowed = false
            val vm = PumpViewModel(deps)
            vm.save(null, null, "set3")
            assertEquals(SetDone.Failed, vm.done.value)
            assertEquals(listOf(before), log.value)
        }

    @Test fun onlyTheNewestChangeThisPhoneMayCorrectIsEditable() =
        runTest {
            val older = before.copy(id = "s0", at = before.at.minusSeconds(86_400))
            val later = before.copy(id = "s9", at = clock.now().plusSeconds(60))
            log.value = listOf(older, before, later)
            assertEquals(before, PumpViewModel(deps).state.first { it.treatments.isNotEmpty() }.editable)
            allowed = false
            assertNull(PumpViewModel(deps).state.first { it.treatments.isNotEmpty() }.editable)
        }
}
