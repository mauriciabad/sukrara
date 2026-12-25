// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import app.mauri.sukrara.protocol.event.AlertPayload
import app.mauri.sukrara.share.owner.OwnerEngine
import app.mauri.sukrara.share.owner.followSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
import org.junit.Test
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * Whatever cuts a change of whose glucose, and wherever, nothing of the person before leaves this phone as the next one's (#402): the
 * change of source, the hub and the sharing engine as the app has them, each part of the change held, failing, or cut by the end of
 * the app.
 */
class ChangeOfPersonTest {
    private val parts = listOf("leaving", "pump", "treatments", "readings", "fence", "left", "reread")
    private val anas = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
    private val yourLlu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
    private val t0 = Instant.parse("2026-01-15T12:00:00Z")

    /** What a phone keeps when the app ends: its files and its database. */
    private class Phone {
        val source = SourceStore(InMemoryStateStore(SourceRecord()), InMemoryStateStore(SourceRecord()))
        val readings = InMemoryReadingsRepository()
        val log = InMemoryTreatmentsRepository()
        val monitor = InMemoryStateStore(MonitorRecord())
    }

    /** The app on [phone] while it runs. */
    private inner class App(
        private val test: TestScope,
        val phone: Phone,
        val relay: PlainRelay,
        private val clock: FakeClock,
    ) {
        private val job = Job(test.backgroundScope.coroutineContext[Job])
        val scope = CoroutineScope(test.backgroundScope.coroutineContext + job + StandardTestDispatcher(test.testScheduler))

        /** What each part does before its work: null = nothing. */
        val before = HashMap<String, suspend () -> Unit>()
        val did = mutableListOf<String>()

        private suspend fun part(
            name: String,
            work: suspend () -> Unit = {},
        ) {
            before[name]?.invoke()
            work()
            did += name
        }

        val outgoing = outgoingSource(phone.source.data, MutableStateFlow(null))
        val hub =
            GlucoseHubImpl(
                scope,
                TestDispatchers(StandardTestDispatcher(test.testScheduler)),
                clock,
                phone.readings,
                phone.monitor,
                phone.source.data.map { it.spec },
            )
        val sources =
            AppSources(
                phone.source,
                phone.source.data.map { it.spec },
                object : ReadingsRepository by phone.readings {
                    override suspend fun deleteAll(before: Instant?): Int {
                        part("readings") { phone.readings.deleteAll(before) }
                        return 0
                    }
                },
                object : TreatmentsRepository by phone.log {
                    override suspend fun deleteAll(before: Instant?) = part("treatments") { phone.log.deleteAll(before) }
                },
                leaving = { part("leaving") },
                left = { part("left") },
                setFence = { part("fence") },
                forgetPump = { part("pump") },
                reread = { part("reread") { hub.reread() } },
                clock = clock,
                scope = scope,
            )
        lateinit var engine: OwnerEngine

        suspend fun start(identity: Boolean = true) =
            apply {
                hub.start()
                engine =
                    sharing(
                        relay,
                        hub,
                        phone.log,
                        clock,
                        StandardTestDispatcher(test.testScheduler),
                        mine = { outgoing.first()?.owner == true },
                        identity = identity,
                    )
                sources.goOn()
                scope.launch { engine.followSource(outgoing, scope) }
                test.runCurrent()
            }

        /** Android ends the app. */
        fun end() {
            job.cancel()
            test.runCurrent()
        }
    }

    private val clock = FakeClock(t0)

    private fun dose(at: Instant = clock.now()) =
        TreatmentRecord(
            Treatment(UUID.randomUUID().toString(), TreatmentKind.RapidInsulin, 4.0, at, modifiedAt = at, origin = TreatmentOrigin.Phone),
        )

    private fun TestScope.pass(by: Duration) {
        repeat(by.toSeconds().toInt()) {
            clock.advance(Duration.ofSeconds(1))
            advanceTimeBy(1_000)
        }
        runCurrent()
    }

    /** LibreLinkUp read Ana ([spec]) for a day, 77 at every minute, with a dose every hour. */
    private suspend fun TestScope.anaRead(
        phone: Phone = Phone(),
        spec: SourceSpec = anas,
    ): App {
        clock.instant = t0
        phone.source.update { it.with(spec) }
        phone.readings.upsert((1L..1_000L).map { Reading(t0 - Duration.ofMinutes(it), 77, 0.0, SourceId.LibreLinkUp) })
        for (h in 1L..20L) phone.log.replace(dose(t0 - Duration.ofHours(h)))
        return App(this, phone, PlainRelay(), clock).start()
    }

    private suspend fun App.logs(record: TreatmentRecord) {
        phone.log.replace(record)
        engine.publishTreatment(record)
    }

    private fun App.nothingOut(where: String) {
        assertEquals("$where: treatments", emptySet<String>(), relay.treatments)
        assertEquals("$where: glucose", emptySet<Int>(), relay.glucose)
    }

    @Test
    fun `at every step of the change nothing goes out, and yours does after it`() =
        parts.forEach { step ->
            runTest {
                val app = anaRead()
                val go = CompletableDeferred<Unit>()
                app.before[step] = { go.await() }
                val change = launch { app.sources.set(SourceSpec.YourSensor) }
                pass(Duration.ofSeconds(30))
                assertEquals("the new source is read at once", SourceSpec.YourSensor, app.hub.state.value.spec)
                app.nothingOut("held at $step")
                assertFalse(app.engine.running)

                go.complete(Unit)
                change.join()
                runCurrent()
                assertTrue("after $step", app.engine.running)
                val mine = dose()
                app.logs(mine)
                app.phone.readings.upsert(listOf(Reading(clock.now(), 123, 0.0, SourceId.Libre3)))
                runCurrent()
                assertEquals("after $step", setOf(mine.treatment.id), app.relay.treatments)
                assertEquals("after $step", setOf(123), app.relay.glucose)
                app.scope.cancel()
            }
        }

    @Test
    fun `a step that fails is tried again while the app runs, and what you logged meanwhile stays`() =
        (parts - "left").forEach { step ->
            runTest {
                val app = anaRead()
                var fails = 3
                app.before[step] = { if (fails-- > 0) throw IOException("disk full") }
                app.sources.set(SourceSpec.YourSensor)
                assertEquals(
                    "the change is made",
                    SourceSpec.YourSensor,
                    app.phone.source.data
                        .first()
                        .spec,
                )

                pass(Duration.ofSeconds(3))
                val mine = dose()
                val watch = dose().copy(via = TreatmentRecord.FROM_WATCH)
                app.logs(mine)
                app.logs(watch)
                app.phone.readings.upsert(listOf(Reading(clock.now(), 123, 0.0, SourceId.Libre3)))
                runCurrent()
                app.nothingOut("while $step fails")
                assertFalse(
                    app.phone.source.data
                        .first()
                        .settled,
                )

                pass(Duration.ofMinutes(3))
                assertTrue(
                    "$step: over",
                    app.phone.source.data
                        .first()
                        .settled,
                )
                assertEquals("$step: yours", setOf(mine.treatment.id, watch.treatment.id), app.relay.treatments)
                assertEquals("$step: yours", setOf(123), app.relay.glucose)
                assertEquals("$step: each once", parts.sorted(), app.did.sorted())
                app.scope.cancel()
            }
        }

    /** A cancellation from inside (a database closed under a query, a timeout that escaped), or no memory left. */
    @Test
    fun `whatever a step fails with, it is tried again while the app runs`() =
        listOf(CancellationException("closed"), OutOfMemoryError("test")).forEach { failure ->
            parts.forEach { step ->
                runTest {
                    val app = anaRead()
                    var fails = 1
                    app.before[step] = { if (fails-- > 0) throw failure }
                    app.sources.set(SourceSpec.YourSensor)
                    pass(Duration.ofSeconds(20))
                    val where = "$step, ${failure.javaClass.simpleName}"
                    assertTrue(
                        "$where: over",
                        app.phone.source.data
                            .first()
                            .settled,
                    )
                    assertTrue(where, app.engine.running)
                    app.nothingOut(where)
                    app.scope.cancel()
                }
            }
        }

    @Test
    fun `another change while the one before is still tried again is finished too`() =
        runTest {
            val app = anaRead()
            var fails = 4
            app.before["treatments"] = { if (fails-- > 0) throw IOException("disk full") }
            app.sources.set(SourceSpec.YourSensor)
            pass(Duration.ofSeconds(6))
            app.sources.set(anas)
            app.sources.set(SourceSpec.YourSensor)
            pass(Duration.ofMinutes(1))
            assertTrue(
                app.phone.source.data
                    .first()
                    .settled,
            )
            assertTrue(app.engine.running)
            app.nothingOut("after three changes")
            app.scope.cancel()
        }

    @Test
    fun `a change cut by the end of the app goes on at the next start, before anything goes out`() =
        parts.forEach { step ->
            runTest {
                val first = anaRead()
                first.before[step] = { CompletableDeferred<Unit>().await() }
                first.scope.launch { first.sources.set(SourceSpec.YourSensor) }
                pass(Duration.ofSeconds(5))
                first.end()

                val next = App(this, first.phone, first.relay, clock).start()
                pass(Duration.ofSeconds(1))
                assertTrue(
                    "cut at $step",
                    next.phone.source.data
                        .first()
                        .settled,
                )
                assertTrue(next.engine.running)
                next.nothingOut("cut at $step")
                assertEquals(0, next.phone.log.all.size)
                assertEquals(0, next.phone.readings.all.size)
                next.scope.cancel()
            }
        }

    /** LibreLinkUp's and CareLink's own other person: the source stays yours, and sharing had their glucose in memory. */
    @Test
    fun `another person in the same account goes out from their first reading on`() =
        runTest {
            val app = anaRead(spec = yourLlu)
            pass(Duration.ofSeconds(1))
            assertEquals("read as yours until now", setOf(77), app.relay.glucose)
            app.relay.sent.clear()

            app.sources.another(SourceKind.LibreLinkUp)
            pass(Duration.ofSeconds(10))
            app.nothingOut("after the change")
            app.phone.readings.upsert(listOf(Reading(clock.now(), 123, 0.0, SourceId.LibreLinkUp)))
            runCurrent()
            assertEquals(setOf(123), app.relay.glucose)
            assertEquals(
                yourLlu,
                app.phone.source.data
                    .first()
                    .spec,
            )
            app.scope.cancel()
        }

    /** The relays keep what waits for a connection for an hour: nothing of someone else's may be in it. */
    @Test
    fun `what you log for someone else is never signed as yours`() =
        runTest {
            val app = App(this, Phone(), PlainRelay(), clock)
            app.phone.source.update { it.with(SourceSpec.YourSensor) }
            app.start()
            assertTrue(app.engine.running)

            app.sources.set(anas)
            runCurrent()
            app.logs(dose())
            app.engine.publishAlert(AlertPayload("a", "low", true, clock.now().epochSecond, null, 60, null, 70.0, 1, 1))
            runCurrent()
            app.sources.set(SourceSpec.YourSensor)
            pass(Duration.ofSeconds(10))
            assertTrue(app.engine.running)
            app.nothingOut("back to yours")
            assertEquals(0, app.relay.alerts)
            app.scope.cancel()
        }

    @Test
    fun `an identity made before the change is over shares only after it`() =
        runTest {
            val phone = Phone()
            phone.source.update { it.with(anas) }
            for (h in 1L..3L) phone.log.replace(dose(t0 - Duration.ofHours(h)))
            val app = App(this, phone, PlainRelay(), clock).start(identity = false)
            val go = CompletableDeferred<Unit>()
            app.before["treatments"] = { go.await() }
            app.scope.launch { app.sources.set(SourceSpec.YourSensor) }
            runCurrent()
            assertTrue(app.engine.createIdentity(app.scope, null))
            pass(Duration.ofSeconds(5))
            assertFalse(app.engine.running)
            assertEquals(0, app.relay.sent.size)

            go.complete(Unit)
            runCurrent()
            assertTrue(app.engine.running)
            assertTrue("the roster", app.relay.sent.isNotEmpty())
            app.scope.cancel()
        }

    @Test
    fun `the gate reads the source and the change from one record`() =
        runTest {
            val phone = Phone()
            val seen = mutableListOf<SourceSpec?>()
            val inferred = MutableStateFlow<SourceSpec?>(null)
            backgroundScope.launch { outgoingSource(phone.source.data, inferred).collect { seen += it } }
            runCurrent()
            inferred.value = SourceSpec.YourSensor
            runCurrent()
            phone.source.update { it.with(yourLlu).leaves(null, t0) }
            runCurrent()
            phone.source.update { it.copy(leaving = null) }
            runCurrent()
            assertNull("the history is there still", seen.last())
            phone.source.update { it.copy(leftAt = 0) }
            runCurrent()
            assertEquals(listOf(null, SourceSpec.YourSensor, null, yourLlu), seen)
        }
}
