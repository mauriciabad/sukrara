// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.hub

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpGlucose
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpLink
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpStore
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.pump.WhosePump
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.FakePumpStore
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.core.testing.TestDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class PumpHubTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val clock = FakeClock()
    private val caps = PumpCaps(false, true, true, false, false, true)

    private class FakePump(
        override val info: PumpSourceInfo,
    ) : PumpSource {
        val emitted = MutableSharedFlow<PumpUpdate>()
        override val updates = emitted
    }

    private fun pump(
        id: String,
        rank: PumpRank,
    ) = FakePump(PumpSourceInfo(id, "minimed_780g", PumpAlgorithm.Pump, caps, rank, everyS = 300, delayS = 60))

    private fun now() = clock.now().epochSecond

    private fun status(iob: Double) =
        PumpUpdate(
            PumpStatus(
                now(),
                automation = PumpAutomation(Automation.Automatic, t = now()),
                iob = PumpIob(iob, IobCounts.Bolus, now()),
            ),
        )

    /** The hub's own mechanics: every pump here counts as the person's (whose pump it is has its own tests below). */
    private val anyones = setOf("minimed", "nightscout", "synthetic", "medtrum", "tidepool")

    private fun TestScope.hub(
        glucose: Flow<PumpGlucose?> = flowOf(null),
        madeUp: Set<String> = anyones,
    ): PumpHubImpl {
        val dispatchers = TestDispatchers(StandardTestDispatcher(testScheduler))
        return PumpHubImpl(
            CoroutineScope(backgroundScope.coroutineContext + dispatchers.dispatcher),
            dispatchers,
            clock,
            glucose,
            madeUp,
            log = { SentLog.line(it) },
        ).also { it.start() }
    }

    @Test
    fun oneSourceIsReadAndGoesWhenDetached() =
        runTest {
            val hub = hub()
            assertEquals(PumpState.None, hub.state.value)
            val mm = pump("minimed", PumpRank.PhoneApp)
            val job = backgroundScope.launch { hub.attach(mm) }
            runCurrent()
            // attached, nothing heard yet: the source is known, no status
            assertEquals(
                "minimed",
                hub.state.value.source
                    ?.id,
            )
            assertNull(hub.state.value.now(now()))
            mm.emitted.emit(status(1.4))
            runCurrent()
            assertEquals(
                1.4,
                hub.state.value.status
                    ?.iob
                    ?.units!!,
                1e-9,
            )
            assertEquals(PumpLink.Fresh, hub.state.value.link(now()))
            job.cancel()
            runCurrent()
            assertEquals(PumpState.None, hub.state.value)
        }

    @Test
    fun theHigherRankWinsAndAnOldOneHandsOverOnTheMinuteTick() =
        runTest {
            val hub = hub()
            val mm = pump("minimed", PumpRank.PhoneApp)
            val ns = pump("nightscout", PumpRank.Online)
            backgroundScope.launch { hub.attach(mm) }
            backgroundScope.launch { hub.attach(ns) }
            runCurrent()
            mm.emitted.emit(status(1.0))
            ns.emitted.emit(status(2.0))
            runCurrent()
            assertEquals(
                "minimed",
                hub.state.value.source
                    ?.id,
            )
            assertEquals(listOf("minimed", "nightscout"), hub.state.value.attached)
            // MiniMed Mobile goes quiet; Nightscout keeps uploading: within a minute of MiniMed turning old, Nightscout
            clock.advance(Duration.ofMinutes(5))
            ns.emitted.emit(status(2.5))
            runCurrent()
            assertEquals(
                "minimed",
                hub.state.value.source
                    ?.id,
            )
            clock.advance(Duration.ofMinutes(2))
            advanceTimeBy(PumpHubImpl.TICK_MS + 1)
            runCurrent()
            assertEquals(
                "nightscout",
                hub.state.value.source
                    ?.id,
            )
            assertEquals(
                2.5,
                hub.state.value.status
                    ?.iob
                    ?.units!!,
                1e-9,
            )
            // MiniMed back: it wins again at once
            mm.emitted.emit(status(1.1))
            runCurrent()
            assertEquals(
                "minimed",
                hub.state.value.source
                    ?.id,
            )
        }

    @Test
    fun attachingTheSameIdAgainReplacesTheFirst() =
        runTest {
            val hub = hub()
            val a = pump("synthetic", PumpRank.Pump)
            val b = pump("synthetic", PumpRank.Pump)
            val first = backgroundScope.launch { hub.attach(a) }
            runCurrent()
            a.emitted.emit(status(3.0))
            runCurrent()
            backgroundScope.launch { hub.attach(b) }
            runCurrent()
            assertEquals(true, first.isCancelled)
            // the new one starts empty, then reads its own
            assertNull(hub.state.value.status)
            b.emitted.emit(status(0.5))
            runCurrent()
            assertEquals(
                0.5,
                hub.state.value.status
                    ?.iob
                    ?.units!!,
                1e-9,
            )
            assertEquals(listOf("synthetic"), hub.state.value.attached)
        }

    @Test
    fun theSourcesCapabilitiesApply() =
        runTest {
            val hub = hub()
            // sendsMinus false: a negative active insulin shows 0
            val mm = pump("minimed", PumpRank.PhoneApp)
            backgroundScope.launch { hub.attach(mm) }
            runCurrent()
            mm.emitted.emit(status(-0.3))
            runCurrent()
            assertEquals(
                0.0,
                hub.state.value.status
                    ?.iob
                    ?.units!!,
                1e-9,
            )
        }

    private fun PumpHubImpl.iobNow() =
        state.value.status
            ?.iob
            ?.units

    @Test
    fun theStoresKeepEveryUpdateAndReplayAtStart() =
        runTest {
            val store = FakePumpStore()
            // the first run: updates before the history opens are stored when it does
            val first = hub()
            val mm = pump("minimed", PumpRank.PhoneApp)
            backgroundScope.launch { first.attach(mm) }
            runCurrent()
            mm.emitted.emit(status(1.4).copy(iob = listOf(IobPoint(now(), 1.4))))
            runCurrent()
            assertEquals(0, store.writes)
            first.open(store)
            runCurrent()
            assertEquals(1, store.writes)
            mm.emitted.emit(status(1.2))
            runCurrent()
            assertEquals(2, store.writes)
            assertEquals(listOf("minimed"), store.attached().map { it.id })

            // the next start: the hub has the day before the source speaks
            val next = hub()
            assertNull(next.state.value.source)
            next.open(store)
            runCurrent()
            assertEquals(
                "minimed",
                next.state.value.source
                    ?.id,
            )
            assertEquals(1.2, next.iobNow()!!, 1e-9)
            assertEquals(
                listOf(1.4),
                next.state.value.iob
                    .map { it.units },
            )

            // the source attaches: it goes on from its stored rows
            val again = pump("minimed", PumpRank.PhoneApp)
            val job = backgroundScope.launch { next.attach(again) }
            runCurrent()
            assertEquals(
                listOf(1.4),
                next.state.value.iob
                    .map { it.units },
            )
            // detached: it leaves the hub, its rows stay as history and it no longer replays
            job.cancel()
            runCurrent()
            assertNull(next.state.value.source)
            assertEquals(emptyList<String>(), store.attached().map { it.id })
            assertEquals(listOf(1.4), store.rows("minimed")!!.iob.map { it.units })
            val third = hub()
            third.open(store)
            runCurrent()
            assertNull(third.state.value.source)
        }

    @Test
    fun forgetEmptiesTheStoresAndTheHub() =
        runTest {
            val store = FakePumpStore()
            val hub = hub()
            hub.open(store)
            val mm = pump("minimed", PumpRank.PhoneApp)
            backgroundScope.launch { hub.attach(mm) }
            runCurrent()
            mm.emitted.emit(status(1.4))
            runCurrent()
            hub.forget()
            runCurrent()
            // still attached (the source runs), nothing of the other person's
            assertEquals(
                "minimed",
                hub.state.value.source
                    ?.id,
            )
            assertNull(hub.state.value.status)
            assertNull(store.rows("minimed")?.status)
            assertEquals(listOf("minimed"), store.attached().map { it.id })
        }

    /** #402: a full phone: the card has nothing of the other person's at once, and whoever asked hears to ask again. */
    @Test
    fun forgetLetsGoAlsoWhenTheStoreRefuses() =
        runTest {
            var full = true
            val store = FakePumpStore()
            val hub = hub()
            hub.open(
                object : PumpStore by store {
                    override suspend fun deleteAll() {
                        if (full) throw IOException("disk full")
                        store.deleteAll()
                    }
                },
            )
            val mm = pump("minimed", PumpRank.PhoneApp)
            backgroundScope.launch { hub.attach(mm) }
            runCurrent()
            mm.emitted.emit(status(1.4))
            runCurrent()
            assertTrue(runCatching { hub.forget() }.exceptionOrNull() is IOException)
            assertNull(hub.state.value.status)
            full = false
            hub.forget()
            assertNull(store.rows("minimed")?.status)
        }

    @Test
    fun restartDropsOneSourcesRowsAndKeepsItAttached() =
        runTest {
            val store = FakePumpStore()
            val hub = hub()
            hub.open(store)
            val mm = pump("medtrum", PumpRank.Online)
            val other = pump("minimed", PumpRank.PhoneApp)
            backgroundScope.launch { hub.attach(mm) }
            backgroundScope.launch { hub.attach(other) }
            runCurrent()
            mm.emitted.emit(status(1.4).copy(iob = listOf(IobPoint(now(), 1.4))))
            other.emitted.emit(status(0.8))
            runCurrent()
            // another person's pump read by the same source: the one before's rows go, the source stays attached
            hub.restart("medtrum")
            runCurrent()
            assertNull(store.rows("medtrum")?.iob?.takeIf { it.isNotEmpty() })
            assertEquals(listOf("medtrum", "minimed"), store.attached().map { it.id }.sorted())
            assertEquals(
                0.8,
                store
                    .rows("minimed")!!
                    .status!!
                    .iob!!
                    .units,
                1e-9,
            )
            mm.emitted.emit(status(2.0))
            runCurrent()
            assertEquals(emptyList<IobPoint>(), store.rows("medtrum")!!.iob)
            assertEquals(
                2.0,
                store
                    .rows("medtrum")!!
                    .status!!
                    .iob!!
                    .units,
                1e-9,
            )
        }

    @Test
    fun aReplayedSourceRemovedLeaves() =
        runTest {
            val store = FakePumpStore()
            store.attach(pump("minimed", PumpRank.PhoneApp).info)
            store.store(pump("minimed", PumpRank.PhoneApp).info, status(1.0))
            val hub = hub()
            hub.open(store)
            runCurrent()
            assertEquals(
                "minimed",
                hub.state.value.source
                    ?.id,
            )
            hub.detach("minimed")
            runCurrent()
            assertNull(hub.state.value.source)
            assertEquals(emptyList<String>(), store.attached().map { it.id })
            assertEquals(
                1.0,
                store
                    .rows("minimed")!!
                    .status!!
                    .iob!!
                    .units,
                1e-9,
            )
        }

    @Test
    fun anImportedHistoryIsStoredReplayedAndFillsBeforeTheLiveSource() =
        runTest {
            val store = FakePumpStore()
            val tp = PumpSourceInfo("tidepool", null, PumpAlgorithm.Unknown, caps, PumpRank.Imported, everyS = 0, delayS = 0)
            val old = now() - 3 * 3600
            val hub = hub()
            // imported before the history opens: kept, stored once it does
            hub.imported(tp, PumpUpdate(iob = listOf(IobPoint(old, 2.0))))
            runCurrent()
            // never read on its own
            assertNull(hub.state.value.source)
            hub.open(store)
            runCurrent()
            assertEquals(listOf("tidepool"), store.attached().map { it.id })
            hub.imported(tp, PumpUpdate(iob = listOf(IobPoint(old + 600, 1.5), IobPoint(now() - 60, 9.0))))
            runCurrent()
            assertEquals(3, store.rows("tidepool")!!.iob.size)

            // a live source: the history fills only the time before its own data
            val mm = pump("minimed", PumpRank.PhoneApp)
            backgroundScope.launch { hub.attach(mm) }
            runCurrent()
            mm.emitted.emit(status(1.2).copy(iob = listOf(IobPoint(now() - 1800, 1.2))))
            runCurrent()
            assertEquals(
                "minimed",
                hub.state.value.source
                    ?.id,
            )
            assertEquals(
                listOf(2.0, 1.5, 1.2),
                hub.state.value.iob
                    .map { it.units },
            )

            // the next start replays both
            val next = hub()
            next.open(store)
            runCurrent()
            assertEquals(
                listOf(2.0, 1.5, 1.2),
                next.state.value.iob
                    .map { it.units },
            )
        }

    private val mine = PumpGlucose(Person.Yours, SourceKind.Sensor)
    private val childs = PumpGlucose(Person.Theirs, SourceKind.Sukrara)

    private fun shownUnits(hub: PumpHubImpl) =
        hub.state.value.status
            ?.iob
            ?.units

    /** A parent's own pump app and an EasyView account beside a followed child's relayed pump: the child's alone. */
    @Test
    fun aPumpThatIsNotKnownToBeThePersonsIsNeitherReadNorStored() =
        runTest {
            val glucose = MutableStateFlow<PumpGlucose?>(childs)
            val hub = hub(glucose, emptySet())
            val store = FakePumpStore()
            hub.open(store)
            val phone = pump("omnipod5", PumpRank.PhoneApp)
            val account = pump("medtrum", PumpRank.Online)
            val child = pump("sukrara", PumpRank.Sukrara)
            for (p in listOf(phone, account, child)) backgroundScope.launch { hub.attach(p) }
            runCurrent()
            // the parent's outrank the relayed one, and would be read in its place
            assertEquals(0, phone.emitted.subscriptionCount.value)
            assertEquals(0, account.emitted.subscriptionCount.value)
            child.emitted.emit(status(0.4))
            runCurrent()
            assertEquals(0.4, shownUnits(hub))
            assertEquals(listOf("sukrara"), hub.state.value.attached)
            assertEquals(listOf("medtrum", "omnipod5"), hub.state.value.withheld)
            assertNull(store.rows("omnipod5"))

            // their own glucose: the phone's pump, the child's gone; the account's still nobody's
            glucose.value = mine
            runCurrent()
            assertNull(shownUnits(hub))
            phone.emitted.emit(status(3.2))
            runCurrent()
            assertEquals(3.2, shownUnits(hub))
            assertEquals(listOf("omnipod5"), hub.state.value.attached)
            assertEquals(0, account.emitted.subscriptionCount.value)

            // and back: nothing of theirs stays, the child's own comes back from its stored rows
            glucose.value = childs
            runCurrent()
            assertEquals(0.4, shownUnits(hub))
            assertEquals(listOf("sukrara"), hub.state.value.attached)
            child.emitted.emit(status(0.3))
            runCurrent()
            assertEquals(0.3, shownUnits(hub))
        }

    /** What an earlier version stored and left attached (a signed-in EasyView, another site) isn't replayed on the card. */
    @Test
    fun storedRowsOfAnotherPersonsPumpNeverShow() =
        runTest {
            val store = FakePumpStore()
            val rows = status(4.5).copy(iob = listOf(IobPoint(now() - 600, 4.5)))
            for (id in listOf("medtrum", "nightscout:0000000b", "nightscout:0000000a")) {
                val info = pump(id, PumpRank.Online).info.copy(system = "aaps")
                store.attach(info)
                store.store(info, if (id.endsWith('a')) status(1.0) else rows)
            }
            val hub = hub(flowOf(PumpGlucose(Person.Theirs, SourceKind.Nightscout, "nightscout:0000000a")), emptySet())
            hub.open(store)
            runCurrent()
            assertEquals(listOf("nightscout:0000000a"), hub.state.value.attached)
            assertEquals(1.0, shownUnits(hub))
            // the other site's rows don't fill this one's history either (both AAPS: PumpKin)
            assertEquals(emptyList<IobPoint>(), hub.state.value.iob)
            assertEquals(listOf("medtrum", "nightscout:0000000b"), hub.state.value.withheld)
        }

    /**
     * What was just saved ([hidden]) reaches the hub a moment later, and the pump speaks meanwhile: once [then] has emptied
     * its rows nothing of it is stored again.
     */
    private fun hiddenPumpLeavesNothing(
        shown: PumpGlucose,
        hidden: PumpGlucose,
        then: suspend PumpHubImpl.() -> Unit,
    ) = runTest {
        val saved = MutableStateFlow<PumpGlucose?>(shown)
        val hub = hub(saved.onEach { delay(50) }, emptySet())
        val store = FakePumpStore()
        hub.open(store)
        val phone = pump("omnipod5", PumpRank.PhoneApp)
        backgroundScope.launch { hub.attach(phone) }
        advanceTimeBy(100)
        phone.emitted.emit(status(3.2))
        runCurrent()
        assertEquals(3.2, shownUnits(hub))

        saved.value = hidden
        val done = backgroundScope.launch { hub.then() }
        runCurrent()
        phone.emitted.emit(status(3.1))
        advanceTimeBy(1_000)
        assertTrue(done.isCompleted)
        assertNull(shownUnits(hub))
        assertNull(store.rows("omnipod5"))
        assertEquals(emptyList<PumpSourceInfo>(), store.attached())
    }

    @Test
    fun aPumpSaidToBeSomeoneElsesLeavesNothing() =
        hiddenPumpLeavesNothing(
            childs.copy(shown = "a", answers = mapOf("omnipod5" to WhosePump("a", same = true))),
            childs.copy(shown = "a", answers = mapOf("omnipod5" to WhosePump("a", same = false))),
        ) { restart("omnipod5") }

    @Test
    fun theOneBeforesPumpLeavesNothingWithAnotherPerson() = hiddenPumpLeavesNothing(mine, childs) { forget() }

    /** No source yet, or none any more (a follow just left): nobody's glucose, so no pump. */
    @Test
    fun noPumpWithoutAPerson() =
        runTest {
            val glucose = MutableStateFlow<PumpGlucose?>(null)
            val hub = hub(glucose, emptySet())
            val phone = pump("aaps", PumpRank.PhoneApp)
            backgroundScope.launch { hub.attach(phone) }
            runCurrent()
            assertEquals(PumpState.None, hub.state.value)
            assertEquals(0, phone.emitted.subscriptionCount.value)
            glucose.value = mine
            runCurrent()
            phone.emitted.emit(status(2.0))
            runCurrent()
            assertEquals(2.0, shownUnits(hub))
        }

    /** The followed wearer's source says another pump: what an older version of theirs shared isn't this pump's history. */
    @Test
    fun aFollowedWearersOtherPumpStartsClean() =
        runTest {
            val store = FakePumpStore()
            val was = pump("sukrara", PumpRank.Sukrara).info.copy(model = "medtrum_nano")
            store.attach(was)
            store.store(
                was,
                status(4.5).let { u ->
                    u.copy(
                        status = u.status!!.copy(model = "medtrum_nano"),
                        iob =
                            listOf(
                                IobPoint(now() - 600, 4.5),
                            ),
                    )
                },
            )
            store.detach("sukrara")
            val hub = hub(flowOf(childs), emptySet())
            hub.open(store)
            val now = pump("sukrara", PumpRank.Sukrara)
            backgroundScope.launch { hub.attach(now) }
            runCurrent()
            now.emitted.emit(status(0.4).copy(iob = listOf(IobPoint(now() - 30, 0.4))))
            runCurrent()
            assertEquals(
                listOf(0.4),
                hub.state.value.iob
                    .map { it.units },
            )
            assertEquals(listOf(0.4), store.rows("sukrara")!!.iob.map { it.units })
        }

    /** The person's Nightscout site moved: the pump's days go on under the new address. */
    @Test
    fun aSiteThatMovedKeepsItsPumpsRows() = siteMoves(leftBefore = false)

    /** As it happens on the phone: the site before is no longer read, so its pump left the hub, when the rows move. */
    @Test
    fun aSiteThatMovedKeepsItsPumpsRowsOnceItsPumpLeft() = siteMoves(leftBefore = true)

    private fun siteMoves(leftBefore: Boolean) =
        runTest {
            val glucose = MutableStateFlow<PumpGlucose?>(PumpGlucose(Person.Yours, SourceKind.Nightscout, "nightscout:0000000a"))
            val store = FakePumpStore()
            val hub = hub(glucose, emptySet())
            hub.open(store)
            val was = pump("nightscout:0000000a", PumpRank.Online)
            val job = backgroundScope.launch { hub.attach(was) }
            runCurrent()
            was.emitted.emit(status(2.0).copy(iob = listOf(IobPoint(now() - 3600, 2.0))))
            runCurrent()
            if (leftBefore) {
                job.cancel()
                runCurrent()
            }
            assertTrue(hub.moved("nightscout:0000000a", "nightscout:0000000b"))
            glucose.value = PumpGlucose(Person.Yours, SourceKind.Nightscout, "nightscout:0000000b")
            runCurrent()
            job.cancel()
            backgroundScope.launch { hub.attach(pump("nightscout:0000000b", PumpRank.Online)) }
            runCurrent()
            assertEquals(
                listOf(2.0),
                hub.state.value.iob
                    .map { it.units },
            )
            assertEquals(listOf("nightscout:0000000b"), hub.state.value.attached)
            assertNull("nothing left under the old address", store.rows("nightscout:0000000a"))
        }

    /** #324: no room when the site moved: it says so, nothing is lost, and asked again it joins what came since. */
    @Test
    fun aMoveThePhoneCantStoreIsDoneLater() =
        runTest {
            val glucose = flowOf(PumpGlucose(Person.Yours, SourceKind.Nightscout, "nightscout:0000000b"))
            val stored = FakePumpStore()
            var full = true
            val store =
                object : PumpStore by stored {
                    override suspend fun move(
                        from: String,
                        to: String,
                    ) {
                        if (full) throw java.io.IOException("disk full")
                        stored.move(from, to)
                    }
                }
            val was = pump("nightscout:0000000a", PumpRank.Online)
            store.store(was.info, status(2.0).copy(iob = listOf(IobPoint(now() - 3600, 2.0))))
            val hub = hub(glucose, emptySet())
            assertFalse("the history isn't open yet", hub.moved("nightscout:0000000a", "nightscout:0000000b"))
            hub.open(store)
            val next = pump("nightscout:0000000b", PumpRank.Online)
            backgroundScope.launch { hub.attach(next) }
            runCurrent()
            assertFalse(hub.moved("nightscout:0000000a", "nightscout:0000000b"))
            clock.advance(Duration.ofMinutes(5))
            next.emitted.emit(status(1.0).copy(iob = listOf(IobPoint(now(), 1.0))))
            runCurrent()
            full = false
            assertTrue(hub.moved("nightscout:0000000a", "nightscout:0000000b"))
            val s = hub.state.value
            assertEquals(listOf(2.0, 1.0), s.iob.map { it.units })
            assertEquals("the newer status stays", 1.0, s.status?.iob?.units)
            assertEquals(listOf(2.0, 1.0), stored.rows("nightscout:0000000b")!!.iob.map { it.units })
            assertNull(stored.rows("nightscout:0000000a"))
        }
}
