// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.healthconnect

import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.storage.HistoryImportStore
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.StoredSpan
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryHistoryImport
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.integrations.history.HistoryImporter
import app.mauri.sukrara.integrations.history.ImportState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant

/** The page's state (docs/57): what is on, and what came in, from the first look to after a deletion. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HealthConnectImportViewModelTest {
    private val now = Instant.parse("2026-12-20T12:00:00Z")
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job())
    private val records =
        listOf(DEXCOM, HealthConnectHistory.OWN).flatMap { app ->
            (0L until 100L).map { HcRecord(now - Duration.ofMinutes(180 + it * 5), app, 6.0, 0, 0) }
        }
    private val reader =
        object : HealthReader {
            override fun permissions() = HcPermissions(available = true, write = true, read = true, history = true)

            override fun inFront() = true

            override suspend fun page(
                app: String?,
                from: Instant?,
                until: Instant?,
                after: Long?,
            ) = HcPage(records.filter { app == null || it.app == app }, null)
        }
    private val readings = InMemoryReadingsRepository()

    /** The history's storage refuses everything (a full phone, #315). */
    private var refuses = false
    private val memory = InMemoryHistoryImport(readings, InMemoryTreatmentsRepository())
    private val store =
        object : HistoryImportStore by memory {
            override suspend fun imported(source: ImportSource): StoredSpan = whole { memory.imported(source) }

            override suspend fun deleteImported(source: ImportSource): Int = whole { memory.deleteImported(source) }
        }
    private val health = HealthConnectImport(reader, InMemorySettingsRepository(), InMemoryStateStore(HcMemory()))
    private val importer =
        HistoryImporter(store, { null }, FakeClock(now), Dispatchers.Unconfined, pause = {}, healthConnect = health)

    private suspend fun <T> whole(block: suspend () -> T): T = if (refuses) throw SQLiteException("full") else block()

    @Before
    fun main() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After
    fun end() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    private fun page() =
        HealthConnectImportViewModel(
            health,
            importer,
            flowOf(true),
            flowOf(true),
            ApplicationProvider.getApplicationContext(),
            Dispatchers.Unconfined,
        ).also { it.refresh() }

    private suspend fun HealthConnectImportViewModel.shows(what: (HcImportUi) -> Boolean) =
        withTimeout(10_000) { ui.filterNotNull().first(what) }

    private val HcImportUi.rows get() = (look as? HcLook.Found)?.apps.orEmpty()

    @Test
    fun `every app is off until the person turns it on, and again after a deletion`() =
        runBlocking {
            importer.start(scope)
            val page = page()
            val first = page.shows { it.rows.isNotEmpty() }
            assertEquals(listOf(HealthConnectHistory.OWN, DEXCOM), first.rows.map { it.app.app })
            assertTrue("$first", first.rows.none { it.on })
            val dexcom = first.rows.last().app
            page.turn(dexcom, true)
            assertEquals(
                listOf(DEXCOM),
                page
                    .shows { ui -> ui.rows.any { it.on } }
                    .rows
                    .filter { it.on }
                    .map { it.app.app },
            )
            page.start(listOf(dexcom), first.rows.map { it.app })
            assertEquals(100, page.shows { it.state is ImportState.Done && it.here.count > 0 }.here.count)

            page.delete()
            val after = page.shows { it.here.count == 0 && it.deletion == HistoryImporter.Deletion.None }
            assertTrue("$after", after.rows.isNotEmpty() && after.rows.none { it.on })
            assertEquals(ImportState.Idle, after.state)
        }

    /** The page's scope is the process the alarms run in: a failure there nobody catches ends it. */
    @Test
    fun `a storage that refuses leaves the row as it was, to try again`() =
        runBlocking {
            importer.start(scope)
            readings.addImported(listOf(Reading(now, 250, null, ImportSource.HealthConnect.readings)))
            val page = page()
            page.shows { it.here.count == 1 }
            refuses = true
            page.delete()
            val failed = page.shows { it.deletion == HistoryImporter.Deletion.Failed }
            assertEquals(1, failed.here.count)
            assertFalse(readings.all.isEmpty())
            refuses = false
            page.delete()
            page.shows { it.deletion == HistoryImporter.Deletion.None && it.here.count == 0 }
            assertTrue(readings.all.isEmpty())
        }

    private companion object {
        const val DEXCOM = "com.dexcom.g7"
    }
}
