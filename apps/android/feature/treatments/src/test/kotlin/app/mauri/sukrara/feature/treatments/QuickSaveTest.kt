// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.KindFacts
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.designsystem.form.Moment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** The quick dialog's Save with *Undo*, and the draft the lock-screen countdown keeps (#100). */
@OptIn(ExperimentalCoroutinesApi::class)
class QuickSaveTest {
    private val t0 = Instant.parse("2026-06-15T12:00:00Z")
    private val clock = FakeClock(t0)
    private val repo = InMemoryTreatmentsRepository()
    private val glucose = MutableStateFlow(GlucoseState.Initial.copy(spec = SourceSpec.YourSensor))
    private val notices = mutableListOf<String>()
    private val notice =
        object : DraftNotice {
            override fun show(summary: String) {
                notices += "show:$summary"
            }

            override fun clear() {
                notices += "clear"
            }
        }
    private val hints =
        object : AlertHints {
            override fun kindFacts() = KindFacts.NONE

            override val quiet = flowOf(QuietRules.NONE)
        }
    private val drafts = MemoryDraftStore()

    private fun TestScope.module() =
        TreatmentsModule(
            repo,
            LocalTreatmentSync(),
            clock,
            glucose,
            InMemorySettingsRepository(),
            CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            hints,
            drafts = drafts,
            draftNotice = notice,
        )

    private suspend fun visible() = repo.between(Instant.EPOCH, t0.plus(Duration.ofDays(1))).first()

    @Test fun undoTakesBackWhatThatSaveStored() =
        runTest {
            val m = module()
            m.save(listOf(NewEntry(TreatmentKind.RapidInsulin, 2.0)), null)
            val saved = m.save(listOf(NewEntry(TreatmentKind.RapidInsulin, 4.5), NewEntry(TreatmentKind.Carbs, 30.0)), null)
            assertNotNull(saved)
            assertEquals(3, visible().size)
            saved!!.undo()
            // only this save's entries go, as newer deleted versions (synced like any delete)
            assertEquals(listOf(2.0), visible().map { it.amount })
            assertTrue(repo.changedSince(Instant.EPOCH).count { it.treatment.deleted } == 2)
        }

    @Test fun nothingToUndoWhenThisPhoneMayNotAdd() =
        runTest {
            glucose.value = GlucoseState.Initial.copy(spec = SourceSpec.TheirSukrara)
            assertNull(module().save(listOf(NewEntry(TreatmentKind.Carbs, 15.0)), null))
            assertTrue(visible().isEmpty())
        }

    @Test fun aDraftIsKeptOfferedAndDropped() =
        runTest {
            val m = module()
            val form = TreatmentFormState(rapid = "4.5", carbs = "30", note = "Pasta", moment = Moment.Ago(10))
            val draft = TreatmentDraft.of(form, t0, ZoneOffset.UTC)!!
            // "10 min ago" is resolved when it is kept: the entry stays at the time it happened
            assertEquals(t0.minus(Duration.ofMinutes(10)), draft.at)
            m.keepDraft(draft, "4.5u rapid insulin · 30g carbs · Pasta")
            assertEquals(listOf("show:4.5u rapid insulin · 30g carbs · Pasta"), notices)
            val offered = m.draft()!!
            assertEquals("4.5", offered.form(ZoneOffset.UTC).rapid)
            assertEquals(t0.minus(Duration.ofMinutes(10)), offered.form(ZoneOffset.UTC).at(t0, ZoneOffset.UTC))
            m.dropDraft()
            assertEquals("clear", notices.last())
            assertNull(m.draft())
        }

    @Test fun aDraftIsOfferedForTwelveHours() =
        runTest {
            val m = module()
            m.keepDraft(TreatmentDraft.of(TreatmentFormState(carbs = "15"), t0, ZoneOffset.UTC)!!, "15g carbs")
            clock.instant = t0.plus(TreatmentDraft.KEEP).minusSeconds(1)
            assertNotNull(m.draft())
            clock.instant = t0.plus(TreatmentDraft.KEEP)
            assertNull(m.draft())
        }

    /**
     * The owner's 0.14.5 report: every Add treatment opened with `.243` in Rapid. A thumb on the number pad over the
     * lock screen typed it, the countdown kept it (it "could be saved": 0.2u) and the draft filled every dialog for
     * 12 h. A draft keeps only amounts Save would store exactly as they show (insulin to 0.1u, whole grams).
     */
    @Test fun anAmountThatOnlyRoundsIntoADoseIsNoDraft() =
        runTest {
            assertNull(TreatmentDraft.of(TreatmentFormState(rapid = ".243"), t0, ZoneOffset.UTC))
            assertNull(TreatmentDraft.of(TreatmentFormState(rapid = "4.5", long = "12.25"), t0, ZoneOffset.UTC))
            assertNull(TreatmentDraft.of(TreatmentFormState(carbs = "30.6", note = "Pasta"), t0, ZoneOffset.UTC))
            assertNotNull(TreatmentDraft.of(TreatmentFormState(rapid = ".5", long = "12,0", carbs = "30."), t0, ZoneOffset.UTC))
            // one kept by an earlier version is no longer offered
            val m = module()
            m.keepDraft(TreatmentDraft(rapid = ".243", atMs = t0.toEpochMilli(), keptMs = t0.toEpochMilli()), "")
            assertNull(m.draft())
        }

    @Test fun nothingTypedKeepsNothing() {
        assertNull(TreatmentDraft.of(TreatmentFormState(), t0, ZoneOffset.UTC))
        assertTrue(!TreatmentDraft.EMPTY.offered(t0))
    }

    /** #315: alerts and followers go by a dose: one the phone couldn't store is offered again, never quietly gone. */
    @Test fun aSaveThePhoneRefusesIsOfferedAgain() =
        runTest {
            val full =
                object : TreatmentsRepository by repo {
                    override suspend fun upsertIfNewer(record: TreatmentRecord) = throw IOException("disk full")

                    override suspend fun replace(record: TreatmentRecord) = throw IOException("disk full")
                }
            val m =
                TreatmentsModule(
                    full,
                    LocalTreatmentSync(),
                    clock,
                    glucose,
                    InMemorySettingsRepository(),
                    CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
                    hints,
                    drafts = drafts,
                    draftNotice = notice,
                )
            assertNotNull(m.save(listOf(NewEntry(TreatmentKind.RapidInsulin, 4.5, "Pasta"), NewEntry(TreatmentKind.Carbs, 30.0)), null))
            assertEquals(listOf("show:"), notices)
            val draft = m.draft()!!
            assertEquals(listOf("4.5", "30", "Pasta"), listOf(draft.rapid, draft.carbs, draft.note))
            assertEquals(t0, draft.at)
        }

    private fun TestScope.moduleOn(
        repository: TreatmentsRepository,
        sync: TreatmentSync = LocalTreatmentSync(),
    ) = TreatmentsModule(
        repository,
        sync,
        clock,
        glucose,
        InMemorySettingsRepository(),
        CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        hints,
        drafts = drafts,
        draftNotice = notice,
    )

    /** The insulin stored, the carbs refused (or the reverse): offering both again would count the stored one twice. */
    @Test fun onlyWhatThePhoneRefusedIsOfferedAgain() =
        runTest {
            for (refused in listOf(TreatmentKind.Carbs, TreatmentKind.RapidInsulin)) {
                repo.deleteAll()
                val half =
                    object : TreatmentsRepository by repo {
                        override suspend fun upsertIfNewer(record: TreatmentRecord) =
                            if (record.treatment.kind == refused) throw IOException("disk full") else repo.upsertIfNewer(record)
                    }
                val m = moduleOn(half)
                val saved = m.save(listOf(NewEntry(TreatmentKind.RapidInsulin, 4.5), NewEntry(TreatmentKind.Carbs, 30.0)), null)!!
                val stored = visible().map { it.kind }
                val draft = m.draft()!!
                if (refused == TreatmentKind.Carbs) {
                    assertEquals(listOf(TreatmentKind.RapidInsulin), stored)
                    assertEquals("" to "30", draft.rapid to draft.carbs)
                } else {
                    assertEquals(listOf(TreatmentKind.Carbs), stored)
                    assertEquals("4.5" to "", draft.rapid to draft.carbs)
                }
                // Undo still takes back what was stored
                saved.undo()
                assertTrue(visible().isEmpty())
            }
        }

    /** A kept dose saved again and refused again is still kept, and gone once it is stored; a stored part never comes back. */
    @Test fun aKeptDoseRefusedAgainStaysKept() =
        runTest {
            var refused = setOf(TreatmentKind.RapidInsulin, TreatmentKind.Carbs)
            val full =
                object : TreatmentsRepository by repo {
                    override suspend fun upsertIfNewer(record: TreatmentRecord) =
                        if (record.treatment.kind in refused) throw IOException("disk full") else repo.upsertIfNewer(record)
                }
            val m = moduleOn(full)
            m.keepDraft(TreatmentDraft.of(TreatmentFormState(rapid = "4.5", carbs = "30"), t0, ZoneOffset.UTC)!!, "")
            val both = listOf(NewEntry(TreatmentKind.RapidInsulin, 4.5), NewEntry(TreatmentKind.Carbs, 30.0))
            m.save(both, null, fromDraft = true)
            assertEquals("4.5" to "30", m.draft()!!.let { it.rapid to it.carbs })
            refused = setOf(TreatmentKind.Carbs)
            m.save(both, null, fromDraft = true)
            assertEquals("" to "30", m.draft()!!.let { it.rapid to it.carbs })
            refused = emptySet()
            m.save(listOf(both[1]), null, fromDraft = true)
            assertNull(m.draft())
            assertEquals(2, visible().size)
        }

    /** Stored, and only handing it to sharing failed: it counts already, so it isn't offered again. */
    @Test fun aStoredEntryThatSharingFailsOnIsNotOfferedAgain() =
        runTest {
            val sharing =
                object : TreatmentSync by LocalTreatmentSync() {
                    override suspend fun publish(record: TreatmentRecord) = throw IOException("outbox")
                }
            val m = moduleOn(repo, sharing)
            m.save(listOf(NewEntry(TreatmentKind.RapidInsulin, 4.5), NewEntry(TreatmentKind.Carbs, 30.0)), null)
            assertEquals(2, visible().size)
            assertNull(m.draft())
            // nothing is offered; what an alert may have cut off before it is over (TreatmentsModule.unsaid)
            assertTrue(notices.none { it.startsWith("show") })
        }
}
