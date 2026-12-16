// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.medtrum.EasyViewPumpMap
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.integrations.omnipod.Omnipod5Pump
import app.mauri.sukrara.integrations.omnipod.Omnipod5Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Whose pump it is, in the app's own graph (contracts/sources/sources.json `pumps`; docs/44 "Person × Source"): a pump
 * that isn't known to be the person's whose glucose shows never reaches THE pump state every surface reads.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = WhosePumpTest.Host::class)
class WhosePumpTest {
    class Host : Application() {
        val graph by lazy { AppGraph(this) }
    }

    private val host: Host = ApplicationProvider.getApplicationContext()
    private val running = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val now = System.currentTimeMillis() / 1000

    @After
    fun tearDown() {
        running.cancel()
        host.graph.end()
    }

    private fun pump(
        info: PumpSourceInfo,
        units: Double,
    ) = object : PumpSource {
        override val info = info
        override val updates =
            flow {
                emit(PumpUpdate(PumpStatus(now - 30, iob = PumpIob(units, IobCounts.Bolus, now - 30)), listOf(IobPoint(now - 30, units))))
                awaitCancellation()
            }
    }

    /** The Omnipod 5 app on this phone said 3.2 U a minute ago, and its reader is on. */
    private suspend fun omnipodOn() {
        File(host.filesDir, "state").mkdirs()
        File(host.filesDir, "state/omnipod5.json").writeText(
            """{"status":{"t":${now - 60},"mode":"auto","modeWord":"Automated","iob":3.2},"lastPostS":${now - 60}}""",
        )
        host.graph.data.settings
            .set(Omnipod5Settings.On, true)
    }

    private suspend fun reads(
        person: Person,
        kind: SourceKind,
    ) = host.graph.source.update { it.with(SourceSpec(person, kind)) }

    private suspend fun shown(want: (PumpState) -> Boolean) =
        withTimeout(20_000) {
            host.graph.monitor.pumpHub.state
                .first(want)
        }

    private fun assertNothingShown(why: String) =
        assertEquals(
            why,
            PumpState.None,
            host.graph.monitor.pumpHub.state.value
                .copy(withheld = emptyList()),
        )

    @Test
    fun `a parent's own Omnipod 5 never shows on the followed child's card, and shows on their own`() =
        runBlocking {
            omnipodOn()
            reads(Person.Theirs, SourceKind.LibreLinkUp)
            host.graph.ready.await()
            delay(1_500)
            assertNothingShown("the child's card")
            assertEquals(
                "Settings says why",
                listOf(Omnipod5Pump.ID),
                host.graph.monitor.pumpHub.state.value.withheld,
            )

            // nor in a treatment for the child: no *Set* side and no cursor in Carbs, though the parent says they use one
            GraphSettings.usePump(host.graph.data.settings, true)
            delay(500)
            assertNull(
                host.graph.treatments.sets
                    .read(),
            )
            assertFalse(
                host.graph.treatments
                    .kindFacts()
                    .pump,
            )

            // their own glucose: their own pump
            reads(Person.Yours, SourceKind.LibreLinkUp)
            assertEquals(Omnipod5Pump.ID, shown { it.source != null }.source?.id)
            assertTrue(
                host.graph.treatments
                    .kindFacts()
                    .pump,
            )
            assertNotNull(
                withTimeoutOrNull(5_000) {
                    host.graph.treatments.sets.now
                        .first { it != null }
                },
            )
            assertEquals(3.2, shown { it.status?.iob != null }.status!!.iob!!.units, 1e-9)

            // and the child's again: gone at once
            reads(Person.Theirs, SourceKind.LibreLinkUp)
            shown { it.source == null }
            assertNothingShown("the child's card again")
        }

    @Test
    fun `an EasyView account's pump shows on nobody's card while nobody said whose it is`() =
        runBlocking {
            for (person in Person.entries) {
                reads(person, SourceKind.LibreLinkUp)
                host.graph.ready.await()
                val job =
                    running.launch {
                        host.graph.monitor.pumpHub
                            .attach(pump(EasyViewPumpMap.INFO, 4.5))
                    }
                delay(1_500)
                assertNothingShown(person.id)
                job.cancel()
            }
        }

    /** MiniMed Mobile on the parent's phone alarmed an hour ago; now this phone reads their child's CareLink. */
    @Test
    fun `this phone's MiniMed alerts never join someone else's CareLink pump`() =
        runBlocking {
            File(host.filesDir, "state").mkdirs()
            File(host.filesDir, "state/minimed-source.json").writeText(
                """{"alerts":[{"key":"k","kind":"occlusion","title":"Insulin flow blocked","t":${now - 3600}}]}""",
            )
            reads(Person.Theirs, SourceKind.MiniMed)
            host.graph.ready.await()
            val pump = host.graph.integrations.miniMedPump
            assertNull(withTimeoutOrNull(1_500) { pump.updates.first { it.alarms.isNotEmpty() } })

            // beside their own CareLink they do
            reads(Person.Yours, SourceKind.MiniMed)
            assertEquals(1, withTimeout(10_000) { pump.updates.first { it.alarms.isNotEmpty() } }.alarms.size)
        }
}
