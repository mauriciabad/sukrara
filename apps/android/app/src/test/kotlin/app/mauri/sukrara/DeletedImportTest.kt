// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.integrations.export.ExportPeriod
import app.mauri.sukrara.integrations.healthconnect.HcApp
import app.mauri.sukrara.integrations.healthconnect.HcKind
import app.mauri.sukrara.integrations.history.HistoryImporter
import app.mauri.sukrara.integrations.history.ImportState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/**
 * *Delete what came from Health Connect* (docs/57 "Taking it out again") on the app's real graph and its database: what
 * the graph, the metrics, the report (the hub's window, [app.mauri.sukrara.monitor.MonitorModule.storedHistory] and
 * `olderHistory`) and the export read is at once what it was before the import.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = LockedGraphTest.Host::class)
class DeletedImportTest {
    private val host: LockedGraphTest.Host = ApplicationProvider.getApplicationContext()
    private val graph = host.graph
    private val running = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val now = Instant.now()
    private val month = MutableStateFlow<List<Any>?>(null)
    private val older = MutableStateFlow<List<Any>?>(null)
    private val live = MutableStateFlow<List<Any>?>(null)
    private val reads = listOf(month, older, live)

    @After
    fun tearDown() {
        running.cancel()
        graph.end()
    }

    /** A reading every 15 minutes from [from] to [to] days ago. */
    private fun days(
        from: Int,
        to: Int,
        mgdl: Int,
        source: SourceId,
    ) = (from * 96 + 1..to * 96).map { Reading(now - Duration.ofMinutes(it * 15L), mgdl, null, source) }

    private suspend fun exported() =
        StringBuilder()
            .also { out ->
                val e = graph.integrations.exporter
                e.write(e.load(ExportPeriod.All), out)
            }.lines()
            // the head has the moment it was written
            .filter { "," in it && !it.contains("Generated") }

    /**
     * The real import of the debug build's made-up Dexcom app (120 days), then its deletion: through what the app itself reads.
     * Off the main thread, as the app does: on a Mac, Robolectric can freeze when two threads query at once (robolectric#11966).
     */
    @Test
    fun `everything that reads the history is as before the import`() =
        runBlocking(Dispatchers.Default) {
            host.getSharedPreferences("debug_health_connect", Context.MODE_PRIVATE).edit(commit = true) { putString("access", "all") }
            // here before anything reads them
            graph.data.readings.upsert(days(0, 3, 110, SourceId.DexcomG7))
            graph.data.historyImport.importReadings(days(60, 62, 120, ImportSource.Tidepool.readings))
            // the history, the hub and the importer: not the widgets, watches and servers that start with the whole app
            withTimeout(30_000) {
                graph.data.ready()
                graph.data.unlock()
                graph.monitorReady.await()
            }
            graph.integrations.history.start(running)
            graph.source.update { SourceRecord.of(SourceSpec.YourSensor) }
            running.launch { graph.monitor.storedHistory.collect { month.value = it } }
            running.launch { graph.monitor.olderHistory.collect { older.value = it } }
            running.launch {
                graph.data.readings
                    .window(now - Duration.ofDays(1))
                    .collect { live.value = it }
            }
            withTimeout(20_000) { reads.forEach { it.first { rows -> !rows.isNullOrEmpty() } } }
            val before = reads.map { it.value }
            val file = exported()

            val history = graph.integrations.history
            history.launchHealthConnect(listOf(HcApp("com.dexcom.g7", HcKind.Sensor, 34_000, null, null)))
            withTimeout(120_000) { history.state.first { it is ImportState.Done } }
            assertTrue("${history.fromHealthConnect()}", history.fromHealthConnect().count > 30_000)
            // each of them had the wrong person's
            withTimeout(20_000) { reads.forEachIndexed { i, now -> now.first { it != before[i] } } }
            assertTrue(exported().size > file.size + 30_000)

            history.deleteHealthConnect()
            withTimeout(60_000) {
                history.changed.first { it > 0 }
                history.deletion.first { it != HistoryImporter.Deletion.Running }
                reads.forEachIndexed { i, now -> now.first { it == before[i] } }
            }
            assertEquals(HistoryImporter.Deletion.None, history.deletion.value)
            assertEquals(file, exported())
            // and Sukrara opened again brings nothing back
            assertEquals(0, history.fillFromHealthConnect(own = true))
            assertEquals(0, history.fromHealthConnect().count)
        }
}
