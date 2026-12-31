// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations

import app.mauri.sukrara.core.data.carelink.CareLinkBanner
import app.mauri.sukrara.core.data.carelink.CareLinkPump
import app.mauri.sukrara.core.data.carelink.CareLinkPumpMap
import app.mauri.sukrara.core.data.medtrum.EasyViewPumpMap
import app.mauri.sukrara.core.data.medtrum.EasyViewPumpMemory
import app.mauri.sukrara.core.data.settings.MySetsSetting
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.integrations.medtrum.EasyViewState
import app.mauri.sukrara.integrations.minimed.CareLinkRefill
import app.mauri.sukrara.integrations.minimed.CareLinkState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

class SetDetectionTest {
    private val clock = FakeClock()
    private val at = clock.now().epochSecond
    private val set = MySet("minimed-extended", 6)
    private val settings = InMemorySettingsRepository()
    private val mine = MutableStateFlow(true)
    private val account = MutableStateFlow<String?>("test")
    private val pump = MutableStateFlow(PumpState(source = CareLinkPumpMap.INFO))
    private val state = InMemoryStateStore(CareLinkState(held = "test/test"))
    private val easy = InMemoryStateStore(EasyViewState())
    private var calls = 0
    private var cameAt = 0L
    private val log = mutableListOf<Pair<Long, MySet>>()
    private val detector =
        SetDetection(clock, settings, mine, pump, account, state, easy, { cameAt }, {
            calls++
            reply()
        }) { _, filled, saved -> log += filled to saved }
    private var reply: suspend () -> Long? = { at + 60 }

    private suspend fun TestScope.start(vararg sets: MySet) {
        MySetsSetting.update(settings) { sets.toList() }
        detector.start(backgroundScope)
        read(10.0)
        read(200.0, 60)
    }

    private suspend fun TestScope.read(units: Double, after: Long = 0) {
        clock.advance(Duration.ofSeconds(after))
        val t = clock.now().epochSecond
        state.update { it.copy(refill = it.refill.observe(CareLinkPump(t, reservoir = units), t)) }
        runCurrent()
    }

    @Test fun onlyALoadOrARiseStartsACheck() {
        val no = CareLinkRefill()
        val paused = CareLinkPump(at, suspended = true, banners = listOf(CareLinkBanner("DELIVERY_SUSPEND")))
        assertEquals(0L, no.observe(paused, at).at)
        val load = paused.copy(banners = listOf(CareLinkBanner("LOAD_RESERVOIR")))
        assertEquals(at, no.observe(load, at).at)
        assertEquals(0L, no.observe(load, at - 1).at)
        assertEquals(0L, no.observe(load, at + 3600).at)
        assertEquals(0L, no.observe(CareLinkPump(at, reservoir = 200.0), at).at)
    }

    @Test fun dailyUploadCanConfirmYesterdayOnceAtTheActualTime() =
        runTest {
            reply = { null }
            start(set)
            read(199.0, 900)
            read(198.0, 300)
            assertEquals(1, calls)
            assertTrue(log.isEmpty())
            reply = { at + 120 }
            read(188.0, 25 * 3600)
            read(187.0, 300)
            assertEquals(2, calls)
            assertEquals(listOf(at + 120 to set), log)
            assertEquals(
                null,
                state.data
                    .first()
                    .refill.type,
            )
        }

    @Test fun aFillBeforeTheCurrentPersonIsIgnoredEvenIfTheRiseWasLater() =
        runTest {
            cameAt = at * 1000
            reply = { at - 60 }
            start(set)
            read(199.0, 900)
            assertEquals(1, calls)
            assertTrue(log.isEmpty())
        }

    @Test fun aSteelSetNeverRequestsAReport() =
        runTest {
            start(MySet("minimed-sure-t", 2))
            read(199.0, 900)
            assertEquals(0, calls)
        }

    @Test fun severalSetsNeverGuessEvenWhenOneLeavesLater() =
        runTest {
            start(set, MySet("minimed-quick-set", 3))
            MySetsSetting.update(settings) { listOf(set) }
            read(199.0, 900)
            assertEquals(0, calls)
        }

    @Test fun switchingOffAndBackOnDoesNotReplay() =
        runTest {
            start(set)
            settings.set(MySetsSetting.AutoSet, false)
            runCurrent()
            settings.set(MySetsSetting.AutoSet, true)
            read(198.0, 900)
            assertEquals(0, calls)
        }

    @Test fun switchingOffCancelsAnInFlightCheckEvenIfSwitchedOnAgain() =
        runTest {
            val wait = CompletableDeferred<Long?>()
            reply = { wait.await() }
            start(set)
            read(199.0, 900)
            assertEquals(1, calls)
            settings.set(MySetsSetting.AutoSet, false)
            runCurrent()
            settings.set(MySetsSetting.AutoSet, true)
            runCurrent()
            wait.complete(at)
            read(194.0, 6 * 3600)
            assertEquals(1, calls)
            assertTrue(log.isEmpty())
        }

    @Test fun aLateResponseIsDroppedAfterTheAccountChanges() =
        runTest {
            val wait = CompletableDeferred<Long?>()
            reply = { wait.await() }
            start(set)
            read(199.0, 900)
            assertEquals(1, calls)
            account.value = "another"
            wait.complete(at)
            runCurrent()
            assertTrue(log.isEmpty())
        }

    @Test fun aFollowerOrAnUnrelatedPumpNeverRequestsAReport() =
        runTest {
            mine.value = false
            start(set)
            read(198.0, 900)
            pump.value = PumpState(source = EasyViewPumpMap.INFO)
            mine.value = true
            read(230.0, 7200)
            read(229.0, 900)
            assertEquals(0, calls)
        }

    @Test fun onlyTheActiveEasyViewPumpsExplicitFreshActivationCounts() =
        runTest {
            fun activation(status: Int, left: Int, prior: EasyViewPumpMemory = EasyViewPumpMemory()): Long? {
                val ps =
                    buildJsonObject {
                        put("status", status)
                        put("remainingTime", left)
                        put("updateTime", at)
                    }
                return EasyViewPumpMap.activation(ps, EasyViewPumpMap.update(ps, prior).first, prior)
            }
            assertEquals(null, activation(6, 4320, EasyViewPumpMemory(patch = at)))
            assertEquals(null, activation(3, 4320))
            assertEquals(null, activation(32, 4320))
            assertEquals(null, activation(6, 2000))
            val patch = MySet("medtrum-nano", 3)
            val id = "medtrum:test"
            pump.value = PumpState(source = EasyViewPumpMap.INFO.copy(id = id))
            start(patch)
            easy.update { EasyViewState("medtrum:other", activated = at) }
            runCurrent()
            assertTrue(log.isEmpty())
            easy.update { EasyViewState(id, activated = activation(6, 4320)) }
            runCurrent()
            assertEquals(listOf(at to patch), log)
        }
}
