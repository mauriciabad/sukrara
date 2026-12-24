// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.AlertRequirement
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.PenDoseInfo
import app.mauri.sukrara.core.model.PenEntryInfo
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.feature.home.banners.BannerKind
import app.mauri.sukrara.feature.home.banners.BannerMemory
import app.mauri.sukrara.feature.home.banners.CrashNews
import app.mauri.sukrara.feature.home.banners.GarminTip
import app.mauri.sukrara.feature.home.banners.GarminUpdateTip
import app.mauri.sukrara.feature.home.banners.HomeBanners
import app.mauri.sukrara.feature.home.banners.HomeEnvironment
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.toPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.Duration
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    private class Deps : HomeDeps {
        override val clock = FakeClock(Samples.NOW)
        override val glucose = MutableStateFlow(Samples.wearer())
        override val treatments = InMemoryTreatmentsRepository()
        override val graphConfig = MutableStateFlow(GraphConfig())
        override val readiness: StateFlow<AlertReadiness?> = MutableStateFlow(AlertReadiness.Ready)
        override val environment = MutableStateFlow(HomeEnvironment())
        override val dataProblems = MutableStateFlow<List<DataProblem>>(emptyList())
        override val bannerMemory: StateStore<BannerMemory> = InMemoryStateStore(BannerMemory())
        override val uploadMarks = MutableStateFlow<UploadMarks?>(null)

        override fun acknowledge(problem: DataProblem) {
            dataProblems.value -= problem
        }

        /** Home's stored days, and the stored days before them ([olderHistory]). */
        val stored = MutableStateFlow<List<Reading>>(emptyList())
        override val storedHistory get() = stored
        val older = MutableStateFlow<List<GlucosePoint>>(emptyList())
        override val olderHistory get() = older

        override fun resumeMonitoring() = Unit

        val alertActions = mutableListOf<HomeAlertAction>()

        override fun alert(action: HomeAlertAction) {
            alertActions += action
        }

        override fun fix(requirement: AlertRequirement) = Unit

        /** What the treatment log would allow (false = a follower and the wearer's entry). */
        var mayChange = true
        val writes = mutableListOf<String>()

        /** The phone has no room left: every write of the log fails. */
        var full = false

        private fun room() {
            if (full) throw IOException("disk full")
        }

        override suspend fun deleteTreatment(id: String): Treatment? {
            room()
            writes += "delete $id"
            if (!mayChange) return null
            val stored = treatments.get(id) ?: return null
            treatments.upsertIfNewer(stored.copy(treatment = stored.treatment.copy(deleted = true, modifiedAt = clock.now())))
            return stored.treatment
        }

        override suspend fun mayChangeTreatment(id: String) = mayChange

        override suspend fun editNote(
            id: String,
            note: String,
        ): Treatment? {
            room()
            writes += "note $id $note"
            if (!mayChange) return null
            val stored = treatments.get(id) ?: return null
            treatments.upsertIfNewer(stored.copy(treatment = stored.treatment.copy(note = note, modifiedAt = clock.now().plusMillis(500))))
            return stored.treatment
        }

        override suspend fun undoTreatment(previous: Treatment): Boolean {
            room()
            writes += "undo ${previous.id}"
            return mayChange && treatments.upsertIfNewer(TreatmentRecord(previous.copy(modifiedAt = clock.now().plusSeconds(1))))
        }

        /** The pen entries the log holds (id → its doses), and whether this phone has pens to correct them. */
        val pens = mutableMapOf<String, PenEntryInfo>()
        var hasPens = true
        var correctRefused = false
        var restoreRefused = false

        override suspend fun penEntries(ids: Collection<String>) = ids.filterTo(HashSet()) { it in pens }

        override suspend fun penEntry(id: String) = pens[id]

        override fun pensEditable() = hasPens

        override suspend fun correctPen(
            shown: PenEntryInfo,
            primed: List<Boolean>,
        ): PenEntryInfo? {
            writes += "correct ${shown.id} $primed"
            return if (correctRefused) null else shown
        }

        override suspend fun restorePen(was: PenEntryInfo): Boolean {
            writes += "restore ${was.id}"
            return !restoreRefused
        }

        override suspend fun deliveries(ids: Collection<String>) =
            ids
                .mapNotNull { id ->
                    treatments.get(id)?.delivery?.takeIf { it != TreatmentDelivery.Local && it != TreatmentDelivery.Delivered }?.let {
                        id to
                            it
                    }
                }.toMap()

        override suspend fun retryTreatment(id: String) {
            writes += "retry $id"
            treatments.get(id)?.let { treatments.replace(it.copy(delivery = TreatmentDelivery.Pending)) }
        }

        override val penQuestions = MutableStateFlow<List<app.mauri.sukrara.core.model.PenQuestionInfo>>(emptyList())
        var answerRefused = false

        override suspend fun answerPen(
            question: app.mauri.sukrara.core.model.PenQuestionInfo,
            answer: app.mauri.sukrara.core.model.PenAnswer,
        ): Boolean {
            writes += "answer ${question.id} $answer"
            if (!answerRefused) penQuestions.value -= question
            return !answerRefused
        }
    }

    @Test fun `the pen question card answers the oldest question, and one that changed since says so`() =
        runTest(dispatcher) {
            val deps = Deps()

            fun q(id: String) =
                app.mauri.sukrara.core.model.PenQuestionInfo(
                    id,
                    "AB12",
                    same = false,
                    keys = listOf("k-$id"),
                    doses = listOf(PenDoseInfo("k-$id", 1000, 1.5, primed = false, incomplete = false)),
                    units = 1.5,
                    t = 1000,
                )
            deps.penQuestions.value = listOf(q("a"), q("b"))
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.penQuestions.collect {} }
            runCurrent()
            assertEquals(listOf("a", "b"), vm.penQuestions.value.map { it.id })
            vm.answerPen(q("a"), app.mauri.sukrara.core.model.PenAnswer.Suggested)
            runCurrent()
            assertEquals(listOf("b"), vm.penQuestions.value.map { it.id })
            assertNull(vm.penNotice.value)
            deps.answerRefused = true
            vm.answerPen(
                q("b"),
                app.mauri.sukrara.core.model.PenAnswer
                    .Same(null),
            )
            runCurrent()
            assertEquals(PenNotice(PenNotice.Kind.ChangedSince), vm.penNotice.value)
            assertEquals(listOf("answer a Suggested", "answer b Same(entry=null)"), deps.writes)
        }

    /** The reason under the card and the end's line go by the moment home has from its clock, never by the phone's own (#362). */
    @Test fun `the sensor's end is decided once, for home's own moment, on any day`() =
        runTest(dispatcher) {
            for (now in Samples.FAR_DAYS) {
                for ((endsIn, ended) in listOf(Duration.ofDays(6) to false, Duration.ofMinutes(-49) to true)) {
                    val deps = Deps()
                    deps.clock.instant = now
                    deps.glucose.value = Samples.wearerAt(now, SensorState.Active(now.plus(endsIn)), ageMin = if (ended) 49 else 1)
                    val vm = HomeViewModel(deps)
                    val first = vm.state.value
                    backgroundScope.launch { vm.state.collect {} }
                    runCurrent()
                    for (s in listOf(first, vm.state.value)) {
                        assertEquals(now, s.now)
                        assertEquals("$now, $endsIn", ended, s.reason is NoDataReason.SensorEnded)
                        assertEquals("$now, $endsIn", ended, s.glucose.sensorAt(s.now) == SensorState.Ended)
                    }
                }
            }
        }

    @Test fun `the report counts its period off the main thread, and 90 days count the stored days before home's month`() =
        runTest(dispatcher) {
            val deps = Deps()
            val now = Samples.NOW

            fun every5(
                fromDays: Long,
                toDays: Long,
                mg: Int,
            ) = (0 until (fromDays - toDays) * 288).map {
                Reading(now - Duration.ofDays(fromDays) + Duration.ofMinutes(5 * it), mg, null, SourceId.Libre3)
            }
            // a quarter: two months high, then the month home holds in range
            deps.older.value = every5(90, 31, 250).map { it.toPoint() }
            deps.stored.value = every5(31, 0, 120)
            deps.glucose.value = deps.glucose.value.copy(recent = emptyList())
            val vm = HomeViewModel(deps, compute = dispatcher)
            backgroundScope.launch { vm.report.collect {} }
            runCurrent()
            assertEquals(14, vm.report.value.days)
            assertEquals(14, vm.report.value.counted)
            assertTrue(
                vm.report.value.metrics!!
                    .tir.inRange > 0.99,
            )

            vm.reportDays(90)
            runCurrent()
            val quarter = vm.report.value
            assertEquals(90, quarter.counted)
            assertEquals(59.0 / 90, quarter.metrics!!.tir.above, 0.01)
            assertEquals(
                1.0,
                quarter.metrics!!
                    .tir.coverage,
                0.01,
            )

            vm.reportDays(5)
            runCurrent()
            assertEquals("not a period: ignored", 90, vm.report.value.days)
        }

    @Test fun `home coming back keeps the report's numbers while they are counted again`() =
        runTest(dispatcher) {
            val deps = Deps()
            deps.stored.value =
                (0 until 14 * 288).map { Reading(Samples.NOW - Duration.ofMinutes(5L * it), 120, null, SourceId.Libre3) }.reversed()
            deps.glucose.value = deps.glucose.value.copy(recent = emptyList())
            val vm = HomeViewModel(deps, compute = dispatcher)
            val shown = backgroundScope.launch { vm.report.collect {} }
            runCurrent()
            val counted = vm.report.value.metrics
            assertTrue(counted != null && !counted.empty)
            // home left long enough for its flows to stop (the app in the background), then shown again
            shown.cancel()
            advanceTimeBy(20_000)
            val seen = mutableListOf<HomeReport>()
            backgroundScope.launch { vm.report.collect { seen += it } }
            runCurrent()
            assertTrue("the card never empties: $seen", seen.isNotEmpty() && seen.all { it.metrics != null })
        }

    @Test fun `injected hint shows after carbs without rapid insulin near them, for an hour`() {
        val now = Samples.NOW
        val carbs = Samples.treatment(id = "c", minutesAgo = 10).copy(kind = app.mauri.sukrara.core.model.TreatmentKind.Carbs)
        assertTrue(PenHints.carbsWithoutInsulin(listOf(carbs), now))
        // rapid insulin 20 min before the carbs: nothing to hint
        val rapid = Samples.treatment(id = "r", minutesAgo = 30)
        assertTrue(!PenHints.carbsWithoutInsulin(listOf(carbs, rapid), now))
        // carbs more than an hour ago: the hint is gone
        assertTrue(!PenHints.carbsWithoutInsulin(listOf(carbs.copy(at = now.minusSeconds(3700))), now))
    }

    private fun penEntry(t: Treatment) =
        PenEntryInfo(
            id = t.id,
            serial = "AB12",
            kind = "rapid",
            units = t.amount,
            primed = 1.0,
            t = t.at.epochSecond,
            note = "",
            doses =
                listOf(
                    PenDoseInfo("0", t.at.epochSecond - 60, 1.0, primed = true, incomplete = false),
                    PenDoseInfo("1", t.at.epochSecond, t.amount, primed = false, incomplete = false),
                ),
            replaced = null,
        )

    @Test fun `a pen row opens its sheet, Save corrects it and Undo puts it back`() =
        runTest(dispatcher) {
            val deps = Deps()
            val pen = Samples.treatment(id = "p1")
            val typed = Samples.treatment(id = "t2", minutesAgo = 20)
            deps.treatments.upsertIfNewer(TreatmentRecord(pen))
            deps.treatments.upsertIfNewer(TreatmentRecord(typed))
            deps.pens[pen.id] = penEntry(pen)
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()
            assertEquals(setOf(pen.id), vm.state.value.fromPen)

            vm.openPen(pen)
            runCurrent()
            val sheet = vm.penSheet.value!!
            assertEquals(penEntry(pen), sheet.entry)
            assertTrue(sheet.editable && sheet.deletable)

            vm.correctPen(listOf(true, true))
            runCurrent()
            assertNull(vm.penSheet.value)
            assertEquals(PenNotice(PenNotice.Kind.Removed, penEntry(pen)), vm.penNotice.value)
            vm.penNoticeShown(vm.penNotice.value!!)
            vm.undoPen(penEntry(pen))
            runCurrent()
            assertEquals(listOf("correct p1 [true, true]", "restore p1"), deps.writes)
            assertNull(vm.penNotice.value)

            // the entry changed meanwhile: nothing saved, and a refused Undo says so
            vm.openPen(pen)
            runCurrent()
            deps.correctRefused = true
            vm.correctPen(listOf(true, false))
            runCurrent()
            assertEquals(PenNotice(PenNotice.Kind.ChangedSince), vm.penNotice.value)
            deps.restoreRefused = true
            vm.undoPen(penEntry(pen))
            runCurrent()
            assertEquals(PenNotice(PenNotice.Kind.UndoFailed), vm.penNotice.value)
        }

    @Test fun `on a follower the pen sheet is read only and a non-pen row opens nothing`() =
        runTest(dispatcher) {
            val deps = Deps()
            val pen = Samples.treatment(id = "p1")
            deps.treatments.upsertIfNewer(TreatmentRecord(pen))
            deps.pens[pen.id] = penEntry(pen)
            deps.mayChange = false
            deps.hasPens = false
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()
            vm.openPen(pen)
            runCurrent()
            val sheet = vm.penSheet.value!!
            assertEquals(false, sheet.editable)
            assertEquals(false, sheet.deletable)
            vm.correctPen(listOf(true, true))
            vm.deletePen()
            runCurrent()
            assertEquals(emptyList<String>(), deps.writes)
            vm.closePen()
            vm.openPen(Samples.treatment(id = "t9"))
            runCurrent()
            assertNull(vm.penSheet.value)
        }

    @Test fun `Delete on the pen sheet is home's delete with its Undo`() =
        runTest(dispatcher) {
            val deps = Deps()
            val pen = Samples.treatment(id = "p1")
            deps.treatments.upsertIfNewer(TreatmentRecord(pen))
            deps.pens[pen.id] = penEntry(pen)
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()
            vm.openPen(pen)
            runCurrent()
            vm.deletePen()
            runCurrent()
            assertNull(vm.penSheet.value)
            assertEquals(listOf("delete p1"), deps.writes)
            assertEquals(
                pen.id,
                vm.state.value.undo
                    ?.id,
            )
        }

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `state follows the hub and says why when there is no value`() =
        runTest(dispatcher) {
            val deps = Deps()
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()
            assertNull(vm.state.value.reason)
            deps.glucose.value = Samples.noSensorYet()
            runCurrent()
            assertEquals(NoDataReason.NoSensorYet(follower = false), vm.state.value.reason)
            deps.glucose.value = GlucoseState.Initial
            runCurrent()
            assertEquals(NoDataReason.SetupIncomplete, vm.state.value.reason)
        }

    @Test fun `damaged data shows the banner until acknowledged`() =
        runTest(dispatcher) {
            val deps = Deps()
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            val problem = DataProblem(DamagedStore.Settings, "settings", "SerializationException", "settings.corrupt-1.json", Samples.NOW)
            deps.dataProblems.value = listOf(problem)
            runCurrent()
            assertEquals(BannerKind.DataProblem, vm.state.value.banner)
            vm.acknowledge(problem)
            runCurrent()
            assertNull(vm.state.value.banner)
        }

    /** #75: a writer's entry says *Sending…*, then *Not sent* with *Retry*; Retry sends it again. */
    @Test fun `entries on their way show their delivery and Retry sends again`() =
        runTest(dispatcher) {
            val deps = Deps()
            val sending = Samples.treatment("s")
            val failed = Samples.treatment("f", minutesAgo = 10)
            deps.treatments.upsertIfNewer(TreatmentRecord(sending, delivery = TreatmentDelivery.Pending))
            deps.treatments.upsertIfNewer(TreatmentRecord(failed, delivery = TreatmentDelivery.Failed))
            deps.treatments.upsertIfNewer(TreatmentRecord(Samples.treatment("d", minutesAgo = 20), delivery = TreatmentDelivery.Delivered))
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()
            assertEquals(mapOf("s" to TreatmentDelivery.Pending, "f" to TreatmentDelivery.Failed), vm.state.value.delivery)
            vm.retry(failed)
            runCurrent()
            assertEquals(listOf("retry f"), deps.writes)
            assertEquals(mapOf("s" to TreatmentDelivery.Pending, "f" to TreatmentDelivery.Pending), vm.state.value.delivery)
        }

    @Test fun `delete and undo go through the treatment log, a refused delete offers no undo`() =
        runTest(dispatcher) {
            val deps = Deps()
            val t = Samples.treatment()
            deps.treatments.upsertIfNewer(TreatmentRecord(t))
            deps.mayChange = false
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            vm.delete(t)
            runCurrent()
            assertEquals(setOf(t.id), vm.state.value.readOnly)
            assertEquals(listOf("delete ${t.id}"), deps.writes)
            assertNull(vm.state.value.undo)
            assertEquals(
                listOf(t.id),
                vm.state.value.treatments
                    .map { it.id },
            )
        }

    @Test fun `delete leaves a tombstone, undo brings it back as a newer version`() =
        runTest(dispatcher) {
            val deps = Deps()
            val t = Samples.treatment()
            deps.treatments.upsertIfNewer(TreatmentRecord(t))
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()
            assertEquals(
                listOf(t.id),
                vm.state.value.treatments
                    .map { it.id },
            )

            vm.delete(t)
            runCurrent()
            assertTrue(
                deps.treatments
                    .get(t.id)!!
                    .treatment.deleted,
            )
            assertEquals(t, vm.state.value.undo)
            assertTrue(
                vm.state.value.treatments
                    .isEmpty(),
            )

            vm.undoDelete()
            runCurrent()
            assertEquals(listOf("delete ${t.id}", "undo ${t.id}"), deps.writes)
            val restored = deps.treatments.get(t.id)!!.treatment
            assertEquals(false, restored.deleted)
            assertTrue(restored.modifiedAt > t.modifiedAt)
            assertNull(vm.state.value.undo)
            assertEquals(
                listOf(t.id),
                vm.state.value.treatments
                    .map { it.id },
            )
        }

    @Test fun `entries LibreView has get a cloud mark and deleting one says it leaves LibreView too`() =
        runTest(dispatcher) {
            val deps = Deps()
            val t = Samples.treatment()
            deps.treatments.upsertIfNewer(TreatmentRecord(t))
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()
            assertTrue(
                vm.state.value.marks
                    .isEmpty(),
            )

            deps.uploadMarks.value =
                object : UploadMarks {
                    override fun mark(
                        t: Treatment,
                        now: Instant,
                    ) = UploadMark.Uploaded

                    override fun removesOnDelete(t: Treatment) = true
                }
            runCurrent()
            assertEquals(mapOf(t.id to UploadMark.Uploaded), vm.state.value.marks)

            vm.delete(t)
            runCurrent()
            assertTrue(vm.state.value.undoInClinic)
        }

    /** #324: a full phone. A delete, a note or an Undo it can't store says so, changes nothing, and can be tried again. */
    @Test fun `what the phone can't store is said, never as done`() =
        runTest(dispatcher) {
            val deps = Deps()
            val t = Samples.treatment()
            deps.treatments.upsertIfNewer(TreatmentRecord(t))
            deps.pens[t.id] = penEntry(t)
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()

            suspend fun stored() = deps.treatments.get(t.id)!!.treatment

            fun said(kind: PenNotice.Kind) {
                runCurrent()
                assertEquals(kind, vm.penNotice.value?.kind)
            }
            deps.full = true
            vm.delete(t)
            said(PenNotice.Kind.NotDeleted)
            assertNull("no Undo of what didn't happen", vm.state.value.undo)
            assertEquals(t, stored())
            vm.openPen(t)
            runCurrent()
            vm.notePen("Pizza")
            said(PenNotice.Kind.NotSaved)
            assertEquals(t, stored())

            deps.full = false
            vm.delete(t)
            runCurrent()
            assertTrue(stored().deleted)
            deps.full = true
            vm.undoDelete()
            said(PenNotice.Kind.NotUndone)
            assertTrue(stored().deleted)
            deps.full = false
            vm.undoNote(vm.penNotice.value!!.noteUndo!!)
            runCurrent()
            assertEquals(false, stored().deleted)
        }

    /** #324: the wearer took the right to write away between the delete and its *Undo*: nothing came back, and it is said. */
    @Test fun `an Undo this phone may no longer write is said, never as done`() =
        runTest(dispatcher) {
            val deps = Deps()
            val t = Samples.treatment()
            deps.treatments.upsertIfNewer(TreatmentRecord(t))
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            vm.delete(t)
            runCurrent()
            deps.mayChange = false
            vm.undoDelete()
            runCurrent()
            assertEquals(PenNotice.Kind.NotUndone, vm.penNotice.value?.kind)
            assertTrue(
                deps.treatments
                    .get(t.id)!!
                    .treatment.deleted,
            )
        }

    /** The snackbar decides how long Undo is offered (longer with TalkBack), not a timer of the view model's (#74). */
    @Test fun `the undo offer lasts until the snackbar goes`() =
        runTest(dispatcher) {
            val deps = Deps()
            val t = Samples.treatment()
            deps.treatments.upsertIfNewer(TreatmentRecord(t))
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            vm.delete(t)
            runCurrent()
            assertEquals(t, vm.state.value.undo)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals("a minute on, still offered while the snackbar shows", t, vm.state.value.undo)
            vm.undoShown()
            runCurrent()
            assertNull(vm.state.value.undo)
        }

    @Test fun `safety banners ignore dismiss`() =
        runTest(dispatcher) {
            val deps = Deps()
            deps.dataProblems.value =
                listOf(DataProblem(DamagedStore.Settings, "settings", "SerializationException", "settings.corrupt-1.json", Samples.NOW))
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            vm.dismiss(BannerKind.DataProblem)
            runCurrent()
            assertEquals(BannerKind.DataProblem, vm.state.value.banner)
        }

    @Test fun `the Garmin tip shows while a watch has an app and sending is off, closes per app and goes with sending on`() =
        runTest(dispatcher) {
            val deps = Deps()
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()
            assertNull(vm.state.value.banner)
            // Aura on the watch, sending off: the tip, naming the app and the watch
            val aura = GarminTip("Forerunner 265", listOf("aura"), 42)
            deps.environment.value = HomeEnvironment(garminOff = aura)
            runCurrent()
            assertEquals(BannerKind.GarminOff, vm.state.value.banner)
            assertEquals(aura, vm.state.value.garminTip)
            // closed: gone, and it stays closed for Aura
            vm.dismiss(BannerKind.GarminOff)
            runCurrent()
            assertNull(vm.state.value.banner)
            assertEquals(
                1,
                deps.bannerMemory.data
                    .first()
                    .closed,
            )
            // the data field turns up on the watch too: back, naming both (no single name)
            deps.environment.value = HomeEnvironment(garminOff = GarminTip("Forerunner 265", listOf("aura", "field"), null))
            runCurrent()
            assertEquals(BannerKind.GarminOff, vm.state.value.banner)
            // Undo on the snackbar brings a closed one back; Show closed tips does too
            vm.dismiss(BannerKind.GarminOff)
            runCurrent()
            assertNull(vm.state.value.banner)
            vm.restore(BannerKind.GarminOff)
            runCurrent()
            assertEquals(BannerKind.GarminOff, vm.state.value.banner)
            // sending on (or no app on any watch): no tip
            deps.environment.value = HomeEnvironment(garminOff = null)
            runCurrent()
            assertNull(vm.state.value.banner)
        }

    @Test fun `the update banner shows while a watch app reads another version, can't be closed and ends by itself`() =
        runTest(dispatcher) {
            val deps = Deps()
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()
            val tip = GarminUpdateTip("Descent", "aura", 42, newer = false)
            deps.environment.value = HomeEnvironment(garminUpdate = tip, garminOff = GarminTip("Descent", listOf("field"), 1))
            runCurrent()
            assertEquals(BannerKind.GarminUpdate, vm.state.value.banner)
            assertEquals(tip, vm.state.value.garminUpdate)
            // no close: a dismiss changes nothing
            vm.dismiss(BannerKind.GarminUpdate)
            runCurrent()
            assertEquals(BannerKind.GarminUpdate, vm.state.value.banner)
            // the watch reads this phone's version again: gone (the next tip shows)
            deps.environment.value = HomeEnvironment(garminOff = GarminTip("Descent", listOf("field"), 1))
            runCurrent()
            assertEquals(BannerKind.GarminOff, vm.state.value.banner)
        }

    @Test fun `the move tip is the lowest, waits for an alert or maintenance to pass, and closes like any tip (#268)`() {
        val noon = java.time.Instant.parse("2026-12-02T12:00:00Z")
        val utc = java.time.ZoneOffset.UTC
        val env = HomeEnvironment(moveOffered = true, moveCovered = true)
        val memory = BannerMemory()
        assertEquals(BannerKind.MoveToSukrara, HomeBanners.pick(null, env, false, 0, memory, noon, zone = utc))
        // any other tip comes first
        assertEquals(BannerKind.NotBackedUp, HomeBanners.pick(null, env.copy(backedUp = false), false, 0, memory, noon, zone = utc))
        // an alert, the night, LibreView's maintenance, no evidence, no offer: hidden
        assertEquals(null, HomeBanners.pick(null, env, false, 0, memory, noon, alerting = true, zone = utc))
        assertEquals(null, HomeBanners.pick(null, env, false, 0, memory, noon.plus(java.time.Duration.ofHours(10)), zone = utc))
        val window =
            app.mauri.sukrara.core.model.MaintenanceWindow(
                noon.minus(java.time.Duration.ofMinutes(5)),
                noon.plus(java.time.Duration.ofHours(1)),
            )
        assertEquals(null, HomeBanners.pick(null, env.copy(maintenanceAhead = window), false, 0, memory, noon, zone = utc))
        assertEquals(null, HomeBanners.pick(null, env.copy(moveCovered = false), false, 0, memory, noon, zone = utc))
        assertEquals(null, HomeBanners.pick(null, env.copy(moveOffered = false), false, 0, memory, noon, zone = utc))
        // closed: gone until Show closed tips
        val closed = memory.dismiss(BannerKind.MoveToSukrara, noon)
        assertEquals(null, HomeBanners.pick(null, env, false, 0, closed, noon, zone = utc))
        assertEquals(BannerKind.MoveToSukrara, HomeBanners.pick(null, env, false, 0, closed.restoreAll(), noon, zone = utc))
    }

    @Test fun `the guide tip shows a day after the install, below setup and the history tip, waits for alerts and closes (#303)`() {
        val installed = Instant.parse("2026-12-01T09:00:00Z")
        val env = HomeEnvironment(installedAt = installed, backedUp = false)
        val memory = BannerMemory()
        // the first day: the next tip (backup), never the guide
        assertEquals(BannerKind.NotBackedUp, HomeBanners.pick(null, env, false, 0, memory, installed.plus(Duration.ofHours(23))))
        val day = installed.plus(Duration.ofHours(24))
        assertEquals(BannerKind.LearnTheCard, HomeBanners.pick(null, env, false, 0, memory, day))
        // setup's next step and the safety banners come first; an alert under way hides it
        assertEquals(BannerKind.FinishSetup, HomeBanners.pick(null, env.copy(nextSetupStep = "Alerts"), false, 0, memory, day))
        assertEquals(BannerKind.MonitoringStopped, HomeBanners.pick(null, env, true, 0, memory, day))
        assertEquals(BannerKind.NotBackedUp, HomeBanners.pick(null, env, false, 0, memory, day, alerting = true))
        // an install time not known: never
        assertEquals(BannerKind.NotBackedUp, HomeBanners.pick(null, env.copy(installedAt = null), false, 0, memory, day))
        // closed (or opened: *See examples* closes it too): gone until Show closed tips, which counts it
        val closed = memory.dismiss(BannerKind.LearnTheCard, day)
        assertEquals(BannerKind.NotBackedUp, HomeBanners.pick(null, env, false, 0, closed, day))
        assertEquals(1, closed.closed)
        assertEquals(BannerKind.LearnTheCard, HomeBanners.pick(null, env, false, 0, closed.restoreAll(), day))
    }

    @Test fun `a crash is said once per kind, below every safety notice (#312)`() {
        val at = Instant.parse("2026-12-16T02:12:00Z")
        val now = at.plus(Duration.ofHours(5))
        val env = HomeEnvironment(crash = CrashNews(at, at.plusSeconds(60), "a1"), backedUp = false)
        val memory = BannerMemory()
        assertEquals(BannerKind.StoppedOnce, HomeBanners.pick(null, env, false, 0, memory, now))
        assertEquals(BannerKind.MonitoringStopped, HomeBanners.pick(null, env, true, 0, memory, now))
        assertEquals(BannerKind.DataProblem, HomeBanners.pick(null, env, false, 1, memory, now))
        // closed, or reported: the same fault again says nothing, another one does
        val closed = memory.dismissKeys(listOf(env.crashKey!!), now)
        assertEquals(BannerKind.NotBackedUp, HomeBanners.pick(null, env, false, 0, closed, now))
        val again = env.copy(crash = CrashNews(now, now.plusSeconds(60), "a1"))
        assertEquals(BannerKind.NotBackedUp, HomeBanners.pick(null, again, false, 0, closed, now))
        val other = env.copy(crash = CrashNews(now, now.plusSeconds(60), "b2"))
        assertEquals(BannerKind.StoppedOnce, HomeBanners.pick(null, other, false, 0, closed, now))
        // not a tip: Show closed tips neither counts it nor brings it back
        assertEquals(0, closed.closed)
        assertEquals(BannerKind.NotBackedUp, HomeBanners.pick(null, env, false, 0, closed.restoreAll(), now))
        // Undo on the snackbar does
        assertEquals(BannerKind.StoppedOnce, HomeBanners.pick(null, env, false, 0, closed.restore(BannerKind.StoppedOnce), now))
    }

    @Test fun `the Garmin tip sits below the safety banners and the updates tip, above the other tips`() {
        val env =
            HomeEnvironment(
                garminOff = GarminTip("Venu 3", listOf("app"), 1),
                updateChecksOff = true,
                backedUp = false,
                clinicUploadSet = false,
            )
        val memory = BannerMemory()
        assertEquals(BannerKind.TurnOnUpdates, HomeBanners.pick(null, env, false, 0, memory, Samples.NOW))
        assertEquals(BannerKind.GarminOff, HomeBanners.pick(null, env.copy(updateChecksOff = false), false, 0, memory, Samples.NOW))
        val closed = memory.dismissKeys(GarminTip("Venu 3", listOf("app"), 1).keys, Samples.NOW)
        assertEquals(BannerKind.NotBackedUp, HomeBanners.pick(null, env.copy(updateChecksOff = false), false, 0, closed, Samples.NOW))
        // Show closed tips brings it back
        assertEquals(
            BannerKind.GarminOff,
            HomeBanners.pick(null, env.copy(updateChecksOff = false), false, 0, closed.restoreAll(), Samples.NOW),
        )
    }

    @Test fun `the Treatments page lists 31 days with the same marks, pens and delete as home's 24 h (#207)`() =
        runTest(dispatcher) {
            val deps = Deps()
            val today = Samples.treatment(id = "today", minutesAgo = 60)
            val lastWeek = Samples.treatment(id = "week", minutesAgo = 7 * 24 * 60)
            val tooOld = Samples.treatment(id = "old", minutesAgo = 32 * 24 * 60)
            listOf(today, lastWeek, tooOld).forEach { deps.treatments.upsertIfNewer(TreatmentRecord(it)) }
            deps.pens[lastWeek.id] = penEntry(lastWeek)
            val home = HomeViewModel(deps)
            val page = HomeViewModel(deps, HomeViewModel.HISTORY_WINDOW)
            backgroundScope.launch { home.state.collect {} }
            backgroundScope.launch { page.state.collect {} }
            runCurrent()
            assertEquals(
                listOf("today"),
                home.state.value.treatments
                    .map { it.id },
            )
            assertEquals(
                listOf("today", "week"),
                page.state.value.treatments
                    .map { it.id },
            )
            assertEquals(setOf("week"), page.state.value.fromPen)

            page.delete(lastWeek)
            runCurrent()
            assertEquals(
                listOf("today"),
                page.state.value.treatments
                    .map { it.id },
            )
            assertEquals(lastWeek, page.state.value.undo)
            page.undoDelete()
            runCurrent()
            assertEquals(
                listOf("today", "week"),
                page.state.value.treatments
                    .map { it.id },
            )
            assertEquals(listOf("delete week", "undo week"), deps.writes)
        }

    @Test fun `a pen entry's note is saved through the log, with Undo (#207)`() =
        runTest(dispatcher) {
            val deps = Deps()
            val pen = Samples.treatment(id = "p1")
            deps.treatments.upsertIfNewer(TreatmentRecord(pen))
            deps.pens[pen.id] = penEntry(pen)
            val vm = HomeViewModel(deps)
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()
            vm.openPen(pen)
            runCurrent()
            vm.notePen("Pizza")
            runCurrent()
            assertEquals(
                "Pizza",
                deps.treatments
                    .get("p1")
                    ?.treatment
                    ?.note,
            )
            val notice = vm.penNotice.value!!
            assertEquals(PenNotice.Kind.NoteChanged, notice.kind)
            vm.undoNote(notice.noteUndo!!)
            runCurrent()
            assertEquals(
                "",
                deps.treatments
                    .get("p1")
                    ?.treatment
                    ?.note,
            )
            assertEquals(listOf("note p1 Pizza", "undo p1"), deps.writes)
        }
}
