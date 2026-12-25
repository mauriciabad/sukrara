// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.integrations.export.ExportPeriod
import app.mauri.sukrara.share.owner.OwnerEngine
import app.mauri.sukrara.share.owner.followSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * #402 on the app's own graph (its database, its files, its hub, its change of source): you have a follower, LibreLinkUp read Ana,
 * and you pick your own sensor. What the relays get is yours alone. Only the relay and the encryption are the test's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = LockedGraphTest.Host::class)
class OnlyYourDosesTest {
    private val host: LockedGraphTest.Host = ApplicationProvider.getApplicationContext()
    private val graph get() = host.graph
    private val running = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val relay = PlainRelay()
    private val anas = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
    private val now: Instant = Instant.now()

    @After
    fun tearDown() {
        running.cancel()
        graph.end()
    }

    private suspend fun until(
        what: String,
        ready: suspend () -> Boolean,
    ) = try {
        withTimeout(30_000) { while (!ready()) delay(20) }
    } catch (e: TimeoutCancellationException) {
        throw AssertionError("never: $what", e)
    }

    private fun dose(minAgo: Long) =
        TreatmentRecord(
            Treatment(
                UUID.randomUUID().toString(),
                TreatmentKind.RapidInsulin,
                4.0,
                now - Duration.ofMinutes(minAgo),
                modifiedAt = now - Duration.ofMinutes(minAgo),
                origin = TreatmentOrigin.Phone,
            ),
        )

    private suspend fun started() {
        graph.monitorReady.start()
        graph.ready.start()
        withTimeout(60_000) { graph.ready.await() }
    }

    /** Your own sensor, shared with Pau: how it was before Ana. */
    private suspend fun yoursIsShared(): OwnerEngine {
        started()
        graph.setup.sources.set(SourceSpec.YourSensor)
        val engine = sharing(relay, graph.monitor.hub, graph.data.treatments, SystemClock, Dispatchers.Default)
        running.launch { engine.followSource(graph.outgoing, running) }
        until("your sharing runs") { engine.running }
        return engine
    }

    /** LibreLinkUp reads Ana, for [minutes] now, with a dose every half hour of the last day. */
    private suspend fun anaIsRead(minutes: Int) {
        graph.setup.sources.set(anas)
        for (part in (1L..minutes).chunked(10_000)) {
            graph.hubReadings.upsert(part.map { Reading(now - Duration.ofMinutes(it), 77, 0.0, SourceId.LibreLinkUp) })
        }
        for (n in 0L..47L) graph.data.treatments.replace(dose(minAgo = 30 * n + 5))
        until("Ana's glucose shows") {
            graph.monitor.hub.state.value
                .let { it.spec == anas && it.recent.size >= 1_000 }
        }
    }

    /** Months of history: deleting it takes a moment, as on a phone. */
    @Test
    fun `nothing of the person before reaches your followers when you pick your own sensor`() =
        runBlocking {
            val engine = yoursIsShared()
            anaIsRead(minutes = 200_000)
            until("it stopped") { !engine.running }

            graph.setup.sources.set(SourceSpec.YourSensor)
            until("your sharing runs again") { engine.running }
            val mine = dose(minAgo = 0)
            graph.data.treatments.replace(mine)
            engine.publishTreatment(mine)
            graph.hubReadings.upsert(listOf(Reading(now, 123, 0.0, SourceId.Libre3)))
            until("yours goes out") { mine.treatment.id in relay.treatments && 123 in relay.glucose }

            assertEquals("only your doses", setOf(mine.treatment.id), relay.treatments)
            assertEquals("only your glucose", setOf(123), relay.glucose)
            assertEquals(
                1,
                graph.data.treatments
                    .span()
                    .count,
            )
        }

    /** The relays' outbox keeps what waits for a connection for an hour. */
    @Test
    fun `what you log for someone else doesn't reach your followers either`() =
        runBlocking {
            val engine = yoursIsShared()
            graph.setup.sources.set(anas)
            until("it stops") { !engine.running }
            val hers = dose(minAgo = 0)
            graph.data.treatments.replace(hers)
            engine.publishTreatment(hers)

            graph.setup.sources.set(SourceSpec.YourSensor)
            until("your sharing runs again") { engine.running }
            val mine = dose(minAgo = 0)
            graph.data.treatments.replace(mine)
            engine.publishTreatment(mine)
            until("yours goes out") { mine.treatment.id in relay.treatments }
            assertEquals("only your doses", setOf(mine.treatment.id), relay.treatments)
        }

    @Test
    fun `every sender of the app waits for a change that isn't finished`() =
        runBlocking {
            started()
            anaIsRead(minutes = 1_000)
            // the change was made and Android cut it
            graph.source.update { it.with(SourceSpec.YourSensor).leaves(except = null, now.plusSeconds(1)) }

            assertEquals("the source is read all the same", SourceSpec.YourSensor, graph.spec.first())
            assertNull("nobody's for who sends", graph.outgoing.first())
            assertFalse(graph.integrations.wearer.first())
            val export = graph.integrations.exporter.load(ExportPeriod.All)
            assertEquals("nothing to export", 0L to 0, export.glucoseMinutes to export.treatmentRows)

            // the next start goes on with it
            graph.sources.goOn()
            assertEquals(SourceSpec.YourSensor, graph.outgoing.first())
            assertTrue(graph.integrations.wearer.first())
            assertEquals(
                0,
                graph.data.treatments
                    .span()
                    .count,
            )
            assertEquals(0, graph.hubReadings.span().count)
        }
}
