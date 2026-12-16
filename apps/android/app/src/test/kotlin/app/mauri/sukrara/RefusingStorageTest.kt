// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.StorageTrouble
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.debug.SyntheticSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.util.Collections

/**
 * A start on a phone whose storage takes nothing and gives nothing (#315: a full phone crashed 0.24.0 at every start):
 * no database opens, no settings or state file can be read or written. The graph still loads, the glucose of the sensor
 * reaches the hub, a very low rings, home hears that nothing is saved, and no thread dies.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = LockedGraphTest.Host::class)
class RefusingStorageTest {
    private val host: LockedGraphTest.Host = ApplicationProvider.getApplicationContext()
    private val nm = host.getSystemService(NotificationManager::class.java)
    private val running = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val crashes = Collections.synchronizedList(mutableListOf<Throwable>())
    private val survived = Collections.synchronizedList(mutableListOf<String>())
    private val previous = Thread.getDefaultUncaughtExceptionHandler()

    @Before
    fun refuse() {
        Thread.setDefaultUncaughtExceptionHandler { _, e -> crashes += e }
        Survived.note = { what, e -> survived += "$what: ${e.javaClass.simpleName}" }
        SyntheticSource.set(
            host,
            on = true,
            frozen = false,
            shift = SyntheticSource.shiftFor(Instant.now(), SyntheticSource.TROUGH_MINUTE),
            endsAt = null,
        )
        // a plain file where each folder goes: nothing in it can be opened or made
        val protectedFiles = host.createDeviceProtectedStorageContext().filesDir
        for (dir in listOf(host.getDatabasePath("x").parentFile!!, File(host.filesDir, "state"), File(protectedFiles, "state"))) {
            dir.deleteRecursively()
            dir.parentFile?.mkdirs()
            dir.writeText("")
        }
        for (files in listOf(host.filesDir, protectedFiles)) File(files.parentFile, "datastore").writeText("")
    }

    @After
    fun tearDown() {
        running.cancel()
        host.graph.scope.cancel()
        host.graph.monitor.notification
            .close()
        Survived.note = { _, _ -> }
        Thread.setDefaultUncaughtExceptionHandler(previous)
    }

    @Test
    fun `the glucose arrives and a very low rings`() =
        runBlocking {
            val graph = host.graph
            graph.monitorReady.start()
            graph.ready.start()
            withTimeout(30_000) { graph.ready.await() }
            // whose glucose: chosen now, kept in memory
            graph.source.update { SourceRecord.of(SourceSpec.YourSensor) }
            val source = requireNotNull(graph.monitor.source(SourceSpec.YourSensor))
            running.launch { graph.monitor.hubImpl.attach(source) }
            requireNotNull(host.awaitAlerts()).attach(running)
            withTimeout(20_000) {
                while (graph.monitor.hub.state.value.latest == null ||
                    shadowOf(nm).allNotifications.none { it.channelId.startsWith("alert") }
                ) {
                    delay(50)
                }
            }
            assertTrue(graph.monitor.hub.state.value.recent.size > 10)
            withTimeout(5_000) {
                graph.data.storage.trouble
                    .filterNotNull()
                    .first()
            }
            assertEquals(
                StorageTrouble.Failing,
                graph.data.storage.trouble
                    .first(),
            )
            assertTrue("noted: $survived", survived.any { it.startsWith("history") })
            assertEquals(emptyList<Throwable>(), crashes.toList())
        }
}
